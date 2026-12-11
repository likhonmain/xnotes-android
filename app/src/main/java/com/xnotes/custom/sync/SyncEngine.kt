package com.xnotes.custom.sync

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.xnotes.core.util.DocumentKind
import com.xnotes.custom.sync.SyncConflict.Reason
import com.xnotes.custom.sync.SyncDeviceRegistry.ConflictWinner
import com.xnotes.custom.sync.merge.XnoteBundle
import com.xnotes.platform.PdfExports
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale

/** Abstraction over the local note tree so [SyncEngine] runs over SAF on Android and plain dirs in JVM tests. */
interface SyncLocalStore {
    fun listTree(recover: Boolean, includeTrash: Boolean): LocalNoteStore.LocalTree
    fun entryAt(relativePath: String): LocalNoteStore.LocalEntry?
    fun copyTo(documentUri: String, to: File): Boolean
    fun modifiedOf(documentUri: String): Long
    fun writeNote(relativePath: String, from: File): String
    fun deleteLocal(relativePath: String): Boolean
    fun ensureDir(relativePath: String): Boolean
    fun deleteDirIfEmpty(relativePath: String): Boolean
    fun fingerprintsOf(documentUri: String): XnoteBundle.Fingerprints?
}

/** SAF-backed [SyncLocalStore] delegating to [LocalNoteStore]. */
class SafLocalStore(
    private val context: Context,
    private val treeUri: String,
) : SyncLocalStore {
    override fun listTree(recover: Boolean, includeTrash: Boolean): LocalNoteStore.LocalTree =
        LocalNoteStore.listTree(context, treeUri, recover = recover, includeTrash = includeTrash)

    override fun entryAt(relativePath: String): LocalNoteStore.LocalEntry? =
        LocalNoteStore.entryAt(context, treeUri, relativePath)

    override fun copyTo(documentUri: String, to: File): Boolean =
        LocalNoteStore.copyTo(context, documentUri, to)

    override fun modifiedOf(documentUri: String): Long =
        LocalNoteStore.modifiedOf(context, documentUri)

    override fun writeNote(relativePath: String, from: File): String =
        LocalNoteStore.writeNote(context, treeUri, relativePath, from)

    override fun deleteLocal(relativePath: String): Boolean =
        LocalNoteStore.deleteLocal(context, treeUri, relativePath)

    override fun ensureDir(relativePath: String): Boolean =
        LocalNoteStore.ensureDir(context, treeUri, relativePath) != null

    override fun deleteDirIfEmpty(relativePath: String): Boolean =
        LocalNoteStore.deleteDirIfEmpty(context, treeUri, relativePath)

    override fun fingerprintsOf(documentUri: String): XnoteBundle.Fingerprints? = runCatching {
        context.contentResolver.openFileDescriptor(Uri.parse(documentUri), "r")?.use { pfd ->
            XnoteBundle.fingerprintsOf(FileInputStream(pfd.fileDescriptor).channel)
        }
    }.getOrNull()
}

/**
 * Clock-skew-immune two-way sync engine comparing each side against its own [SyncState] baseline.
 *
 * Features:
 * - Content-hash (`localHash` SHA-256) verification on SAF `lastModified` drift to eliminate false conflicts
 * - Normal one-sided edits from ANY device (Priority 1 → 2 OR Priority 2 → 1) sync cleanly both ways
 * - Synced device-priority conflict resolution (`.xnote/sync-devices.json`) with Newest-Wins tie-breaker
 * - Per-file sync rules ([FileSyncRule]) and fast single-file sync ([syncSingleFile])
 * - Priority syncing of just-closed notes ahead of the full tree walk
 * - `suppressDeletes` guard if either side looks unexpectedly empty while baseline is non-empty
 * - Open-document skip via pluggable [isDocumentOpen] hook
 * - PDF background export busy/lock guard via [isPdfBusy] / [withPdfLock]
 * - 3-way page-level `.xnote` merge via [XnoteBundle] (preserving `anchors.json`) with conflict-copy fallback
 * - Key-by-key JSON sidecar merge via [SidecarMerge] (never corrupting binary `.xtemplate` ZIPs)
 */
