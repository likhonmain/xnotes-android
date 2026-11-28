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
        val root = JSONObject()
            .put("v", 1)
            .put("items", arr)
        if (doc.anchors.spacers.isNotEmpty()) {
            val spArr = JSONArray()
            for (s in doc.anchors.spacers) {
                spArr.put(
                    JSONObject()
                        .put("id", s.id)
                        .put("u", s.paraUid)
                        .put("h", s.heightPx),
                )
            }
            root.put("spacers", spArr)
        }
        return root
            .toString()
            .toByteArray(Charsets.UTF_8)
    }

    fun readInto(doc: Document, bytes: ByteArray) {
        val root = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull() ?: return
        val arr = root.optJSONArray("items")
        if (arr != null) {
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
                val cid = o.optLong("c", 0L)
                val anchor = FlowAnchor(
                    kind = AnchorKind.fromId(o.optString("k", "")),
                    paraUid = paraUid,
                    charOffset = o.optInt("o", 0).coerceAtLeast(0),
                    offsetX = dx,
                    offsetY = dy,
                    clusterId = cid,
                )
                doc.anchors[item] = anchor
                AnchorEngine.ensureClusterCounterAbove(cid)
            }
        }
        val spArr = root.optJSONArray("spacers")
        if (spArr != null) {
            for (idx in 0 until spArr.length()) {
                val o = spArr.optJSONObject(idx) ?: continue
                val id = o.optLong("id", 0L)
                val paraUid = o.optString("u", "")
                val h = o.optDouble("h", Double.NaN)
                if (id <= 0L || paraUid.isEmpty() || !h.isFinite() || h <= 0.0) continue
                doc.anchors.spacers.add(
                    FlowSpacer(
                        id = id,
                        paraUid = paraUid,
                        heightPx = h.coerceIn(AnchorEngine.MIN_SPACER_HEIGHT_PX, AnchorEngine.MAX_SPACER_HEIGHT_PX),
                    ),
                )
                AnchorEngine.ensureClusterCounterAbove(id)
            }
        }
    }
}
