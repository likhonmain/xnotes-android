package com.xnotes.platform

import android.content.Context
import com.xnotes.canvas.ViewOverrides
import org.json.JSONObject

/**
 * Remembers each note's last view — zoom, scroll and its View-menu overrides — keyed by
 * document identity, so a note in the granted folder reopens exactly where (and how) the
 * user left it. Held in memory and mirrored to a small JSON file ([JsonStore.viewStates]);
 * [clear]ed when the user forgets the folder, since the keys are only meaningful for that
 * folder's documents.
 */
class ViewStateStore(private val store: JsonStore) {

    class View(
        val zoom: Double,
        val scrollX: Double,
        val scrollY: Double,
        val overrides: ViewOverrides,
        // [FORK:floating] Content-space anchor, fit-width flag, viewport width, page & tool for exact cross-pane/floating restore
        val centerContentX: Double = Double.NaN,
        val centerContentY: Double = Double.NaN,
        val wasFitWidth: Boolean = false,
        val savedViewportW: Int = 0,
        val pageIndex: Int = -1,
        val toolName: String? = null,
    )

    private val views: MutableMap<String, View> = load()

    private fun load(): MutableMap<String, View> {
        val out = HashMap<String, View>()
        val o = store.read()
        for (key in o.keys()) {
            val e = o.optJSONObject(key) ?: continue
            val cx = if (e.has("cx")) e.optDouble("cx", Double.NaN) else Double.NaN
            val cy = if (e.has("cy")) e.optDouble("cy", Double.NaN) else Double.NaN
            val fitW = e.optBoolean("fitW", false)
            val vw = e.optInt("vw", 0)
            val page = e.optInt("page", -1)
            val tool = e.optString("tool", "").ifEmpty { null }
            out[key] = View(
                zoom = e.optDouble("zoom", 0.0),
                scrollX = e.optDouble("scrollX", 0.0),
                scrollY = e.optDouble("scrollY", 0.0),
                overrides = ViewOverridesJson.read(e),
                centerContentX = cx,
                centerContentY = cy,
                wasFitWidth = fitW,
                savedViewportW = vw,
                pageIndex = page,
                toolName = tool,
            )
        }
        return out
    }

    @Synchronized
    fun get(key: String): View? = views[key]

    @Synchronized
    fun put(key: String, zoom: Double, scrollX: Double, scrollY: Double, overrides: ViewOverrides) {
        val prev = views[key]
        views[key] = View(
            zoom = zoom,
            scrollX = scrollX,
            scrollY = scrollY,
            overrides = overrides,
            toolName = prev?.toolName,
        )
        store.write(toJson())
    }

    // [FORK:floating] Full view-state write including content anchor, fit flag, viewport width, page index, and selected tool
    @Synchronized
    fun putFull(
        key: String,
        zoom: Double,
        scrollX: Double,
        scrollY: Double,
        overrides: ViewOverrides,
        centerContentX: Double = Double.NaN,
        centerContentY: Double = Double.NaN,
        wasFitWidth: Boolean = false,
        savedViewportW: Int = 0,
        pageIndex: Int = -1,
        toolName: String? = null,
    ) {
        views[key] = View(
            zoom = zoom,
            scrollX = scrollX,
            scrollY = scrollY,
            overrides = overrides,
            centerContentX = centerContentX,
            centerContentY = centerContentY,
            wasFitWidth = wasFitWidth,
            savedViewportW = savedViewportW,
            pageIndex = pageIndex,
            toolName = toolName ?: views[key]?.toolName,
        )
        store.write(toJson())
    }

    /**
     * [FORK:floating] Updates zoom/scroll/anchor from a read-only viewer (e.g. Floating Window)
     * while preserving any previously saved [ViewOverrides] and selected [View.toolName].
     */
    @Synchronized
    fun putPreservingMeta(
        key: String,
        zoom: Double,
        scrollX: Double,
        scrollY: Double,
        centerContentX: Double = Double.NaN,
        centerContentY: Double = Double.NaN,
        wasFitWidth: Boolean = false,
        savedViewportW: Int = 0,
        pageIndex: Int = -1,
    ) {
        val prev = views[key]
        views[key] = View(
            zoom = zoom,
            scrollX = scrollX,
            scrollY = scrollY,
            overrides = prev?.overrides ?: ViewOverrides(),
            centerContentX = centerContentX,
            centerContentY = centerContentY,
            wasFitWidth = wasFitWidth,
            savedViewportW = savedViewportW,
            pageIndex = pageIndex,
            toolName = prev?.toolName,
        )
        store.write(toJson())
    }

    /** Forget one note's remembered view (e.g. when its file is deleted). */
    @Synchronized
    fun remove(key: String) {
        if (views.remove(key) != null) store.write(toJson())
    }

    /** Forget the remembered view for every note whose key matches [predicate] — a deleted file, or a deleted folder's whole subtree. */
    @Synchronized
    fun removeMatching(predicate: (String) -> Boolean) {
        if (views.keys.removeAll(predicate)) store.write(toJson())
    }

    /** Carry remembered views across a rename or move that changed the document id, a folder's descendants included. */
    @Synchronized
    fun rekeyTree(from: String, to: String) {
        val moves = views.keys.mapNotNull { k -> com.xnotes.core.util.DocKeys.moved(k, from, to)?.let { k to it } }
        if (moves.isEmpty()) return
        val values = moves.map { (old, _) -> views.remove(old) }
        moves.forEachIndexed { i, (_, new) -> values[i]?.let { views[new] = it } }
        store.write(toJson())
    }

    /** Forget every remembered view (e.g. when the granted folder is released). */
    @Synchronized
    fun clear() {
        views.clear()
        store.write(JSONObject())
    }

    private fun toJson(): JSONObject {
        val o = JSONObject()
        for ((k, v) in views) {
            val e = JSONObject().put("zoom", v.zoom).put("scrollX", v.scrollX).put("scrollY", v.scrollY)
            if (v.centerContentX.isFinite() && v.centerContentY.isFinite()) {
                e.put("cx", v.centerContentX).put("cy", v.centerContentY)
            }
            if (v.wasFitWidth) e.put("fitW", true)
            if (v.savedViewportW > 0) e.put("vw", v.savedViewportW)
            if (v.pageIndex >= 0) e.put("page", v.pageIndex)
            if (!v.toolName.isNullOrEmpty()) e.put("tool", v.toolName)
            o.put(k, ViewOverridesJson.write(e, v.overrides))
        }
        return o
    }

    companion object {
        @Volatile
        private var sharedInstance: ViewStateStore? = null

        /**
         * [FORK:floating] Process-wide shared store backed by `view_states.json` so primary,
         * secondary split panes, floating windows, and multi-instance windows always read and
         * write the exact same live document view states without stale caches or clobbering.
         */
        fun shared(context: Context): ViewStateStore =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: ViewStateStore(JsonStore.viewStates(context.applicationContext)).also {
                    sharedInstance = it
                }
            }
    }
}
