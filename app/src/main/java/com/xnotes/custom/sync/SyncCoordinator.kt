package com.xnotes.custom.sync

import android.content.Context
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

    /** Call when closing/leaving a note or canvas so it priority-syncs immediately. */
    fun onNoteClosed(context: Context, uri: String?) = SyncManager.syncOnNoteExit(context, uri)

    /** Call when local files or folders change (save, rename, move, delete, create) to schedule debounced push sync. */
    fun onLocalTreeChanged(context: Context, changedUri: String? = null) =
        SyncManager.syncOnLocalTreeChanged(context, changedUri)

    /** Registers a live open-document predicate (e.g. querying `WindowRegistry` & active editors). */
    fun setOpenDocumentChecker(checker: ((String) -> Boolean)?) = OpenNotes.setExternalChecker(checker)

    /** Registers a callback fired on the main thread whenever remote changes mutate the local tree. */
    fun setOnRemoteChangesPulled(listener: (() -> Unit)?) = SyncManager.setOnRemoteChangesPulled(listener)

    /** Optional per-editor open-document tracking helper. */
    fun setOpenDocument(editor: Any, uri: String?) = OpenNotes.set(editor, uri)

    fun isConfigured(context: Context): Boolean = SyncManager.isConfigured(context)

    /** Runs an immediate sync asynchronously (safe to call from Compose `onClick`). */
    fun triggerSyncNow(context: Context, trigger: String = "manual") {
        val appCtx = context.applicationContext
        scope.launch { SyncManager.syncNow(appCtx, trigger) }
    }

    suspend fun syncNow(context: Context, trigger: String = "manual"): Result<SyncEngine.Summary> =
        SyncManager.syncNow(context, trigger)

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
