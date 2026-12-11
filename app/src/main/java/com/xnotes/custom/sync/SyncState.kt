package com.xnotes.custom.sync

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Per-file and per-folder sync baseline keyed by relative path.
 *
 * Each side is compared against its own last-synced metadata rather than comparing local and
 * remote clocks directly, making sync immune to device/server clock skew.
 */
class SyncState(
    private val map: MutableMap<String, Entry> = HashMap(),
    private var scope: Scope? = null,
) {
    /** The local SAF tree URI and remote folder ID this baseline belongs to. */
    data class Scope(val tree: String, val folder: String)

    /**
     * Baseline entry for one synced file. [pages] and [doc] hold `.xnote` 3-way merge
     * fingerprints (including `anchors.json` inside [doc]); null for non-`.xnote` files.
     * [localHash] stores the local file's SHA-256 at the last sync so Android SAF/FUSE/SD
     * `lastModified` drift never triggers false conflicts.
     */
    data class Entry(
        val remoteUuid: String,
        val remoteLastModified: Long,
        val localModified: Long,
        val size: Long,
        val pages: List<String>? = null,
        val doc: String? = null,
        val localHash: String? = null,
        val lastPeriodicSyncMs: Long = 0L,
    )

    fun get(path: String): Entry? = map[path]
    fun put(path: String, entry: Entry) { map[path] = entry }
    fun remove(path: String) { map.remove(path) }

    /** Tracked file paths; tracked folders are stored with a trailing slash. */
    fun filePaths(): Set<String> = map.keys.filterTo(HashSet()) { !it.endsWith("/") }
    fun folderPaths(): Set<String> = map.keys.filter { it.endsWith("/") }.mapTo(HashSet()) { it.removeSuffix("/") }
    fun putFolder(path: String, uuid: String) { map["$path/"] = Entry(uuid, 0L, 0L, 0L) }
    fun removeFolder(path: String) { map.remove("$path/") }

    fun toJson(): JSONObject {
        val root = JSONObject()
        scope?.let { root.put(SCOPE_KEY, JSONObject().put("tree", it.tree).put("folder", it.folder)) }
        for ((path, e) in map) {
            val o = JSONObject()
                .put("remoteUuid", e.remoteUuid)
                .put("remoteLastModified", e.remoteLastModified)
                .put("localModified", e.localModified)
                .put("size", e.size)
            if (e.pages != null && e.doc != null) {
                o.put("pages", JSONArray(e.pages)).put("doc", e.doc)
            }
            if (!e.localHash.isNullOrEmpty()) {
                o.put("localHash", e.localHash)
            }
            if (e.lastPeriodicSyncMs > 0L) {
                o.put("lastPeriodicSyncMs", e.lastPeriodicSyncMs)
            }
            root.put(path, o)
        }
        return root
    }

    fun save(context: Context, serviceId: String) {
        runCatching {
            val target = file(context, serviceId)
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(toJson().toString(), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
        }
    }

    companion object {
        private const val SCOPE_KEY = "#scope"

        fun fromJson(root: JSONObject, scope: Scope): SyncState {
            val saved = root.optJSONObject(SCOPE_KEY)?.let {
                Scope(it.optString("tree", ""), it.optString("folder", ""))
            }
            if (saved != null && saved != scope) return SyncState(scope = scope)
            val map = HashMap<String, Entry>()
            for (key in root.keys()) {
                if (key == SCOPE_KEY) continue
                val o = root.optJSONObject(key) ?: continue
                val pages = o.optJSONArray("pages")?.let { arr ->
                    (0 until arr.length()).map { arr.getString(it) }
                }
                map[key] = Entry(
                    remoteUuid = o.optString("remoteUuid", ""),
                    remoteLastModified = o.optLong("remoteLastModified", 0L),
                    localModified = o.optLong("localModified", 0L),
                    size = o.optLong("size", 0L),
                    pages = pages,
                    doc = o.optString("doc", "").takeIf { it.isNotEmpty() },
                    localHash = o.optString("localHash", "").takeIf { it.isNotEmpty() },
                    lastPeriodicSyncMs = o.optLong("lastPeriodicSyncMs", 0L).coerceAtLeast(0L),
                )
            }
            return SyncState(map, scope)
        }

        /** Loads the baseline for [serviceId], discarding it if the local tree or remote folder changed. */
        fun load(context: Context, serviceId: String, scope: Scope): SyncState {
            val f = file(context, serviceId)
            if (!f.exists()) return SyncState(scope = scope)
            return runCatching { fromJson(JSONObject(f.readText(Charsets.UTF_8)), scope) }
                .getOrDefault(SyncState(scope = scope))
        }

        fun clear(context: Context, serviceId: String) {
            runCatching { file(context, serviceId).delete() }
        }

        private fun file(context: Context, serviceId: String): File {
            val dir = File(context.applicationContext.filesDir, "config").apply { mkdirs() }
            return File(dir, "${serviceId}_sync_state.json")
        }
    }
}