class SyncEngine(
    private val localStore: SyncLocalStore,
    private val storage: CloudStorage,
    private val remoteRootId: String,
    private val tmpDir: File,
    private val deviceName: String,
    private val up: Boolean = true,
    private val down: Boolean = true,
    private val includeTrash: Boolean = false,
    private val syncFolders: Boolean = true,
    private val trigger: String = "manual",
    private val ruleFor: ((String) -> FileSyncRule)? = null,
    private val isMeteredNetwork: Boolean = false,
    private val deviceId: String = "",
    private val devicePriority: Int = 0,
    private val devicePriorityUpdatedAt: Long = 0L,
    private val keepConflictCopyOnPriorityOverride: Boolean = true,
    private val onDeviceRegistrySynced: ((SyncDeviceRegistry.Snapshot) -> Unit)? = null,
    private val isDocumentOpen: (String) -> Boolean = OpenNotes::isOpen,
    private val isPdfBusy: (String) -> Boolean = { false },
    private val withPdfLock: (String, () -> Unit) -> Unit = { _, block -> block() },
    private val onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    private val log: (String) -> Unit = {},
    private val takePriority: () -> String? = { null },
    private val checkpoint: () -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
) {
    data class ConflictNote(val path: String, val message: String)

    data class Summary(
        var uploaded: Int = 0,
        var downloaded: Int = 0,
        var conflicts: Int = 0,
        var deleted: Int = 0,
        var skipped: Int = 0,
        /** True whenever any local file or folder was created, updated, or deleted during this run. */
        var localMutated: Boolean = false,
        val errors: MutableList<String> = mutableListOf(),
        val conflictNotes: MutableList<ConflictNote> = mutableListOf(),
    )

    private class RemoteTree {
        val files = HashMap<String, CloudStorage.RemoteFile>()
        val folders = HashMap<String, String>()
        val foreign = HashSet<String>()
    }

    private val knownFolders = HashMap<String, String>()
    private val trashedRemote = HashSet<String>()
    private val handled = HashSet<String>()
    val localUris = HashMap<String, String>()
    private val records = LinkedHashMap<String, SyncConflict.Record>()

    private var deviceRegistry = SyncDeviceRegistry.Snapshot()
    private var deviceRegistryDirty = false
    private var remoteRegistryFile: CloudStorage.RemoteFile? = null
    private var localRegistryExists = false

    fun sync(state: SyncState): Summary {
        val summary = Summary()
        tmpDir.mkdirs()
        tmpDir.listFiles()?.forEach { it.delete() }

        loadAndMergeDeviceRegistry(localEntry = localStore.entryAt(SyncDeviceRegistry.REGISTRY_PATH), remoteFile = null)
        handled.add(SyncDeviceRegistry.REGISTRY_PATH)

        syncPriority(state, summary)

        var phase = clock()
        val localTree = localStore.listTree(recover = true, includeTrash = includeTrash)
        val local = localTree.files.associateBy { it.relativePath }
        localTree.files.associateTo(localUris) { it.relativePath to it.documentUri }
        log("Listed ${local.size} local files in ${secondsSince(phase)}")

        phase = clock()
        val remoteTree = RemoteTree()
        walkRemote(remoteRootId, "", remoteTree, HashSet())
        knownFolders.putAll(remoteTree.folders)
        val remote = matchCase(remoteTree.files, local.keys)
        log("Listed ${remote.size} cloud files across ${remoteTree.folders.size + 1} folders in ${secondsSince(phase)}")

        // Refresh device registry if remoteTree found a registry file we hadn't loaded yet.
        val discoveredRemoteReg = remote[SyncDeviceRegistry.REGISTRY_PATH]
        if (discoveredRemoteReg != null && remoteRegistryFile?.id != discoveredRemoteReg.id) {
            loadAndMergeDeviceRegistry(local[SyncDeviceRegistry.REGISTRY_PATH], discoveredRemoteReg)
        }

        phase = clock()
        val hadBaseline = state.filePaths().any { LocalNoteStore.syncsFile(it, includeTrash) }
        val suppressDeletes = hadBaseline && (local.isEmpty() || remote.isEmpty())
        if (suppressDeletes) {
            log("Delete protection active (one side appears empty while baseline is non-empty)")
        }

        val allPaths = LinkedHashSet<String>().apply {
            addAll(local.keys)
            addAll(remote.keys)
            addAll(state.filePaths())
        }
        val total = allPaths.count { !LocalNoteStore.isHiddenPath(it) }
        var done = 0
        for (path in allPaths) {
            syncPriority(state, summary)
            if (path !in handled) {
                try {
                    reconcile(path, local[path], remote[path], state, summary, suppressDeletes, applyTriggerFilters = true)
                } catch (e: Exception) {
                    summary.errors.add("$path: ${e.message}")
                    log("Error $path: ${e.message}")
                }
            }
            if (!LocalNoteStore.isHiddenPath(path)) onProgress(++done, total)
        }
        log("Reconciled files in ${secondsSince(phase)}")

        saveRecords(summary)
        flushDeviceRegistry(state, summary)

        if (syncFolders) {
            phase = clock()
            reconcileFolders(localTree.folders, remoteTree, state, summary, suppressDeletes)
            log("Reconciled folders in ${secondsSince(phase)}")
        }
        return summary
    }

    /**
     * Fast single-file sync for one specific [relativePath] (used by per-file "Sync now" and
     * delayed per-file note-close sync). Avoids walking the entire local/remote tree.
     */
    fun syncSingleFile(relativePath: String, state: SyncState): Summary {
        val summary = Summary()
        tmpDir.mkdirs()
        tmpDir.listFiles()?.forEach { it.delete() }

        val path = LocalNoteStore.nfc(relativePath)
        if (!LocalNoteStore.syncsFile(path, includeTrash)) {
            summary.skipped++
            return summary
        }

        loadAndMergeDeviceRegistry(localEntry = localStore.entryAt(SyncDeviceRegistry.REGISTRY_PATH), remoteFile = null)
        handled.add(SyncDeviceRegistry.REGISTRY_PATH)

        onProgress(0, 1)
        try {
            val loc = localStore.entryAt(path)
            if (loc != null) localUris[path] = loc.documentUri
            val name = path.substringAfterLast('/')
            val rem = findRemoteFileInParent(path, name)
            reconcile(
                path = path,
                loc = loc,
                rem = rem,
                state = state,
                summary = summary,
                suppressDeletes = true,
                applyTriggerFilters = (trigger != "file manual"),
            )
            handled.add(path)
        } catch (e: Exception) {
            summary.errors.add("$path: ${e.message}")
            log("Error $path: ${e.message}")
        }
        onProgress(1, 1)

        saveRecords(summary)
        flushDeviceRegistry(state, summary)
        checkpoint()
        return summary
    }

    private fun syncPriority(state: SyncState, summary: Summary) {
        while (true) {
            val path = takePriority()?.let(LocalNoteStore::nfc) ?: return
            val started = clock()
            try {
                val loc = localStore.entryAt(path) ?: continue
                val name = path.substringAfterLast('/')
                val rem = findRemoteFileInParent(path, name)
                reconcile(path, loc, rem, state, summary, suppressDeletes = true, applyTriggerFilters = false)
                handled.add(path)
                localUris[path] = loc.documentUri
                log("Priority-synced $path in ${secondsSince(started)}")
                checkpoint()
            } catch (e: Exception) {
                summary.errors.add("$path: ${e.message}")
                log("Error $path: ${e.message}")
            }
        }
    }

    private fun findRemoteFileInParent(path: String, name: String): CloudStorage.RemoteFile? {
        val parentId = findExistingRemoteParent(path) ?: return null
        val targetNfc = LocalNoteStore.nfc(name)
        val matches = storage.list(parentId).files.filter { LocalNoteStore.nfc(it.name).equals(targetNfc, ignoreCase = true) }
        return pickNewestRemote(matches)
    }

    private fun findExistingRemoteParent(path: String): String? {
        val folders = path.split("/").dropLast(1)
        if (folders.isEmpty()) return remoteRootId
        val key = folders.joinToString("/")
        knownFolders[key]?.let { return it }
        var cur = remoteRootId
        val prefix = StringBuilder()
        for (seg in folders) {
            val match = storage.list(cur).folders.firstOrNull {
                LocalNoteStore.nfc(it.name).equals(LocalNoteStore.nfc(seg), ignoreCase = true)
            } ?: return null
            if (prefix.isNotEmpty()) prefix.append('/')
            prefix.append(seg)
            cur = match.id
            knownFolders[prefix.toString()] = cur
        }
        return cur
    }

    private fun loadAndMergeDeviceRegistry(
        localEntry: LocalNoteStore.LocalEntry?,
        remoteFile: CloudStorage.RemoteFile?,
    ) {
        val localSnap = localEntry?.let { loc ->
            localRegistryExists = true
            localUris[SyncDeviceRegistry.REGISTRY_PATH] = loc.documentUri
            Temps(tmpDir).use { t ->
                val f = t.file()
                if (localStore.copyTo(loc.documentUri, f)) SyncDeviceRegistry.fromJson(f.readText(Charsets.UTF_8))
                else SyncDeviceRegistry.Snapshot()
            }
        } ?: SyncDeviceRegistry.Snapshot()

        val rem = remoteFile ?: runCatching {
            findRemoteFileInParent(SyncDeviceRegistry.REGISTRY_PATH, SyncDeviceRegistry.REGISTRY_PATH.substringAfterLast('/'))
        }.getOrNull()
        remoteRegistryFile = rem

        val remoteSnap = rem?.let { r ->
            Temps(tmpDir).use { t ->
                val f = t.file()
                runCatching {
                    storage.download(r, f)
                    SyncDeviceRegistry.fromJson(f.readText(Charsets.UTF_8))
                }.getOrDefault(SyncDeviceRegistry.Snapshot())
            }
        } ?: SyncDeviceRegistry.Snapshot()

        val merged = SyncDeviceRegistry.merge(SyncDeviceRegistry.merge(deviceRegistry, localSnap), remoteSnap)
        val withSelf = if (deviceId.isNotBlank()) {
            SyncDeviceRegistry.withLocalDevice(
                snapshot = merged,
                deviceId = deviceId,
                name = deviceName,
                priority = devicePriority,
                priorityUpdatedAt = devicePriorityUpdatedAt,
                nowMs = clock(),
            )
        } else {
            merged
        }
        deviceRegistry = withSelf

        val selfRemote = remoteSnap.devices[deviceId]
        val selfFinal = withSelf.devices[deviceId]
        val selfChangedRemote = deviceId.isNotBlank() && (
            selfRemote == null ||
                selfRemote.priority != selfFinal?.priority ||
                selfRemote.priorityUpdatedAt != selfFinal.priorityUpdatedAt ||
                selfRemote.name != selfFinal.name
            )
        if (withSelf != localSnap || merged != remoteSnap || selfChangedRemote) {
            deviceRegistryDirty = true
        }
        onDeviceRegistrySynced?.invoke(withSelf)
    }

    private fun flushDeviceRegistry(state: SyncState, summary: Summary) {
        if (!deviceRegistryDirty) return
        if (deviceRegistry.devices.isEmpty() && deviceRegistry.writers.isEmpty()) return
        try {
            Temps(tmpDir).use { t ->
                val payload = SyncDeviceRegistry.toJson(deviceRegistry)
                val out = t.file().apply { writeText(payload, Charsets.UTF_8) }
                val hash = sha256(out)
                var sentId = remoteRegistryFile?.id.orEmpty()
                var sentMod = remoteRegistryFile?.lastModified ?: 0L
                if (up) {
                    val parentId = remoteParent(SyncDeviceRegistry.REGISTRY_PATH)
                    val replacing = remoteRegistryFile
                    val sent = runCatching {
                        storage.upload(
                            parentId = parentId,
                            name = SyncDeviceRegistry.REGISTRY_PATH.substringAfterLast('/'),
                            file = out,
                            lastModified = clock(),
                            replacing = replacing,
                            onlyIfNew = replacing == null,
                        )
                    }.getOrElse {
                        // Remote registry may have been updated concurrently; re-merge once cleanly.
                        val freshRem = findRemoteFileInParent(
                            SyncDeviceRegistry.REGISTRY_PATH,
                            SyncDeviceRegistry.REGISTRY_PATH.substringAfterLast('/'),
                        )
                        val freshRemoteSnap = freshRem?.let { r ->
                            val rf = t.file()
                            runCatching {
                                storage.download(r, rf)
                                SyncDeviceRegistry.fromJson(rf.readText(Charsets.UTF_8))
                            }.getOrNull()
                        }
                        if (freshRemoteSnap != null) {
                            deviceRegistry = SyncDeviceRegistry.merge(deviceRegistry, freshRemoteSnap)
                            out.writeText(SyncDeviceRegistry.toJson(deviceRegistry), Charsets.UTF_8)
                            onDeviceRegistrySynced?.invoke(deviceRegistry)
                        }
                        storage.upload(
                            parentId = parentId,
                            name = SyncDeviceRegistry.REGISTRY_PATH.substringAfterLast('/'),
                            file = out,
                            lastModified = clock(),
                            replacing = freshRem,
                            onlyIfNew = freshRem == null,
                        ).also {
                            freshRem?.let { old -> runCatching { storage.trashFile(old.id) } }
                        }
                    }
                    replacing?.let { old -> runCatching { storage.trashFile(old.id) } }
                    sentId = sent.id
                    sentMod = sent.lastModified
                }
                if (down || up || !localRegistryExists) {
                    val uri = localStore.writeNote(SyncDeviceRegistry.REGISTRY_PATH, out)
                    localUris[SyncDeviceRegistry.REGISTRY_PATH] = uri
                    val localMod = localStore.modifiedOf(uri)
                    if (sentId.isNotEmpty()) {
                        state.put(
                            SyncDeviceRegistry.REGISTRY_PATH,
                            SyncState.Entry(
                                remoteUuid = sentId,
                                remoteLastModified = sentMod,
                                localModified = localMod,
                                size = out.length(),
                                localHash = hash,
                            ),
                        )
                    }
                }
            }
            deviceRegistryDirty = false
        } catch (e: Exception) {
            log("Error ${SyncDeviceRegistry.REGISTRY_PATH}: ${e.message}")
        }
    }

    private fun recordLocalWriteInRegistry(path: String) {
        if (deviceId.isBlank() || LocalNoteStore.isHiddenPath(path)) return
        val effPriority = SyncDeviceRegistry.effectivePriorityOf(deviceRegistry, deviceId, devicePriority)
        deviceRegistry = SyncDeviceRegistry.withFileWriter(
            snapshot = deviceRegistry,
            relativePath = path,
            deviceId = deviceId,
            priority = effPriority,
            writtenAt = clock(),
        )
        deviceRegistryDirty = true
    }

    private fun reconcileFolders(
        localFolders: Set<String>,
        remote: RemoteTree,
        state: SyncState,
        summary: Summary,
        suppressDeletes: Boolean,
    ) {
        val local = localFolders.associateBy { it.lowercase() }
        val remoteByKey = remote.folders.keys.associateBy { it.lowercase() }
        val baseline = state.folderPaths()
        val trashedFolders = HashSet<String>()
        fun under(path: String, key: String) = path.lowercase().let { it == key || it.startsWith("$key/") }

        val keys = (local.keys + remoteByKey.keys + baseline).sortedByDescending { it.count { c -> c == '/' } }
        for (key in keys) {
            val loc = local[key]
            val rem = remoteByKey[key]
            try {
                when {
                    loc != null && rem != null -> state.putFolder(key, remote.folders.getValue(rem))
                    loc != null -> when {
                        key !in baseline -> if (up) {
                            state.putFolder(key, storage.ensureFolderPath(remoteRootId, loc.split("/")))
                        } else {
                            summary.skipped++
                        }
                        suppressDeletes -> summary.skipped++
                        down && localStore.deleteDirIfEmpty(loc) -> {
                            state.removeFolder(key)
                            summary.deleted++
                            summary.localMutated = true
                        }
                        up -> state.putFolder(key, storage.ensureFolderPath(remoteRootId, loc.split("/")))
                        else -> summary.skipped++
                    }
                    rem != null -> {
                        val emptied = remote.files.keys.none { under(it, key) && it !in trashedRemote } &&
                            remote.foreign.none { under(it, key) } &&
                            remote.folders.keys.none {
                                under(it, key) && it.lowercase() != key && it.lowercase() !in trashedFolders
                            }
                        when {
                            key !in baseline -> if (down && localStore.ensureDir(rem)) {
                                state.putFolder(key, remote.folders.getValue(rem))
                                summary.localMutated = true
                            } else {
                                summary.skipped++
                            }
                            suppressDeletes -> summary.skipped++
                            up && emptied -> {
                                storage.trashFolder(remote.folders.getValue(rem))
                                trashedFolders.add(key)
                                state.removeFolder(key)
                                summary.deleted++
                            }
                            down && localStore.ensureDir(rem) -> {
                                state.putFolder(key, remote.folders.getValue(rem))
                                summary.localMutated = true
                            }
                            else -> summary.skipped++
                        }
                    }
                    else -> state.removeFolder(key)
                }
            } catch (e: Exception) {
                summary.errors.add("${loc ?: rem ?: key}/: ${e.message}")
                log("Error ${loc ?: rem ?: key}/: ${e.message}")
            }
        }
    }

    private fun reconcile(
        path: String,
        loc: LocalNoteStore.LocalEntry?,
        rem: CloudStorage.RemoteFile?,
        state: SyncState,
        summary: Summary,
        suppressDeletes: Boolean,
        applyTriggerFilters: Boolean,
    ) {
        if (!LocalNoteStore.syncsFile(path, includeTrash)) return
        if (loc == null || DocumentKind.ofName(path) != DocumentKind.PDF) {
            reconcileFile(path, loc, rem, state, summary, suppressDeletes, applyTriggerFilters)
            return
        }
        if (isPdfBusy(loc.documentUri)) {
            log("Skipped $path: PDF pages are still being exported")
            summary.skipped++
            return
        }
        withPdfLock(loc.documentUri) {
            reconcileFile(path, loc, rem, state, summary, suppressDeletes, applyTriggerFilters)
        }
    }

    private fun reconcileFile(
        path: String,
        loc: LocalNoteStore.LocalEntry?,
        rem: CloudStorage.RemoteFile?,
        state: SyncState,
        summary: Summary,
        suppressDeletes: Boolean,
        applyTriggerFilters: Boolean,
    ) {
        val isUserDoc = !LocalNoteStore.isHiddenPath(path)
        val rule = if (isUserDoc) ruleFor?.invoke(path) else null
        val fileUp = rule?.direction?.allowsUpload ?: up
        val fileDown = rule?.direction?.allowsDownload ?: down

        if (isUserDoc && rule != null) {
            if (rule.direction == SyncDirection.OFF) {
                summary.skipped++
                return
            }
            if (applyTriggerFilters) {
                if (rule.wifiOnly && isMeteredNetwork) {
                    log("Skipped $path: Wi-Fi only rule")
                    summary.skipped++
                    return
                }
                if (trigger == "app open" && !rule.syncOnAppOpen) {
                    summary.skipped++
                    return
                }
                if (trigger == "app close" && !rule.syncOnAppClose) {
                    summary.skipped++
                    return
                }
                if (trigger == "automatic") {
                    if (rule.intervalMinutes <= 0) {
                        summary.skipped++
                        return
                    }
                    val lastPeriodic = state.get(path)?.lastPeriodicSyncMs ?: 0L
                    val minGapMs = (rule.intervalMinutes * 60_000L - 30_000L).coerceAtLeast(0L)
                    if (lastPeriodic > 0L && (clock() - lastPeriodic) < minGapMs) {
                        summary.skipped++
                        return
                    }
                }
            }
        }

        var st = state.get(path)
        // Guard against Android SAF/FUSE/SD lastModified timestamp drift: if local bytes or
        // .xnote fingerprints still match the baseline, normalize mtime instead of falsely
        // treating the outdated local file as edited!
        if (loc != null && st != null && loc.modified != st.localModified) {
            if (verifyUnchangedFromBaseline(path, loc, st, state)) {
                st = state.get(path)
                log("Verified unchanged content despite timestamp drift for $path")
            }
        }

        val writesLocally = loc != null && if (rem == null) {
            st != null && loc.modified == st.localModified
        } else {
            st == null || remoteChanged(rem, st)
        }
        if (writesLocally && isDocumentOpen(loc!!.documentUri)) {
            log("Skipped $path: currently open in editor")
            summary.skipped++
            return
        }

        when (decide(loc, rem, st, isNote(path), suppressDeletes, fileUp, fileDown)) {
            Action.COMPARE -> {
                val identical = matchesRemote(path, loc!!, rem!!, state) ?: return
                if (identical) summary.skipped++ else resolveConflict(path, loc, rem, state, summary, fileUp, fileDown)
            }
            Action.UPLOAD -> doUpload(path, loc!!, rem, state, summary)
            Action.UPLOAD_KEPT_EDIT -> {
                doUpload(path, loc!!, null, state, summary)
                if (!LocalNoteStore.isTrashPath(path)) {
                    note(summary, path, "deleted on another device, but edited here — kept local copy")
                }
            }
            Action.DOWNLOAD -> doDownload(path, loc, rem!!, state, summary)
            Action.DOWNLOAD_KEPT_EDIT -> {
                doDownload(path, null, rem!!, state, summary)
                if (!LocalNoteStore.isTrashPath(path)) {
                    note(summary, path, "deleted locally, but edited on another device — restored remote copy")
                }
            }
            Action.BACKFILL -> backfillFingerprintsAndHash(path, loc!!, st!!, state)
            Action.DELETE_LOCAL -> {
                if (localStore.deleteLocal(path)) {
                    state.remove(path)
                    localUris.remove(path)
                    deviceRegistry = SyncDeviceRegistry.withoutFileWriter(deviceRegistry, path)
                    summary.deleted++
                    summary.localMutated = true
                    log("Deleted locally $path")
                } else {
                    summary.skipped++
                }
            }
            Action.TRASH_REMOTE -> {
                storage.trashFile(rem!!.id)
                trashedRemote.add(path)
                state.remove(path)
                deviceRegistry = SyncDeviceRegistry.withoutFileWriter(deviceRegistry, path)
                deviceRegistryDirty = true
                summary.deleted++
                log("Trashed in cloud $path")
            }
            Action.FORGET -> state.remove(path)
            Action.SKIP -> summary.skipped++
            Action.NONE -> Unit
        }

        if (trigger == "automatic" && isUserDoc) {
            state.get(path)?.let { cur ->
                state.put(path, cur.copy(lastPeriodicSyncMs = clock()))
            }
        }
    }

    /**
     * Checks whether [loc] is byte-identical (via [SyncState.Entry.localHash]) or structurally
     * identical (for legacy `.xnote` baselines lacking `localHash`) to [st]. When unchanged,
     * updates [st] in [state] with the new `localModified` and backfilled `localHash`.
     */
    private fun verifyUnchangedFromBaseline(
        path: String,
        loc: LocalNoteStore.LocalEntry,
        st: SyncState.Entry,
        state: SyncState,
    ): Boolean {
        val expectedHash = st.localHash
        if (!expectedHash.isNullOrEmpty()) {
            val actualHash = localContentHash(loc) ?: return false
            if (actualHash.equals(expectedHash, ignoreCase = true)) {
                state.put(path, st.copy(localModified = loc.modified, size = loc.size))
                return true
            }
            return false
        }
        // Legacy baseline upgrade path: before localHash existed, check .xnote page+doc fingerprints.
        if (isNote(path) && st.pages != null && st.doc != null) {
            val fp = localStore.fingerprintsOf(loc.documentUri) ?: return false
            if (fp.pages == st.pages && fp.doc == st.doc) {
                val actualHash = localContentHash(loc)
                state.put(path, st.copy(localModified = loc.modified, size = loc.size, localHash = actualHash))
                return true
            }
        }
        return false
    }

    private fun localContentHash(loc: LocalNoteStore.LocalEntry): String? = Temps(tmpDir).use { t ->
        val f = t.file()
        if (!localStore.copyTo(loc.documentUri, f)) return null
        sha256(f)
    }

    private fun matchesRemote(
        path: String,
        loc: LocalNoteStore.LocalEntry,
        rem: CloudStorage.RemoteFile,
        state: SyncState,
    ): Boolean? = Temps(tmpDir).use { t ->
        val file = t.file()
        if (!localStore.copyTo(loc.documentUri, file)) return null
        val remoteHash = rem.hash
        val same = if (remoteHash != null) {
            remoteHash.equals(storage.hash(file), ignoreCase = true)
        } else {
            val remoteTmp = t.file().also { storage.download(rem, it) }
            sameContent(file, remoteTmp)
        }
        if (same) {
            state.put(
                path,
                withFingerprintsAndHash(
                    path,
                    file,
                    SyncState.Entry(rem.id, rem.lastModified, loc.modified, loc.size),
                ),
            )
        }
        same
    }

    private fun resolveConflict(
        path: String,
        loc: LocalNoteStore.LocalEntry,
        rem: CloudStorage.RemoteFile,
        state: SyncState,
        summary: Summary,
        fileUp: Boolean,
        fileDown: Boolean,
    ) {
        when {
            fileUp && fileDown && LocalNoteStore.isSidecarJson(path) -> doSidecarMerge(path, loc, rem, state, summary)
            fileUp && fileDown -> doConflict(path, loc, rem, state, summary)
            fileUp -> doUpload(path, loc, rem, state, summary)
            fileDown -> doDownload(path, loc, rem, state, summary)
            else -> summary.skipped++
        }
    }

    private fun note(summary: Summary, path: String, message: String) {
        summary.conflicts++
        summary.conflictNotes.add(ConflictNote(path, message))
        log("Conflict $path: $message")
    }

    private fun doUpload(
        path: String,
        loc: LocalNoteStore.LocalEntry,
        old: CloudStorage.RemoteFile?,
        state: SyncState,
        summary: Summary,
    ) = Temps(tmpDir).use { t ->
        val file = localCopy(loc, t)
        val sent = storage.upload(
            parentId = remoteParent(path),
            name = path.substringAfterLast('/'),
            file = file,
            lastModified = loc.modified,
            replacing = old,
            onlyIfNew = old == null,
        )
        old?.let { runCatching { storage.trashFile(it.id) } }
        state.put(
            path,
            withFingerprintsAndHash(
                path,
                file,
                SyncState.Entry(sent.id, sent.lastModified, loc.modified, loc.size),
            ),
        )
        recordLocalWriteInRegistry(path)
        summary.uploaded++
        log("Uploaded $path")
    }

    private fun doDownload(
        path: String,
        loc: LocalNoteStore.LocalEntry?,
        rem: CloudStorage.RemoteFile,
        state: SyncState,
        summary: Summary,
    ) = Temps(tmpDir).use { t ->
        val file = t.file()
        storage.download(rem, file)
        if (loc != null && !stillAsListed(path, loc, summary)) return@use
        val uri = localStore.writeNote(path, file)
        localUris[path] = uri
        val localMod = localStore.modifiedOf(uri)
        state.put(
            path,
            withFingerprintsAndHash(
                path,
                file,
                SyncState.Entry(rem.id, rem.lastModified, localMod, file.length()),
            ),
        )
        summary.downloaded++
        summary.localMutated = true
        log("Downloaded $path")
    }

    private fun doConflict(
        path: String,
        loc: LocalNoteStore.LocalEntry,
        rem: CloudStorage.RemoteFile,
        state: SyncState,
        summary: Summary,
    ) = Temps(tmpDir).use { t ->
        val remoteFile = t.file()
        storage.download(rem, remoteFile)
        val copyPath = SyncConflict.copyPath(path) { it in records || localStore.entryAt(it) != null }
        val copyName = copyPath.substringAfterLast('/')
        val name = path.substringAfterLast('/')
        val localFile = localCopy(loc, t)
        val mergedFile = t.file()
        val base = state.get(path)

        // Defense-in-depth baseline fast-forward for .xnote bundles (e.g. ZIP re-compressed without edits):
        if (base != null && isNote(path) && base.pages != null && base.doc != null) {
            val lf = runCatching { XnoteBundle.fingerprintsOf(localFile) }.getOrNull()
            val rf = runCatching { XnoteBundle.fingerprintsOf(remoteFile) }.getOrNull()
            if (lf != null && rf != null) {
                val localMatchesBase = lf.pages == base.pages && lf.doc == base.doc
                val remoteMatchesBase = rf.pages == base.pages && rf.doc == base.doc
                if (localMatchesBase && !remoteMatchesBase) {
                    if (!stillAsListed(path, loc, summary)) return@use
                    val uri = localStore.writeNote(path, remoteFile)
                    localUris[path] = uri
                    val localMod = localStore.modifiedOf(uri)
                    state.put(
                        path,
                        SyncState.Entry(
                            remoteUuid = rem.id,
                            remoteLastModified = rem.lastModified,
                            localModified = localMod,
                            size = remoteFile.length(),
                            pages = rf.pages,
                            doc = rf.doc,
                            localHash = sha256(remoteFile),
                        ),
                    )
                    summary.downloaded++
                    summary.localMutated = true
                    log("Fast-forwarded remote update for $path (local unchanged from baseline)")
                    return@use
                }
                if (remoteMatchesBase && !localMatchesBase) {
                    val sent = storage.upload(remoteParent(path), name, localFile, loc.modified, replacing = rem)
                    runCatching { storage.trashFile(rem.id) }
                    state.put(
                        path,
                        SyncState.Entry(
                            remoteUuid = sent.id,
                            remoteLastModified = sent.lastModified,
                            localModified = loc.modified,
                            size = loc.size,
                            pages = lf.pages,
                            doc = lf.doc,
                            localHash = sha256(localFile),
                        ),
                    )
                    recordLocalWriteInRegistry(path)
                    summary.uploaded++
                    log("Fast-forwarded local update for $path (remote unchanged from baseline)")
                    return@use
                }
            }
        }

        val effectiveLocalPriority = SyncDeviceRegistry.effectivePriorityOf(deviceRegistry, deviceId, devicePriority)
        val remoteWriter = deviceRegistry.writers[path]
        val effectiveRemotePriority = SyncDeviceRegistry.effectivePriorityOf(
            deviceRegistry,
            remoteWriter?.deviceId,
            remoteWriter?.priority ?: 0,
        )
        val winner = SyncDeviceRegistry.decideConflictWinner(
            localPriority = effectiveLocalPriority,
            remotePriority = effectiveRemotePriority,
            localModifiedMs = loc.modified,
            remoteModifiedMs = rem.lastModified,
        )
        val preferRemote = (winner == ConflictWinner.REMOTE)

        val outcome = when {
            base == null -> XnoteBundle.Refused(Reason.BOTH_NEW)
            !isNote(path) -> XnoteBundle.Refused(Reason.NOT_A_NOTE)
            base.pages == null || base.doc == null -> XnoteBundle.Refused(Reason.NO_BASELINE)
            isDocumentOpen(loc.documentUri) -> XnoteBundle.Refused(Reason.OPEN)
            else -> runCatching {
                XnoteBundle.merge(base.pages, base.doc, localFile, remoteFile, mergedFile, preferRemote = preferRemote)
            }.getOrElse { XnoteBundle.Refused(Reason.UNREADABLE) }
        }
        val refused = when {
            outcome is XnoteBundle.Refused -> outcome.reason
            isDocumentOpen(loc.documentUri) -> Reason.OPEN
            localStore.modifiedOf(loc.documentUri) != loc.modified -> Reason.SAVED_DURING
            else -> null
        }

        if (refused == Reason.OPEN || refused == Reason.SAVED_DURING) {
            log("Skipped $path: opened or modified locally during conflict resolution")
            summary.skipped++
            return@use
        }

        if (refused != null) {
            val what = when (refused) {
                Reason.BOTH_NEW -> "created on two devices with different content"
                Reason.NOT_A_NOTE -> "edited on two devices"
                else -> "edited on two devices and could not merge (${refused.why.format("this device")})"
            }
            if (preferRemote) {
                if (!stillAsListed(path, loc, summary)) return@use
                if (keepConflictCopyOnPriorityOverride) {
                    localStore.writeNote(copyPath, localFile)
                    records[copyPath] = SyncConflict.Record(path, clock(), deviceName, refused, localKept = false)
                }
                val uri = localStore.writeNote(path, remoteFile)
                localUris[path] = uri
                val localMod = localStore.modifiedOf(uri)
                state.put(
                    path,
                    withFingerprintsAndHash(
                        path,
                        remoteFile,
                        SyncState.Entry(rem.id, rem.lastModified, localMod, remoteFile.length()),
                    ),
                )
                summary.downloaded++
                summary.localMutated = true
                val detail = if (keepConflictCopyOnPriorityOverride) {
                    "$what; kept cloud version and saved local copy as \"$copyName\""
                } else {
                    "$what; replaced local copy with higher-priority/newer cloud version"
                }
                note(summary, path, detail)
                return@use
            } else {
                if (keepConflictCopyOnPriorityOverride) {
                    localStore.writeNote(copyPath, remoteFile)
                    summary.localMutated = true
                    records[copyPath] = SyncConflict.Record(path, clock(), deviceName, refused, localKept = true)
                }
                val sent = storage.upload(remoteParent(path), name, localFile, loc.modified, replacing = rem)
                runCatching { storage.trashFile(rem.id) }
                state.put(
                    path,
                    withFingerprintsAndHash(
                        path,
                        localFile,
                        SyncState.Entry(sent.id, sent.lastModified, loc.modified, loc.size),
                    ),
                )
                recordLocalWriteInRegistry(path)
                summary.uploaded++
                val detail = if (keepConflictCopyOnPriorityOverride) {
                    "$what; kept local version and saved remote copy as \"$copyName\""
                } else {
                    "$what; replaced cloud copy with higher-priority/newer local version"
                }
                note(summary, path, detail)
                return@use
            }
        }

        val merged = outcome as XnoteBundle.Merged
        val clashed = merged.clashedPages
        if (clashed.isNotEmpty() && keepConflictCopyOnPriorityOverride) {
            localStore.writeNote(copyPath, if (preferRemote) localFile else remoteFile)
            summary.localMutated = true
        }
        val sent = storage.upload(remoteParent(path), name, mergedFile, clock(), replacing = rem)
        runCatching { storage.trashFile(rem.id) }
        if (!stillAsListed(path, loc, summary)) return@use
        val uri = localStore.writeNote(path, mergedFile)
        localUris[path] = uri
        val localMod = localStore.modifiedOf(uri)
        val f = merged.fingerprints
        state.put(
            path,
            SyncState.Entry(
                remoteUuid = sent.id,
                remoteLastModified = sent.lastModified,
                localModified = localMod,
                size = mergedFile.length(),
                pages = f.pages,
                doc = f.doc,
                localHash = sha256(mergedFile),
            ),
        )
        recordLocalWriteInRegistry(path)
        summary.localMutated = true
        if (clashed.isEmpty()) {
            summary.uploaded++
            summary.downloaded++
            log("Merged $path across non-overlapping pages")
            return@use
        }
        if (keepConflictCopyOnPriorityOverride) {
            records[copyPath] = SyncConflict.Record(path, clock(), deviceName, Reason.SAME_PAGES, clashed, localKept = !preferRemote)
        }
        val pagesLabel = if (clashed.size == 1) "page ${clashed[0]}" else "pages ${clashed.joinToString(", ")}"
        val detail = if (keepConflictCopyOnPriorityOverride) {
            val backupSide = if (preferRemote) "local" else "remote"
            "merged non-overlapping pages; $pagesLabel clashed so $backupSide copy saved as \"$copyName\""
        } else {
            "merged non-overlapping pages; $pagesLabel clashed and kept higher-priority version"
        }
        note(summary, path, detail)
    }

    private fun saveRecords(summary: Summary) {
        if (records.isEmpty()) return
        try {
            Temps(tmpDir).use { t ->
                val existing = localUris[SyncConflict.RECORDS_PATH]?.let { uri ->
                    t.file().takeIf { localStore.copyTo(uri, it) }?.readText(Charsets.UTF_8)
                }
                val out = t.file().apply { writeText(SyncConflict.withRecords(existing, records), Charsets.UTF_8) }
                val uri = localStore.writeNote(SyncConflict.RECORDS_PATH, out)
                localUris[SyncConflict.RECORDS_PATH] = uri
                summary.localMutated = true
            }
        } catch (e: Exception) {
            log("Error ${SyncConflict.RECORDS_PATH}: ${e.message}")
        }
        records.clear()
    }

    private fun doSidecarMerge(
        path: String,
        loc: LocalNoteStore.LocalEntry,
        rem: CloudStorage.RemoteFile,
        state: SyncState,
        summary: Summary,
    ) = Temps(tmpDir).use { t ->
        val remoteFile = t.file().also { storage.download(rem, it) }
        val localFile = localCopy(loc, t)
        val localText = localFile.readText(Charsets.UTF_8)
        val remoteText = remoteFile.readText(Charsets.UTF_8)
        val mergedText = if (path == SyncDeviceRegistry.REGISTRY_PATH) {
            SyncDeviceRegistry.mergeJson(localText, remoteText)
        } else {
            SidecarMerge.merge(localText, remoteText)
        }
        val merged = t.file().apply { writeText(mergedText, Charsets.UTF_8) }
        val sent = storage.upload(
            remoteParent(path),
            path.substringAfterLast('/'),
            merged,
            clock(),
            replacing = rem,
        )
        runCatching { storage.trashFile(rem.id) }
        if (!stillAsListed(path, loc, summary)) return@use
        val uri = localStore.writeNote(path, merged)
        localUris[path] = uri
        state.put(
            path,
            SyncState.Entry(
                remoteUuid = sent.id,
                remoteLastModified = sent.lastModified,
                localModified = localStore.modifiedOf(uri),
                size = merged.length(),
                localHash = sha256(merged),
            ),
        )
        summary.uploaded++
        summary.downloaded++
        summary.localMutated = true
        log("Merged sidecar $path")
    }

    private fun localCopy(loc: LocalNoteStore.LocalEntry, t: Temps): File =
        t.file().also { if (!localStore.copyTo(loc.documentUri, it)) throw IllegalStateException("Cannot read local file") }

    private fun sameContent(a: File, b: File): Boolean {
        if (a.length() != b.length()) return false
        a.inputStream().buffered().use { x ->
            b.inputStream().buffered().use { y ->
                while (true) {
                    val c = x.read()
                    if (c != y.read()) return false
                    if (c < 0) return true
                }
            }
        }
    }

    private class Temps(private val dir: File) : Closeable {
        private val files = ArrayList<File>()
        fun file(): File = File.createTempFile("sync", ".tmp", dir).also { files.add(it) }
        override fun close() = files.forEach { it.delete() }
    }

    private fun isNote(path: String): Boolean = path.endsWith(".xnote", ignoreCase = true)

    private fun withFingerprintsAndHash(path: String, file: File, entry: SyncState.Entry): SyncState.Entry {
        val hash = runCatching { sha256(file) }.getOrNull()
        val withHash = entry.copy(localHash = hash)
        if (!isNote(path)) return withHash
        val f = runCatching { XnoteBundle.fingerprintsOf(file) }.getOrNull() ?: return withHash
        return withHash.copy(pages = f.pages, doc = f.doc)
    }

    private fun backfillFingerprintsAndHash(
        path: String,
        loc: LocalNoteStore.LocalEntry,
        st: SyncState.Entry,
        state: SyncState,
    ) {
        val f = if (isNote(path) && st.pages == null) localStore.fingerprintsOf(loc.documentUri) else null
        val hash = if (st.localHash == null) localContentHash(loc) else st.localHash
        state.put(
            path,
            st.copy(
                pages = f?.pages ?: st.pages,
                doc = f?.doc ?: st.doc,
                localHash = hash,
            ),
        )
    }

    private fun remoteParent(path: String): String {
        val folders = path.split("/").dropLast(1)
        if (folders.isEmpty()) return remoteRootId
        val parent = folders.joinToString("/")
        return knownFolders[parent] ?: storage.ensureFolderPath(remoteRootId, folders).also { knownFolders[parent] = it }
    }

    private fun stillAsListed(path: String, loc: LocalNoteStore.LocalEntry, summary: Summary): Boolean {
        if (!isDocumentOpen(loc.documentUri) && localStore.modifiedOf(loc.documentUri) == loc.modified) return true
        log("Skipped $path: opened or modified locally during sync")
        summary.skipped++
        return false
    }

    private fun walkRemote(folderId: String, prefix: String, out: RemoteTree, visited: HashSet<String>) {
        if (!visited.add(folderId)) return
        val content = storage.list(folderId)
        for (file in content.files) {
            val path = join(prefix, LocalNoteStore.nfc(file.name))
            if (!LocalNoteStore.syncsFile(path, includeTrash)) {
                out.foreign.add(prefix)
                continue
            }
            val existing = out.files[path]
            if (existing == null || isBetterRemoteDuplicate(file, existing)) {
                out.files[path] = file
            }
        }
        for (folder in content.folders) {
            val path = join(prefix, LocalNoteStore.nfc(folder.name))
            if (!LocalNoteStore.syncsDir(path, includeTrash)) {
                out.foreign.add(prefix)
                continue
            }
            out.folders[path] = folder.id
            walkRemote(folder.id, path, out, visited)
        }
    }

    private fun pickNewestRemote(files: List<CloudStorage.RemoteFile>): CloudStorage.RemoteFile? {
        var best: CloudStorage.RemoteFile? = null
        for (f in files) {
            if (best == null || isBetterRemoteDuplicate(f, best)) best = f
        }
        return best
    }

    private fun isBetterRemoteDuplicate(candidate: CloudStorage.RemoteFile, current: CloudStorage.RemoteFile): Boolean {
        if (candidate.lastModified != current.lastModified) return candidate.lastModified > current.lastModified
        val candNfc = candidate.name == LocalNoteStore.nfc(candidate.name)
        val curNfc = current.name == LocalNoteStore.nfc(current.name)
        return candNfc && !curNfc
    }

    private fun join(prefix: String, name: String) = if (prefix.isEmpty()) name else "$prefix/$name"

    private fun secondsSince(ms: Long) = "%.1f s".format(Locale.US, (clock() - ms) / 1000.0)

    internal enum class Action {
        COMPARE, UPLOAD, UPLOAD_KEPT_EDIT, DOWNLOAD, DOWNLOAD_KEPT_EDIT,
        BACKFILL, DELETE_LOCAL, TRASH_REMOTE, FORGET, SKIP, NONE,
    }

    companion object {
        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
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

        /** Resolves a human-friendly device name on Android (device name setting or Build.MODEL). */
        fun localDeviceName(context: Context): String = runCatching {
            Settings.Global.getString(context.applicationContext.contentResolver, Settings.Global.DEVICE_NAME)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL

        /** Creates an Android production [SyncEngine] wired to SAF, [OpenNotes], and [PdfExports]. */
        fun forAndroid(
            context: Context,
            treeUri: String,
            storage: CloudStorage,
            remoteRootId: String,
            up: Boolean = true,
            down: Boolean = true,
            includeTrash: Boolean = false,
            syncFolders: Boolean = true,
            trigger: String = "manual",
            ruleFor: ((String) -> FileSyncRule)? = null,
            isMeteredNetwork: Boolean = false,
            deviceId: String = "",
            devicePriority: Int = 0,
            devicePriorityUpdatedAt: Long = 0L,
            keepConflictCopyOnPriorityOverride: Boolean = true,
            onDeviceRegistrySynced: ((SyncDeviceRegistry.Snapshot) -> Unit)? = null,
            isDocumentOpen: (String) -> Boolean = OpenNotes::isOpen,
            onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
            log: (String) -> Unit = {},
            takePriority: () -> String? = { null },
            checkpoint: () -> Unit = {},
        ): SyncEngine {
            val appCtx = context.applicationContext
            PdfExports.init(appCtx)
            return SyncEngine(
                localStore = SafLocalStore(appCtx, treeUri),
                storage = storage,
                remoteRootId = remoteRootId,
                tmpDir = File(appCtx.cacheDir, "sync").apply { mkdirs() },
                deviceName = localDeviceName(appCtx),
                up = up,
                down = down,
                includeTrash = includeTrash,
                syncFolders = syncFolders,
                trigger = trigger,
                ruleFor = ruleFor,
                isMeteredNetwork = isMeteredNetwork,
                deviceId = deviceId,
                devicePriority = devicePriority,
                devicePriorityUpdatedAt = devicePriorityUpdatedAt,
                keepConflictCopyOnPriorityOverride = keepConflictCopyOnPriorityOverride,
                onDeviceRegistrySynced = onDeviceRegistrySynced,
                isDocumentOpen = isDocumentOpen,
                isPdfBusy = { uri -> PdfExports.isWaiting(uri) },
                withPdfLock = { uri, block -> PdfExports.locked(uri, block) },
                onProgress = onProgress,
                log = log,
                takePriority = takePriority,
                checkpoint = checkpoint,
            )
        }

        fun remoteChanged(rem: CloudStorage.RemoteFile, st: SyncState.Entry): Boolean =
            rem.lastModified != st.remoteLastModified || rem.id != st.remoteUuid

        internal fun decide(
            loc: LocalNoteStore.LocalEntry?,
            rem: CloudStorage.RemoteFile?,
            st: SyncState.Entry?,
            isNote: Boolean,
            suppressDeletes: Boolean,
            up: Boolean,
            down: Boolean,
        ): Action = when {
            loc != null && rem != null -> when {
                st == null -> Action.COMPARE
                else -> {
                    val localChanged = loc.modified != st.localModified
                    val remoteChanged = remoteChanged(rem, st)
                    when {
                        localChanged && !remoteChanged -> if (up) Action.UPLOAD else Action.SKIP
                        remoteChanged && !localChanged -> if (down) Action.DOWNLOAD else Action.SKIP
                        localChanged && remoteChanged -> Action.COMPARE
                        (isNote && st.pages == null) || st.localHash == null -> Action.BACKFILL
                        else -> Action.NONE
                    }
                }
            }
            loc != null -> when {
                st == null -> if (up) Action.UPLOAD else Action.SKIP
                loc.modified != st.localModified -> if (up) Action.UPLOAD_KEPT_EDIT else Action.SKIP
                suppressDeletes -> Action.SKIP
                down -> Action.DELETE_LOCAL
                else -> Action.SKIP
            }
            rem != null -> when {
                st == null -> if (down) Action.DOWNLOAD else Action.SKIP
                remoteChanged(rem, st) -> if (down) Action.DOWNLOAD_KEPT_EDIT else Action.SKIP
                suppressDeletes -> Action.SKIP
                up -> Action.TRASH_REMOTE
                else -> Action.SKIP
            }
            else -> Action.FORGET
        }

        fun <T> matchCase(remote: Map<String, T>, local: Set<String>): Map<String, T> {
            val byLower = local.associateBy { it.lowercase() }
            val out = LinkedHashMap<String, T>()
            for ((path, file) in remote) {
                val spelled = if (path in local) path else byLower[path.lowercase()]?.takeIf { it !in remote } ?: path
                out[spelled] = file
            }
            return out
        }
    }
}
