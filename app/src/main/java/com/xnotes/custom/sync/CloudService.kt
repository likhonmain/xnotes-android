package com.xnotes.custom.sync

import android.content.Context
import com.xnotes.custom.sync.dropbox.DropboxService
import com.xnotes.custom.sync.gdrive.GoogleDriveService
import com.xnotes.custom.sync.nextcloud.NextcloudService
import java.io.File

/**
 * A cloud provider that XNotes MD can sync with. Each provider owns its sign-in flow and
 * encrypted credentials, exposing a uniform [CloudStorage] to [SyncEngine].
 */
interface CloudService {
    /** Stable identifier used in [SyncConfig] and per-service sync state filenames. */
    val id: String
    val displayName: String

    /** Signed-in account label (e.g. email or `user on host`), or null when signed out. */
    fun account(context: Context): String?

    /** Signs out locally (and revokes remote access where supported). */
    fun signOut(context: Context)

    /** The root folder ID where remote folder browsing starts. Only called when signed in. */
    fun rootFolderId(context: Context): String

    /** Authenticated [CloudStorage] for the signed-in account. Throws if signed out. */
    fun storage(context: Context): CloudStorage
}

/** Remote file and folder operations needed by [SyncEngine]. IDs are opaque to the engine. */
interface CloudStorage {
    interface RemoteFile {
        val id: String
        val name: String
        val size: Long
        val lastModified: Long

        /** Content hash matching [hash], or null when the provider does not expose one. */
        val hash: String?
    }

    data class RemoteFolder(val id: String, val name: String)

    class Listing(val folders: List<RemoteFolder>, val files: List<RemoteFile>)

    /** The uploaded file's remote ID and the timestamp it now lists with. */
    data class Uploaded(val id: String, val lastModified: Long)

    fun list(folderId: String): Listing
    fun createFolder(parentId: String, name: String): String

    /** Resolves (creating as needed) a path of subfolders matched case-insensitively. */
    fun ensureFolderPath(parentId: String, segments: List<String>): String

    /**
     * Streams [file] as [name] into [parentId]. Where supported, enforces optimistic concurrency
     * against [replacing] or requires creation only when [onlyIfNew] is true.
     */
    fun upload(
        parentId: String,
        name: String,
        file: File,
        lastModified: Long,
        replacing: RemoteFile? = null,
        onlyIfNew: Boolean = false,
    ): Uploaded

    /** Streams [file]'s remote content into [to], replacing its contents. */
    fun download(file: RemoteFile, to: File)
    fun trashFile(id: String)
    fun trashFolder(id: String)

    /** Computes [file]'s content hash in the same format as [RemoteFile.hash]. */
    fun hash(file: File): String
}

/** Registry of all built-in cloud sync providers. */
object CloudServices {
    const val NONE = "none"

    val all: List<CloudService> = listOf(
        GoogleDriveService,
        NextcloudService,
        DropboxService,
    )

    fun byId(id: String): CloudService? = all.firstOrNull { it.id == id }
}
