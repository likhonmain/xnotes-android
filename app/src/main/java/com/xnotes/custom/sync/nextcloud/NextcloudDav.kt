package com.xnotes.custom.sync.nextcloud

import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * WebDAV + Nextcloud OCS client supporting both Nextcloud (auto-discovering WebDAV root via
 * `/ocs/v2.php/cloud/user`) and Generic WebDAV servers (OwnCloud, Koofr, Synology, Box, nginx/Apache).
 */
class NextcloudDav(private val server: String, user: String, appPassword: String) {
    data class Entry(
        val href: String,
        val isFolder: Boolean,
        val size: Long,
        val lastModified: Long,
        val etag: String,
    )

    private val origin = URL(server).let { url ->
        val portPart = if (url.port != -1 && url.port != url.defaultPort) ":${url.port}" else ""
        "${url.protocol}://${url.host}$portPart"
    }
    private val auth = Credentials.basic(user, appPassword)

    /** Resolves Nextcloud's canonical user ID via OCS (may differ from login email/username). */
    fun userId(): String = call(
        Request.Builder()
            .url("${server.trimEnd('/')}/ocs/v2.php/cloud/user?format=json")
            .header("Authorization", auth)
            .header("OCS-APIRequest", "true"),
    ).use { r ->
        val body = r.body?.string() ?: throw IOException("Empty OCS response from Nextcloud")
        JSONObject(body).getJSONObject("ocs").getJSONObject("data").getString("id")
    }

    fun propfind(href: String, depth: Int): List<Entry> =
        call(request(href).header("Depth", "$depth").method("PROPFIND", PROPS.toRequestBody(XML))).use { r ->
            val stream = r.body?.byteStream() ?: throw IOException("Empty PROPFIND response")
            parse(android.util.Xml.newPullParser(), stream)
        }

    fun mkcol(href: String) {
        call(request(href).method("MKCOL", null)).close()
    }

    /** Uploads [file] with `X-OC-Mtime` and ETag `If-Match`/`If-None-Match` 412 race guard. */
    fun put(href: String, file: File, lastModified: Long, ifMatch: String? = null, ifNew: Boolean = false) {
        call(
            request(href)
                .header("X-OC-Mtime", "${lastModified / 1000}")
                .apply {
                    if (ifMatch != null) header("If-Match", ifMatch)
                    else if (ifNew) header("If-None-Match", "*")
                }
                .put(file.asRequestBody(OCTET)),
        ).close()
    }

    fun get(href: String, to: File) {
        call(request(href)).use { r ->
            val stream = r.body?.byteStream() ?: throw IOException("Empty download stream")
            to.outputStream().use { out -> stream.copyTo(out) }
        }
    }

    /** Deletes [href], guarding with `If-Match` when [etag] is known. */
    fun delete(href: String, etag: String?) {
        call(
            request(href)
                .apply { if (etag != null) header("If-Match", etag) }
                .delete(),
        ).close()
    }

    private fun request(href: String): Request.Builder {
        val target = if (href.startsWith("http://", ignoreCase = true) || href.startsWith("https://", ignoreCase = true)) {
            href
        } else {
            val path = if (href.startsWith("/")) href else "/$href"
            origin + path
        }
        return Request.Builder().url(target).header("Authorization", auth)
    }

    private fun call(b: Request.Builder): Response {
        val r = http.newCall(b.build()).execute()
        if (r.isSuccessful) return r
        val code = r.code
        r.close()
        throw IOException(
            when (code) {
                401, 403 -> "Authentication failed (HTTP $code): check username and app password"
                404 -> "WebDAV folder not found (HTTP 404): verify the server URL"
                412 -> "Changed on the server meanwhile; will sync again on the next run"
                else -> "WebDAV server answered HTTP $code"
            },
        )
    }

