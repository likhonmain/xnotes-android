package com.xnotes.custom.sync

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.xnotes.core.util.DocumentKind
import com.xnotes.custom.sync.SyncConflict.Reason
import com.xnotes.custom.sync.merge.XnoteBundle
import com.xnotes.platform.PdfExports
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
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
    private val isDocumentOpen: (String) -> Boolean = OpenNotes::isOpen,
    private val isPdfBusy: (String) -> Boolean = { false },
    private val withPdfLock: (String, () -> Unit) -> Unit = { _, block -> block() },
    private val onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    private val log: (String) -> Unit = {},
    private val takePriority: () -> String? = { null },
    private val checkpoint: () -> Unit = {},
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

    fun sync(state: SyncState): Summary {
        val summary = Summary()
        tmpDir.mkdirs()
        tmpDir.listFiles()?.forEach { it.delete() }

        syncPriority(state, summary)

        var phase = System.currentTimeMillis()
        val localTree = localStore.listTree(recover = true, includeTrash = includeTrash)
        val local = localTree.files.associateBy { it.relativePath }
        localTree.files.associateTo(localUris) { it.relativePath to it.documentUri }
        log("Listed ${local.size} local files in ${secondsSince(phase)}")

        phase = System.currentTimeMillis()
        val remoteTree = RemoteTree()
        walkRemote(remoteRootId, "", remoteTree, HashSet())
        knownFolders.putAll(remoteTree.folders)
        val remote = matchCase(remoteTree.files, local.keys)
        log("Listed ${remote.size} cloud files across ${remoteTree.folders.size + 1} folders in ${secondsSince(phase)}")

        phase = System.currentTimeMillis()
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
                    reconcile(path, local[path], remote[path], state, summary, suppressDeletes)
                } catch (e: Exception) {
                    summary.errors.add("$path: ${e.message}")
                    log("Error $path: ${e.message}")
                }
            }
            if (!LocalNoteStore.isHiddenPath(path)) onProgress(++done, total)
        }
        log("Reconciled files in ${secondsSince(phase)}")

        saveRecords(summary)

        phase = System.currentTimeMillis()
        reconcileFolders(localTree.folders, remoteTree, state, summary, suppressDeletes)
        log("Reconciled folders in ${secondsSince(phase)}")
        return summary
    }

    private fun syncPriority(state: SyncState, summary: Summary) {
        while (true) {
            val path = takePriority()?.let(LocalNoteStore::nfc) ?: return
            val started = System.currentTimeMillis()
            try {
                val loc = localStore.entryAt(path) ?: continue
                val name = path.substringAfterLast('/')
                val rem = storage.list(remoteParent(path)).files.firstOrNull { LocalNoteStore.nfc(it.name) == name }
                reconcile(path, loc, rem, state, summary, suppressDeletes = true)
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
    ) {
        if (!LocalNoteStore.syncsFile(path, includeTrash)) return
        if (loc == null || DocumentKind.ofName(path) != DocumentKind.PDF) {
            reconcileFile(path, loc, rem, state, summary, suppressDeletes)
            return
        }
        if (isPdfBusy(loc.documentUri)) {
            log("Skipped $path: PDF pages are still being exported")
            summary.skipped++
            return
        }
        withPdfLock(loc.documentUri) {
            reconcileFile(path, loc, rem, state, summary, suppressDeletes)
        }
    }

    private fun reconcileFile(
        path: String,
        loc: LocalNoteStore.LocalEntry?,
        rem: CloudStorage.RemoteFile?,
        state: SyncState,
        summary: Summary,
        suppressDeletes: Boolean,
    ) {
        val st = state.get(path)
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
        when (decide(loc, rem, st, isNote(path), suppressDeletes, up, down)) {
            Action.COMPARE -> {
                val identical = matchesRemote(path, loc!!, rem!!, state) ?: return
                if (identical) summary.skipped++ else resolveConflict(path, loc, rem, state, summary)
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
            Action.BACKFILL -> backfillFingerprints(path, loc!!, st!!, state)
            Action.DELETE_LOCAL -> {
                if (localStore.deleteLocal(path)) {
                    state.remove(path)
                    localUris.remove(path)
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
                summary.deleted++
                log("Trashed in cloud $path")
            }
            Action.FORGET -> state.remove(path)
            Action.SKIP -> summary.skipped++
            Action.NONE -> Unit
        }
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
            state.put(path, withFingerprints(path, file, SyncState.Entry(rem.id, rem.lastModified, loc.modified, loc.size)))
        }
        same
    }

    private fun resolveConflict(
        path: String,
        loc: LocalNoteStore.LocalEntry,
        rem: CloudStorage.RemoteFile,
        state: SyncState,
        summary: Summary,
    ) {
        when {
            up && down && LocalNoteStore.isSidecarJson(path) -> doSidecarMerge(path, loc, rem, state, summary)
            up && down -> doConflict(path, loc, rem, state, summary)
            up -> doUpload(path, loc, rem, state, summary)
            down -> doDownload(path, loc, rem, state, summary)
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
        state.put(path, withFingerprints(path, file, SyncState.Entry(sent.id, sent.lastModified, loc.modified, loc.size)))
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
        state.put(path, withFingerprints(path, file, SyncState.Entry(rem.id, rem.lastModified, localMod, file.length())))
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
        val outcome = when {
            base == null -> XnoteBundle.Refused(Reason.BOTH_NEW)
            !isNote(path) -> XnoteBundle.Refused(Reason.NOT_A_NOTE)
            base.pages == null || base.doc == null -> XnoteBundle.Refused(Reason.NO_BASELINE)
            isDocumentOpen(loc.documentUri) -> XnoteBundle.Refused(Reason.OPEN)
            else -> runCatching { XnoteBundle.merge(base.pages, base.doc, localFile, remoteFile, mergedFile) }
                .getOrElse { XnoteBundle.Refused(Reason.UNREADABLE) }
        }
        val refused = when {
            outcome is XnoteBundle.Refused -> outcome.reason
            isDocumentOpen(loc.documentUri) -> Reason.OPEN
            localStore.modifiedOf(loc.documentUri) != loc.modified -> Reason.SAVED_DURING
            else -> null
        }
        if (refused != null) {
            localStore.writeNote(copyPath, remoteFile)
            summary.localMutated = true
            val sent = storage.upload(remoteParent(path), name, localFile, loc.modified, replacing = rem)
            runCatching { storage.trashFile(rem.id) }
            state.put(path, withFingerprints(path, localFile, SyncState.Entry(sent.id, sent.lastModified, loc.modified, loc.size)))
            records[copyPath] = SyncConflict.Record(path, System.currentTimeMillis(), deviceName, refused)
            val what = when (refused) {
                Reason.BOTH_NEW -> "created on two devices with different content"
                Reason.NOT_A_NOTE -> "edited on two devices"
                else -> "edited on two devices and could not merge (${refused.why.format("this device")})"
            }
            note(summary, path, "$what; saved remote version as \"$copyName\"")
            return@use
        }

        val merged = outcome as XnoteBundle.Merged
        val clashed = merged.clashedPages
        if (clashed.isNotEmpty()) {
            localStore.writeNote(copyPath, remoteFile)
            summary.localMutated = true
        }
        val sent = storage.upload(remoteParent(path), name, mergedFile, System.currentTimeMillis(), replacing = rem)
        runCatching { storage.trashFile(rem.id) }
        if (!stillAsListed(path, loc, summary)) return@use
        val uri = localStore.writeNote(path, mergedFile)
        localUris[path] = uri
        val localMod = localStore.modifiedOf(uri)
        val f = merged.fingerprints
        state.put(path, SyncState.Entry(sent.id, sent.lastModified, localMod, mergedFile.length(), f.pages, f.doc))
        summary.localMutated = true
        if (clashed.isEmpty()) {
            summary.uploaded++
            summary.downloaded++
            log("Merged $path across non-overlapping pages")
            return@use
        }
        records[copyPath] = SyncConflict.Record(path, System.currentTimeMillis(), deviceName, Reason.SAME_PAGES, clashed)
        val pagesLabel = if (clashed.size == 1) "page ${clashed[0]}" else "pages ${clashed.joinToString(", ")}"
        note(summary, path, "merged non-overlapping pages; $pagesLabel clashed so remote copy saved as \"$copyName\"")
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
        val mergedText = SidecarMerge.merge(localFile.readText(Charsets.UTF_8), remoteFile.readText(Charsets.UTF_8))
        val merged = t.file().apply { writeText(mergedText, Charsets.UTF_8) }
        val sent = storage.upload(
            remoteParent(path),
            path.substringAfterLast('/'),
            merged,
            System.currentTimeMillis(),
            replacing = rem,
        )
        runCatching { storage.trashFile(rem.id) }
        if (!stillAsListed(path, loc, summary)) return@use
        val uri = localStore.writeNote(path, merged)
        localUris[path] = uri
        state.put(path, SyncState.Entry(sent.id, sent.lastModified, localStore.modifiedOf(uri), merged.length()))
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

    private fun withFingerprints(path: String, file: File, entry: SyncState.Entry): SyncState.Entry {
        if (!isNote(path)) return entry
        val f = runCatching { XnoteBundle.fingerprintsOf(file) }.getOrNull() ?: return entry
        return entry.copy(pages = f.pages, doc = f.doc)
    }

    private fun backfillFingerprints(path: String, loc: LocalNoteStore.LocalEntry, st: SyncState.Entry, state: SyncState) {
        val f = localStore.fingerprintsOf(loc.documentUri) ?: return
        state.put(path, st.copy(pages = f.pages, doc = f.doc))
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
            if (path !in out.files || file.name == LocalNoteStore.nfc(file.name)) out.files[path] = file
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

    private fun join(prefix: String, name: String) = if (prefix.isEmpty()) name else "$prefix/$name"

    private fun secondsSince(ms: Long) = "%.1f s".format(Locale.US, (System.currentTimeMillis() - ms) / 1000.0)

    internal enum class Action {
        COMPARE, UPLOAD, UPLOAD_KEPT_EDIT, DOWNLOAD, DOWNLOAD_KEPT_EDIT,
        BACKFILL, DELETE_LOCAL, TRASH_REMOTE, FORGET, SKIP, NONE,
    }

    companion object {
        /** Creates an Android production [SyncEngine] wired to SAF, [OpenNotes], and [PdfExports]. */
        fun forAndroid(
            context: Context,
            treeUri: String,
            storage: CloudStorage,
            remoteRootId: String,
            up: Boolean = true,
            down: Boolean = true,
            includeTrash: Boolean = false,
            isDocumentOpen: (String) -> Boolean = OpenNotes::isOpen,
            onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
            log: (String) -> Unit = {},
            takePriority: () -> String? = { null },
            checkpoint: () -> Unit = {},
        ): SyncEngine {
            val appCtx = context.applicationContext
            PdfExports.init(appCtx)
            val deviceName = runCatching {
                Settings.Global.getString(appCtx.contentResolver, Settings.Global.DEVICE_NAME)
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL
            return SyncEngine(
                localStore = SafLocalStore(appCtx, treeUri),
                storage = storage,
                remoteRootId = remoteRootId,
                tmpDir = File(appCtx.cacheDir, "sync").apply { mkdirs() },
                deviceName = deviceName,
                up = up,
                down = down,
                includeTrash = includeTrash,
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
                        isNote && st.pages == null -> Action.BACKFILL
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
