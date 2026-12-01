package com.xnotes.custom.tabs

import com.xnotes.core.model.Rgba
import com.xnotes.core.util.DocKeys

/**
 * Pure, immutable state operations for [OpenTab] lists.
 *
 * Every mutator accepts an optional [keyOf] normalizer (identity by default for tests,
 * `Editor.documentKey` in production) so SAF URI aliases for the same document stay deduplicated
 * and paired split tabs never lose their adjacency or pairing invariants.
 */
object TabManager {

    /**
     * Enforce list invariants:
     * - Drop blank URIs and deduplicate by [keyOf] (keeping first occurrence).
     * - Keep [OpenTab.pair] only when the immediately following entry matches its key and differs
     *   from the lead entry; clear dangling or chained pair links.
     * - Clamp split ratios into `[OpenTab.MIN_PAIR_RATIO, OpenTab.MAX_PAIR_RATIO]`.
     */
    fun normalize(
        tabs: List<OpenTab>,
        keyOf: (String) -> String = { it },
    ): List<OpenTab> {
        if (tabs.isEmpty()) return emptyList()
        val seen = HashSet<String>(tabs.size)
        val unique = ArrayList<OpenTab>(tabs.size)
        for (tab in tabs) {
            if (tab.uri.isBlank()) continue
            if (seen.add(keyOf(tab.uri))) unique.add(tab)
        }
        val out = ArrayList<OpenTab>(unique.size)
        var i = 0
        while (i < unique.size) {
            val cur = unique[i]
            val pairUri = cur.pair
            val next = unique.getOrNull(i + 1)
            val validPair = pairUri != null &&
                next != null &&
                keyOf(next.uri) == keyOf(pairUri) &&
                keyOf(cur.uri) != keyOf(next.uri)
            if (validPair) {
                val partner = next!!
                out.add(
                    cur.copy(
                        pair = partner.uri,
                        ratio = OpenTab.clampRatio(cur.ratio),
                    ),
                )
                out.add(
                    partner.copy(
                        pair = null,
                        swapped = false,
                        ratio = OpenTab.DEFAULT_PAIR_RATIO,
                    ),
                )
                i += 2
            } else {
                val cleaned = if (cur.pair != null || cur.swapped || cur.ratio != OpenTab.DEFAULT_PAIR_RATIO) {
                    cur.copy(pair = null, swapped = false, ratio = OpenTab.DEFAULT_PAIR_RATIO)
                } else {
                    cur
                }
                out.add(cleaned)
                i += 1
            }
        }
        return out
    }

    /** Collapse consecutive paired tabs into single [TabSlot.Pair] entries for strip layout. */
    fun displayEntries(
        tabs: List<OpenTab>,
        keyOf: (String) -> String = { it },
    ): List<TabSlot> {
        val clean = normalize(tabs, keyOf)
        val slots = ArrayList<TabSlot>(clean.size)
        var i = 0
        while (i < clean.size) {
            val cur = clean[i]
            if (cur.pair != null && i + 1 < clean.size) {
                slots.add(TabSlot.Pair(cur, clean[i + 1]))
                i += 2
            } else {
                slots.add(TabSlot.Single(cur))
                i += 1
            }
        }
        return slots
    }

    /** Same as [displayEntries], using a boolean [sameDocument] matcher (e.g. from UI callbacks). */
    fun displayEntriesMatching(
        tabs: List<OpenTab>,
        sameDocument: (String, String) -> Boolean,
    ): List<TabSlot> {
        val slots = ArrayList<TabSlot>(tabs.size)
        var i = 0
        while (i < tabs.size) {
            val cur = tabs[i]
            val next = tabs.getOrNull(i + 1)
            if (cur.pair != null && next != null && sameDocument(next.uri, cur.pair) && !sameDocument(cur.uri, next.uri)) {
                slots.add(TabSlot.Pair(cur, next))
                i += 2
            } else {
                slots.add(TabSlot.Single(cur))
                i += 1
            }
        }
        return slots
    }

    fun tabIndex(
        tabs: List<OpenTab>,
        uri: String,
        keyOf: (String) -> String = { it },
    ): Int {
        val key = keyOf(uri)
        return tabs.indexOfFirst { keyOf(it.uri) == key }
    }

