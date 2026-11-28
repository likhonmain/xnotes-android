package com.xnotes.custom.anchor

import com.xnotes.core.model.Document
import org.json.JSONArray
import org.json.JSONObject

/**
 * Serializes [Document.anchors] as an optional `anchors.json` ZIP entry inside `.xnote` bundles.
 *
 * Official upstream XNotes safely skips unknown ZIP entries (`DocumentCodec.kt`), so notes saved
 * by this fork stay 100% readable by official XNotes, while reopening in this fork restores
 * every stroke & image anchor exactly.
 */
object AnchorCodec {
    const val ENTRY_NAME = "anchors.json"
    const val MAX_BYTES = 16 * 1024 * 1024

    fun write(doc: Document): ByteArray {
        val arr = JSONArray()
        for ((pageIdx, page) in doc.pages.withIndex()) {
            for ((itemIdx, item) in page.items.withIndex()) {
                val a = doc.anchors[item] ?: continue
                arr.put(
                    JSONObject()
                        .put("p", pageIdx)
                        .put("i", itemIdx)
                        .put("ik", item.kind)
                        .put("k", a.kind.id)
                        .put("u", a.paraUid)
                        .put("o", a.charOffset)
                        .put("dx", a.offsetX)
                        .put("dy", a.offsetY)
                        .apply { if (a.clusterId != 0L) put("c", a.clusterId) },
                )
            }
        }
        return JSONObject()
            .put("v", 1)
            .put("items", arr)
            .toString()
            .toByteArray(Charsets.UTF_8)
    }

    fun readInto(doc: Document, bytes: ByteArray) {
        val root = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull() ?: return
        val arr = root.optJSONArray("items") ?: return
        for (idx in 0 until arr.length()) {
            val o = arr.optJSONObject(idx) ?: continue
            val pageIdx = o.optInt("p", -1)
            val itemIdx = o.optInt("i", -1)
            val item = doc.pages.getOrNull(pageIdx)?.items?.getOrNull(itemIdx) ?: continue
            val expectedKind = o.optString("ik", "")
            if (expectedKind.isNotEmpty() && item.kind != expectedKind) continue
            val paraUid = o.optString("u", "")
            if (paraUid.isEmpty()) continue
            val dx = o.optDouble("dx", Double.NaN)
            val dy = o.optDouble("dy", Double.NaN)
            if (!dx.isFinite() || !dy.isFinite()) continue
            val anchor = FlowAnchor(
                kind = AnchorKind.fromId(o.optString("k", "")),
                paraUid = paraUid,
                charOffset = o.optInt("o", 0).coerceAtLeast(0),
                offsetX = dx,
                offsetY = dy,
                clusterId = o.optLong("c", 0L),
            )
            doc.anchors[item] = anchor
        }
    }
}
