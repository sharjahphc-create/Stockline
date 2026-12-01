package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

data class ErrorMessages(
    val permissionDenied: String,
    val networkError: String,
    val notFound: String,
    val quotaReached: String,
    val sessionExpired: String,
    val conflictOrPrecondition: String,
    val backupDecryptFailed: String,
    val genericFailure: String,
    val workspaceSyncFailed: String
) {
    companion object {
        fun fromContext(context: Context): ErrorMessages = ErrorMessages(
            permissionDenied = context.getString(R.string.error_permission_denied),
            networkError = context.getString(R.string.error_network),
            notFound = context.getString(R.string.error_document_not_found),
            quotaReached = context.getString(R.string.error_quota_reached),
            sessionExpired = context.getString(R.string.error_session_expired),
            conflictOrPrecondition = context.getString(R.string.error_conflict_retry),
            backupDecryptFailed = context.getString(R.string.error_backup_decrypt_failed),
            genericFailure = context.getString(R.string.error_generic_action_failed),
            workspaceSyncFailed = context.getString(R.string.error_workspace_sync_failed)
        )
    }
}

fun handleFirestoreError(exception: Throwable, operationType: OperationType, path: String?): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val auth = FirebaseAuth.getInstance()
    val currentUser = auth.currentUser

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

fun isNetworkError(error: Throwable): Boolean {
    val causes = generateSequence(error) { it.cause }
    for (cause in causes) {
        if (cause is FirebaseFirestoreException &&
            (cause.code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                cause.code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED)
        ) {
            return true
        }
        if (cause is FirebaseNetworkException || cause is IOException) {
            return true
        }
        val msg = cause.message?.lowercase().orEmpty()
        if (msg.contains("unable to resolve host") ||
            msg.contains("client is offline") ||
            msg.contains("network error") ||
            msg.contains("failed to connect")
        ) {
            return true
        }
    }
    return false
}

fun friendlyErrorMessage(
    error: Throwable,
    messages: ErrorMessages,
    fallback: String = messages.genericFailure
): String {
    val firestoreErr = generateSequence(error) { it.cause }
        .filterIsInstance<FirebaseFirestoreException>()
        .firstOrNull()
    if (firestoreErr != null) {
        return when (firestoreErr.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED -> messages.permissionDenied
            FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> messages.networkError
            FirebaseFirestoreException.Code.NOT_FOUND -> messages.notFound
            FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED -> messages.quotaReached
            FirebaseFirestoreException.Code.UNAUTHENTICATED -> messages.sessionExpired
            FirebaseFirestoreException.Code.ABORTED,
            FirebaseFirestoreException.Code.FAILED_PRECONDITION,
            FirebaseFirestoreException.Code.ALREADY_EXISTS -> messages.conflictOrPrecondition
            else -> fallback
        }
    }
    if (isNetworkError(error)) {
        return messages.networkError
    }
    if (error is NoSuchElementException) {
        return messages.notFound
    }
    return fallback
}