    fun slotIndexOf(
        tabs: List<OpenTab>,
        uri: String,
        keyOf: (String) -> String = { it },
    ): Int {
        val key = keyOf(uri)
        val slots = displayEntries(tabs, keyOf)
        return slots.indexOfFirst { slot ->
            when (slot) {
                is TabSlot.Single -> keyOf(slot.tab.uri) == key
                is TabSlot.Pair -> keyOf(slot.first.uri) == key || keyOf(slot.second.uri) == key
            }
        }
    }

    /**
     * Insert a new tab at the end or update an existing matching tab in place.
     * Preserves pairing metadata, position, reading flag (when [reading] is null), and existing
     * colour code (when [color] is null and [preserveExistingColor] is true).
     */
    fun upsertOpenTab(
        tabs: List<OpenTab>,
        uri: String,
        name: String,
        color: Rgba? = null,
        reading: Boolean? = null,
        preserveExistingColor: Boolean = true,
        keyOf: (String) -> String = { it },
    ): List<OpenTab> {
        if (uri.isBlank()) return normalize(tabs, keyOf)
        val clean = normalize(tabs, keyOf)
        val key = keyOf(uri)
        val idx = clean.indexOfFirst { keyOf(it.uri) == key }
        if (idx < 0) {
            val resolvedName = name.ifBlank { uri.substringAfterLast('/').ifBlank { uri } }
            return normalize(
                clean + OpenTab(
                    uri = uri,
                    name = resolvedName,
                    color = color,
                    reading = reading ?: false,
                ),
                keyOf,
            )
        }
        val existing = clean[idx]
        val resolvedName = name.ifBlank { existing.name }
        val resolvedColor = when {
            color != null -> color
            preserveExistingColor -> existing.color
            else -> null
        }
        val updated = clean.toMutableList()
        updated[idx] = existing.copy(
            uri = uri,
            name = resolvedName,
            color = resolvedColor,
            reading = reading ?: existing.reading,
        )
        // Keep a lead tab's pair URI aligned if this entry is the second half of a split tab.
        if (idx > 0 && updated[idx - 1].pair != null && keyOf(updated[idx - 1].pair!!) == key) {
            updated[idx - 1] = updated[idx - 1].copy(pair = uri)
        }
        return normalize(updated, keyOf)
    }

    /** Update the remembered read-only state for the tab of [uri]. */
    fun setTabReading(
        tabs: List<OpenTab>,
        uri: String,
        reading: Boolean,
        keyOf: (String) -> String = { it },
    ): List<OpenTab> {
        val clean = normalize(tabs, keyOf)
        val idx = tabIndex(clean, uri, keyOf)
        if (idx < 0 || clean[idx].reading == reading) return clean
        return clean.toMutableList().also { it[idx] = it[idx].copy(reading = reading) }
    }

    /** Close the tab matching [uri]. If it belonged to a paired split tab, its partner stays open unpaired. */
    fun closeTab(
        tabs: List<OpenTab>,
        uri: String,
        keyOf: (String) -> String = { it },
    ): List<OpenTab> {
        val key = keyOf(uri)
        return normalize(tabs.filterNot { keyOf(it.uri) == key }, keyOf)
    }

    /**
     * Suggest the neighbouring tab URI to activate when closing [closingUri], or `null` if no
     * other tabs remain.
     */
    fun nextActiveUriAfterClose(
        tabs: List<OpenTab>,
        closingUri: String,
        keyOf: (String) -> String = { it },
    ): String? {
        val clean = normalize(tabs, keyOf)
        val idx = tabIndex(clean, closingUri, keyOf)
        if (idx < 0) return clean.firstOrNull()?.uri
        return (clean.getOrNull(idx + 1) ?: clean.getOrNull(idx - 1))?.uri
    }

    /**
     * Move visual slot [fromSlotIndex] atomically to [toSlotIndex] (both indices in
     * `displayEntries(tabs).indices`). Paired split slots move as one inseparable unit.
     */
    fun moveTab(
        tabs: List<OpenTab>,
        fromSlotIndex: Int,
        toSlotIndex: Int,
        keyOf: (String) -> String = { it },
    ): List<OpenTab> {
        val slots = displayEntries(tabs, keyOf)
        if (fromSlotIndex !in slots.indices) return normalize(tabs, keyOf)
        val clampedTarget = toSlotIndex.coerceIn(0, slots.lastIndex)
        if (fromSlotIndex == clampedTarget) return normalize(tabs, keyOf)
        val reordered = slots.toMutableList()
        val moved = reordered.removeAt(fromSlotIndex)
        reordered.add(clampedTarget, moved)
        return reordered.flatMap { it.tabs }
    }

