package com.xnotes.custom.sync

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Manual, on-demand Cloud Sync for XNotes MD app settings & preferences (`SettingsBackup` ZIP).
 *
 * Stored in the remote sync folder at `.xnote/settings-backup.zip` alongside tiny metadata
 * `.xnote/settings-backup.meta.json`. Neither file is included in [LocalNoteStore.syncsFile],
 * so automatic note sync NEVER auto-uploads, auto-downloads, or creates conflicts on settings.
 */
object CloudSettingsSync {
    private const val SIDECAR_DIR = ".xnote"
    private const val BACKUP_ZIP_NAME = "settings-backup.zip"
    private const val BACKUP_META_NAME = "settings-backup.meta.json"

    data class RemoteSettingsMeta(
        val deviceId: String,
        val deviceName: String,
        val uploadedAt: Long,
        val sizeBytes: Long,
    )

    /** Checks the cloud folder for an existing manual settings backup without downloading the full ZIP. */
    suspend fun fetchMeta(context: Context): Result<RemoteSettingsMeta?> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val (storage, rootId) = activeStorage(appCtx)
            val sidecarId = findFolder(storage, rootId, SIDECAR_DIR) ?: return@runCatching null
            val listing = storage.list(sidecarId)
            val zip = pickNewest(listing.files.filter { LocalNoteStore.nfc(it.name) == BACKUP_ZIP_NAME })
                ?: return@runCatching null
            val metaFile = pickNewest(listing.files.filter { LocalNoteStore.nfc(it.name) == BACKUP_META_NAME })
            readMeta(appCtx, storage, metaFile, zip)
        }
    }

    /** Uploads the current portable settings ZIP (written by [writeBackupZip]) to `.xnote/settings-backup.zip`. */
    suspend fun uploadSettings(
        context: Context,
        writeBackupZip: (OutputStream) -> Unit,
    ): Result<RemoteSettingsMeta> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val cfg = SyncConfigStore.load(appCtx)
            val (storage, rootId) = activeStorage(appCtx)
            val tmpDir = File(appCtx.cacheDir, "sync").apply { mkdirs() }
            val zipTmp = File.createTempFile("settings_up", ".zip", tmpDir)
            val metaTmp = File.createTempFile("settings_meta", ".json", tmpDir)
            try {
                FileOutputStream(zipTmp).use { writeBackupZip(it) }
                val now = System.currentTimeMillis()
                val deviceName = SyncEngine.localDeviceName(appCtx)
                val metaJson = JSONObject()
                    .put("version", 1)
                    .put("deviceId", cfg.deviceId)
                    .put("deviceName", deviceName)
                    .put("uploadedAt", now)
                    .put("sizeBytes", zipTmp.length())
                metaTmp.writeText(metaJson.toString(), Charsets.UTF_8)

                val sidecarId = storage.ensureFolderPath(rootId, listOf(SIDECAR_DIR))
                val existing = storage.list(sidecarId).files
                val oldZips = existing.filter { LocalNoteStore.nfc(it.name) == BACKUP_ZIP_NAME }
                val oldMetas = existing.filter { LocalNoteStore.nfc(it.name) == BACKUP_META_NAME }

                val replacingZip = pickNewest(oldZips)
                storage.upload(
                    parentId = sidecarId,
                    name = BACKUP_ZIP_NAME,
                    file = zipTmp,
                    lastModified = now,
                    replacing = replacingZip,
                    onlyIfNew = false,
                )
                for (old in oldZips) runCatching { storage.trashFile(old.id) }

                val replacingMeta = pickNewest(oldMetas)
                storage.upload(
                    parentId = sidecarId,
                    name = BACKUP_META_NAME,
                    file = metaTmp,
                    lastModified = now,
                    replacing = replacingMeta,
                    onlyIfNew = false,
                )
                for (old in oldMetas) runCatching { storage.trashFile(old.id) }

                RemoteSettingsMeta(
                    deviceId = cfg.deviceId,
                    deviceName = deviceName,
                    uploadedAt = now,
                    sizeBytes = zipTmp.length(),
                )
            } finally {
                zipTmp.delete()
                metaTmp.delete()
            }
        }
    }

    /** Downloads `.xnote/settings-backup.zip` from the cloud and parses it with [readBackupZip]. */
    suspend fun <T : Any> downloadSettings(
        context: Context,
        readBackupZip: (InputStream) -> T?,
    ): Result<Pair<RemoteSettingsMeta, T>> = withContext(Dispatchers.IO) {
        runCatching {
            val appCtx = context.applicationContext
            val (storage, rootId) = activeStorage(appCtx)
            val sidecarId = findFolder(storage, rootId, SIDECAR_DIR)
                ?: error("No settings backup found in cloud")
            val listing = storage.list(sidecarId)
            val zip = pickNewest(listing.files.filter { LocalNoteStore.nfc(it.name) == BACKUP_ZIP_NAME })
                ?: error("No settings backup found in cloud")
            val metaFile = pickNewest(listing.files.filter { LocalNoteStore.nfc(it.name) == BACKUP_META_NAME })
            val meta = readMeta(appCtx, storage, metaFile, zip)

            val tmpDir = File(appCtx.cacheDir, "sync").apply { mkdirs() }
            val zipTmp = File.createTempFile("settings_down", ".zip", tmpDir)
            try {
                storage.download(zip, zipTmp)
                val parsed = FileInputStream(zipTmp).use { readBackupZip(it) }
                    ?: error("Cloud settings backup is unreadable or invalid")
                meta to parsed
            } finally {
                zipTmp.delete()
            }
        }
    }

    private fun activeStorage(context: Context): Pair<CloudStorage, String> {
        val cfg = SyncConfigStore.load(context)
        val service = CloudServices.byId(cfg.serviceId) ?: error("No cloud provider configured")
        val folderId = cfg.folderFor(service.id)?.id.orEmpty()
        require(folderId.isNotEmpty()) { "No remote folder selected" }
        return service.storage(context) to folderId
    }

    private fun findFolder(storage: CloudStorage, parentId: String, name: String): String? =
        storage.list(parentId).folders.firstOrNull {
            LocalNoteStore.nfc(it.name).equals(name, ignoreCase = true)
        }?.id

    private fun pickNewest(files: List<CloudStorage.RemoteFile>): CloudStorage.RemoteFile? =
        files.maxByOrNull { it.lastModified }

    private fun readMeta(
        context: Context,
        storage: CloudStorage,
        metaFile: CloudStorage.RemoteFile?,
        zip: CloudStorage.RemoteFile,
    ): RemoteSettingsMeta {
        if (metaFile != null) {
            val tmpDir = File(context.cacheDir, "sync").apply { mkdirs() }
            val f = File.createTempFile("settings_meta_r", ".json", tmpDir)
            try {
                storage.download(metaFile, f)
                val o = JSONObject(f.readText(Charsets.UTF_8))
                return RemoteSettingsMeta(
                    deviceId = o.optString("deviceId", ""),
                    deviceName = o.optString("deviceName", "Another device").ifBlank { "Another device" },
                    uploadedAt = o.optLong("uploadedAt", zip.lastModified).takeIf { it > 0L } ?: zip.lastModified,
                    sizeBytes = o.optLong("sizeBytes", zip.size).takeIf { it > 0L } ?: zip.size,
                )
            } catch (_: Exception) {
                // Fall back to ZIP metadata below.
            } finally {
                f.delete()
            }
        }
        return RemoteSettingsMeta(
            deviceId = "",
            deviceName = "Another device",
            uploadedAt = zip.lastModified,
            sizeBytes = zip.size,
        )
    }
}
