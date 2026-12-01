package com.example.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.R
import com.example.domain.BackupCrypto
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * FIX 5 Interim Fallback: Android WorkManager periodic encrypted backup.
 *
 * IMPORTANT: Runs ON THIS DEVICE ONLY (app-private encrypted storage with Android Keystore
 * AES-256-GCM key + 30-day local file pruning). Does NOT sync to Google Drive automatically.
 * Server-side Google Drive backup + Cloud Scheduler is provided in `functions/src/scheduledDriveBackup.ts`
 * and requires Firebase Blaze Cloud Functions deployment outside this sandbox.
 */
class DeviceScheduledBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val businessId = inputData.getString(KEY_BUSINESS_ID)?.takeIf { it.isNotBlank() }
            ?: return Result.failure()
        val prefs = ThemePreferences(applicationContext)
        val auth = Firebase.auth
        val currentUser = auth.currentUser
            ?: run {
                prefs.recordDeviceBackupRun("Skipped: sign in required on this device", "")
                return Result.retry()
            }

        val dbId = applicationContext.getString(R.string.firestore_database_id)
        val db = FirebaseFirestore.getInstance(dbId)
        val backupRepo = BackupRepository(db, auth)

        return try {
            // Verify caller is still active OWNER before exporting
            val memberSnap = db.collection("businesses").document(businessId)
                .collection("members").document(currentUser.uid).get().await()
            if (!memberSnap.exists() ||
                memberSnap.getString("role") != MemberRole.OWNER.name ||
                memberSnap.getString("status") != MemberStatus.ACTIVE.name
            ) {
                prefs.recordDeviceBackupRun("Stopped: caller is no longer active Owner", "")
                return Result.failure()
            }

            val bizRef = db.collection("businesses").document(businessId)
            val bizSnap = bizRef.get().await()
            val collections = listOf(
                "products", "batches", "stock_movements", "customers", "deliveries",
                "invoices", "payments", "payment_allocations", "suppliers",
                "purchase_orders", "returns", "credit_notes", "members", "audit_logs"
            )
            val root = JSONObject()
            root.put("exportedAtEpochMillis", System.currentTimeMillis())
            root.put("schemaVersion", 2)
            root.put("source", "DEVICE_WORKMANAGER_ONLY")
            root.put("businessId", businessId)
            root.put("business", JSONObject(bizSnap.data ?: emptyMap<String, Any>()))

            var totalRecords = 1L
            for (col in collections) {
                val snap = bizRef.collection(col).get().await()
                val arr = JSONArray()
                for (doc in snap.documents) {
                    val obj = JSONObject(doc.data ?: emptyMap<String, Any>())
                    obj.put("_docId", doc.id)
                    arr.put(obj)
                }
                root.put(col, arr)
                totalRecords += snap.size()
            }

            val plainBytes = root.toString().toByteArray(Charsets.UTF_8)
            val checksum = BackupCrypto.sha256Hex(plainBytes)

            // Encrypt using Android Keystore AES-256-GCM key (no plaintext passphrase stored on device!)
            val secretKey = getOrCreateKeystoreAesKey()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val cipherBytes = cipher.doFinal(plainBytes)
            val iv = cipher.iv

            val envelopeJson = JSONObject().apply {
                put("format", "STOCKLINE_DEVICE_KEYSTORE_BACKUP_V1")
                put("algorithm", "AES-256-GCM")
                put("sha256", checksum)
                put("ivBase64", Base64.encodeToString(iv, Base64.NO_WRAP))
                put("ciphertextBase64", Base64.encodeToString(cipherBytes, Base64.NO_WRAP))
            }.toString()

            val dir = File(applicationContext.filesDir, "scheduled_backups/$businessId")
            dir.mkdirs()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val outFile = File(dir, "stockline_device_$stamp.slbak.json")
            outFile.writeText(envelopeJson, Charsets.UTF_8)

            // Prune local device backups to 30 most recent files
            val existing = dir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
            existing.drop(30).forEach { it.delete() }

            backupRepo.recordDeviceScheduledBackupResult(
                businessId = businessId,
                status = "VERIFIED",
                checksum = checksum,
                recordCount = totalRecords,
                sizeBytes = envelopeJson.toByteArray(Charsets.UTF_8).size.toLong(),
                notes = "On-device encrypted snapshot saved locally to ${outFile.name} (runs on this device only)"
            )
            prefs.recordDeviceBackupRun("Completed (${totalRecords} records, this device only)", outFile.name)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("DeviceBackupWorker", "Scheduled device backup failed for business $businessId", e)
            val friendlyMsg = applicationContext.getString(R.string.error_device_backup_failed)
            prefs.recordDeviceBackupRun(friendlyMsg, "")
            backupRepo.recordDeviceScheduledBackupResult(
                businessId = businessId,
                status = "FAILED",
                checksum = "failed",
                recordCount = 0L,
                sizeBytes = 0L,
                notes = friendlyMsg
            )
            Result.retry()
        }
    }

    private fun getOrCreateKeystoreAesKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    companion object {
        private const val KEY_BUSINESS_ID = "business_id"
        private const val KEYSTORE_ALIAS = "stockline_device_backup_aes256"
        private const val UNIQUE_WORK_NAME = "stockline_device_daily_backup"

        fun scheduleDaily(context: Context, businessId: String) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<DeviceScheduledBackupWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setInputData(workDataOf(KEY_BUSINESS_ID to businessId))
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                req
            )
        }

        fun runOnceNow(context: Context, businessId: String) {
            val req = OneTimeWorkRequestBuilder<DeviceScheduledBackupWorker>()
                .setInputData(workDataOf(KEY_BUSINESS_ID to businessId))
                .build()
            WorkManager.getInstance(context).enqueue(req)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