    /**
     * Move the slot containing [uri] (moving both halves atomically if paired) to slot index
     * [toSlotIndex].
     */
    fun moveTab(
        tabs: List<OpenTab>,
        uri: String,
        toSlotIndex: Int,
        keyOf: (String) -> String = { it },
    ): List<OpenTab> {
        val fromSlot = slotIndexOf(tabs, uri, keyOf)
        if (fromSlot < 0) return normalize(tabs, keyOf)
        return moveTab(tabs, fromSlot, toSlotIndex, keyOf)
    }

    /** Move the slot containing [uri] to the very beginning of the tab strip. */
    fun moveTabFirst(
        tabs: List<OpenTab>,
        uri: String,
        keyOf: (String) -> String = { it },
    ): List<OpenTab> = moveTab(tabs, uri, 0, keyOf)

    /** Return split-pair info if [uri] is either half of a paired split tab, or `null` otherwise. */
    fun tabPair(
        tabs: List<OpenTab>,
        uri: String,
        keyOf: (String) -> String = { it },
    ): TabPairInfo? {
        val key = keyOf(uri)
        val pair = displayEntries(tabs, keyOf).firstOrNull { slot ->
            slot is TabSlot.Pair && (keyOf(slot.first.uri) == key || keyOf(slot.second.uri) == key)
        } as? TabSlot.Pair ?: return null
        return TabPairInfo(
            firstUri = pair.first.uri,
            secondUri = pair.second.uri,
            ratio = pair.ratio,
            swapped = pair.swapped,
        )
    }

    /**
     * Pair [firstUri] and [secondUri] into one atomic split tab, relocating [secondUri] directly
     * after [firstUri]. Any prior pairings on either document are cleanly dissolved first.
     */
    fun pairTabs(
        tabs: List<OpenTab>,
        firstUri: String,
        secondUri: String,
        ratio: Float = OpenTab.DEFAULT_PAIR_RATIO,
        swapped: Boolean = false,
        keyOf: (String) -> String = { it },
    ): List<OpenTab> {
        val firstKey = keyOf(firstUri)
        val secondKey = keyOf(secondUri)
        val clean = normalize(tabs, keyOf)
        if (firstKey == secondKey) return clean
        val unpaired = unpairTab(unpairTab(clean, firstUri, keyOf), secondUri, keyOf).toMutableList()
        val secondIdx = unpaired.indexOfFirst { keyOf(it.uri) == secondKey }
        if (secondIdx < 0) return clean
        val partner = unpaired.removeAt(secondIdx)
        val firstIdx = unpaired.indexOfFirst { keyOf(it.uri) == firstKey }
        if (firstIdx < 0) return clean
        unpaired[firstIdx] = unpaired[firstIdx].copy(
            pair = partner.uri,
            ratio = OpenTab.clampRatio(ratio),
            swapped = swapped,
        )
        unpaired.add(
            firstIdx + 1,
            partner.copy(pair = null, swapped = false, ratio = OpenTab.DEFAULT_PAIR_RATIO),
        )
        return normalize(unpaired, keyOf)
    }

    /** Dissolve the split pair containing [uri] back into two independent adjacent single tabs. */
    fun unpairTab(
        tabs: List<OpenTab>,
        uri: String,
        keyOf: (String) -> String = { it },
    ): List<OpenTab> {
        val clean = normalize(tabs, keyOf)
        val key = keyOf(uri)
        return normalize(
            clean.map { tab ->
                if (tab.pair != null && (keyOf(tab.uri) == key || keyOf(tab.pair) == key)) {
                    tab.copy(pair = null, swapped = false, ratio = OpenTab.DEFAULT_PAIR_RATIO)
                } else {
                    tab
                }
            },
            keyOf,
        )
    }

