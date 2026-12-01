package com.xnotes.custom.sync.dropbox

import android.content.Context
import com.xnotes.custom.sync.CloudService
import com.xnotes.custom.sync.CloudStorage
import com.xnotes.custom.sync.SecureBlob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.time.Instant

/**
 * Dropbox cloud provider using OAuth2 PKCE. The refresh token and optional custom App Key
 * are persisted encrypted in [SecureBlob].
 */
object DropboxService : CloudService {
    override val id = "dropbox"
    override val displayName = "Dropbox"

    private class Login(val refreshToken: String, val account: String, val appKey: String)

    private fun blob(context: Context) =
        SecureBlob(context, "xnotes_sync_dropbox", "xnotes_md_dropbox_key")

    private fun login(context: Context): Login? = runCatching {
        val j = JSONObject(blob(context).load() ?: return null)
        Login(
            refreshToken = j.getString("refreshToken"),
            account = j.getString("account"),
            appKey = j.optString("appKey", DropboxApi.DEFAULT_APP_KEY).ifBlank { DropboxApi.DEFAULT_APP_KEY },
        )
    }.getOrNull()

    override fun account(context: Context): String? = login(context)?.account

    suspend fun signIn(
        context: Context,
        code: String,
        verifier: String,
        customAppKey: String = "",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val effectiveKey = customAppKey.trim().ifEmpty { DropboxApi.DEFAULT_APP_KEY }
            val tokens = DropboxApi.exchange(code.trim(), verifier, effectiveKey)
            val refresh = tokens.getString("refresh_token")
            val access = tokens.getString("access_token")
            val account = DropboxApi(refresh, access, effectiveKey)
                .rpc("users/get_current_account", null)
                .getString("email")
            blob(context).save(
                JSONObject()
                    .put("refreshToken", refresh)
                    .put("account", account)
                    .put("appKey", effectiveKey)
                    .toString(),
            )
        }
    }

    override fun signOut(context: Context) = blob(context).clear()

    override fun rootFolderId(context: Context): String = "/"

    override fun storage(context: Context): CloudStorage {
        val l = login(context) ?: throw IllegalStateException("Not signed in to Dropbox")
        return DropboxStorage(DropboxApi(l.refreshToken, appKey = l.appKey))
    }
}

/** [CloudStorage] implementation over Dropbox API v2 with `rev`-guarded updates and deletes. */
private class DropboxStorage(private val api: DropboxApi) : CloudStorage {
    class RemoteDropboxFile(
        val path: String,
        val rev: String,
        override val name: String,
        override val size: Long,
        override val lastModified: Long,
        override val hash: String?,
    ) : CloudStorage.RemoteFile {
        override val id: String get() = "$path#$rev"
    }

    /** Overwriting reuses the path, so post-upload trash cleanup skips paths written in this run. */
    private val uploaded = HashSet<String>()

    override fun list(folderId: String): CloudStorage.Listing {
        val folders = ArrayList<CloudStorage.RemoteFolder>()
        val files = ArrayList<CloudStorage.RemoteFile>()
        var page = api.rpc("files/list_folder", JSONObject().put("path", apiPath(folderId)).put("limit", 2000))
        while (true) {
            val entries = page.getJSONArray("entries")
            for (i in 0 until entries.length()) {
                val e = entries.getJSONObject(i)
                when (e.optString(".tag")) {
                    "folder" -> folders.add(CloudStorage.RemoteFolder(e.getString("path_display"), e.getString("name")))
                    "file" -> files.add(file(e))
                }
            }
            if (!page.optBoolean("has_more", false)) break
            page = api.rpc("files/list_folder/continue", JSONObject().put("cursor", page.getString("cursor")))
        }
        return CloudStorage.Listing(folders, files)
    }

    override fun createFolder(parentId: String, name: String): String =
        api.rpc("files/create_folder_v2", JSONObject().put("path", child(parentId, name)).put("autorename", false))
            .getJSONObject("metadata")
            .getString("path_display")

    override fun ensureFolderPath(parentId: String, segments: List<String>): String =
        segments.fold(parentId) { current, seg ->
            find(current, seg) ?: runCatching { createFolder(current, seg) }
                .getOrElse { find(current, seg) ?: throw it }
        }

    private fun find(parentId: String, name: String): String? =
        list(parentId).folders.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id

    override fun upload(
        parentId: String,
        name: String,
        file: File,
        lastModified: Long,
        replacing: CloudStorage.RemoteFile?,
        onlyIfNew: Boolean,
    ): CloudStorage.Uploaded {
        val path = child(parentId, name)
        val rev = (replacing as? RemoteDropboxFile)
            ?.takeIf { nfc(it.path) == nfc(path.lowercase()) }
            ?.rev
        val mode: Any = when {
            rev != null -> JSONObject().put(".tag", "update").put("update", rev)
            onlyIfNew -> "add"
            else -> "overwrite"
        }
        val arg = JSONObject()
            .put("path", path)
            .put("mode", mode)
            .put("autorename", false)
            .put("mute", true)
            .put("client_modified", Instant.ofEpochSecond(lastModified / 1000).toString())
        val sent = file(api.upload(arg, file))
        uploaded.add(sent.path)
        return CloudStorage.Uploaded(sent.id, sent.lastModified)
    }

    override fun download(file: CloudStorage.RemoteFile, to: File) =
        api.download("rev:${(file as RemoteDropboxFile).rev}", to)

    override fun trashFile(id: String) {
        val path = id.substringBeforeLast('#')
        if (path in uploaded) return
        api.rpc("files/delete_v2", JSONObject().put("path", path).put("parent_rev", id.substringAfterLast('#')))
    }

    override fun trashFolder(id: String) {
        api.rpc("files/delete_v2", JSONObject().put("path", id))
    }

    override fun hash(file: File): String = file.inputStream().use { DropboxApi.contentHash(it) }

    private fun file(e: JSONObject): RemoteDropboxFile = RemoteDropboxFile(
        path = e.getString("path_lower"),
        rev = e.getString("rev"),
        name = e.getString("name"),
        size = e.getLong("size"),
        lastModified = runCatching { Instant.parse(e.getString("client_modified")).toEpochMilli() }.getOrDefault(0L),
        hash = e.optString("content_hash").ifEmpty { null },
    )

    private fun nfc(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC)
    private fun apiPath(folderId: String): String = folderId.trimEnd('/')
    private fun child(parentId: String, name: String): String = apiPath(parentId) + "/" + name
}
