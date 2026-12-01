package com.xnotes.custom.sync.gdrive

import android.accounts.Account
import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import com.xnotes.custom.sync.CloudService
import com.xnotes.custom.sync.CloudStorage
import com.xnotes.custom.sync.SecureBlob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Google Drive provider using Play Services [Identity.getAuthorizationClient] with the minimal
 * `https://www.googleapis.com/auth/drive.file` scope. Play Services manages token caching and
 * refresh; only the chosen Google email address is stored in [SecureBlob].
 */
object GoogleDriveService : CloudService {
    override val id = "gdrive"
    override val displayName = "Google Drive"

    const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
    const val STATUS_NETWORK_ERROR = 7
    const val STATUS_DEVELOPER_ERROR = 10
    const val STATUS_CANCELED = 16
    const val STATUS_SIGN_IN_FAILED = 12500
    const val STATUS_SIGN_IN_CANCELLED = 12501

    /** Structured error for friendlier UX when Play Services OAuth client setup is missing. */
    data class AuthError(val isOAuthConfigError: Boolean, val message: String)

    // Lazy so calling pure-JVM helpers like classifyErrorCode never touches Android TextUtils via Scope.<init>.
    private val scopes: List<Scope> by lazy { listOf(Scope(DRIVE_FILE_SCOPE)) }

    private fun blob(context: Context) =
        SecureBlob(context, "xnotes_sync_gdrive", "xnotes_md_gdrive_key")

    override fun account(context: Context): String? = blob(context).load()

    fun request(email: String? = null): AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(scopes)
        .apply { if (email != null) setAccount(Account(email, "com.google")) }
        .build()

    suspend fun finishSignIn(context: Context, result: AuthorizationResult): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val first = result.accessToken ?: error("Google Play Services returned no access token")
                val email = DriveApi { stale ->
                    if (stale == null) first else error("Google returned an invalid access token")
                }.email()
                blob(context).save(email)
            }
        }

    override fun signOut(context: Context) {
        account(context)?.let { email ->
            runCatching {
                Identity.getAuthorizationClient(context).revokeAccess(
                    RevokeAccessRequest.builder()
                        .setAccount(Account(email, "com.google"))
                        .setScopes(scopes)
                        .build(),
                )
            }
        }
        blob(context).clear()
    }

    override fun rootFolderId(context: Context): String = DriveApi.ROOT

    override fun storage(context: Context): CloudStorage {
        val email = account(context) ?: throw IllegalStateException("Not signed in to Google Drive")
        val appCtx = context.applicationContext
        return DriveStorage(DriveApi { stale -> token(appCtx, email, stale) })
    }

    private fun token(context: Context, email: String, stale: String?): String {
        val client = Identity.getAuthorizationClient(context)
        if (stale != null) {
            Tasks.await(client.clearToken(ClearTokenRequest.builder().setToken(stale).build()))
        }
        val result = Tasks.await(client.authorize(request(email)))
        if (result.hasResolution()) {
            blob(context).clear()
            throw IllegalStateException("Google Drive authorization was revoked; please sign in again")
        }
        return result.accessToken ?: error("Google Play Services returned no access token")
    }

    /** Maps a Play Services [Throwable] into a clear, actionable [AuthError]. */
    fun friendlyAuthError(error: Throwable, packageName: String): AuthError {
        val api = findApiException(error)
        return if (api != null) {
            classifyErrorCode(api.statusCode, api.message, packageName)
        } else {
            val raw = error.message.orEmpty()
            val guessedCode = when {
                "10:" in raw || "DEVELOPER_ERROR" in raw -> STATUS_DEVELOPER_ERROR
                "12500" in raw || "SIGN_IN_FAILED" in raw -> STATUS_SIGN_IN_FAILED
                "12501" in raw -> STATUS_SIGN_IN_CANCELLED
                else -> -1
            }
            if (guessedCode != -1) {
                classifyErrorCode(guessedCode, raw, packageName)
            } else {
                AuthError(false, raw.ifBlank { "Google Drive sign-in failed" })
            }
        }
    }

    /** Pure JVM classifier for Google Play Services OAuth status codes. */
    fun classifyErrorCode(statusCode: Int, rawMessage: String?, packageName: String): AuthError = when (statusCode) {
        STATUS_DEVELOPER_ERROR, STATUS_SIGN_IN_FAILED -> AuthError(
            isOAuthConfigError = true,
            message = "Google Play Services OAuth error (code $statusCode). " +
                "Verify your Google Cloud Console Android OAuth 2.0 Client ID matches package \"$packageName\" " +
                "and your signing keystore SHA-1 (./gradlew signingReport), Google Drive API is enabled, " +
                "and your Google email is added under OAuth Consent Screen → Audience → Test users.",
        )
        STATUS_SIGN_IN_CANCELLED, STATUS_CANCELED -> AuthError(
            isOAuthConfigError = false,
            message = "Google Drive sign-in was cancelled.",
        )
        STATUS_NETWORK_ERROR -> AuthError(
            isOAuthConfigError = false,
            message = "Network error while contacting Google Play Services. Check your internet connection.",
        )
        else -> AuthError(
            isOAuthConfigError = false,
            message = rawMessage?.takeIf { it.isNotBlank() } ?: "Google Drive sign-in failed (code $statusCode).",
        )
    }

    private fun findApiException(t: Throwable?): ApiException? {
        var cur = t
        while (cur != null) {
            if (cur is ApiException) return cur
            cur = cur.cause
        }
        return null
    }
}
