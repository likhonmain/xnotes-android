package com.xnotes.custom.anchor

import com.xnotes.core.model.CanvasItem
import java.util.IdentityHashMap
import java.util.concurrent.ThreadLocalRandom

/** How an annotation or image is pinned to flowing text. */
enum class AnchorKind(val id: String) {
    /** Bound to a specific word/character/equation boundary; follows both X (wraps) and Y (lines/pages). */
    CHAR("char"),

    /** Bound to a paragraph line vertically; follows Y across lines & pages while keeping X margin position. */
    PARA("para"),

    /** Reserves vertical block space immediately after [FlowAnchor.paraUid] so text flows above & below. */
    INLINE_BLOCK("inline");

    companion object {
        fun fromId(id: String?): AnchorKind = entries.firstOrNull { it.id == id } ?: PARA
    }
}

/**
 * Persistent anchor tying a [CanvasItem] (pen stroke, highlight, shape, image, etc.) to a
 * specific flowing text paragraph ([paraUid]) and character offset ([charOffset]).
 *
 * Storing the constant offset ([offsetX], [offsetY]) from the resolved anchor reference point
 * to the item's origin makes repositioning completely drift-free across arbitrary edits,
 * page-boundary crossings, and Undo/Redo cycles.
 */
data class FlowAnchor(
    val kind: AnchorKind,
    val paraUid: String,
    val charOffset: Int,
    val offsetX: Double,
    val offsetY: Double,
    val clusterId: Long = 0L,
)

/**
 * A resizable blank handwriting space inserted between Markdown paragraphs.
 * Reserves vertical block room in `FlowLayout` and locks any S Pen strokes drawn inside it.
 */
data class FlowSpacer(
    val id: Long,
    val paraUid: String,
    val heightPx: Double,
)

/**
 * Document-owned identity map of [CanvasItem] -> [FlowAnchor], plus anchored writing spacers.
 *
 * Keeping anchors in a sidecar registry instead of mutating every [CanvasItem] subclass
 * keeps upstream merge conflicts near zero and preserves 100% `.xnote` compatibility.
 */
class AnchorRegistry {
    private val map = IdentityHashMap<CanvasItem, FlowAnchor>()
    val spacers: MutableList<FlowSpacer> = mutableListOf()

    val isEmpty: Boolean get() = map.isEmpty() && spacers.isEmpty()
    val size: Int get() = map.size

    operator fun get(item: CanvasItem): FlowAnchor? = map[item]

    operator fun set(item: CanvasItem, anchor: FlowAnchor) {
        map[item] = anchor
    }

    fun remove(item: CanvasItem): FlowAnchor? = map.remove(item)

    fun contains(item: CanvasItem): Boolean = map.containsKey(item)

    fun entries(): List<Pair<CanvasItem, FlowAnchor>> = map.entries.map { it.key to it.value }

    fun clear() {
        map.clear()
        spacers.clear()
    }

    /** Shallow identity snapshot used for undoable anchor updates. */
    fun snapshot(): IdentityHashMap<CanvasItem, FlowAnchor> = IdentityHashMap(map)

    /** Restore from a [snapshot]. */
    fun restore(snap: Map<CanvasItem, FlowAnchor>) {
        map.clear()
        map.putAll(snap)
    }

    fun snapshotSpacers(): List<FlowSpacer> = spacers.toList()

    fun restoreSpacers(snap: List<FlowSpacer>) {
        spacers.clear()
        spacers.addAll(snap)
    }

    /** Rewrite all matching anchors in place; returns true if anything changed. */
    fun transformAll(fn: (CanvasItem, FlowAnchor) -> FlowAnchor?): Boolean {
        var changed = false
        val keys = map.keys.toList()
        for (item in keys) {
            val old = map[item] ?: continue
            val next = fn(item, old)
            if (next != old) {
                changed = true
                if (next == null) map.remove(item) else map[item] = next
            }
        }
        return changed
    }

    companion object {
        private const val ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz"

        /** Generates a compact, collision-resistant 10-char base36 paragraph UID. */
        fun newUid(): String {
            val rng = ThreadLocalRandom.current()
            val chars = CharArray(10) { ALPHABET[rng.nextInt(ALPHABET.length)] }
            return String(chars)
        }
    }
}
