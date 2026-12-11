package com.xnotes.custom.sync.merge

import com.xnotes.custom.anchor.AnchorCodec
import com.xnotes.custom.sync.SyncConflict
import com.xnotes.custom.sync.SyncConflict.Reason
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Reads an `.xnote` ZIP bundle directly from its central directory, fingerprints pages and
 * document-wide entries (`manifest.json`, `flow.xml`, and XNotes MD's `anchors.json`), and
 * performs 3-way page-level merges while faithfully preserving `anchors.json`.
 *
 * CRITICAL FORK INVARIANT (`anchors.json`):
 * - `anchors.json` is included in the note-wide ([docFingerprint]) hash check.
 * - If `anchors.json` is unchanged or updated on only one side, the updated entry is copied
 *   faithfully into the merged `.xnote` ZIP (provided referenced page indices did not shift).
 * - If BOTH sides modified `anchors.json` differently (or an anchored page index shifted),
 *   [merge] returns [Refused] so [com.xnotes.custom.sync.SyncEngine] safely creates a conflict
 *   copy and no flow-anchored strokes, images, or writing spaces are ever lost.
 */
class XnoteBundle private constructor(
    private val ch: FileChannel,
    private val entries: List<ZipRec>,
    private val head: String,
    val pages: List<String>,
    private val tail: String,
) {
    /** One hash per page plus one hash covering note-wide metadata, `flow.xml`, and `anchors.json`. */
    data class Fingerprints(val pages: List<String>, val doc: String)

    sealed interface Outcome

    /** Successful merge with updated fingerprints and 1-based page numbers that clashed. */
    class Merged(val fingerprints: Fingerprints, val clashedPages: List<Int>) : Outcome

    /** Unsafe to auto-merge; caller falls back to keeping a conflict copy. */
    class Refused(val reason: Reason) : Outcome

    private class ZipRec(
        val name: String,
        val method: Int,
        val crc: Long,
        val size: Long,
        val localOffset: Long,
    )

    private val byName = entries.associateBy { it.name }

    fun fingerprints(): Fingerprints = Fingerprints(pages.map { pageFingerprint(it) }, docFingerprint())

    private fun pageFingerprint(page: String): String =
        hash(ASSET_REF.replace(page) { m -> byName[assetName(m)]?.let { "\"${it.crc}:${it.size}\"" } ?: m.value })

    /**
     * Hashes note-wide manifest header/tail (excluding `writer`), `flow.xml`, AND `anchors.json`.
     */
    private fun docFingerprint(): String {
        val flowTag = byName[FLOW]?.let { "${it.crc}:${it.size}" } ?: ""
        val anchorsTag = byName[ANCHORS]?.let { "${it.crc}:${it.size}" } ?: ""
        return hash(WRITER.replace(head, "") + "\u0000" + tail + "\u0000" + flowTag + "\u0000" + anchorsTag)
    }

    /**
     * Non-page entries copied verbatim from one side that must match on both sides
     * (e.g. `assets/source.pdf`, embedded templates). Excludes `manifest.json`, `flow.xml`,
     * and `anchors.json` because those are governed by [docFingerprint].
     */
    private fun sharedEntries(): Set<String> = entries
        .filter { !isPageAsset(it.name) && it.name != MANIFEST && it.name != FLOW && it.name != ANCHORS }
        .mapTo(HashSet()) { "${it.name}:${it.crc}:${it.size}" }

    private fun hasPageIndexes(): Boolean = MARKUPS in byName || !NO_BOOKMARKS.containsMatchIn(head)

    /**
     * Extracts 0-based page indices referenced by `anchors.json` item entries (empty if absent
     * or only containing paragraph-anchored writing spacers).
     */
    private fun anchoredPageIndices(): Set<Int> {
        val entry = byName[ANCHORS] ?: return emptySet()
        val bytes = readAll(ch, entry)
        val root = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull() ?: return emptySet()
        val arr = root.optJSONArray("items") ?: return emptySet()
        val pagesOut = HashSet<Int>()
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i)?.optInt("p", -1) ?: -1
            if (p >= 0) pagesOut.add(p)
        }
        return pagesOut
    }

    private fun write(refs: List<PageMerge.Ref>, remote: XnoteBundle, docFrom: XnoteBundle, out: OutputStream) {
        val newPages = ArrayList<String>(refs.size)
        ZipOutputStream(out).use { zos ->
            zos.setLevel(Deflater.BEST_SPEED)
            val images = ArrayList<Triple<XnoteBundle, ZipRec, String>>()
            val audio = ArrayList<Triple<XnoteBundle, ZipRec, String>>()
            for (ref in refs) {
                val from = if (ref.local) this else remote
                val renamed = HashMap<String, String>()
                newPages.add(
                    ASSET_REF.replace(from.pages[ref.index]) { m ->
                        val old = assetName(m)
                        val entry = from.byName[old] ?: return@replace m.value
                        val name = renamed.getOrPut(old) {
                            val ext = old.substringAfterLast('.', "")
                            val list = if (old.startsWith(IMAGE)) images else audio
                            val nextName = (if (list === images) IMAGE else AUDIO) + "%03d.%s".format(list.size, ext)
                            list.add(Triple(from, entry, nextName))
                            nextName
                        }
                        "\"assets${m.groupValues[1]}${name.removePrefix("assets/")}\""
                    },
                )
            }
            // Write stored images first, then audio, matching DocumentCodec.storedEntries order.
            for ((from, entry, name) in images + audio) zos.put(from, entry, name)
            // Write all remaining entries from docFrom (source.pdf, templates, flow.xml, anchors.json, etc.).
            for (entry in docFrom.entries) {
                if (isPageAsset(entry.name) || entry.name == MANIFEST) continue
                zos.put(docFrom, entry, entry.name)
            }
            // Write manifest.json last so ZipTail fast in-place saves keep working.
            val manifest = (docFrom.head + newPages.joinToString(",") + docFrom.tail).toByteArray(Charsets.UTF_8)
            zos.putNextEntry(ZipEntry(MANIFEST).apply { method = ZipEntry.DEFLATED })
            zos.write(manifest)
            zos.closeEntry()
        }
    }

    companion object {
        private const val MANIFEST = "manifest.json"
        private const val FLOW = "flow.xml"
        private const val MARKUPS = "markups.xfdf"
        private const val ANCHORS = AnchorCodec.ENTRY_NAME
        private const val IMAGE = "assets/image-"
        private const val AUDIO = "assets/audio-"

        private const val EOCD_SIG = 0x06054b50
        private const val CD_SIG = 0x02014b50
        private const val LOCAL_SIG = 0x04034b50
        private const val EOCD_LEN = 22
        private const val CD_FIXED = 46
        private const val LOCAL_HEADER = 30
        private const val MAX_U32 = 0xFFFFFFFFL

        private val ASSET_REF = Regex("\"assets(\\\\?/)((?:image|audio)-[^\"\\\\]*)\"")
        private val WRITER = Regex("\"writer\"\\s*:\\s*(\"(?:[^\"\\\\]|\\\\.)*\"|[^,}]*)")
        private val NO_BOOKMARKS = Regex("\"bookmarks\"\\s*:\\s*\\[\\s*]")

        private fun assetName(m: MatchResult) = "assets/" + m.groupValues[2]

        private fun isPageAsset(name: String) = name.startsWith(IMAGE) || name.startsWith(AUDIO)

        /** Reads only the ZIP central directory and `manifest.json` from [ch] (caller owns [ch]). */
        fun fingerprintsOf(ch: FileChannel): Fingerprints? = parse(ch)?.fingerprints()

        fun fingerprintsOf(file: File): Fingerprints? = FileInputStream(file).use { fingerprintsOf(it.channel) }

        private fun parse(ch: FileChannel): XnoteBundle? = runCatching {
            val entries = readDirectory(ch) ?: return null
            val manifest = entries.firstOrNull { it.name == MANIFEST } ?: return null
            val text = String(readAll(ch, manifest), Charsets.UTF_8)
            val (open, slices, close) = splitPages(text) ?: return null
            XnoteBundle(ch, entries, text.substring(0, open + 1), slices, text.substring(close))
        }.getOrNull()

        /**
         * Three-way merges [local] and [remote] against [basePages]/[baseDoc] into [out].
         * Returns [Refused] whenever merging could drop or misalign content (including `anchors.json`).
         * When [preferRemote] is true (e.g. remote device has higher priority), clashed pages keep
         * remote's version instead of local's while still merging non-overlapping edits from both sides.
         */
        fun merge(
            basePages: List<String>,
            baseDoc: String,
            local: File,
            remote: File,
            out: File,
            preferRemote: Boolean = false,
        ): Outcome = FileInputStream(local).use { lIn ->
            FileInputStream(remote).use { rIn ->
                val l = parse(lIn.channel) ?: return Refused(Reason.UNREADABLE)
                val r = parse(rIn.channel) ?: return Refused(Reason.UNREADABLE)
                if (l.hasPageIndexes() || r.hasPageIndexes()) return Refused(Reason.BOOKMARKS)
                if (l.sharedEntries() != r.sharedEntries()) return Refused(Reason.ATTACHMENTS)
                val lf = l.fingerprints()
                val rf = r.fingerprints()
                val docFrom = when {
                    lf.doc == rf.doc -> if (preferRemote) r else l
                    rf.doc == baseDoc -> l
                    lf.doc == baseDoc -> r
                    else -> return Refused(Reason.NOTE_SETTINGS)
                }
                if (!PageMerge.fits(basePages, lf.pages, rf.pages)) return Refused(Reason.TOO_LONG)
                val result = PageMerge.merge(basePages, lf.pages, rf.pages, preferRemote = preferRemote)
                    ?: return Refused(Reason.MOVED)

                // Verify that any page index referenced in docFrom's anchors.json did not shift or disappear.
                val docFromIsLocal = docFrom === l
                val docMatchesBoth = lf.doc == rf.doc
                val docUnchangedFromBase = (if (docFromIsLocal) lf.doc else rf.doc) == baseDoc
                val anchoredPages = docFrom.anchoredPageIndices()
                for (p in anchoredPages) {
                    if (p !in result.pages.indices) return Refused(Reason.NOTE_SETTINGS)
                    if (result.pages[p].index != p) return Refused(Reason.NOTE_SETTINGS)
                    // Refuse if any page from docFrom (or from either side when anchors.json is shared)
                    // that was at index p landed at a different index in the merged page list.
                    val shiftedSource = result.pages.indices.any { idx ->
                        idx != p &&
                            result.pages[idx].index == p &&
                            (docMatchesBoth || result.pages[idx].local == docFromIsLocal)
                    }
                    if (shiftedSource) return Refused(Reason.NOTE_SETTINGS)
                    // When anchors.json is unchanged from base, also refuse if base page p itself
                    // moved to a different index (e.g. an earlier page was inserted on one side).
                    if (docUnchangedFromBase && p in basePages.indices) {
                        val baseHash = basePages[p]
                        val mergedFpAtP = result.pages[p].let { ref -> if (ref.local) lf.pages[ref.index] else rf.pages[ref.index] }
                        val baseMovedElsewhere = mergedFpAtP != baseHash && result.pages.indices.any { idx ->
                            idx != p && result.pages[idx].let { ref -> if (ref.local) lf.pages[ref.index] else rf.pages[ref.index] } == baseHash
                        }
                        if (baseMovedElsewhere) return Refused(Reason.NOTE_SETTINGS)
                    }
                }

                FileOutputStream(out).use { l.write(result.pages, r, docFrom, it.buffered(64 * 1024)) }
                val check = FileInputStream(out).use { parse(it.channel)?.fingerprints() }
                    ?: return Refused(Reason.CHECK_FAILED)
                if (check.pages.size != result.pages.size) return Refused(Reason.CHECK_FAILED)
                Merged(check, result.clashed.map { it + 1 })
            }
        }

        private fun ZipOutputStream.put(from: XnoteBundle, entry: ZipRec, name: String) {
            putNextEntry(
                ZipEntry(name).apply {
                    if (entry.method == ZipEntry.STORED) {
                        method = ZipEntry.STORED
                        size = entry.size
                        compressedSize = entry.size
                        crc = entry.crc
                    } else {
                        method = ZipEntry.DEFLATED
                    }
                },
            )
            readEntry(from.ch, entry) { copy(it, entry.size, this) } ?: error("Cannot read ${entry.name}")
            closeEntry()
        }

        private fun readAll(ch: FileChannel, entry: ZipRec): ByteArray {
            val out = ByteArrayOutputStream(entry.size.toInt().coerceAtLeast(0))
            readEntry(ch, entry) { copy(it, entry.size, out) } ?: error("Cannot read ${entry.name}")
            return out.toByteArray()
        }

        private fun copy(input: InputStream, size: Long, out: OutputStream) {
            val buf = ByteArray(64 * 1024)
            var left = size
            while (left > 0) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) throw EOFException()
                out.write(buf, 0, n)
                left -= n
            }
        }

        private fun readDirectory(ch: FileChannel): List<ZipRec>? {
            val size = ch.size()
            if (size < EOCD_LEN) return null
            val span = minOf(size, (EOCD_LEN + 0xFFFF).toLong()).toInt()
            val tail = readSlice(ch, size - span, span) ?: return null
            var at = -1
            for (i in span - EOCD_LEN downTo 0) {
                if (tail.getInt(i) == EOCD_SIG) {
                    at = i
                    break
                }
            }
            if (at < 0) return null
            val count = tail.getShort(at + 10).toInt() and 0xFFFF
            val cdSize = tail.getInt(at + 12).toLong() and MAX_U32
            val cdOffset = tail.getInt(at + 16).toLong() and MAX_U32
            val commentLen = tail.getShort(at + 20).toInt() and 0xFFFF
            if (count == 0xFFFF || cdSize == MAX_U32 || cdOffset == MAX_U32) return null
            if (commentLen != 0 || cdOffset + cdSize > size) return null
            val cd = readSlice(ch, cdOffset, cdSize.toInt()) ?: return null
            val entries = ArrayList<ZipRec>(count)
            var p = 0
            repeat(count) {
                if (p + CD_FIXED > cdSize || cd.getInt(p) != CD_SIG) return null
                val nameLen = cd.getShort(p + 28).toInt() and 0xFFFF
                val extraLen = cd.getShort(p + 30).toInt() and 0xFFFF
                val cmtLen = cd.getShort(p + 32).toInt() and 0xFFFF
                val len = CD_FIXED + nameLen + extraLen + cmtLen
                if (p + len > cdSize) return null
                val nameBytes = ByteArray(nameLen)
                cd.position(p + CD_FIXED)
                cd.get(nameBytes)
                entries.add(
                    ZipRec(
                        name = String(nameBytes, Charsets.UTF_8),
                        method = cd.getShort(p + 10).toInt() and 0xFFFF,
                        crc = cd.getInt(p + 16).toLong() and MAX_U32,
                        size = cd.getInt(p + 24).toLong() and MAX_U32,
                        localOffset = cd.getInt(p + 42).toLong() and MAX_U32,
                    ),
                )
                p += len
            }
            return entries
        }

        private fun <T> readEntry(ch: FileChannel, entry: ZipRec, reader: (InputStream) -> T): T? {
            val head = ByteBuffer.allocate(LOCAL_HEADER).order(ByteOrder.LITTLE_ENDIAN)
            while (head.hasRemaining()) {
                if (ch.read(head, entry.localOffset + head.position()) < 0) return null
            }
            if (head.getInt(0) != LOCAL_SIG) return null
            val start = entry.localOffset + LOCAL_HEADER +
                (head.getShort(26).toInt() and 0xFFFF) +
                (head.getShort(28).toInt() and 0xFFFF)
            val raw = BufferedInputStream(Channels.newInputStream(ch.position(start)), 64 * 1024)
            if (entry.method != ZipEntry.DEFLATED) return reader(raw)
            val inflater = Inflater(true)
            return try {
                reader(InflaterInputStream(raw, inflater, 64 * 1024))
            } finally {
                inflater.end()
            }
        }

        private fun readSlice(ch: FileChannel, at: Long, len: Int): ByteBuffer? {
            if (at < 0 || len < 0 || at + len > ch.size()) return null
            val buf = ByteBuffer.allocate(len).order(ByteOrder.LITTLE_ENDIAN)
            var read = 0
            while (read < len) {
                val n = ch.read(buf, at + read)
                if (n < 0) return null
                read += n
            }
            buf.rewind()
            return buf
        }

        private fun hash(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }.take(32)

        internal fun splitPages(json: String): Triple<Int, List<String>, Int>? {
            var i = 0
            var depth = 0
            var keyAtDepth1: String? = null
            while (i < json.length) {
                when (val c = json[i]) {
                    '"' -> {
                        val end = stringEnd(json, i) ?: return null
                        if (depth == 1) {
                            var j = end + 1
                            while (j < json.length && json[j].isWhitespace()) j++
                            if (j < json.length && json[j] == ':') keyAtDepth1 = json.substring(i + 1, end)
                        }
                        i = end
                    }
                    '{', '[' -> {
                        if (depth == 1 && c == '[' && keyAtDepth1 == "pages") return splitArray(json, i)
                        depth++
                    }
                    '}', ']' -> depth--
                }
                i++
            }
            return null
        }

        private fun splitArray(json: String, open: Int): Triple<Int, List<String>, Int>? {
            val slices = ArrayList<String>()
            var depth = 0
            var start = -1
            var i = open + 1
            while (i < json.length) {
                when (json[i]) {
                    '"' -> i = stringEnd(json, i) ?: return null
                    '{', '[' -> {
                        if (depth == 0) start = i
                        depth++
                    }
                    '}', ']' -> {
                        if (depth == 0) return Triple(open, slices, i)
                        depth--
                        if (depth == 0) slices.add(json.substring(start, i + 1))
                    }
                }
                i++
            }
            return null
        }

        private fun stringEnd(json: String, start: Int): Int? {
            var i = start + 1
            while (i < json.length) {
                when (json[i]) {
                    '\\' -> i++
                    '"' -> return i
                }
                i++
            }
            return null
        }
    }
}
