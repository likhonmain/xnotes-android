package com.xnotes.custom.sync

import com.xnotes.custom.anchor.AnchorCodec
import com.xnotes.custom.sync.merge.XnoteBundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class SyncEngineTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    /** Pure-JVM directory-backed [SyncLocalStore] for end-to-end [SyncEngine] testing. */
    private class DirLocalStore(val root: File) : SyncLocalStore {
        private val modOverrides = HashMap<String, Long>()

        fun fileFor(rel: String): File = File(root, rel)

        fun putFile(rel: String, bytes: ByteArray, modified: Long) {
            val f = fileFor(rel)
            f.parentFile?.mkdirs()
            f.writeBytes(bytes)
            modOverrides[rel] = modified
        }

        override fun listTree(recover: Boolean, includeTrash: Boolean): LocalNoteStore.LocalTree {
            val files = ArrayList<LocalNoteStore.LocalEntry>()
            val folders = HashSet<String>()
            fun walk(dir: File, prefix: String) {
                dir.listFiles()?.forEach { child ->
                    val rel = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                    if (child.isDirectory) {
                        if (LocalNoteStore.syncsDir(rel, includeTrash)) {
                            folders.add(rel)
                            walk(child, rel)
                        }
                    } else if (LocalNoteStore.syncsFile(rel, includeTrash)) {
                        files.add(LocalNoteStore.LocalEntry(rel, rel, child.length(), modOverrides[rel] ?: child.lastModified()))
                    }
                }
            }
            walk(root, "")
            return LocalNoteStore.LocalTree(files, folders)
        }

        override fun entryAt(relativePath: String): LocalNoteStore.LocalEntry? {
            val f = fileFor(relativePath)
            if (!f.exists() || !f.isFile) return null
            return LocalNoteStore.LocalEntry(relativePath, relativePath, f.length(), modOverrides[relativePath] ?: f.lastModified())
        }

        override fun copyTo(documentUri: String, to: File): Boolean {
            val src = fileFor(documentUri)
            if (!src.exists()) return false
            src.copyTo(to, overwrite = true)
            return true
        }

        override fun modifiedOf(documentUri: String): Long =
            modOverrides[documentUri] ?: fileFor(documentUri).lastModified()

        override fun writeNote(relativePath: String, from: File): String {
            val f = fileFor(relativePath)
            f.parentFile?.mkdirs()
            from.copyTo(f, overwrite = true)
            modOverrides[relativePath] = (modOverrides[relativePath] ?: 1000L) + 1000L
            return relativePath
        }

        override fun deleteLocal(relativePath: String): Boolean {
            modOverrides.remove(relativePath)
            val f = fileFor(relativePath)
            return !f.exists() || f.delete()
        }

        override fun ensureDir(relativePath: String): Boolean = fileFor(relativePath).mkdirs() || fileFor(relativePath).isDirectory

        override fun deleteDirIfEmpty(relativePath: String): Boolean {
            val d = fileFor(relativePath)
            if (!d.exists()) return true
            if (!d.listFiles().isNullOrEmpty()) return false
            return d.delete()
        }

        override fun fingerprintsOf(documentUri: String): XnoteBundle.Fingerprints? =
            runCatching { XnoteBundle.fingerprintsOf(fileFor(documentUri)) }.getOrNull()
    }

    /** Pure-JVM in-memory [CloudStorage] implementation for end-to-end [SyncEngine] testing. */
    private class FakeCloudStorage : CloudStorage {
        data class Node(
            override val id: String,
            val parentId: String,
            override val name: String,
            val bytes: ByteArray,
            override val lastModified: Long,
            override val hash: String,
        ) : CloudStorage.RemoteFile {
            override val size: Long get() = bytes.size.toLong()
        }

        data class FolderNode(val id: String, val parentId: String, val name: String)

        private var nextId = 1
        val folders = LinkedHashMap<String, FolderNode>()
        val files = LinkedHashMap<String, Node>()
        var forceEmptyListing = false

        fun putRemote(parentId: String, name: String, bytes: ByteArray, modified: Long): Node {
            val id = "f-${nextId++}"
            val node = Node(id, parentId, name, bytes, modified, md5(bytes))
            files[id] = node
            return node
        }

        override fun list(folderId: String): CloudStorage.Listing {
            if (forceEmptyListing) return CloudStorage.Listing(emptyList(), emptyList())
            val sub = folders.values.filter { it.parentId == folderId }
                .map { CloudStorage.RemoteFolder(it.id, it.name) }
            val fls = files.values.filter { it.parentId == folderId }
            return CloudStorage.Listing(sub, fls)
        }

        override fun createFolder(parentId: String, name: String): String {
            val id = "d-${nextId++}"
            folders[id] = FolderNode(id, parentId, name)
            return id
        }

        override fun ensureFolderPath(parentId: String, segments: List<String>): String =
            segments.fold(parentId) { cur, seg ->
                folders.values.firstOrNull { it.parentId == cur && it.name.equals(seg, ignoreCase = true) }?.id
                    ?: createFolder(cur, seg)
            }

        override fun upload(
            parentId: String,
            name: String,
            file: File,
            lastModified: Long,
            replacing: CloudStorage.RemoteFile?,
            onlyIfNew: Boolean,
        ): CloudStorage.Uploaded {
            val bytes = file.readBytes()
            val node = putRemote(parentId, name, bytes, lastModified)
            return CloudStorage.Uploaded(node.id, node.lastModified)
        }

        override fun download(file: CloudStorage.RemoteFile, to: File) {
            to.writeBytes(files.getValue(file.id).bytes)
        }

        override fun trashFile(id: String) {
            files.remove(id)
        }

        override fun trashFolder(id: String) {
            folders.remove(id)
        }

        override fun hash(file: File): String = md5(file.readBytes())

        private fun md5(bytes: ByteArray): String =
            MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    private fun buildXnoteBytes(pages: List<String>, anchorsJson: String? = null): ByteArray {
        val f = tempDir.newFile("note-${System.nanoTime()}.xnote")
        ZipOutputStream(FileOutputStream(f)).use { zos ->
            if (anchorsJson != null) {
                zos.putNextEntry(ZipEntry(AnchorCodec.ENTRY_NAME))
                zos.write(anchorsJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            val manifest = """{"format":"xnote","version":1,"writer":"test","dpi":150,"has_pdf":false,"bookmarks":[],"pages":[${pages.joinToString(",")}]}"""
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifest.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        return f.readBytes()
    }

    private fun page(tag: String) = """{"width":1000,"height":1400,"pdf_page":null,"items":[{"kind":"stroke","id":"$tag","samples":[[1,1,1]]}]}"""

    private fun newEngine(
        local: DirLocalStore,
        cloud: FakeCloudStorage,
        isOpen: (String) -> Boolean = { false },
    ): SyncEngine = SyncEngine(
        localStore = local,
        storage = cloud,
        remoteRootId = "root",
        tmpDir = tempDir.newFolder("tmp-${System.nanoTime()}"),
        deviceName = "TestTab",
        isDocumentOpen = isOpen,
    )

    @Test
    fun localEditUploadsToCloudAndUpdatesBaseline() {
        val local = DirLocalStore(tempDir.newFolder("loc-up"))
        val cloud = FakeCloudStorage()
        val state = SyncState(scope = SyncState.Scope("tree", "root"))
        val engine = newEngine(local, cloud)

        local.putFile("lecture.pdf", "v1".toByteArray(), modified = 100L)
        val first = engine.sync(state)
        assertEquals(1, first.uploaded)
        assertEquals(0, first.downloaded)
        assertEquals(1, cloud.files.size)

        // Edit local file -> uploads v2 and replaces v1
        local.putFile("lecture.pdf", "v2-updated".toByteArray(), modified = 200L)
        val second = engine.sync(state)
        assertEquals(1, second.uploaded)
        assertEquals(1, cloud.files.size)
        assertEquals("v2-updated", String(cloud.files.values.first().bytes))
    }

    @Test
    fun remoteEditDownloadsLocallyAndMarksLocalMutated() {
        val local = DirLocalStore(tempDir.newFolder("loc-down"))
        val cloud = FakeCloudStorage()
        val state = SyncState(scope = SyncState.Scope("tree", "root"))
        val engine = newEngine(local, cloud)

        val r1 = cloud.putRemote("root", "syllabus.pdf", "pdf-v1".toByteArray(), modified = 1000L)
        val first = engine.sync(state)
        assertEquals(1, first.downloaded)
        assertTrue(first.localMutated)
        assertEquals("pdf-v1", local.fileFor("syllabus.pdf").readText())

        // Remote changes to v2 -> downloads locally
        cloud.trashFile(r1.id)
        cloud.putRemote("root", "syllabus.pdf", "pdf-v2".toByteArray(), modified = 2000L)
        val second = engine.sync(state)
        assertEquals(1, second.downloaded)
        assertTrue(second.localMutated)
        assertEquals("pdf-v2", local.fileFor("syllabus.pdf").readText())
    }

    @Test
    fun bothSidedPdfConflictKeepsLocalAndWritesConflictCopyWithRecord() {
        val local = DirLocalStore(tempDir.newFolder("loc-conflict"))
        val cloud = FakeCloudStorage()
        val state = SyncState(scope = SyncState.Scope("tree", "root"))
        val engine = newEngine(local, cloud)

        local.putFile("exam.pdf", "base".toByteArray(), modified = 100L)
        engine.sync(state)

        // Diverge on both sides
        local.putFile("exam.pdf", "local-edit".toByteArray(), modified = 200L)
        val oldRemote = cloud.files.values.first()
        cloud.trashFile(oldRemote.id)
        cloud.putRemote("root", "exam.pdf", "remote-edit".toByteArray(), modified = 300L)

        val summary = engine.sync(state)
        assertEquals(1, summary.conflicts)
        assertEquals("local-edit", local.fileFor("exam.pdf").readText())

        val conflictFile = local.root.listFiles()!!.firstOrNull { SyncConflict.isCopy(it.name) }
        assertNotNull("Expected conflict copy file", conflictFile)
        assertEquals("remote-edit", conflictFile!!.readText())

        val recordsFile = local.fileFor(SyncConflict.RECORDS_PATH)
        assertTrue("Expected .xnote/conflicts.json record", recordsFile.exists())
        val rec = SyncConflict.recordOf(recordsFile.readText(), conflictFile.name)
        assertNotNull(rec)
        assertEquals("exam.pdf", rec!!.original)
    }

    @Test
    fun bothSidedXnoteEditMergesSilentlyAndPreservesAnchorsJson() {
        val local = DirLocalStore(tempDir.newFolder("loc-merge"))
        val cloud = FakeCloudStorage()
        val state = SyncState(scope = SyncState.Scope("tree", "root"))
        val engine = newEngine(local, cloud)

        val baseAnchors = """{"v":1,"items":[{"p":0,"i":0,"ik":"stroke","k":"para","u":"u1","o":0,"dx":1.0,"dy":1.0}]}"""
        val updatedAnchors = """{"v":1,"items":[{"p":0,"i":0,"ik":"stroke","k":"para","u":"u1","o":0,"dx":5.0,"dy":8.0}]}"""

        local.putFile("study.xnote", buildXnoteBytes(listOf(page("p0"), page("p1")), baseAnchors), modified = 100L)
        engine.sync(state)

        // Local edits page 0 & updates anchors.json; remote edits page 1 only
        local.putFile("study.xnote", buildXnoteBytes(listOf(page("p0-loc"), page("p1")), updatedAnchors), modified = 200L)
        val oldRemote = cloud.files.values.first()
        cloud.trashFile(oldRemote.id)
        cloud.putRemote("root", "study.xnote", buildXnoteBytes(listOf(page("p0"), page("p1-rem")), baseAnchors), modified = 300L)

        val summary = engine.sync(state)
        assertEquals("Non-overlapping pages + one-sided anchors should merge with 0 conflicts", 0, summary.conflicts)
        assertTrue(local.root.listFiles()!!.none { SyncConflict.isCopy(it.name) })

        ZipFile(local.fileFor("study.xnote")).use { zf ->
            val mergedAnchors = zf.getInputStream(zf.getEntry(AnchorCodec.ENTRY_NAME)).readBytes().toString(Charsets.UTF_8)
            val mergedManifest = zf.getInputStream(zf.getEntry("manifest.json")).readBytes().toString(Charsets.UTF_8)
            assertEquals(updatedAnchors, mergedAnchors)
            assertTrue("p0-loc" in mergedManifest)
            assertTrue("p1-rem" in mergedManifest)
        }
    }

    @Test
    fun suppressDeletesProtectsLocalFilesWhenRemoteIsUnexpectedlyEmpty() {
        val local = DirLocalStore(tempDir.newFolder("loc-suppress"))
        val cloud = FakeCloudStorage()
        val state = SyncState(scope = SyncState.Scope("tree", "root"))
        val engine = newEngine(local, cloud)

        local.putFile("important.xnote", buildXnoteBytes(listOf(page("p0"))), modified = 100L)
        engine.sync(state)
        assertTrue(local.fileFor("important.xnote").exists())

        // Simulate transient empty cloud listing
        cloud.forceEmptyListing = true
        val summary = engine.sync(state)

        assertTrue("suppressDeletes must protect local note from deletion", local.fileFor("important.xnote").exists())
        assertEquals(0, summary.deleted)
        assertTrue(summary.skipped >= 1)
    }

    @Test
    fun openDocumentIsSkippedWhenRemoteHasNewerChanges() {
        val local = DirLocalStore(tempDir.newFolder("loc-open"))
        val cloud = FakeCloudStorage()
        val state = SyncState(scope = SyncState.Scope("tree", "root"))

        local.putFile("active.pdf", "local-open".toByteArray(), modified = 100L)
        newEngine(local, cloud).sync(state)

        val oldRemote = cloud.files.values.first()
        cloud.trashFile(oldRemote.id)
        cloud.putRemote("root", "active.pdf", "remote-newer".toByteArray(), modified = 500L)

        val summary = newEngine(local, cloud, isOpen = { uri -> uri == "active.pdf" }).sync(state)
        assertEquals(0, summary.downloaded)
        assertEquals(1, summary.skipped)
        assertEquals("local-open", local.fileFor("active.pdf").readText())
    }

    @Test
    fun localNoteStoreFilterRulesAndSwapRecovery() {
        assertTrue(LocalNoteStore.syncsFile("math/ch1.xnote"))
        assertTrue(LocalNoteStore.syncsFile("board.xcanvas"))
        assertTrue(LocalNoteStore.syncsFile("book.pdf"))
        assertTrue(LocalNoteStore.syncsFile(".xnote/colors.json"))
        assertTrue(LocalNoteStore.syncsFile(".xnote/color-names.json"))
        assertTrue(LocalNoteStore.syncsFile(".xnote/pins.json"))
        assertTrue(LocalNoteStore.syncsFile(".xnote/conflicts.json"))
        assertTrue(LocalNoteStore.syncsFile("sub/.xnote/colors.json"))
        assertTrue(LocalNoteStore.syncsFile(".xnote/templates/cornell.xtemplate"))

        // Templates are binary ZIPs, NEVER JSON sidecars
        assertFalse(LocalNoteStore.isSidecarJson(".xnote/templates/cornell.xtemplate"))
        assertTrue(LocalNoteStore.isSidecarJson(".xnote/pins.json"))

        // Trash is excluded by default and included only when opted in
        assertFalse(LocalNoteStore.syncsDir(".xnote/trash", includeTrash = false))
        assertFalse(LocalNoteStore.syncsFile(".xnote/trash/item1/note.xnote", includeTrash = false))
        assertTrue(LocalNoteStore.syncsDir(".xnote/trash", includeTrash = true))
        assertTrue(LocalNoteStore.syncsFile(".xnote/trash/item1/note.xnote", includeTrash = true))
        assertTrue(LocalNoteStore.syncsFile(".xnote/trash/item1/trash.json", includeTrash = true))

        // Crash recovery swap fixes
        val fixes = LocalNoteStore.swapFixes(listOf("a.xnote.syncold", "b.xnote", "b.xnote.syncold", "c.xnote.synctmp"))
        assertEquals(
            listOf(
                LocalNoteStore.SwapFix("a.xnote.syncold", "a.xnote"),
                LocalNoteStore.SwapFix("b.xnote.syncold", null),
                LocalNoteStore.SwapFix("c.xnote.synctmp", null),
            ),
            fixes,
        )
    }
}