    /** Toggle which side each half appears on for the paired split tab containing [uri]. */
    fun swapTabPair(
        tabs: List<OpenTab>,
        uri: String,
        keyOf: (String) -> String = { it },
    ): List<OpenTab> {
        val clean = normalize(tabs, keyOf)
        val info = tabPair(clean, uri, keyOf) ?: return clean
        val leadIdx = tabIndex(clean, info.firstUri, keyOf)
        if (leadIdx < 0) return clean
        return clean.toMutableList().also {
            it[leadIdx] = it[leadIdx].copy(swapped = !it[leadIdx].swapped)
        }
    }

    /** Persist divider [ratio] on the paired split tab containing [uri]. */
    fun setPairRatio(
        tabs: List<OpenTab>,
        uri: String,
        ratio: Float,
        keyOf: (String) -> String = { it },
    ): List<OpenTab> {
        val clean = normalize(tabs, keyOf)
        val info = tabPair(clean, uri, keyOf) ?: return clean
        val leadIdx = tabIndex(clean, info.firstUri, keyOf)
        if (leadIdx < 0) return clean
        val clamped = OpenTab.clampRatio(ratio)
        if (clean[leadIdx].ratio == clamped) return clean
        return clean.toMutableList().also {
            it[leadIdx] = it[leadIdx].copy(ratio = clamped)
        }
    }

    /** Set or clear the colour badge on [uri] (and optionally both halves if [applyToPair] is true). */
    fun colorTab(
        tabs: List<OpenTab>,
        uri: String,
        color: Rgba?,
        applyToPair: Boolean = false,
        keyOf: (String) -> String = { it },
    ): List<OpenTab> {
        val clean = normalize(tabs, keyOf)
        val targetKeys = buildSet {
            add(keyOf(uri))
            if (applyToPair) {
                tabPair(clean, uri, keyOf)?.let {
                    add(keyOf(it.firstUri))
                    add(keyOf(it.secondUri))
                }
            }
        }
        return clean.map { tab ->
            if (keyOf(tab.uri) in targetKeys) tab.copy(color = color) else tab
        }
    }

    /** Close every tab except those matching [uris]. */
    fun keepOnlyTabs(
        tabs: List<OpenTab>,
        uris: Collection<String>,
        keyOf: (String) -> String = { it },
    ): List<OpenTab> {
        val keptKeys = uris.map(keyOf).toSet()
        return normalize(tabs.filter { keyOf(it.uri) in keptKeys }, keyOf)
    }

    /**
     * Rewrite URIs (and optional [newName]) after a document or folder rename/move, preserving
     * pairing links. Provide [rewriteDescendantUri] when moving a folder whose child tab URIs
     * also changed.
     */
    fun renameOrMoveUri(
        tabs: List<OpenTab>,
        oldUri: String,
        newUri: String,
        newName: String? = null,
        keyOf: (String) -> String = { it },
        rewriteDescendantUri: ((String) -> String?)? = null,
    ): List<OpenTab> {
        val clean = normalize(tabs, keyOf)
        val oldKey = keyOf(oldUri)
        val rewritten = clean.map { tab ->
            val tabKey = keyOf(tab.uri)
            val nextUri = when {
                tabKey == oldKey -> newUri
                rewriteDescendantUri != null -> rewriteDescendantUri(tab.uri) ?: tab.uri
                else -> tab.uri
            }
            val nextName = if (tabKey == oldKey && !newName.isNullOrBlank()) newName else tab.name
            val nextPair = tab.pair?.let { p ->
                when {
                    keyOf(p) == oldKey -> newUri
                    rewriteDescendantUri != null -> rewriteDescendantUri(p) ?: p
                    else -> p
                }
            }
            tab.copy(uri = nextUri, name = nextName, pair = nextPair)
        }
        return normalize(rewritten, keyOf)
    }

    /**
     * Drop any tab matching [folderOrDocUri] or located beneath it (via [DocKeys.within]).
     * Surviving split partners are cleanly unpaired.
     */
    fun dropUrisWithin(
        tabs: List<OpenTab>,
        folderOrDocUri: String,
        keyOf: (String) -> String = { it },
    ): List<OpenTab> {
        val rootKey = keyOf(folderOrDocUri)
        return normalize(
            tabs.filterNot { DocKeys.within(keyOf(it.uri), rootKey) },
            keyOf,
        )
    }
}