    companion object {
        private val http = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.MINUTES)
            .writeTimeout(2, TimeUnit.MINUTES)
            .build()
        private val XML = "application/xml; charset=utf-8".toMediaType()
        private val OCTET = "application/octet-stream".toMediaType()
        private const val DAV = "DAV:"
        private const val PROPS = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop>""" +
            "<d:resourcetype/><d:getcontentlength/><d:getlastmodified/><d:getetag/></d:prop></d:propfind>"

        fun encode(name: String): String = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        fun decode(href: String): String = URLDecoder.decode(href.replace("+", "%2B"), "UTF-8")

        /** Normalizes user-entered server URLs, adding `https://` when no scheme was typed. */
        fun normalizeServerUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            return if ("://" in trimmed) trimmed else "https://$trimmed"
        }

        fun schemeAllowed(normalizedUrl: String, httpsOnly: Boolean): Boolean =
            !httpsOnly || normalizedUrl.startsWith("https://", ignoreCase = true)

        /**
         * Returns true when [url] already points directly at a WebDAV endpoint
         * (so Nextcloud's OCS user lookup can be skipped automatically).
         */
        fun looksLikeDirectWebDavUrl(url: String): Boolean {
            val path = runCatching { URI(url).rawPath.orEmpty().lowercase() }.getOrDefault("")
            return "/remote.php/dav/" in path ||
                path.endsWith("/remote.php/dav") ||
                "/webdav" in path ||
                "/dav/" in path ||
                path.endsWith("/dav")
        }

        /** Nextcloud root WebDAV href derived from base server URL + OCS [userId]. */
        fun resolveNextcloudRootHref(serverUrl: String, userId: String): String {
            val basePath = URL(serverUrl).path.trimEnd('/')
            return "$basePath/remote.php/dav/files/${encode(userId)}/"
        }

        /** Generic WebDAV root href taken directly from [serverUrl]'s path. */
        fun resolveGenericWebDavRootHref(serverUrl: String): String {
            val rawPath = runCatching { URI(serverUrl).rawPath }.getOrNull().orEmpty()
            val normalized = rawPath.trimEnd('/')
            return if (normalized.isEmpty()) "/" else "$normalized/"
        }

        /** Normalizes an `<d:href>` value (which some WebDAV servers return as a full URL) to a server-absolute path. */
        fun normalizeHref(rawHref: String): String {
            if (rawHref.startsWith("http://", ignoreCase = true) || rawHref.startsWith("https://", ignoreCase = true)) {
                return runCatching { URI(rawHref).rawPath ?: "/" }.getOrDefault(rawHref)
            }
            return if (rawHref.startsWith("/")) rawHref else "/$rawHref"
        }

        /** Parses a WebDAV `PROPFIND` multistatus XML response. */
        fun parse(p: XmlPullParser, input: InputStream): List<Entry> {
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            p.setInput(input, null)
            val out = ArrayList<Entry>()
            var href = ""
            var folder = false
            var size = 0L
            var modified = 0L
            var etag = ""
            val text = StringBuilder()
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> {
                        text.setLength(0)
                        if (p.namespace == DAV && p.name == "response") {
                            href = ""
                            folder = false
                            size = 0L
                            modified = 0L
                            etag = ""
                        }
                        if (p.namespace == DAV && p.name == "collection") folder = true
                    }
                    XmlPullParser.TEXT -> text.append(p.text)
                    XmlPullParser.END_TAG -> {
                        val v = text.toString().trim()
                        text.setLength(0)
                        if (p.namespace != DAV) continue
                        when (p.name) {
                            "response" -> if (href.isNotEmpty()) {
                                out.add(Entry(normalizeHref(href), folder, size, modified, etag))
                            }
                            else -> if (v.isNotEmpty()) {
                                when (p.name) {
                                    "href" -> href = v
                                    "getcontentlength" -> size = v.toLongOrNull() ?: 0L
                                    "getlastmodified" -> modified = runCatching {
                                        ZonedDateTime.parse(v, DateTimeFormatter.RFC_1123_DATE_TIME)
                                            .toInstant().toEpochMilli()
                                    }.getOrDefault(0L)
                                    "getetag" -> etag = v
                                }
                            }
                        }
                    }
                }
            }
            return out
        }
    }
}
