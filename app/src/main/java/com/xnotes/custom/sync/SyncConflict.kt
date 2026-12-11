package com.xnotes.custom.sync

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Conflict copy naming, metadata persistence (`.xnote/conflicts.json`), and human explanations. */
object SyncConflict {
    private val COPY = Regex("""\(sync conflict \d{4}-\d{2}-\d{2} \d{4}(\d{2})?\)""", RegexOption.IGNORE_CASE)

    /**
     * Produces `"notes/a (Sync Conflict 2026-12-01 1430).xnote"`, appending seconds if [taken]
     * reports that the minute-precision filename already exists.
     */
    fun copyPath(path: String, now: Date = Date(), taken: (String) -> Boolean = { false }): String =
        withTag(path, "yyyy-MM-dd HHmm", now).takeUnless(taken) ?: withTag(path, "yyyy-MM-dd HHmmss", now)

    private fun withTag(path: String, pattern: String, now: Date): String {
        val tag = " (Sync Conflict ${SimpleDateFormat(pattern, Locale.US).format(now)})"
        val slash = path.lastIndexOf('/')
        val dot = path.lastIndexOf('.')
        return if (dot <= slash + 1) path + tag else path.substring(0, dot) + tag + path.substring(dot)
    }

    fun isCopy(name: String): Boolean = COPY.containsMatchIn(name)

    /** Why sync kept a conflict copy; [why] completes `"could not be merged because ..."`. */
    enum class Reason(val why: String) {
        SAME_PAGES(""),
        BOTH_NEW(""),
        NOT_A_NOTE(""),
        BOOKMARKS("the note has bookmarks or PDF markups, which are not merged page by page"),
        ATTACHMENTS("an embedded attachment (such as a PDF or template) differs between the two versions"),
        NOTE_SETTINGS("note-wide content (such as text flow, anchored items, or note settings) changed on both devices"),
        MOVED("pages were moved on one device and changed or removed on the other"),
        TOO_LONG("the note has too many pages to compare page by page"),
        UNREADABLE("one of the two versions could not be read as a valid .xnote bundle"),
        CHECK_FAILED("the merged note failed verification"),
        NO_BASELINE("%s had no page baseline from the previous sync"),
        OPEN("the note was open in the editor on %s"),
        SAVED_DURING("the note was saved on %s while sync was running"),
    }

    /** Metadata recorded for a conflict copy in [RECORDS_PATH]. */
    data class Record(
        val original: String,
        val at: Long,
        val device: String,
        val reason: Reason,
        val pages: List<Int> = emptyList(),
        /** True when [device]'s local copy remained in [original] and the conflict copy holds remote's copy. */
        val localKept: Boolean = true,
    )

    /** Root sidecar storing conflict copy records, synced and merged across devices. */
    const val RECORDS_PATH = ".xnote/conflicts.json"

    fun withRecords(existing: String?, records: Map<String, Record>): String {
        val out = runCatching { JSONObject(existing ?: "{}") }.getOrDefault(JSONObject())
        for ((copy, r) in records) {
            out.put(
                copy,
                JSONObject()
                    .put("original", r.original)
                    .put("at", r.at)
                    .put("device", r.device)
                    .put("reason", r.reason.name)
                    .put("pages", JSONArray(r.pages))
                    .put("localKept", r.localKept),
            )
        }
        return out.toString()
    }

    fun recordOf(json: String, copyPath: String): Record? = runCatching {
        val o = JSONObject(json).getJSONObject(copyPath)
        val pages = o.optJSONArray("pages")
        Record(
            original = o.getString("original"),
            at = o.getLong("at"),
            device = o.getString("device"),
            reason = Reason.valueOf(o.getString("reason")),
            pages = if (pages == null) emptyList() else (0 until pages.length()).map { pages.getInt(it) },
            localKept = o.optBoolean("localKept", true),
        )
    }.getOrNull()

    fun explain(copyName: String, record: Record?): String {
        if (record == null) {
            return "Sync kept \"$copyName\" because this file was modified on two devices before syncing."
        }
        val note = "\"${record.original.substringAfterLast('/')}\""
        val dev = record.device
        return when (record.reason) {
            Reason.SAME_PAGES -> {
                val pages = pageList(record.pages)
                val keptWho = if (record.localKept) "$dev's version" else "the higher-priority/newer cloud version"
                val copyWho = if (record.localKept) "the other device's full note" else "$dev's full note"
                "$pages of $note ${if (record.pages.size == 1) "was" else "were"} edited on $dev and on another device. " +
                    "Other pages were merged automatically into $note, keeping $keptWho of ${pages.replaceFirstChar { it.lowercase() }}. " +
                    "This copy holds $copyWho so you can review and delete it when done."
            }
            Reason.BOTH_NEW ->
                if (record.localKept) {
                    "$note was created independently on $dev and another device with different content. " +
                        "$note keeps $dev's copy; this file is the other device's copy."
                } else {
                    "$note was created independently on $dev and another device with different content. " +
                        "$note kept the higher-priority/newer cloud copy; this file preserves $dev's copy."
                }
            Reason.NOT_A_NOTE ->
                if (record.localKept) {
                    "$note was edited on $dev and another device. Only .xnote bundles merge page by page, " +
                        "so $note keeps $dev's copy and this file keeps the other device's copy."
                } else {
                    "$note was edited on $dev and another device. Only .xnote bundles merge page by page, " +
                        "so $note kept the higher-priority/newer cloud copy and this file preserves $dev's copy."
                }
            else ->
                if (record.localKept) {
                    "$note changed on $dev and another device and could not be merged because " +
                        "${record.reason.why.format(dev)}. $note keeps $dev's copy; this file is the other device's copy."
                } else {
                    "$note changed on $dev and another device and could not be merged because " +
                        "${record.reason.why.format(dev)}. $note kept the higher-priority/newer cloud copy; this file preserves $dev's copy."
                }
        }
    }

    private fun pageList(pages: List<Int>): String = when (pages.size) {
        0 -> "A page"
        1 -> "Page ${pages[0]}"
        else -> "Pages ${pages.dropLast(1).joinToString(", ")} and ${pages.last()}"
    }
}
