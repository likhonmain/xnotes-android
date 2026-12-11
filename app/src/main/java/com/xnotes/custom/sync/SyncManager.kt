package com.xnotes.custom.sync

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.xnotes.R
import com.xnotes.platform.AppStorageDocumentsProvider
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Mutex-serialized cloud sync orchestrator managing manual syncs, single-file syncs,
 * priority note-exit syncs, per-file delayed close syncs, app-open/close syncs,
 * periodic WorkManager scheduling, synced device priority cache, status persistence,
 * and UI refresh callbacks.
 */
object SyncManager {
    private const val PERIODIC_WORK_NAME = "xnotes_cloud_periodic_sync"
    private const val NOW_WORK_NAME = "xnotes_cloud_sync_now"
    private const val CLOSE_WORK_NAME = "xnotes_cloud_sync_close"
    private const val TREE_WORK_NAME = "xnotes_cloud_sync_tree"
    private const val SINGLE_WORK_PREFIX = "xnotes_cloud_sync_file_"
    private const val CLOSE_DELAY_S = 10L
    private const val TREE_DEBOUNCE_S = 5L
    private const val CHECKPOINT_MS = 3_000L
    private const val APP_OPEN_MIN_GAP_MS = 60_000L

    private val syncMutex = Mutex()
    private val triggerScope = CoroutineScope(Dispatchers.IO.limitedParallelism(1) + SupervisorJob())
    private val rerun = AtomicBoolean(false)
    private val priority = ConcurrentLinkedQueue<String>()
    private val active = AtomicInteger(0)

    @Volatile
    private var statusFor: String? = null

    @Volatile
    private var onRemoteChangesPulled: (() -> Unit)? = null

