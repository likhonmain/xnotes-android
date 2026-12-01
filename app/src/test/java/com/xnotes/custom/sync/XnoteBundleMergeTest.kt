package com.xnotes.custom.sync.merge

import com.xnotes.custom.anchor.AnchorCodec
import com.xnotes.custom.sync.SyncConflict.Reason
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class XnoteBundleMergeTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    private fun pageJson(id: String, assetRef: String? = null): String {
        val item = if (assetRef != null) {
            """{"kind":"image","asset":"$assetRef","rect":[0,0,100,100],"src_w":100,"src_h":100}"""
        } else {
            """{"kind":"stroke","id":"$id","samples":[[1,2,0.5]]}"""
        }
        return """{"width":1000,"height":1400,"pdf_page":null,"items":[$item]}"""
    }

    private fun writeXnote(
        file: File,
        pages: List<String>,
        flowXml: String? = null,
        anchorsJson: String? = null,
        storedAssets: Map<String, ByteArray> = emptyMap(),
        writer: String = "xnotes-md",
    ) {
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            for ((name, bytes) in storedAssets) {
                val crc = CRC32().apply { update(bytes) }.value
                zos.putNextEntry(
                    ZipEntry(name).apply {
                        method = ZipEntry.STORED
                        size = bytes.size.toLong()
                        compressedSize = bytes.size.toLong()
                        this.crc = crc
                    },
                )
                zos.write(bytes)
                zos.closeEntry()
            }
            if (flowXml != null) {
                zos.putNextEntry(ZipEntry("flow.xml").apply { method = ZipEntry.DEFLATED })
                zos.write(flowXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            if (anchorsJson != null) {
                zos.putNextEntry(ZipEntry(AnchorCodec.ENTRY_NAME).apply { method = ZipEntry.DEFLATED })
                zos.write(anchorsJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            val manifest = buildString {
                append("""{"format":"xnote","version":1,"writer":"$writer","dpi":150,"has_pdf":false,"bookmarks":[],"pages":[""")
                append(pages.joinToString(","))
                append("]}")
            }
            zos.putNextEntry(ZipEntry("manifest.json").apply { method = ZipEntry.DEFLATED })
            zos.write(manifest.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
    }

    private fun readZipEntries(file: File): Map<String, ByteArray> = ZipFile(file).use { zf ->
        zf.entries().toList().associate { e -> e.name to zf.getInputStream(e).readBytes() }
    }

    @Test
    fun mergesDifferentPagesAndPreservesUnchangedAnchorsJson() {
        val anchors = """{"v":1,"items":[{"p":0,"i":0,"ik":"stroke","k":"para","u":"p1","o":0,"dx":5.0,"dy":10.0}]}"""
        val baseFile = tempDir.newFile("base.xnote")
        val localFile = tempDir.newFile("local.xnote")
        val remoteFile = tempDir.newFile("remote.xnote")
        val outFile = tempDir.newFile("merged.xnote")

        writeXnote(baseFile, listOf(pageJson("p0-base"), pageJson("p1-base")), anchorsJson = anchors)
        writeXnote(localFile, listOf(pageJson("p0-local"), pageJson("p1-base")), anchorsJson = anchors)
        writeXnote(remoteFile, listOf(pageJson("p0-base"), pageJson("p1-remote")), anchorsJson = anchors)

        val baseFp = XnoteBundle.fingerprintsOf(baseFile)!!
        val outcome = XnoteBundle.merge(baseFp.pages, baseFp.doc, localFile, remoteFile, outFile)

        assertTrue("Expected Merged, got $outcome", outcome is XnoteBundle.Merged)
        val merged = outcome as XnoteBundle.Merged
        assertTrue(merged.clashedPages.isEmpty())
        assertEquals(2, merged.fingerprints.pages.size)

        val entries = readZipEntries(outFile)
        val mergedAnchors = entries[AnchorCodec.ENTRY_NAME]?.toString(Charsets.UTF_8)
        assertEquals(anchors, mergedAnchors)
        val manifest = entries["manifest.json"]!!.toString(Charsets.UTF_8)
        assertTrue("Merged manifest should contain local page 0", "p0-local" in manifest)
        assertTrue("Merged manifest should contain remote page 1", "p1-remote" in manifest)
    }

    @Test
    fun mergesDifferentPagesAndPreservesLocalOnlyAnchorsUpdate() {
        val baseAnchors = """{"v":1,"items":[{"p":0,"i":0,"ik":"stroke","k":"para","u":"p1","o":0,"dx":1.0,"dy":2.0}]}"""
        val localAnchors = """{"v":1,"items":[{"p":0,"i":0,"ik":"stroke","k":"char","u":"p1","o":4,"dx":9.0,"dy":12.0}],"spacers":[{"id":7,"u":"p1","h":180.0}]}"""

        val baseFile = tempDir.newFile("base-loc-anchor.xnote")
        val localFile = tempDir.newFile("local-loc-anchor.xnote")
        val remoteFile = tempDir.newFile("remote-loc-anchor.xnote")
        val outFile = tempDir.newFile("merged-loc-anchor.xnote")

        writeXnote(baseFile, listOf(pageJson("p0"), pageJson("p1")), anchorsJson = baseAnchors)
        writeXnote(localFile, listOf(pageJson("p0-edited"), pageJson("p1")), anchorsJson = localAnchors)
        writeXnote(remoteFile, listOf(pageJson("p0"), pageJson("p1-edited")), anchorsJson = baseAnchors)

        val baseFp = XnoteBundle.fingerprintsOf(baseFile)!!
        val outcome = XnoteBundle.merge(baseFp.pages, baseFp.doc, localFile, remoteFile, outFile)

        assertTrue("Expected Merged, got $outcome", outcome is XnoteBundle.Merged)
        val entries = readZipEntries(outFile)
        assertEquals(localAnchors, entries[AnchorCodec.ENTRY_NAME]?.toString(Charsets.UTF_8))
    }

    @Test
    fun mergesDifferentPagesAndPreservesRemoteOnlyAnchorsUpdate() {
        val baseAnchors = """{"v":1,"items":[]}"""
        val remoteAnchors = """{"v":1,"items":[{"p":1,"i":0,"ik":"stroke","k":"para","u":"p2","o":0,"dx":3.0,"dy":6.0}]}"""

        val baseFile = tempDir.newFile("base-rem-anchor.xnote")
        val localFile = tempDir.newFile("local-rem-anchor.xnote")
        val remoteFile = tempDir.newFile("remote-rem-anchor.xnote")
        val outFile = tempDir.newFile("merged-rem-anchor.xnote")

        writeXnote(baseFile, listOf(pageJson("p0"), pageJson("p1")), anchorsJson = baseAnchors)
        writeXnote(localFile, listOf(pageJson("p0-edited"), pageJson("p1")), anchorsJson = baseAnchors)
        writeXnote(remoteFile, listOf(pageJson("p0"), pageJson("p1-edited")), anchorsJson = remoteAnchors)

        val baseFp = XnoteBundle.fingerprintsOf(baseFile)!!
        val outcome = XnoteBundle.merge(baseFp.pages, baseFp.doc, localFile, remoteFile, outFile)

        assertTrue("Expected Merged, got $outcome", outcome is XnoteBundle.Merged)
        val entries = readZipEntries(outFile)
        assertEquals(remoteAnchors, entries[AnchorCodec.ENTRY_NAME]?.toString(Charsets.UTF_8))
        val manifest = entries["manifest.json"]!!.toString(Charsets.UTF_8)
        assertTrue("p0-edited" in manifest)
        assertTrue("p1-edited" in manifest)
    }

    @Test
    fun refusesMergeWhenBothSidesModifyAnchorsJsonDifferently() {
        val baseAnchors = """{"v":1,"items":[{"p":0,"i":0,"ik":"stroke","k":"para","u":"p1","o":0,"dx":0.0,"dy":0.0}]}"""
        val localAnchors = """{"v":1,"items":[{"p":0,"i":0,"ik":"stroke","k":"para","u":"p1","o":0,"dx":10.0,"dy":0.0}]}"""
        val remoteAnchors = """{"v":1,"items":[{"p":0,"i":0,"ik":"stroke","k":"para","u":"p1","o":0,"dx":0.0,"dy":25.0}]}"""

        val baseFile = tempDir.newFile("base-both-anchor.xnote")
        val localFile = tempDir.newFile("local-both-anchor.xnote")
        val remoteFile = tempDir.newFile("remote-both-anchor.xnote")
        val outFile = tempDir.newFile("merged-both-anchor.xnote")

        writeXnote(baseFile, listOf(pageJson("p0"), pageJson("p1")), anchorsJson = baseAnchors)
        writeXnote(localFile, listOf(pageJson("p0-local"), pageJson("p1")), anchorsJson = localAnchors)
        writeXnote(remoteFile, listOf(pageJson("p0"), pageJson("p1-remote")), anchorsJson = remoteAnchors)

        val baseFp = XnoteBundle.fingerprintsOf(baseFile)!!
        val outcome = XnoteBundle.merge(baseFp.pages, baseFp.doc, localFile, remoteFile, outFile)

        assertTrue("Both-sided anchors.json edit must refuse safely", outcome is XnoteBundle.Refused)
        assertEquals(Reason.NOTE_SETTINGS, (outcome as XnoteBundle.Refused).reason)
    }

    @Test
    fun refusesMergeWhenAnchoredPageIndexShiftsDueToEarlierPageInsertion() {
        val baseAnchors = """{"v":1,"items":[{"p":1,"i":0,"ik":"stroke","k":"para","u":"p2","o":0,"dx":2.0,"dy":4.0}]}"""
        val baseFile = tempDir.newFile("base-shift.xnote")
        val localFile = tempDir.newFile("local-shift.xnote")
        val remoteFile = tempDir.newFile("remote-shift.xnote")
        val outFile = tempDir.newFile("merged-shift.xnote")

        writeXnote(baseFile, listOf(pageJson("p0"), pageJson("p1")), anchorsJson = baseAnchors)
        // Local inserts a new page before p0, shifting p1 from index 1 to index 2.
        writeXnote(localFile, listOf(pageJson("p-cover"), pageJson("p0"), pageJson("p1")), anchorsJson = baseAnchors)
        writeXnote(remoteFile, listOf(pageJson("p0"), pageJson("p1-edited")), anchorsJson = baseAnchors)

        val baseFp = XnoteBundle.fingerprintsOf(baseFile)!!
        val outcome = XnoteBundle.merge(baseFp.pages, baseFp.doc, localFile, remoteFile, outFile)

        assertTrue("Shifted anchored page index must refuse safely", outcome is XnoteBundle.Refused)
        assertEquals(Reason.NOTE_SETTINGS, (outcome as XnoteBundle.Refused).reason)
    }

    @Test
    fun renumbersAssetsCleanlyWhenBothSidesAddImagesOnDifferentPages() {
        val imgLocal = byteArrayOf(1, 2, 3, 4, 5)
        val imgRemote = byteArrayOf(9, 8, 7, 6, 5, 4)

        val baseFile = tempDir.newFile("base-img.xnote")
        val localFile = tempDir.newFile("local-img.xnote")
        val remoteFile = tempDir.newFile("remote-img.xnote")
        val outFile = tempDir.newFile("merged-img.xnote")

        writeXnote(baseFile, listOf(pageJson("p0"), pageJson("p1")))
        writeXnote(
            localFile,
            listOf(pageJson("p0", "assets/image-000.png"), pageJson("p1")),
            storedAssets = mapOf("assets/image-000.png" to imgLocal),
        )
        writeXnote(
            remoteFile,
            listOf(pageJson("p0"), pageJson("p1", "assets/image-000.png")),
            storedAssets = mapOf("assets/image-000.png" to imgRemote),
        )

        val baseFp = XnoteBundle.fingerprintsOf(baseFile)!!
        val outcome = XnoteBundle.merge(baseFp.pages, baseFp.doc, localFile, remoteFile, outFile)

        assertTrue(outcome is XnoteBundle.Merged)
        val entries = readZipEntries(outFile)
        assertNotNull(entries["assets/image-000.png"])
        assertNotNull(entries["assets/image-001.png"])
        assertArrayEquals(imgLocal, entries["assets/image-000.png"])
        assertArrayEquals(imgRemote, entries["assets/image-001.png"])
    }

    @Test
    fun samePageClashKeepsLocalAndReports1BasedPageNumber() {
        val baseFile = tempDir.newFile("base-clash.xnote")
        val localFile = tempDir.newFile("local-clash.xnote")
        val remoteFile = tempDir.newFile("remote-clash.xnote")
        val outFile = tempDir.newFile("merged-clash.xnote")

        writeXnote(baseFile, listOf(pageJson("p0"), pageJson("p1-base")))
        writeXnote(localFile, listOf(pageJson("p0"), pageJson("p1-local")))
        writeXnote(remoteFile, listOf(pageJson("p0"), pageJson("p1-remote")))

        val baseFp = XnoteBundle.fingerprintsOf(baseFile)!!
        val outcome = XnoteBundle.merge(baseFp.pages, baseFp.doc, localFile, remoteFile, outFile)

        assertTrue(outcome is XnoteBundle.Merged)
        val merged = outcome as XnoteBundle.Merged
        assertEquals(listOf(2), merged.clashedPages)
        val manifest = readZipEntries(outFile)["manifest.json"]!!.toString(Charsets.UTF_8)
        assertTrue("p1-local" in manifest)
    }
}
