package com.example.data

import android.util.Log
import com.example.domain.MoneyMath
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import java.util.UUID

class BusinessRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun currentActorName(): String =
        auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
            ?: auth.currentUser?.email?.substringBefore("@")
            ?: "Staff"

    private fun currentActorEmail(): String =
        auth.currentUser?.email ?: ""

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        require(userId.isNotBlank()) { "User ID required" }
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    else null
                }
                .catch { error -> logFlowError(error, OperationType.GET, path, userId); throw error }
        )
    }

    fun observeBusinessLinks(userId: String): Flow<List<BusinessLink>> = flow {
        require(userId.isNotBlank()) { "User ID required" }
        val path = "users/$userId/business_links"
        emitAll(
            db.collection("users").document(userId).collection("business_links")
                .snapshots()
                .map { snap -> snap.toObjects(BusinessLink::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error -> logFlowError(error, OperationType.LIST, path, userId); throw error }
        )
    }

    fun observeBusiness(businessId: String): Flow<Business?> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId"
        emitAll(
            db.collection("businesses").document(businessId)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) snap.toObject(Business::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    else null
                }
                .catch { error -> logFlowError(error, OperationType.GET, path, uid); throw error }
        )
    }

    fun observeSelfMember(businessId: String, userId: String): Flow<BusinessMember?> = flow {
        val path = "businesses/$businessId/members/$userId"
        emitAll(
            db.collection("businesses").document(businessId).collection("members").document(userId)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) snap.toObject(BusinessMember::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    else null
                }
                .catch { error -> logFlowError(error, OperationType.GET, path, userId); throw error }
        )
    }

    fun observeMembers(businessId: String): Flow<List<BusinessMember>> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId/members"
        emitAll(
            db.collection("businesses").document(businessId).collection("members")
                .snapshots()
                .map { snap -> snap.toObjects(BusinessMember::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error -> logFlowError(error, OperationType.LIST, path, uid); throw error }
        )
    }

    fun observeAuditLogs(businessId: String): Flow<List<AuditLog>> = flow {
        val uid = requireUserId()
        val path = "businesses/$businessId/audit_logs"
        emitAll(
            db.collection("businesses").document(businessId).collection("audit_logs")
                .snapshots()
                .map { snap ->
                    snap.toObjects(AuditLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error -> logFlowError(error, OperationType.LIST, path, uid); throw error }
        )
    }

    suspend fun ensureUserProfile(): Result<Unit> {
        var path = "users"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
            path = ref.path
            val snap = ref.get().await()
            if (!snap.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to currentActorName().take(120),
                    "email" to currentActorEmail().take(200),
                    "activeBusinessId" to "",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun setActiveBusiness(businessId: String): Result<Unit> {
        var path = "users"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
            path = ref.path
            ref.update(
                mapOf(
                    "activeBusinessId" to businessId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun createBusiness(
        name: String,
        country: String,
        currencyCode: String,
        taxEnabled: Boolean,
        taxName: String,
        taxRateBps: Long,
        customTaxRateBps: Long = 0L,
        taxInclusive: Boolean,
        timeZone: String = "",
        address: String,
        phone: String,
        demoWorkspace: Boolean = false
    ): Result<String> {
        val businessId = "biz_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val path = "businesses/$businessId"
        return try {
            val uid = requireUserId()
            val trimmedName = name.trim().take(120)
            val trimmedCountry = country.trim().take(80)
            val cleanCurrency = currencyCode.trim().uppercase().take(6)
            require(trimmedName.length >= 2) { "Business name must be at least 2 characters." }
            require(trimmedCountry.isNotEmpty()) { "Country is required." }
            require(cleanCurrency.isNotEmpty()) { "Currency is required." }
            val sym = MoneyMath.symbolFor(cleanCurrency)
            val resolvedTz = timeZone.trim()
                .ifBlank { MoneyMath.optionForCountry(trimmedCountry)?.defaultTimeZone ?: "UTC" }
                .take(64)
            val nowTs = FieldValue.serverTimestamp()

            val businessRef = db.collection("businesses").document(businessId)
            val memberRef = businessRef.collection("members").document(uid)
            val linkRef = db.collection("users").document(uid).collection("business_links").document(businessId)
            val userRef = db.collection("users").document(uid)

            val businessPayload = mapOf(
                "name" to trimmedName,
                "ownerUid" to uid,
                "ownerEmail" to currentActorEmail().take(200),
                "country" to trimmedCountry,
                "currencyCode" to cleanCurrency,
                "currencySymbol" to sym.take(8),
                "address" to address.trim().take(300),
                "phone" to phone.trim().take(40),
                "email" to currentActorEmail().take(200),
                "taxRegistrationNumber" to "",
                "taxEnabled" to taxEnabled,
                "taxName" to taxName.trim().ifBlank { "Tax" }.take(40),
                "taxRateBps" to taxRateBps.coerceIn(0L, 10000L),
                "customTaxRateBps" to customTaxRateBps.coerceIn(0L, 10000L),
                "taxInclusive" to taxInclusive,
                "invoicePrefix" to "INV",
                "deliveryPrefix" to "DN",
                "creditNotePrefix" to "CN",
                "poPrefix" to "PO",
                "nextInvoiceSeq" to 1L,
                "nextDeliverySeq" to 1L,
                "nextCreditNoteSeq" to 1L,
                "nextPoSeq" to 1L,
                "dateFormat" to "yyyy-MM-dd",
                "timeZone" to resolvedTz,
                "language" to "en",
                "defaultUnit" to "case",
                "invoiceFooter" to "Thank you for your business.",
                "status" to "ACTIVE",
                "demoWorkspace" to demoWorkspace,
                "createdAt" to nowTs,
                "updatedAt" to nowTs
            )

            val memberPayload = mapOf(
                "businessId" to businessId,
                "userId" to uid,
                "displayName" to currentActorName().take(120),
                "email" to currentActorEmail().take(200),
                "role" to MemberRole.OWNER.name,
                "status" to MemberStatus.ACTIVE.name,
                "createdByUid" to uid,
                "createdAt" to nowTs,
                "updatedAt" to nowTs
            )

            val linkPayload = mapOf(
                "businessId" to businessId,
                "businessName" to trimmedName,
                "role" to MemberRole.OWNER.name,
                "currencyCode" to currencyCode.trim().uppercase().take(6),
                "status" to MemberStatus.ACTIVE.name,
                "demoWorkspace" to demoWorkspace,
                "createdAt" to nowTs,
                "updatedAt" to nowTs
            )

            ensureUserProfile().getOrThrow()
            val batch = db.batch()
            batch.set(businessRef, businessPayload)
            batch.set(memberRef, memberPayload)
            batch.set(linkRef, linkPayload)
            batch.update(userRef, mapOf("activeBusinessId" to businessId, "updatedAt" to nowTs))
            batch.commit().await()

            // Append initial audit entry (now that OWNER member exists)
            appendAudit(
                businessId = businessId,
                actorRole = MemberRole.OWNER,
                action = "BUSINESS_CREATED",
                entityType = "BUSINESS",
                entityId = businessId,
                summary = if (demoWorkspace) "Created Demo Workspace '$trimmedName'" else "Created business '$trimmedName'",
                afterSummary = "Currency: $currencyCode, Tax: $taxName"
            )

            Result.success(businessId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun createInviteCode(
        businessId: String,
        businessName: String,
        role: MemberRole,
        actorRole: MemberRole
    ): Result<String> {
        require(role == MemberRole.ADMIN || role == MemberRole.USER) { "Invite role must be ADMIN or USER." }
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val rnd = SecureRandom()
        val code = "SL-" + (1..8).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
        val path = "invite_lookup/$code"
        return try {
            val uid = requireUserId()
            val nowTs = FieldValue.serverTimestamp()
            val payload = mapOf(
                "businessId" to businessId,
                "businessName" to businessName.take(120),
                "role" to role.name,
                "active" to true,
                "createdByUid" to uid,
                "createdAt" to nowTs,
                "updatedAt" to nowTs
            )
            db.collection("invite_lookup").document(code).set(payload).await()
            appendAudit(
                businessId = businessId,
                actorRole = actorRole,
                action = "INVITE_CREATED",
                entityType = "MEMBER",
                entityId = code,
                summary = "Generated $role invite code $code"
            )
            Result.success(code)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun joinBusinessByInviteCode(rawCode: String): Result<String> {
        val code = rawCode.trim().uppercase()
        val path = "invite_lookup/$code"
        return try {
            val uid = requireUserId()
            require(code.matches(Regex("^[A-Za-z0-9_\\-]+$"))) { "Invalid invite code format." }
            val inviteSnap = db.collection("invite_lookup").document(code).get().await()
            if (!inviteSnap.exists()) {
                return Result.failure(IllegalArgumentException("Invite code not found."))
            }
            val invite = inviteSnap.toObject(InviteLookup::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: return Result.failure(IllegalArgumentException("Invite record could not be read."))
            if (!invite.active) {
                return Result.failure(IllegalStateException("This invite code has been revoked."))
            }

            ensureUserProfile().getOrThrow()
            val nowTs = FieldValue.serverTimestamp()
            val bizId = invite.businessId
            val memberRef = db.collection("businesses").document(bizId).collection("members").document(uid)
            val linkRef = db.collection("users").document(uid).collection("business_links").document(bizId)
            val userRef = db.collection("users").document(uid)

            val memberPayload = mapOf(
                "businessId" to bizId,
                "userId" to uid,
                "displayName" to currentActorName().take(120),
                "email" to currentActorEmail().take(200),
                "role" to invite.role,
                "status" to MemberStatus.ACTIVE.name,
                "createdByUid" to invite.createdByUid,
                "inviteCode" to code,
                "createdAt" to nowTs,
                "updatedAt" to nowTs
            )
            val linkPayload = mapOf(
                "businessId" to bizId,
                "businessName" to invite.businessName,
                "role" to invite.role,
                "currencyCode" to "N/A",
                "status" to MemberStatus.ACTIVE.name,
                "demoWorkspace" to false,
                "createdAt" to nowTs,
                "updatedAt" to nowTs
            )

            val batch = db.batch()
            batch.set(memberRef, memberPayload)
            batch.set(linkRef, linkPayload)
            batch.update(userRef, mapOf("activeBusinessId" to bizId, "updatedAt" to nowTs))
            batch.commit().await()

            appendAudit(
                businessId = bizId,
                actorRole = MemberRole.fromRaw(invite.role),
                action = "MEMBER_JOINED",
                entityType = "MEMBER",
                entityId = uid,
                summary = "${currentActorName()} joined as ${invite.role} via invite $code"
            )
            Result.success(bizId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateMemberRoleOrStatus(
        businessId: String,
        targetMember: BusinessMember,
        newRole: MemberRole,
        newStatus: MemberStatus,
        actorRole: MemberRole
    ): Result<Unit> {
        val path = "businesses/$businessId/members/${targetMember.userId}"
        return try {
            requireUserId()
            val nowTs = FieldValue.serverTimestamp()
            val memberRef = db.collection("businesses").document(businessId)
                .collection("members").document(targetMember.userId)
            val linkRef = db.collection("users").document(targetMember.userId)
                .collection("business_links").document(businessId)

            val updates = if (actorRole == MemberRole.OWNER) {
                mapOf("role" to newRole.name, "status" to newStatus.name, "updatedAt" to nowTs)
            } else {
                mapOf("status" to newStatus.name, "updatedAt" to nowTs)
            }
            memberRef.update(updates).await()

            // Best-effort sync of user's business_link metadata
            try {
                linkRef.update(
                    mapOf("role" to newRole.name, "status" to newStatus.name, "updatedAt" to nowTs)
                ).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Non-critical link mirror failure should not roll back the already-committed member update.
                Log.e("BusinessRepository", "Failed to sync business_link after member update", e)
            }

            appendAudit(
                businessId = businessId,
                actorRole = actorRole,
                action = if (newStatus == MemberStatus.DEACTIVATED) "MEMBER_DEACTIVATED" else "MEMBER_UPDATED",
                entityType = "MEMBER",
                entityId = targetMember.userId,
                summary = "Updated ${targetMember.displayName}: ${targetMember.role}/${targetMember.status} -> ${newRole.name}/${newStatus.name}",
                beforeSummary = "${targetMember.role} / ${targetMember.status}",
                afterSummary = "${newRole.name} / ${newStatus.name}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Transactional Primary Ownership Transfer: re-reads the business and both members inside a
     * Firestore transaction, verifies caller is active OWNER and target is active ADMIN, then
     * updates business.ownerUid, both member roles, and writes an immutable audit log atomically.
     */
    suspend fun transferOwnership(
        businessId: String,
        targetAdmin: BusinessMember
    ): Result<Unit> {
        val path = "businesses/$businessId"
        return try {
            val currentOwnerUid = requireUserId()
            require(targetAdmin.userId != currentOwnerUid) {
                "Cannot transfer ownership to yourself."
            }
            val bizRef = db.collection("businesses").document(businessId)
            val targetRef = bizRef.collection("members").document(targetAdmin.userId)
            val selfRef = bizRef.collection("members").document(currentOwnerUid)
            val auditRef = bizRef.collection("audit_logs").document()

            db.runTransaction { tx ->
                // 1. Re-read live documents inside the transaction
                val bizSnap = tx.get(bizRef)
                val selfSnap = tx.get(selfRef)
                val targetSnap = tx.get(targetRef)

                require(bizSnap.exists()) { "Business not found." }
                require(bizSnap.getString("status") == "ACTIVE") { "Cannot transfer ownership of a closed business." }
                require(bizSnap.getString("ownerUid") == currentOwnerUid) {
                    "Only the current primary Owner can transfer ownership."
                }
                require(selfSnap.exists() && selfSnap.getString("role") == MemberRole.OWNER.name && selfSnap.getString("status") == MemberStatus.ACTIVE.name) {
                    "Caller is no longer the active Primary Owner."
                }
                require(targetSnap.exists() && targetSnap.getString("role") == MemberRole.ADMIN.name && targetSnap.getString("status") == MemberStatus.ACTIVE.name) {
                    "Target must be an active Admin to receive primary ownership."
                }

                val targetEmail = (targetSnap.getString("email") ?: targetAdmin.email).take(200)
                val targetName = (targetSnap.getString("displayName") ?: targetAdmin.displayName).take(120)
                val nowTs = FieldValue.serverTimestamp()

                // 2. Atomic update ensuring exactly one primary Owner
                tx.update(
                    bizRef,
                    mapOf(
                        "ownerUid" to targetAdmin.userId,
                        "ownerEmail" to targetEmail,
                        "updatedAt" to nowTs
                    )
                )
                tx.update(targetRef, mapOf("role" to MemberRole.OWNER.name, "updatedAt" to nowTs))
                tx.update(selfRef, mapOf("role" to MemberRole.ADMIN.name, "updatedAt" to nowTs))
                tx.set(
                    auditRef,
                    mapOf(
                        "businessId" to businessId,
                        "actorUid" to currentOwnerUid,
                        "actorName" to currentActorName().take(120),
                        "actorRole" to MemberRole.OWNER.name,
                        "action" to "OWNERSHIP_TRANSFERRED",
                        "entityType" to "BUSINESS",
                        "entityId" to businessId,
                        "summary" to "Transferred primary ownership to $targetName ($targetEmail) after Google re-authentication".take(400),
                        "beforeSummary" to "Owner: $currentOwnerUid",
                        "afterSummary" to "Owner: ${targetAdmin.userId} (previous Owner demoted to ADMIN)",
                        "referenceId" to targetAdmin.userId,
                        "createdAt" to nowTs
                    )
                )
            }.await()

            val linkTs = FieldValue.serverTimestamp()
            try {
                db.collection("users").document(currentOwnerUid)
                    .collection("business_links").document(businessId)
                    .update(mapOf("role" to MemberRole.ADMIN.name, "updatedAt" to linkTs)).await()
                db.collection("users").document(targetAdmin.userId)
                    .collection("business_links").document(businessId)
                    .update(mapOf("role" to MemberRole.OWNER.name, "updatedAt" to linkTs)).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Non-critical link mirror failure should not hide the committed ownership transfer transaction.
                Log.e("BusinessRepository", "Failed to sync business_links after ownership transfer", e)
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateBusinessSettings(
        businessId: String,
        name: String,
        country: String,
        currencyCode: String,
        address: String,
        phone: String,
        email: String,
        taxRegistrationNumber: String,
        taxEnabled: Boolean,
        taxName: String,
        taxRateBps: Long,
        customTaxRateBps: Long = 0L,
        taxInclusive: Boolean,
        invoicePrefix: String,
        deliveryPrefix: String,
        creditNotePrefix: String,
        poPrefix: String,
        dateFormat: String,
        timeZone: String,
        language: String,
        defaultUnit: String,
        invoiceFooter: String
    ): Result<Unit> {
        val path = "businesses/$businessId"
        return try {
            val uid = requireUserId()
            val trimmedName = name.trim().take(120)
            val trimmedCountry = country.trim().take(80)
            require(trimmedName.length >= 2) { "Business name is required." }
            require(trimmedCountry.isNotEmpty()) { "Country is required." }
            val code = currencyCode.trim().uppercase().take(6)
            require(code.isNotEmpty()) { "Currency is required." }
            val sym = MoneyMath.symbolFor(code)
            val nowTs = FieldValue.serverTimestamp()

            db.collection("businesses").document(businessId).update(
                mapOf(
                    "name" to trimmedName,
                    "country" to trimmedCountry,
                    "currencyCode" to code,
                    "currencySymbol" to sym.take(8),
                    "address" to address.trim().take(300),
                    "phone" to phone.trim().take(40),
                    "email" to email.trim().take(200),
                    "taxRegistrationNumber" to taxRegistrationNumber.trim().take(80),
                    "taxEnabled" to taxEnabled,
                    "taxName" to taxName.trim().ifBlank { "Tax" }.take(40),
                    "taxRateBps" to taxRateBps.coerceIn(0L, 10000L),
                    "customTaxRateBps" to customTaxRateBps.coerceIn(0L, 10000L),
                    "taxInclusive" to taxInclusive,
                    "invoicePrefix" to invoicePrefix.trim().ifBlank { "INV" }.take(16),
                    "deliveryPrefix" to deliveryPrefix.trim().ifBlank { "DN" }.take(16),
                    "creditNotePrefix" to creditNotePrefix.trim().ifBlank { "CN" }.take(16),
                    "poPrefix" to poPrefix.trim().ifBlank { "PO" }.take(16),
                    "dateFormat" to dateFormat.trim().ifBlank { "yyyy-MM-dd" }.take(32),
                    "timeZone" to timeZone.trim().ifBlank { "UTC" }.take(64),
                    "language" to language.trim().ifBlank { "en" }.take(16),
                    "defaultUnit" to defaultUnit.trim().ifBlank { "case" }.take(24),
                    "invoiceFooter" to invoiceFooter.trim().take(300),
                    "updatedAt" to nowTs
                )
            ).await()

            try {
                db.collection("users").document(uid).collection("business_links").document(businessId)
                    .update(mapOf("businessName" to trimmedName, "currencyCode" to code, "updatedAt" to nowTs)).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Non-critical link mirror failure should not hide the saved business settings update.
                Log.e("BusinessRepository", "Failed to sync business_link after settings update", e)
            }

            appendAudit(
                businessId = businessId,
                actorRole = MemberRole.OWNER,
                action = "SETTINGS_UPDATED",
                entityType = "BUSINESS",
                entityId = businessId,
                summary = "Updated business settings ($trimmedName, $code, $taxName)"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun closeBusiness(businessId: String, businessName: String): Result<Unit> {
        val path = "businesses/$businessId"
        return try {
            requireUserId()
            db.collection("businesses").document(businessId).update(
                mapOf("status" to "CLOSED", "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            appendAudit(
                businessId = businessId,
                actorRole = MemberRole.OWNER,
                action = "BUSINESS_CLOSED",
                entityType = "BUSINESS",
                entityId = businessId,
                summary = "Owner permanently closed business '$businessName'"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun appendAudit(
        businessId: String,
        actorRole: MemberRole,
        action: String,
        entityType: String,
        entityId: String,
        summary: String,
        beforeSummary: String = "",
        afterSummary: String = "",
        referenceId: String = ""
    ) {
        val uid = auth.currentUser?.uid ?: return
        val docRef = db.collection("businesses").document(businessId).collection("audit_logs").document()
        try {
            docRef.set(
                mapOf(
                    "businessId" to businessId,
                    "actorUid" to uid,
                    "actorName" to currentActorName().take(120),
                    "actorRole" to actorRole.name,
                    "action" to action.take(80),
                    "entityType" to entityType.take(60),
                    "entityId" to entityId.take(128),
                    "summary" to summary.take(400),
                    "beforeSummary" to beforeSummary.take(400),
                    "afterSummary" to afterSummary.take(400),
                    "referenceId" to referenceId.take(128),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best-effort post-commit audit log failure is logged without failing the already-committed action.
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
        }
    }

    private fun logFlowError(error: Throwable, op: OperationType, path: String, expectedUid: String) {
        val firestoreErr = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreErr == null && error is CancellationException) return
        val toLog = firestoreErr ?: (error as? Exception) ?: return
        if (auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(toLog, op, path)
        }
    }
}
