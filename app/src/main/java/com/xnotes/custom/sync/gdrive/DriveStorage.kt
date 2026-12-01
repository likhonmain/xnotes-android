package com.xnotes.custom.sync.gdrive

import com.xnotes.custom.sync.CloudStorage
import com.xnotes.custom.sync.LocalNoteStore
import java.io.IOException
import java.security.MessageDigest

/** [CloudStorage] implementation over Google Drive REST v3. */
class DriveStorage(private val api: DriveApi) : CloudStorage {
    class File(val entry: DriveApi.Entry) : CloudStorage.RemoteFile {
        override val id: String get() = entry.id
        override val name: String get() = entry.name
        override val size: Long get() = entry.size
        override val lastModified: Long get() = entry.modified
        override val hash: String? get() = entry.md5
    }

    override fun list(folderId: String): CloudStorage.Listing {
        val entries = api.list(folderId)
        return CloudStorage.Listing(
            folders = entries.filter { it.isFolder }.map { CloudStorage.RemoteFolder(it.id, it.name) },
            files = entries.filter { !it.isFolder }.map { File(it) },
        )
    }

    override fun createFolder(parentId: String, name: String): String = api.createFolder(parentId, name)

    override fun ensureFolderPath(parentId: String, segments: List<String>): String =
        segments.fold(parentId) { current, seg ->
            list(current).folders.firstOrNull { it.name.equals(seg, ignoreCase = true) }?.id
                ?: createFolder(current, seg)
        }

    override fun upload(
        parentId: String,
        name: String,
        file: java.io.File,
        lastModified: Long,
        replacing: CloudStorage.RemoteFile?,
        onlyIfNew: Boolean,
    ): CloudStorage.Uploaded {
        if (replacing != null || onlyIfNew) {
            val files = api.list(parentId).filter { !it.isFolder }
            val gone = replacing != null && files.none { it.id == replacing.id }
            val taken = replacing == null && files.any { LocalNoteStore.nfc(it.name) == LocalNoteStore.nfc(name) }
            if (gone || taken) throw IOException(CHANGED)
        }
        return api.upload(parentId, name, file, lastModified).let { CloudStorage.Uploaded(it.id, it.modified) }
    }

    override fun download(file: CloudStorage.RemoteFile, to: java.io.File) = api.download(file.id, to)
    override fun trashFile(id: String) = api.trash(id)
    override fun trashFolder(id: String) = api.trash(id)

    override fun hash(file: java.io.File): String {
        val md = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val CHANGED = "Changed in Google Drive meanwhile; will sync again on the next run"
    }
}
