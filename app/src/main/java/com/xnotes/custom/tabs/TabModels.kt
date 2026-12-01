package com.xnotes.custom.tabs

import com.xnotes.core.model.Rgba
import org.json.JSONArray
import org.json.JSONObject

/**
 * One open document tracked in the tab strip.
 *
 * A paired split tab is represented by two consecutive [OpenTab] entries where the first (lead)
 * entry sets [pair] to its partner's URI along with the saved split [ratio] and [swapped] side
 * order. All list mutations go through [TabManager] to keep pairing invariants intact.
 */
data class OpenTab(
    val uri: String,
    val name: String,
    val color: Rgba? = null,
    val reading: Boolean = false,
    val pair: String? = null,
    val ratio: Float = DEFAULT_PAIR_RATIO,
    val swapped: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("uri", uri)
        put("name", name)
        color?.let {
            put(
                "color",
                JSONArray().put(it.r).put(it.g).put(it.b).put(it.a),
            )
        }
        if (reading) put("reading", true)
        pair?.let { put("pair", it) }
        if (pair != null || ratio != DEFAULT_PAIR_RATIO) {
            put("ratio", clampRatio(ratio).toDouble())
        }
        if (swapped) put("swapped", true)
    }

    companion object {
        const val MIN_PAIR_RATIO = 0.18f
        const val MAX_PAIR_RATIO = 0.82f
        const val DEFAULT_PAIR_RATIO = 0.5f

        fun clampRatio(ratio: Float): Float =
            if (ratio.isFinite()) ratio.coerceIn(MIN_PAIR_RATIO, MAX_PAIR_RATIO) else DEFAULT_PAIR_RATIO

        /**
         * Forgiving JSON deserializer: returns `null` if [o] is missing a usable `uri`, and
         * safely ignores malformed optional fields.
         */
        fun fromJson(o: JSONObject?): OpenTab? {
            if (o == null) return null
            val uri = o.optString("uri", "").trim()
            if (uri.isEmpty()) return null
            val rawName = o.optString("name", "")
            val name = rawName.ifBlank { uri.substringAfterLast('/').ifBlank { uri } }
            val color = parseColor(o)
            val reading = o.optBoolean("reading", false)
            val pair = if (o.has("pair") && !o.isNull("pair")) {
                o.optString("pair", "").trim().takeIf { it.isNotEmpty() }
            } else {
                null
            }
            val ratio = if (o.has("ratio") && !o.isNull("ratio")) {
                val parsed = o.optDouble("ratio", DEFAULT_PAIR_RATIO.toDouble())
                if (parsed.isFinite()) clampRatio(parsed.toFloat()) else DEFAULT_PAIR_RATIO
            } else {
                DEFAULT_PAIR_RATIO
            }
            val swapped = o.optBoolean("swapped", false)
            return OpenTab(
                uri = uri,
                name = name,
                color = color,
                reading = reading,
                pair = pair,
                ratio = ratio,
                swapped = swapped,
            )
        }

        fun listToJson(tabs: List<OpenTab>): JSONArray =
            JSONArray().apply { tabs.forEach { put(it.toJson()) } }

        fun listFromJson(
            arr: JSONArray?,
            keyOf: (String) -> String = { it },
        ): List<OpenTab> {
            if (arr == null) return emptyList()
            val out = ArrayList<OpenTab>(arr.length())
            for (i in 0 until arr.length()) {
                val parsed = fromJson(arr.optJSONObject(i)) ?: continue
                out.add(parsed)
            }
            return TabManager.normalize(out, keyOf)
        }

        /** Parse a raw JSON array string, returning an empty list if missing or corrupt. */
        fun listFromJsonString(
            raw: String?,
            keyOf: (String) -> String = { it },
        ): List<OpenTab> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                listFromJson(JSONArray(raw), keyOf)
            } catch (_: Exception) {
                emptyList()
            }
        }

        private fun parseColor(o: JSONObject): Rgba? {
            if (!o.has("color") || o.isNull("color")) return null
            val arr = o.optJSONArray("color")
            if (arr != null && arr.length() >= 3) {
                val r = arr.optInt(0, -1)
                val g = arr.optInt(1, -1)
                val b = arr.optInt(2, -1)
                if (r in 0..255 && g in 0..255 && b in 0..255) {
                    val a = if (arr.length() >= 4) arr.optInt(3, 255).coerceIn(0, 255) else 255
                    return Rgba(r, g, b, a)
                }
            }
            val hex = o.optString("color", "")
            return Rgba.fromHex(hex)
        }
    }
}

/** A visual slot in the tab strip: either a single document or an atomic paired split tab. */
sealed interface TabSlot {
    val lead: OpenTab
    val primaryUri: String get() = lead.uri
    val tabs: List<OpenTab>
    val tabCount: Int

    data class Single(val tab: OpenTab) : TabSlot {
        override val lead: OpenTab get() = tab
        override val tabs: List<OpenTab> get() = listOf(tab)
        override val tabCount: Int get() = 1
    }

    data class Pair(val first: OpenTab, val second: OpenTab) : TabSlot {
        override val lead: OpenTab get() = first
        override val tabs: List<OpenTab> get() = listOf(first, second)
        override val tabCount: Int get() = 2

        /** Left/top visual tab according to [OpenTab.swapped]. */
        val leftTab: OpenTab get() = if (first.swapped) second else first

        /** Right/bottom visual tab according to [OpenTab.swapped]. */
        val rightTab: OpenTab get() = if (first.swapped) first else second

        val ratio: Float get() = OpenTab.clampRatio(first.ratio)
        val swapped: Boolean get() = first.swapped
    }
}

/** Resolved metadata for a paired split tab. */
data class TabPairInfo(
    val firstUri: String,
    val secondUri: String,
    val ratio: Float,
    val swapped: Boolean,
)
