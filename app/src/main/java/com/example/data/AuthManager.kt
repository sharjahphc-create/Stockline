package com.example.data

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

/**
 * Silent Auto-Sign-In on startup using GetGoogleIdOption (one credential option per request).
 */
fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope,
    onAuthError: (String) -> Unit = {}
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (e: Exception) {
        // Log missing OAuth client ID but stay non-blocking on startup so the Sign-In screen still renders.
        Log.e("Auth", "Missing default_web_client_id during auto sign-in", e)
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()
    scope.launch {
        try {
            val cred = credentialManager.getCredential(context, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: NoCredentialException) {
            // Expected on startup when no previously authorized Google account is saved; stay quiet.
            onUnauthenticated()
        } catch (_: GetCredentialCancellationException) {
            // User dismissed the silent sign-in prompt; stay quiet and wait for manual sign-in.
            onUnauthenticated()
        } catch (e: Exception) {
            Log.e("Auth", "Unexpected error during silent auto sign-in", e)
            val msgRes = if (isNetworkError(e)) R.string.error_network else R.string.error_sign_in_failed
            onAuthError(context.getString(msgRes))
            onUnauthenticated()
        }
    }
}

/**
 * Interactive Google Sign-In using GetSignInWithGoogleOption (one credential option per request).
 */
fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (e: Exception) {
        Log.e("Auth", "Missing default_web_client_id for Google Sign-In", e)
        onAuthError(context.getString(R.string.error_auth_unavailable))
        return
    }
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()
    scope.launch {
        try {
            val activityContext = context as? Activity ?: context
            val cred = credentialManager.getCredential(activityContext, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                Log.e("Auth", "Google Sign-In returned unexpected credential type: ${cred.type}")
                onAuthError(context.getString(R.string.error_sign_in_failed))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            // User intentionally cancelled the Google Sign-In sheet; do not show an error banner.
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            val msgRes = if (isNetworkError(e)) R.string.error_network else R.string.error_sign_in_failed
            onAuthError(context.getString(msgRes))
        }
    }
}

/**
 * Forces a fresh Google Sign-In credential via Credential Manager and re-authenticates the current
 * Firebase user before sensitive Owner actions such as Primary Ownership Transfer.
 */
fun reauthenticateWithGoogle(
    context: Context,
    credentialManager: CredentialManager,
    onReauthSuccess: () -> Unit,
    onReauthError: (String) -> Unit,
    onReauthCancelled: () -> Unit,
    scope: CoroutineScope
) {
    val currentUser = Firebase.auth.currentUser
    if (currentUser == null) {
        onReauthError(context.getString(R.string.error_reauth_sign_in_required))
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (e: Exception) {
        Log.e("Auth", "Missing default_web_client_id for Google re-authentication", e)
        onReauthError(context.getString(R.string.error_auth_unavailable))
        return
    }
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()
    scope.launch {
        try {
            val activityContext = context as? Activity ?: context
            val cred = credentialManager.getCredential(activityContext, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val idToken = GoogleIdTokenCredential.createFrom(cred.data).idToken
                val firebaseCred = GoogleAuthProvider.getCredential(idToken, null)
                currentUser.reauthenticate(firebaseCred).await()
                onReauthSuccess()
            } else {
                Log.e("Auth", "Google re-authentication returned unexpected credential type: ${cred.type}")
                onReauthError(context.getString(R.string.error_reauth_failed))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            // User intentionally cancelled re-authentication; caller handles cancellation message.
            Log.w("Auth", "Google re-authentication cancelled: ${e.message}", e)
            onReauthCancelled()
        } catch (e: Exception) {
            Log.e("Auth", "Google re-authentication failed", e)
            val msgRes = if (isNetworkError(e)) R.string.error_network else R.string.error_reauth_failed
            onReauthError(context.getString(msgRes))
        }
    }
}

/**
 * Safe sign-out wrapped in NonCancellable to clear Credential Manager state before signing out.
 */
fun signOutSafely(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Credential-cache cleanup is best-effort and must never block signing out of Firebase.
                Log.w("Auth", "Failed to clear credential state: ${e.message}", e)
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}