    data class Status(
        val running: Boolean = false,
        val lastSyncMs: Long = 0L,
        val fileCount: Int = 0,
        val message: String = "",
        val lastError: String? = null,
        val conflicts: List<String> = emptyList(),
        val done: Int = 0,
        val total: Int = 0,
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _devices = MutableStateFlow(SyncDeviceRegistry.Snapshot())
    val devices: StateFlow<SyncDeviceRegistry.Snapshot> = _devices.asStateFlow()

    val isRunning: Boolean get() = active.get() > 0

    fun setOnRemoteChangesPulled(listener: (() -> Unit)?) {
        onRemoteChangesPulled = listener
    }

    fun activeService(context: Context): CloudService? =
        CloudServices.byId(SyncConfigStore.load(context).serviceId)

    fun folderId(context: Context, service: CloudService): String =
        SyncConfigStore.load(context).folderFor(service.id)?.id.orEmpty()

    fun isConfigured(context: Context): Boolean {
        val service = activeService(context) ?: return false
        return service.account(context) != null && folderId(context, service).isNotEmpty()
    }

    fun primeStatus(context: Context) {
        val id = SyncConfigStore.load(context).serviceId
        if (statusFor == id) return
        statusFor = id
        _status.value = runCatching {
            val f = statusFile(context, id)
            if (!f.exists()) return@runCatching Status()
            val o = JSONObject(f.readText(Charsets.UTF_8))
            val arr = o.optJSONArray("conflicts")
            val conflicts = if (arr != null) (0 until arr.length()).map { arr.getString(it) } else emptyList()
            Status(
                lastSyncMs = o.optLong("lastSyncMs", 0L),
                fileCount = o.optInt("fileCount", 0),
                message = o.optString("message", ""),
                lastError = o.optString("lastError", "").takeIf { it.isNotEmpty() },
                conflicts = conflicts,
            )
        }.getOrDefault(Status())
        _devices.value = runCatching {
            val f = devicesFile(context, id)
            if (f.exists()) SyncDeviceRegistry.fromJson(f.readText(Charsets.UTF_8))
            else SyncDeviceRegistry.Snapshot()
        }.getOrDefault(SyncDeviceRegistry.Snapshot())
    }

    fun clearConflicts(context: Context) {
        _status.value = _status.value.copy(conflicts = emptyList())
        statusFor?.let { persistStatus(context, it, _status.value) }
    }

    /**
     * Updates the conflict priority (`0` = Auto, `1..5` where `1` is highest) of either this device
     * or another synced device, persisting both locally and into `.xnote/sync-devices.json` so the
     * change propagates to all devices on the next sync.
     */
    fun updateDevicePriority(context: Context, targetDeviceId: String, priority: Int) {
        val appCtx = context.applicationContext
        primeStatus(appCtx)
        val clamped = priority.coerceIn(0, 9)
        val now = System.currentTimeMillis()
        val cfg = SyncConfigStore.load(appCtx)
        val isSelf = targetDeviceId == cfg.deviceId || targetDeviceId.isBlank()
        val effectiveTargetId = if (isSelf) cfg.deviceId else targetDeviceId
        val updatedCfg = if (isSelf) {
            SyncConfigStore.update(appCtx) { cur ->
                cur.copy(
                    devicePriority = clamped,
                    devicePriorityUpdatedAt = maxOf(now, cur.devicePriorityUpdatedAt + 1L),
                )
            }
        } else {
            cfg
        }
        val currentSnap = _devices.value
        val nextSnap = if (isSelf) {
            SyncDeviceRegistry.withLocalDevice(
                snapshot = currentSnap,
                deviceId = updatedCfg.deviceId,
                name = SyncEngine.localDeviceName(appCtx),
                priority = clamped,
                priorityUpdatedAt = updatedCfg.devicePriorityUpdatedAt,
                nowMs = now,
            )
        } else {
            SyncDeviceRegistry.withDevicePriorityOverride(currentSnap, effectiveTargetId, clamped, now)
        }
        _devices.value = nextSnap
        persistDevices(appCtx, updatedCfg.serviceId, nextSnap)
        triggerScope.launch {
            runCatching {
                val treeUri = effectiveTreeUri(appCtx)
                val tmp = File.createTempFile("sync_dev", ".json", appCtx.cacheDir)
                try {
                    val existingLocal = LocalNoteStore.entryAt(appCtx, treeUri, SyncDeviceRegistry.REGISTRY_PATH)?.let { e ->
                        if (LocalNoteStore.copyTo(appCtx, e.documentUri, tmp)) {
                            SyncDeviceRegistry.fromJson(tmp.readText(Charsets.UTF_8))
                        } else null
                    } ?: SyncDeviceRegistry.Snapshot()
                    val merged = SyncDeviceRegistry.merge(nextSnap, existingLocal)
                    tmp.writeText(SyncDeviceRegistry.toJson(merged), Charsets.UTF_8)
                    LocalNoteStore.writeNote(appCtx, treeUri, SyncDeviceRegistry.REGISTRY_PATH, tmp)
                } finally {
                    tmp.delete()
                }
            }
        }
    }

    fun signOut(context: Context, service: CloudService) {
        val appCtx = context.applicationContext
        service.signOut(appCtx)
        SyncState.clear(appCtx, service.id)
        runCatching { devicesFile(appCtx, service.id).delete() }
        val cfg = SyncConfigStore.update(appCtx) { cur ->
            cur.copy(
                serviceId = if (cur.serviceId == service.id) CloudServices.NONE else cur.serviceId,
                folders = cur.folders - service.id,
            )
        }
        if (cfg.serviceId == CloudServices.NONE) {
            WorkManager.getInstance(appCtx).cancelUniqueWork(PERIODIC_WORK_NAME)
            statusFor = CloudServices.NONE
            _status.value = Status()
            _devices.value = SyncDeviceRegistry.Snapshot()
        }
        reschedule(appCtx)
    }

    suspend fun listFolders(
        context: Context,
        service: CloudService,
        parentId: String,
    ): Result<List<CloudStorage.RemoteFolder>> = withContext(Dispatchers.IO) {
        runCatching { service.storage(context.applicationContext).list(parentId).folders }
    }

    suspend fun createFolder(
        context: Context,
        service: CloudService,
        parentId: String,
        name: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching { service.storage(context.applicationContext).createFolder(parentId, name) }
    }

    suspend fun syncNow(context: Context, trigger: String = "manual"): Result<SyncEngine.Summary> =
        withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            active.incrementAndGet()
            try {
                var result = syncPass(appCtx, trigger, singleRelativePath = null)
                while (rerun.getAndSet(false) || priority.isNotEmpty()) {
                    result = syncPass(appCtx, "rerun", singleRelativePath = null)
                }
                result
            } finally {
                if (active.decrementAndGet() == 0 && (rerun.get() || priority.isNotEmpty())) {
                    requestSync(appCtx, "rerun")
                }
            }
        }

