package com.xnotes.custom.sync.dropbox

import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Dropbox API v2 OkHttp client using OAuth2 PKCE (copy-paste flow, no redirect URI required).
 * Supports both the built-in public PKCE App Key and an optional user-supplied Dropbox App Key.
 */
class DropboxApi(
    private val refreshToken: String,
    private var access: String? = null,
    private val appKey: String = DEFAULT_APP_KEY,
) {
    private val effectiveKey: String = appKey.trim().ifEmpty { DEFAULT_APP_KEY }

    fun rpc(endpoint: String, args: JSONObject?): JSONObject = call {
        Request.Builder()
            .url("$API/2/$endpoint")
            .post((args?.toString() ?: "null").toRequestBody(JSON))
    }.use { r ->
        JSONObject(r.body?.string() ?: throw IOException("Empty JSON response from Dropbox"))
    }

    /** Uploads [file] (up to 150 MB single-request) and returns the uploaded file's metadata. */
    fun upload(arg: JSONObject, file: File): JSONObject = call {
        Request.Builder()
            .url("$CONTENT/2/files/upload")
            .header("Dropbox-API-Arg", asciiJson(arg))
            .post(file.asRequestBody(OCTET))
    }.use { r ->
        JSONObject(r.body?.string() ?: throw IOException("Empty upload response from Dropbox"))
    }

    fun download(path: String, to: File) {
        call {
            Request.Builder()
                .url("$CONTENT/2/files/download")
                .header("Dropbox-API-Arg", asciiJson(JSONObject().put("path", path)))
                .post(ByteArray(0).toRequestBody(null))
        }.use { r ->
            val stream = r.body?.byteStream() ?: throw IOException("Empty download response from Dropbox")
            to.outputStream().use { out -> stream.copyTo(out) }
        }
    }

    private fun token(): String = access ?: token(
        FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken),
        effectiveKey,
    ).getString("access_token").also { access = it }

    private fun call(make: () -> Request.Builder): Response {
        for (attempt in 0..3) {
            val r = http.newCall(make().header("Authorization", "Bearer ${token()}").build()).execute()
            if (r.isSuccessful) return r
            val body = r.body?.string().orEmpty()
            val retryAfter = r.header("Retry-After")?.toLongOrNull()
            val code = r.code
            r.close()
            when {
                code == 401 && attempt == 0 -> access = null
                (code == 429 || code >= 500) && attempt < 3 -> {
                    val waitSec = (retryAfter ?: (1L shl attempt)).coerceIn(1L, 60L)
                    Thread.sleep(waitSec * 1000L)
                }
                else -> throw failure(code, body)
            }
        }
        throw IOException("Dropbox is temporarily unavailable; please try again later")
    }

    companion object {
        /** Public PKCE client ID (no client secret). Users may optionally supply their own App Key. */
        const val DEFAULT_APP_KEY = "wxm9zzic71kq0yl"

        private const val API = "https://api.dropboxapi.com"
        private const val CONTENT = "https://content.dropboxapi.com"
        private val http = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.MINUTES)
            .writeTimeout(2, TimeUnit.MINUTES)
            .build()
        private val JSON = "application/json".toMediaType()
        private val OCTET = "application/octet-stream".toMediaType()
        private const val BLOCK = 4 * 1024 * 1024

        fun newVerifier(): String = b64(ByteArray(48).also { SecureRandom().nextBytes(it) })

        /** Browser URL for copy-paste OAuth2 PKCE flow (no redirect URI needed). */
        fun authorizeUrl(verifier: String, appKey: String = DEFAULT_APP_KEY): String {
            val key = appKey.trim().ifEmpty { DEFAULT_APP_KEY }
            val challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.UTF_8)))
            return "https://www.dropbox.com/oauth2/authorize?client_id=$key&response_type=code" +
                "&token_access_type=offline&code_challenge_method=S256&code_challenge=$challenge"
        }

        /** Exchanges the pasted authorization [code] + PKCE [verifier] for OAuth tokens. */
        fun exchange(code: String, verifier: String, appKey: String = DEFAULT_APP_KEY): JSONObject = token(
            FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("code_verifier", verifier),
            appKey.trim().ifEmpty { DEFAULT_APP_KEY },
        )

        private fun token(form: FormBody.Builder, appKey: String): JSONObject {
            val r = http.newCall(
                Request.Builder()
                    .url("$API/oauth2/token")
                    .post(form.add("client_id", appKey).build())
                    .build(),
            ).execute()
            return r.use {
                val body = it.body?.string().orEmpty()
                if (!it.isSuccessful) {
                    throw IOException(
                        if (it.code == 400) {
                            "Dropbox authorization expired or code is invalid; please try signing in again"
                        } else {
                            "Dropbox answered HTTP ${it.code}"
                        },
                    )
                }
                JSONObject(body)
            }
        }

        private fun failure(code: Int, body: String): IOException = IOException(
            when (code) {
                401 -> summary(body).let {
                    if ("access_token" in it) "Dropbox sign-in expired; please sign in again" else "Dropbox: $it"
                }
                409 -> summary(body).let {
                    if ("conflict" in it || "parent_rev" in it) {
                        "Changed in Dropbox meanwhile; will sync again on the next run"
                    } else {
                        "Dropbox: $it"
                    }
                }
                else -> "Dropbox answered HTTP $code ${body.take(200)}"
            },
        )

        private fun summary(body: String): String =
            runCatching { JSONObject(body).getString("error_summary") }.getOrDefault(body)

        private fun b64(bytes: ByteArray): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        /** Escapes non-ASCII characters as `\uXXXX` so JSON fits HTTP header rules. */
        fun asciiJson(o: JSONObject): String = asciiEscape(o.toString())

        fun asciiEscape(json: String): String = buildString(json.length) {
            for (ch in json) {
                if (ch.code < 0x7f) append(ch) else append("\\u%04x".format(ch.code))
            }
        }

        /** Dropbox's `content_hash`: SHA-256 over the SHA-256 digests of each 4 MiB block. */
        fun contentHash(input: InputStream): String {
            val overall = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(BLOCK)
            while (true) {
                var n = 0
                while (n < BLOCK) {
                    val read = input.read(buf, n, BLOCK - n)
                    if (read < 0) break
                    n += read
                }
                if (n == 0) break
                overall.update(MessageDigest.getInstance("SHA-256").apply { update(buf, 0, n) }.digest())
                if (n < BLOCK) break
            }
            return overall.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
