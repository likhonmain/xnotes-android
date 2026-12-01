package com.xnotes.custom.sync.nextcloud

import android.content.Context
import com.xnotes.R
import com.xnotes.custom.sync.CloudService
import com.xnotes.custom.sync.CloudStorage
import com.xnotes.custom.sync.SecureBlob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URL

/**
 * Nextcloud & Generic WebDAV cloud provider. Credentials are stored encrypted in [SecureBlob].
 *
 * Works immediately with Nextcloud (via OCS auto-discovery + WebDAV) OR any Generic WebDAV
 * server (OwnCloud, Koofr, Synology, Box, nginx/Apache) with zero developer-console setup.
 */
object NextcloudService : CloudService {
    override val id = "nextcloud"
    override val displayName = "Nextcloud / WebDAV"

    private class Login(
        val server: String,
        val user: String,
        val rootHref: String,
        val appPassword: String,
        val genericWebDav: Boolean,
    ) {
        fun dav() = NextcloudDav(server, user, appPassword)
    }

    private fun blob(context: Context) =
        SecureBlob(context, "xnotes_sync_nextcloud", "xnotes_md_nextcloud_key")

    private fun login(context: Context): Login? = runCatching {
        val j = JSONObject(blob(context).load() ?: return null)
        val server = j.getString("server")
        val user = j.getString("user")
        val appPassword = j.getString("appPassword")
        val generic = j.optBoolean("genericWebDav", false)
        val rootHref = j.optString("rootHref").takeIf { it.isNotEmpty() }
            ?: NextcloudDav.resolveNextcloudRootHref(server, j.getString("userId"))
        Login(server, user, rootHref, appPassword, generic)
    }.getOrNull()

    override fun account(context: Context): String? = login(context)?.let { l ->
        val host = runCatching { URL(l.server).host }.getOrDefault(l.server)
        val suffix = if (l.genericWebDav) " (WebDAV)" else ""
        "${l.user} @ $host$suffix"
    }

    fun schemeAllowed(base: String, httpsOnly: Boolean): Boolean =
        NextcloudDav.schemeAllowed(base, httpsOnly)

    suspend fun signIn(
        context: Context,
        server: String,
        user: String,
        appPassword: String,
        httpsOnly: Boolean,
        genericWebDav: Boolean = false,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = NextcloudDav.normalizeServerUrl(server)
            require(schemeAllowed(base, httpsOnly)) {
                context.getString(R.string.sync_nextcloud_https_required)
            }
            val trimmedUser = user.trim()
            val trimmedPass = appPassword.trim()
            val dav = NextcloudDav(base, trimmedUser, trimmedPass)
            val useGeneric = genericWebDav || NextcloudDav.looksLikeDirectWebDavUrl(base)
            val rootHref = if (useGeneric) {
                NextcloudDav.resolveGenericWebDavRootHref(base)
            } else {
                val userId = dav.userId()
                NextcloudDav.resolveNextcloudRootHref(base, userId)
            }
            // Verify WebDAV access immediately so bad credentials or paths fail during sign-in.
            dav.propfind(rootHref, 0)
            val json = JSONObject()
                .put("server", base)
                .put("user", trimmedUser)
                .put("rootHref", rootHref)
                .put("appPassword", trimmedPass)
                .put("genericWebDav", useGeneric)
            blob(context).save(json.toString())
        }
    }

    override fun signOut(context: Context) = blob(context).clear()

    override fun rootFolderId(context: Context): String = login(context)?.rootHref.orEmpty()

    override fun storage(context: Context): CloudStorage =
        NextcloudStorage(login(context)?.dav() ?: throw IllegalStateException("Not signed in to Nextcloud / WebDAV"))
}

/** [CloudStorage] implementation over WebDAV with ETag preconditions. */
private class NextcloudStorage(private val dav: NextcloudDav) : CloudStorage {
    class RemoteDavFile(val entry: NextcloudDav.Entry) : CloudStorage.RemoteFile {
        override val id: String get() = "${entry.href}#${entry.etag}"
        override val name: String get() = nameOf(entry.href)
        override val size: Long get() = entry.size
        override val lastModified: Long get() = entry.lastModified
        override val hash: String? get() = null
    }

    /** Paths uploaded in this session so post-upload cleanup never deletes the overwritten path. */
    private val uploaded = HashSet<String>()

    override fun list(folderId: String): CloudStorage.Listing {
        val self = NextcloudDav.decode(folderId).trimEnd('/')
        val entries = dav.propfind(folderId, 1).filter { NextcloudDav.decode(it.href).trimEnd('/') != self }
        return CloudStorage.Listing(
            folders = entries.filter { it.isFolder }.map { CloudStorage.RemoteFolder(it.href, nameOf(it.href)) },
            files = entries.filter { !it.isFolder }.map { RemoteDavFile(it) },
        )
    }

    override fun createFolder(parentId: String, name: String): String =
        (child(parentId, name) + "/").also { dav.mkcol(it) }

    override fun ensureFolderPath(parentId: String, segments: List<String>): String =
        segments.fold(parentId) { current, seg ->
            list(current).folders.firstOrNull { it.name.equals(seg, ignoreCase = true) }?.id
                ?: createFolder(current, seg)
        }

    override fun upload(
        parentId: String,
        name: String,
        file: File,
        lastModified: Long,
        replacing: CloudStorage.RemoteFile?,
        onlyIfNew: Boolean,
    ): CloudStorage.Uploaded {
        val href = child(parentId, name)
        val etag = (replacing as? RemoteDavFile)?.entry
            ?.takeIf { NextcloudDav.decode(it.href) == NextcloudDav.decode(href) }
            ?.etag?.ifEmpty { null }
        dav.put(href, file, lastModified, ifMatch = etag, ifNew = onlyIfNew && etag == null)
        uploaded.add(NextcloudDav.decode(href))
        val entry = dav.propfind(href, 0).first()
        return CloudStorage.Uploaded("${entry.href}#${entry.etag}", entry.lastModified)
    }

    override fun download(file: CloudStorage.RemoteFile, to: File) =
        dav.get((file as RemoteDavFile).entry.href, to)

    override fun trashFile(id: String) {
        val href = id.substringBeforeLast('#')
        if (NextcloudDav.decode(href) in uploaded) return
        dav.delete(href, id.substringAfterLast('#').ifEmpty { null })
    }

    override fun trashFolder(id: String) = dav.delete(id, null)

    override fun hash(file: File): String =
        throw UnsupportedOperationException("WebDAV does not provide content hashes; SyncEngine compares bytes")

    private fun child(parentId: String, name: String): String =
        parentId.trimEnd('/') + "/" + NextcloudDav.encode(name)
}

private fun nameOf(href: String): String =
    NextcloudDav.decode(href.trimEnd('/').substringAfterLast('/'))