    /** Fast single-file sync for one specific [relativePath] (used by per-file "Sync now" and delayed note-close). */
    suspend fun syncSingleFile(
        context: Context,
        relativePath: String,
        trigger: String = "file manual",
    ): Result<SyncEngine.Summary> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        active.incrementAndGet()
        try {
            syncPass(appCtx, trigger, singleRelativePath = LocalNoteStore.nfc(relativePath))
        } finally {
            if (active.decrementAndGet() == 0 && (rerun.get() || priority.isNotEmpty())) {
                requestSync(appCtx, "rerun")
            }
        }
    }

    private suspend fun syncPass(
        context: Context,
        trigger: String,
        singleRelativePath: String?,
    ): Result<SyncEngine.Summary> = syncMutex.withLock {
        if (singleRelativePath == null) rerun.set(false)
        SyncLog.trim(context)
        primeStatus(context)
        val cfg = SyncConfigStore.load(context)
        val service = CloudServices.byId(cfg.serviceId)
        _status.value = _status.value.copy(
            running = true,
            message = context.getString(R.string.sync_syncing),
            lastError = null,
            done = 0,
            total = if (singleRelativePath != null) 1 else 0,
        )
        SyncNotifications.showProgress(context, 0, if (singleRelativePath != null) 1 else 0)
        var lastNotify = 0L
        val started = System.currentTimeMillis()
        val runLabel = if (singleRelativePath != null) "$trigger: $singleRelativePath" else trigger
        val logLines = mutableListOf(
            "${SyncTimeFormat.formatLogTimestamp12h(started)}  Started ($runLabel)",
        )
        fun flushLog() = synchronized(logLines) {
            SyncLog.append(context, logLines.toList())
            logLines.clear()
        }

        val result = runCatching {
            require(service != null) { context.getString(R.string.sync_err_no_service) }
            if (singleRelativePath != null) {
                val eff = cfg.effectiveRuleFor(singleRelativePath)
                require(eff.direction != SyncDirection.OFF) { context.getString(R.string.sync_file_direction_off) }
            } else {
                val hasActiveRule = cfg.direction != SyncDirection.OFF ||
                    cfg.fileRules.values.any { it.direction != SyncDirection.OFF }
                require(hasActiveRule) { context.getString(R.string.sync_err_direction_off) }
            }
            val folderId = cfg.folderFor(service.id)?.id.orEmpty()
            require(folderId.isNotEmpty()) { context.getString(R.string.sync_err_no_folder, service.displayName) }
            val treeUri = effectiveTreeUri(context)
            val storage = service.storage(context)
            val state = SyncState.load(context, service.id, SyncState.Scope(treeUri, folderId))
            var lastSave = System.currentTimeMillis()
            fun checkpoint() {
                state.save(context, service.id)
                flushLog()
                lastSave = System.currentTimeMillis()
            }
            val metered = isMeteredNetwork(context)
            val engine = SyncEngine.forAndroid(
                context = context,
                treeUri = treeUri,
                storage = storage,
                remoteRootId = folderId,
                up = cfg.direction.allowsUpload || cfg.fileRules.values.any { it.direction.allowsUpload },
                down = cfg.direction.allowsDownload || cfg.fileRules.values.any { it.direction.allowsDownload },
                includeTrash = cfg.syncTrash,
                syncFolders = cfg.direction != SyncDirection.OFF,
                trigger = trigger,
                ruleFor = cfg::effectiveRuleFor,
                isMeteredNetwork = metered,
                deviceId = cfg.deviceId,
                devicePriority = cfg.devicePriority,
                devicePriorityUpdatedAt = cfg.devicePriorityUpdatedAt,
                keepConflictCopyOnPriorityOverride = cfg.keepConflictCopyOnPriorityOverride,
                onDeviceRegistrySynced = { snap ->
                    _devices.value = snap
                    persistDevices(context, service.id, snap)
                    // Adopt remote priority edit for THIS device if another device updated it more recently.
                    val selfRemote = snap.devices[cfg.deviceId]
                    if (selfRemote != null && selfRemote.priorityUpdatedAt > cfg.devicePriorityUpdatedAt) {
                        SyncConfigStore.update(context) { cur ->
                            if (selfRemote.priorityUpdatedAt > cur.devicePriorityUpdatedAt) {
                                cur.copy(
                                    devicePriority = selfRemote.priority,
                                    devicePriorityUpdatedAt = selfRemote.priorityUpdatedAt,
                                )
                            } else cur
                        }
                    }
                },
                isDocumentOpen = OpenNotes::isOpen,
                onProgress = { done, total ->
                    _status.value = _status.value.copy(done = done, total = total)
                    val now = System.currentTimeMillis()
                    if (now - lastNotify > 1_000L) {
                        lastNotify = now
                        SyncNotifications.showProgress(context, done, total)
                    }
                    if (now - lastSave > CHECKPOINT_MS) checkpoint()
                },
                log = { line -> synchronized(logLines) { logLines.add("  $line") } },
                takePriority = {
                    generateSequence { priority.poll() }
                        .firstNotNullOfOrNull { LocalNoteStore.relativePathOf(treeUri, it, cfg.syncTrash) }
                },
                checkpoint = ::checkpoint,
            )
            val summary = if (singleRelativePath != null) {
                engine.syncSingleFile(singleRelativePath, state)
            } else {
                engine.sync(state)
            }
            state.save(context, service.id)
            val fileCount = state.filePaths().count { !LocalNoteStore.isHiddenPath(it) }
            summary to fileCount
        }

        val summaryPair = result.getOrNull()
        val summary = summaryPair?.first
        val newConflicts = summary?.conflictNotes
            ?.map { "${it.path.substringAfterLast('/')}: ${it.message}" }
            ?: emptyList()
        val message = result.fold(
            { (s, _) ->
                context.getString(R.string.sync_status_summary, s.uploaded, s.downloaded) +
                    (if (s.deleted > 0) context.getString(R.string.sync_status_deleted, s.deleted) else "") +
                    (if (s.conflicts > 0) context.getString(R.string.sync_status_conflicts, s.conflicts) else "") +
                    (if (s.errors.isNotEmpty()) context.getString(R.string.sync_status_errors, s.errors.size) else "")
            },
            { e -> context.getString(R.string.sync_failed_reason, e.message ?: "unknown error") },
        )
        val failedMessage = result.fold(
            { (s, _) -> if (s.errors.isNotEmpty()) s.errors.first() else null },
            { e -> e.message ?: "Sync failed" },
        )
        val finalStatus = Status(
            running = false,
            lastSyncMs = System.currentTimeMillis(),
            fileCount = summaryPair?.second ?: _status.value.fileCount,
            message = message,
            lastError = failedMessage,
            conflicts = (_status.value.conflicts + newConflicts).distinct().takeLast(50),
        )
        _status.value = finalStatus
        if (service != null) persistStatus(context, service.id, finalStatus)

        val seconds = "%.1f s".format(Locale.US, (System.currentTimeMillis() - started) / 1000.0)
        synchronized(logLines) {
            logLines.add(
                if (failedMessage == null) "  OK in $seconds: $message" else "  FAILED in $seconds: $message",
            )
        }
        flushLog()
        SyncNotifications.finish(context, if (failedMessage != null) message else null)

        if (summary?.localMutated == true) {
            val cb = onRemoteChangesPulled
            if (cb != null) {
                Handler(Looper.getMainLooper()).post { runCatching { cb() } }
            }
        }
        result.map { it.first }
    }

    fun syncOnNoteExit(context: Context, uri: String?) {
        val appCtx = context.applicationContext
        triggerScope.launch {
            if (!isConfigured(appCtx)) return@launch
            val cfg = SyncConfigStore.load(appCtx)
            val treeUri = effectiveTreeUri(appCtx)
            val relPath = uri?.let { LocalNoteStore.relativePathOf(treeUri, it, cfg.syncTrash) }
            if (relPath != null) {
                val rule = cfg.effectiveRuleFor(relPath)
                if (rule.direction == SyncDirection.OFF || !rule.syncOnNoteExit) return@launch
                if (cfg.hasCustomRule(relPath) || rule.noteExitDelaySeconds > 0) {
                    requestSingleFileSync(
                        context = appCtx,
                        relativePath = relPath,
                        trigger = "note close",
                        delaySeconds = rule.noteExitDelaySeconds.toLong(),
                        wifiOnly = rule.wifiOnly,
                    )
                    return@launch
                }
                priority.add(uri)
                requestSync(appCtx, "note close", rerunIfBusy = false)
                return@launch
            }
            if (!cfg.syncOnNoteExit) return@launch
            requestSync(appCtx, "note close", rerunIfBusy = true)
        }
    }

    fun syncOnLocalTreeChanged(context: Context, changedUri: String? = null) {
        val appCtx = context.applicationContext
        triggerScope.launch {
            val cfg = SyncConfigStore.load(appCtx)
            if (!isConfigured(appCtx)) return@launch
            if (changedUri != null && OpenNotes.isOpen(changedUri)) return@launch
            val treeUri = effectiveTreeUri(appCtx)
            val relPath = changedUri?.let { LocalNoteStore.relativePathOf(treeUri, it, cfg.syncTrash) }
            if (relPath != null) {
                val rule = cfg.effectiveRuleFor(relPath)
                if (!rule.direction.allowsUpload) return@launch
                if (!rule.syncOnNoteExit && !rule.syncOnAppClose) return@launch
                // If this file has an explicit post-close delay, wait for note-exit scheduling instead of pushing early.
                if (cfg.hasCustomRule(relPath) && rule.noteExitDelaySeconds > 0) return@launch
                priority.add(changedUri)
            } else {
                if (!cfg.direction.allowsUpload) return@launch
                if (!cfg.syncOnNoteExit && !cfg.syncOnAppClose) return@launch
            }
            requestSync(appCtx, "local change", rerunIfBusy = true, delaySeconds = TREE_DEBOUNCE_S, uniqueName = TREE_WORK_NAME)
        }
    }

    fun syncOnAppOpen(context: Context) = syncOnAppSwitch(context, closing = false) { it.anySyncsOnAppOpen() }

    fun syncOnAppClose(context: Context) = syncOnAppSwitch(context, closing = true) { it.anySyncsOnAppClose() }

    private fun syncOnAppSwitch(context: Context, closing: Boolean, enabled: (SyncConfig) -> Boolean) {
        val appCtx = context.applicationContext
        triggerScope.launch {
            if (!closing) cancelPendingClose(appCtx)
            val cfg = SyncConfigStore.load(appCtx)
            if (!enabled(cfg)) return@launch
            primeStatus(appCtx)
            if (closing) {
                requestSync(appCtx, "app close", delaySeconds = CLOSE_DELAY_S, uniqueName = CLOSE_WORK_NAME)
                return@launch
            }
            if (System.currentTimeMillis() - _status.value.lastSyncMs < APP_OPEN_MIN_GAP_MS) return@launch
            requestSync(appCtx, "app open", rerunIfBusy = false)
        }
    }

    private fun cancelPendingClose(context: Context) {
        runCatching {
            val wm = WorkManager.getInstance(context)
            if (wm.getWorkInfosForUniqueWork(CLOSE_WORK_NAME).get().any { it.state == WorkInfo.State.ENQUEUED }) {
                wm.cancelUniqueWork(CLOSE_WORK_NAME)
            }
        }
    }

    fun requestSingleFileSync(
        context: Context,
        relativePath: String,
        trigger: String,
        delaySeconds: Long = 0L,
        wifiOnly: Boolean = false,
    ) {
        val appCtx = context.applicationContext
        if (!isConfigured(appCtx)) return
        val normalized = LocalNoteStore.nfc(relativePath)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(SyncWorker.TRIGGER to trigger, SyncWorker.SINGLE_PATH to normalized))
            .apply {
                if (delaySeconds > 0L) {
                    setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                } else {
                    setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }
            }
            .build()
        val uniqueName = SINGLE_WORK_PREFIX + normalized.hashCode().toUInt().toString(16)
        WorkManager.getInstance(appCtx).enqueueUniqueWork(uniqueName, ExistingWorkPolicy.REPLACE, request)
    }

    fun requestSync(
        context: Context,
        trigger: String,
        rerunIfBusy: Boolean = true,
        delaySeconds: Long = 0L,
        uniqueName: String = NOW_WORK_NAME,
    ) {
        val appCtx = context.applicationContext
        val cfg = SyncConfigStore.load(appCtx)
        val anyEnabled = cfg.direction != SyncDirection.OFF || cfg.fileRules.values.any { it.direction != SyncDirection.OFF }
        if (!anyEnabled || !isConfigured(appCtx)) return
        if (active.get() > 0) {
            if (rerunIfBusy) rerun.set(true)
            return
        }
        val requireUnmetered = cfg.wifiOnly && cfg.fileRules.values.all { it.direction == SyncDirection.OFF || it.wifiOnly }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (requireUnmetered) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(SyncWorker.TRIGGER to trigger))
            .apply {
                if (delaySeconds > 0L) {
                    setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                } else {
                    setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }
            }
            .build()
        val wm = WorkManager.getInstance(appCtx)
        val policy = if (delaySeconds > 0L) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        wm.enqueueUniqueWork(uniqueName, policy, request)
    }

    fun reschedule(context: Context) {
        val appCtx = context.applicationContext
        val cfg = SyncConfigStore.load(appCtx)
        val wm = WorkManager.getInstance(appCtx)
        val effectiveInterval = cfg.effectivePeriodicIntervalMinutes()
        if (effectiveInterval <= 0 || !isConfigured(appCtx)) {
            wm.cancelUniqueWork(PERIODIC_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (cfg.allPeriodicRequireWifi()) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        val interval = effectiveInterval.toLong().coerceAtLeast(15L)
        val request = PeriodicWorkRequestBuilder<SyncWorker>(interval, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun setFileRule(context: Context, relativePath: String, rule: FileSyncRule?) {
        val appCtx = context.applicationContext
        SyncConfigStore.update(appCtx) { it.withFileRule(relativePath, rule) }
        reschedule(appCtx)
    }

    fun onFileMoved(context: Context, oldUri: String, newUri: String) {
        val appCtx = context.applicationContext
        triggerScope.launch {
            val treeUri = effectiveTreeUri(appCtx)
            val oldPath = LocalNoteStore.relativePathOf(treeUri, oldUri, includeTrash = true) ?: return@launch
            val newPath = LocalNoteStore.relativePathOf(treeUri, newUri, includeTrash = true) ?: return@launch
            if (oldPath == newPath) return@launch
            SyncConfigStore.update(appCtx) { it.withMovedFileRule(oldPath, newPath) }
            reschedule(appCtx)
        }
    }

    fun onFileDeleted(context: Context, uri: String) {
        val appCtx = context.applicationContext
        triggerScope.launch {
            val treeUri = effectiveTreeUri(appCtx)
            val path = LocalNoteStore.relativePathOf(treeUri, uri, includeTrash = true) ?: return@launch
            SyncConfigStore.update(appCtx) { it.withoutFileRule(path) }
            reschedule(appCtx)
        }
    }

    fun foregroundInfo(context: Context): ForegroundInfo = SyncNotifications.foregroundInfo(context)

    fun effectiveTreeUri(context: Context): String {
        val appCtx = context.applicationContext
        return LiveSettings.get(SettingsRepository(appCtx)).browseRoot
            ?: AppStorageDocumentsProvider.treeUri(appCtx).toString()
    }

    fun isMeteredNetwork(context: Context): Boolean = runCatching {
        val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
        cm?.isActiveNetworkMetered == true
    }.getOrDefault(false)

    private fun statusFile(context: Context, serviceId: String): File =
        File(File(context.applicationContext.filesDir, "config").apply { mkdirs() }, "${serviceId}_sync_status.json")

    private fun devicesFile(context: Context, serviceId: String): File =
        File(File(context.applicationContext.filesDir, "config").apply { mkdirs() }, "${serviceId}_sync_devices.json")

    private fun persistStatus(context: Context, serviceId: String, s: Status) {
        runCatching {
            val f = statusFile(context, serviceId)
            val tmp = File(f.parentFile, "${f.name}.tmp")
            tmp.writeText(
                JSONObject()
                    .put("lastSyncMs", s.lastSyncMs)
                    .put("fileCount", s.fileCount)
                    .put("message", s.message)
                    .put("lastError", s.lastError.orEmpty())
                    .put("conflicts", JSONArray(s.conflicts))
                    .toString(),
                Charsets.UTF_8,
            )
            if (!tmp.renameTo(f)) {
                f.delete()
                tmp.renameTo(f)
            }
        }
    }

    private fun persistDevices(context: Context, serviceId: String, snap: SyncDeviceRegistry.Snapshot) {
        if (serviceId.isBlank() || serviceId == CloudServices.NONE) return
        runCatching {
            val f = devicesFile(context, serviceId)
            val tmp = File(f.parentFile, "${f.name}.tmp")
            tmp.writeText(SyncDeviceRegistry.toJson(snap), Charsets.UTF_8)
            if (!tmp.renameTo(f)) {
                f.delete()
                tmp.renameTo(f)
            }
        }
    }
}
