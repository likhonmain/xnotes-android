package com.xnotes.custom.sync

import org.json.JSONArray
import org.json.JSONObject

/**
 * Merges two versions of a JSON sidecar (`.xnote/{colors,color-names,pins,conflicts}.json`)
 * key by key for nested maps and union-deduplicated for lists. Local wins on same-key value clash.
 */
object SidecarMerge {
    fun merge(local: String, remote: String): String {
        val mine = runCatching { JSONObject(local) }.getOrDefault(JSONObject())
        val theirs = runCatching { JSONObject(remote) }.getOrDefault(JSONObject())
        val out = JSONObject(theirs.toString())
        for (k in mine.keys()) {
            val a = mine.get(k)
            val b = theirs.opt(k)
            out.put(
                k,
                when {
                    a is JSONObject && b is JSONObject -> JSONObject(b.toString()).also { merged ->
                        for (ik in a.keys()) merged.put(ik, a.get(ik))
                    }
                    a is JSONArray && b is JSONArray -> JSONArray().also { arr ->
                        val seen = HashSet<String>()
                        for (src in listOf(a, b)) {
                            for (i in 0 until src.length()) {
                                val v = src.get(i)
                                if (seen.add(v.toString())) arr.put(v)
                            }
                        }
                    }
                    else -> a
                },
            )
        }
        return out.toString()
    }
}
