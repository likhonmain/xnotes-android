package com.xnotes.custom.sync

import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Clean single-entry facade for wiring Cloud Sync into `EditorActivity`, `Editor`, `Backstage`,
 * and `PreferencesPane` with 1-line hooks.
 */
object SyncCoordinator {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    /** Live sync progress, last sync time, summary message, and accumulated conflict notices. */
    val status: StateFlow<SyncManager.Status> get() = SyncManager.status

    /** Live synced multi-device priority registry snapshot. */
    val devices: StateFlow<SyncDeviceRegistry.Snapshot> get() = SyncManager.devices

    /** Live sync configuration backed by `filesDir/config/sync_config.json`. */
    fun config(context: Context): StateFlow<SyncConfig> = SyncConfigStore.observe(context)

    /** Call once from `EditorActivity.onCreate` / startup to prime status and arm WorkManager. */
    fun init(context: Context) {
        val appCtx = context.applicationContext
        scope.launch {
            SyncConfigStore.load(appCtx)
            SyncManager.primeStatus(appCtx)
            SyncManager.reschedule(appCtx)
        }
    }

    /** Call from `EditorActivity.onStart` to trigger app-open sync (60s min gap) and cancel pending close sync. */
    fun onAppStart(context: Context) = SyncManager.syncOnAppOpen(context)

    /** Call from `EditorActivity.onStop` to schedule delayed close sync (10s delay). */
    fun onAppStop(context: Context) = SyncManager.syncOnAppClose(context)

    /** Call when closing/leaving a note or canvas so it priority-syncs (or follows its custom per-file rule). */
    fun onNoteClosed(context: Context, uri: String?) = SyncManager.syncOnNoteExit(context, uri)

    /** Call when local files or folders change (save, rename, move, delete, create) to schedule debounced push sync. */
    fun onLocalTreeChanged(context: Context, changedUri: String? = null) =
        SyncManager.syncOnLocalTreeChanged(context, changedUri)

    /** Keep per-file sync rules aligned when a file or folder is renamed or moved. */
    fun onFileMoved(context: Context, oldUri: String, newUri: String) =
        SyncManager.onFileMoved(context, oldUri, newUri)

    /** Clean up per-file sync rules when a file or folder is deleted. */
    fun onFileDeleted(context: Context, uri: String) =
        SyncManager.onFileDeleted(context, uri)

    /** Registers a live open-document predicate (e.g. querying `WindowRegistry` & active editors). */
    fun setOpenDocumentChecker(checker: ((String) -> Boolean)?) = OpenNotes.setExternalChecker(checker)

    /** Registers a callback fired on the main thread whenever remote changes mutate the local tree. */
    fun setOnRemoteChangesPulled(listener: (() -> Unit)?) = SyncManager.setOnRemoteChangesPulled(listener)

    /** Optional per-editor open-document tracking helper. */
    fun setOpenDocument(editor: Any, uri: String?) = OpenNotes.set(editor, uri)

    /** Marks a document URI as draining an in-flight disk save so background sync never races it. */
    fun markWriting(uri: String?, writing: Boolean) = OpenNotes.markWriting(uri, writing)

    fun isConfigured(context: Context): Boolean = SyncManager.isConfigured(context)

    /** Resolves the normalized relative path of [documentUri] under the active notes tree, or null. */
    fun relativePathOf(context: Context, documentUri: String): String? {
        val appCtx = context.applicationContext
        val cfg = SyncConfigStore.load(appCtx)
        return LocalNoteStore.relativePathOf(SyncManager.effectiveTreeUri(appCtx), documentUri, cfg.syncTrash)
    }

    /** True when [documentUri] has a custom per-file sync rule configured. */
    fun hasCustomRule(context: Context, documentUri: String): Boolean {
        val rel = relativePathOf(context, documentUri) ?: return false
        return SyncConfigStore.load(context).hasCustomRule(rel)
    }

    /** Updates (or clears when [rule] is null) the per-file sync override for [relativePath]. */
    fun setFileRule(context: Context, relativePath: String, rule: FileSyncRule?) =
        SyncManager.setFileRule(context, relativePath, rule)

    /** Updates conflict-resolution priority (`0` = Auto, `1..5` where `1` is highest) for a device. */
    fun updateDevicePriority(context: Context, targetDeviceId: String, priority: Int) =
        SyncManager.updateDevicePriority(context, targetDeviceId, priority)

    /** Runs an immediate full sync asynchronously (safe to call from Compose `onClick`). */
    fun triggerSyncNow(context: Context, trigger: String = "manual") {
        val appCtx = context.applicationContext
        scope.launch { SyncManager.syncNow(appCtx, trigger) }
    }

    /** Runs an immediate single-file sync asynchronously (safe to call from Compose `onClick`). */
    fun triggerSingleFileSync(
        context: Context,
        documentUri: String,
        trigger: String = "file manual",
        onResult: ((Result<SyncEngine.Summary>) -> Unit)? = null,
    ) {
        val appCtx = context.applicationContext
        scope.launch {
            val rel = relativePathOf(appCtx, documentUri)
            val res = if (rel == null) {
                Result.failure(IllegalArgumentException("File is outside the synced notes folder"))
            } else {
                SyncManager.syncSingleFile(appCtx, rel, trigger)
            }
            if (onResult != null) {
                Handler(Looper.getMainLooper()).post { onResult(res) }
            }
        }
    }

    suspend fun syncNow(context: Context, trigger: String = "manual"): Result<SyncEngine.Summary> =
        SyncManager.syncNow(context, trigger)

    suspend fun syncSingleFile(
        context: Context,
        relativePath: String,
        trigger: String = "file manual",
    ): Result<SyncEngine.Summary> = SyncManager.syncSingleFile(context, relativePath, trigger)

    fun clearConflicts(context: Context) = SyncManager.clearConflicts(context)

    fun isConflictCopy(name: String): Boolean = SyncConflict.isCopy(name)

    /** Reads the `.xnote/conflicts.json` record explaining why [documentUri] was kept as a conflict copy. */
    fun loadConflictRecord(context: Context, treeUri: String, documentUri: String): SyncConflict.Record? {
        val copyPath = LocalNoteStore.relativePathOf(treeUri, documentUri, includeTrash = true) ?: return null
        val entry = LocalNoteStore.entryAt(context, treeUri, SyncConflict.RECORDS_PATH) ?: return null
        val tmp = File.createTempFile("sync_conflicts", ".json", context.cacheDir)
        return try {
            if (!LocalNoteStore.copyTo(context, entry.documentUri, tmp)) null
            else SyncConflict.recordOf(tmp.readText(Charsets.UTF_8), copyPath)
        } finally {
            tmp.delete()
        }
    }
}
