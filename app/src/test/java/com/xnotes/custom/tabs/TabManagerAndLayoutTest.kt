package com.xnotes.custom.tabs

import com.xnotes.core.model.Rgba
import com.xnotes.core.tools.ToolbarItem
import com.xnotes.core.tools.ToolbarLayout
import com.xnotes.core.util.DocKeys
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabManagerAndLayoutTest {

    private fun tab(
        uri: String,
        name: String = "${uri.substringAfterLast('/')}.xnote",
        color: Rgba? = null,
        reading: Boolean = false,
        pair: String? = null,
        ratio: Float = OpenTab.DEFAULT_PAIR_RATIO,
        swapped: Boolean = false,
    ) = OpenTab(
        uri = uri,
        name = name,
        color = color,
        reading = reading,
        pair = pair,
        ratio = ratio,
        swapped = swapped,
    )

    // --- OpenTab JSON serialization ---

    @Test
    fun jsonRoundTripPreservesSinglesPairsColorsReadingAndRatio() {
        val colorA = Rgba(229, 77, 77, 255)
        val colorB = Rgba(56, 146, 243, 255)
        val original = listOf(
            tab("u1", "Alpha.xnote", color = colorA, reading = true),
            tab("u2", "Beta.pdf", color = colorB, pair = "u3", ratio = 0.35f, swapped = true),
            tab("u3", "Gamma.xcanvas"),
        )
        val json = OpenTab.listToJson(original)
        val restored = OpenTab.listFromJson(json)
        assertEquals(original, restored)
        assertEquals(original, OpenTab.listFromJsonString(json.toString()))
    }

    @Test
    fun jsonDeserializationHandlesMissingAndCorruptEntriesSafely() {
        assertEquals(emptyList<OpenTab>(), OpenTab.listFromJson(null))
        assertEquals(emptyList<OpenTab>(), OpenTab.listFromJsonString(null))
        assertEquals(emptyList<OpenTab>(), OpenTab.listFromJsonString(""))
        assertEquals(emptyList<OpenTab>(), OpenTab.listFromJsonString("{not valid json"))

        val corrupt = JSONArray()
            .put("not-an-object")
            .put(JSONObject().put("name", "MissingUri.xnote"))
            .put(JSONObject().put("uri", "   ").put("name", "BlankUri.xnote"))
            .put(
                JSONObject()
                    .put("uri", "content://notes/doc1")
                    .put("color", "#3892f3")
                    .put("pair", "content://notes/missing")
                    .put("ratio", 99.0)
                    .put("swapped", true),
            )
            .put(
                JSONObject()
                    .put("uri", "content://notes/doc1")
                    .put("name", "DuplicateIgnored.xnote"),
            )
            .put(
                JSONObject()
                    .put("uri", "content://notes/doc2")
                    .put("name", "Valid.pdf")
                    .put("color", JSONArray().put(999).put(-1).put(0)),
            )

        val parsed = OpenTab.listFromJson(corrupt)
        assertEquals(2, parsed.size)
        // Dangling pair & swapped flag are healed; missing name falls back to URI tail; hex color parses
        assertEquals("content://notes/doc1", parsed[0].uri)
        assertEquals("doc1", parsed[0].name)
        assertEquals(Rgba(0x38, 0x92, 0xF3, 255), parsed[0].color)
        assertNull(parsed[0].pair)
        assertFalse(parsed[0].swapped)
        assertEquals(OpenTab.DEFAULT_PAIR_RATIO, parsed[0].ratio, 1e-5f)
        // Invalid out-of-range color channels are safely ignored
        assertEquals("content://notes/doc2", parsed[1].uri)
        assertEquals("Valid.pdf", parsed[1].name)
        assertNull(parsed[1].color)
    }

    // --- TabManager upsert, reading, close ---

    @Test
    fun upsertAppendsNewAndUpdatesExistingInPlacePreservingPairAndColor() {
        val red = Rgba(229, 77, 77)
        val blue = Rgba(56, 146, 243)
        var tabs = TabManager.upsertOpenTab(emptyList(), "u1", "First.xnote", color = red)
        tabs = TabManager.upsertOpenTab(tabs, "u2", "Second.pdf")
        tabs = TabManager.pairTabs(tabs, "u1", "u2", ratio = 0.4f)

        // Updating u1 without color keeps red and pair intact
        tabs = TabManager.upsertOpenTab(tabs, "u1", "FirstRenamed.xnote", color = null, reading = true)
        assertEquals(2, tabs.size)
        assertEquals("FirstRenamed.xnote", tabs[0].name)
        assertEquals(red, tabs[0].color)
        assertTrue(tabs[0].reading)
        assertEquals("u2", tabs[0].pair)
        assertEquals(0.4f, tabs[0].ratio, 1e-5f)

        // Explicit color override updates color; preserveExistingColor = false clears color
        tabs = TabManager.upsertOpenTab(tabs, "u1", "FirstRenamed.xnote", color = blue)
        assertEquals(blue, tabs[0].color)
        tabs = TabManager.upsertOpenTab(tabs, "u1", "FirstRenamed.xnote", color = null, preserveExistingColor = false)
        assertNull(tabs[0].color)

        // Updating second half's URI alias rewrites lead's pair pointer cleanly
        val keyOf: (String) -> String = { it.substringBefore("?") }
        tabs = TabManager.upsertOpenTab(tabs, "u2?v=2", "Second.pdf", keyOf = keyOf)
        assertEquals("u2?v=2", tabs[0].pair)
        assertEquals("u2?v=2", tabs[1].uri)
    }

    @Test
    fun closeTabRemovesTargetAndUnpairsSurvivingPartner() {
        val initial = TabManager.pairTabs(
            listOf(tab("a"), tab("b"), tab("c")),
            "a",
            "b",
            ratio = 0.6f,
            swapped = true,
        )

        // Closing first half leaves partner unpaired
        val afterCloseFirst = TabManager.closeTab(initial, "a")
        assertEquals(listOf("b", "c"), afterCloseFirst.map { it.uri })
        assertNull(afterCloseFirst[0].pair)
        assertFalse(afterCloseFirst[0].swapped)

        // Closing second half leaves lead unpaired
        val afterCloseSecond = TabManager.closeTab(initial, "b")
        assertEquals(listOf("a", "c"), afterCloseSecond.map { it.uri })
        assertNull(afterCloseSecond[0].pair)
        assertFalse(afterCloseSecond[0].swapped)

        // Next active tab suggestion picks right neighbor, then left, then null
        assertEquals("b", TabManager.nextActiveUriAfterClose(initial, "a"))
        assertEquals("c", TabManager.nextActiveUriAfterClose(initial, "b"))
        assertEquals("b", TabManager.nextActiveUriAfterClose(initial, "c"))
        assertNull(TabManager.nextActiveUriAfterClose(listOf(tab("only")), "only"))
    }

    // --- Pairing, swapping, ratio, unpairing, displayEntries ---

    @Test
    fun pairUnpairSwapAndRatioWorkFromEitherHalf() {
        val base = listOf(tab("a"), tab("b"), tab("c"), tab("d"))

        // Self-pair is a no-op
        assertEquals(base, TabManager.pairTabs(base, "a", "a"))

        // Pair a + c relocates c directly after a
        var tabs = TabManager.pairTabs(base, "a", "c", ratio = 0.3f)
        assertEquals(listOf("a", "c", "b", "d"), tabs.map { it.uri })

        val pairFromFirst = TabManager.tabPair(tabs, "a")
        val pairFromSecond = TabManager.tabPair(tabs, "c")
        assertNotNull(pairFromFirst)
        assertEquals(pairFromFirst, pairFromSecond)
        assertEquals("a", pairFromFirst!!.firstUri)
        assertEquals("c", pairFromFirst.secondUri)
        assertEquals(0.3f, pairFromFirst.ratio, 1e-5f)
        assertFalse(pairFromFirst.swapped)
        assertNull(TabManager.tabPair(tabs, "b"))

        // displayEntries collapses pair into one TabSlot.Pair
        val slots = TabManager.displayEntries(tabs)
        assertEquals(3, slots.size)
        val pSlot = slots[0] as TabSlot.Pair
        assertEquals("a", pSlot.leftTab.uri)
        assertEquals("c", pSlot.rightTab.uri)
        assertTrue(slots[1] is TabSlot.Single)
        assertTrue(slots[2] is TabSlot.Single)

        // Swap via second half flips visual left/right halves
        tabs = TabManager.swapTabPair(tabs, "c")
        val swappedSlot = TabManager.displayEntries(tabs)[0] as TabSlot.Pair
        assertTrue(swappedSlot.swapped)
        assertEquals("c", swappedSlot.leftTab.uri)
        assertEquals("a", swappedSlot.rightTab.uri)

        // setPairRatio clamps extreme values and works via either half
        tabs = TabManager.setPairRatio(tabs, "c", 0.99f)
        assertEquals(OpenTab.MAX_PAIR_RATIO, TabManager.tabPair(tabs, "a")!!.ratio, 1e-5f)
        tabs = TabManager.setPairRatio(tabs, "a", 0.01f)
        assertEquals(OpenTab.MIN_PAIR_RATIO, TabManager.tabPair(tabs, "c")!!.ratio, 1e-5f)

        // Unpair via second half turns both back into independent singles
        tabs = TabManager.unpairTab(tabs, "c")
        assertNull(TabManager.tabPair(tabs, "a"))
        assertNull(TabManager.tabPair(tabs, "c"))
        assertEquals(4, TabManager.displayEntries(tabs).size)
    }

    // --- Atomic moveTab across singles & pairs ---

    @Test
    fun moveTabMovesSinglesAndPairedSlotsAtomicallyWithoutCorruptingPairs() {
        // Slots: [Single(a), Pair(b, c), Single(d), Single(e)]
        val base = TabManager.pairTabs(
            listOf(tab("a"), tab("b"), tab("c"), tab("d"), tab("e")),
            "b",
            "c",
            ratio = 0.65f,
            swapped = true,
        )
        assertEquals(4, TabManager.displayEntries(base).size)

        // Move Single(a) from slot 0 across Pair(b, c) to slot 1 -> [Pair(b, c), Single(a), Single(d), Single(e)]
        val aAfterPair = TabManager.moveTab(base, 0, 1)
        assertEquals(listOf("b", "c", "a", "d", "e"), aAfterPair.map { it.uri })
        val pairIntact = TabManager.tabPair(aAfterPair, "b")
        assertNotNull(pairIntact)
        assertEquals("c", pairIntact!!.secondUri)
        assertEquals(0.65f, pairIntact.ratio, 1e-5f)
        assertTrue(pairIntact.swapped)

        // Move Single(d) from slot 2 backward to slot 0 -> [Single(d), Single(a), Pair(b, c), Single(e)]
        val dToStart = TabManager.moveTab(base, 2, 0)
        assertEquals(listOf("d", "a", "b", "c", "e"), dToStart.map { it.uri })
        assertNotNull(TabManager.tabPair(dToStart, "c"))

        // Move Pair(b, c) atomically to the very end (slot 3)
        val pairToEnd = TabManager.moveTab(base, 1, 3)
        assertEquals(listOf("a", "d", "e", "b", "c"), pairToEnd.map { it.uri })
        val endPair = TabManager.tabPair(pairToEnd, "b")!!
        assertEquals("c", endPair.secondUri)
        assertEquals(0.65f, endPair.ratio, 1e-5f)
        assertTrue(endPair.swapped)

        // moveTabFirst using the SECOND half ("c") moves the entire pair atomically to slot 0
        val pairToFirst = TabManager.moveTabFirst(pairToEnd, "c")
        assertEquals(listOf("b", "c", "a", "d", "e"), pairToFirst.map { it.uri })
        assertEquals(0, TabManager.slotIndexOf(pairToFirst, "b"))
        assertEquals(0, TabManager.slotIndexOf(pairToFirst, "c"))
        assertNotNull(TabManager.tabPair(pairToFirst, "b"))
    }

    // --- Color, keepOnly, renameOrMoveUri, dropUrisWithin ---

    @Test
    fun colorTabKeepOnlyRenameAndDropWithinMaintainInvariants() {
        val teal = Rgba(38, 166, 154)
        val base = TabManager.pairTabs(
            listOf(
                tab("auth|folder/a.xnote", "a.xnote"),
                tab("auth|folder/sub/b.pdf", "b.pdf"),
                tab("auth|folder2/c.xcanvas", "c.xcanvas"),
                tab("auth|root/d.xnote", "d.xnote"),
            ),
            "auth|folder/a.xnote",
            "auth|folder/sub/b.pdf",
            ratio = 0.45f,
        )

        // colorTab with applyToPair = true colors both halves
        val colored = TabManager.colorTab(base, "auth|folder/a.xnote", teal, applyToPair = true)
        assertEquals(teal, colored[0].color)
        assertEquals(teal, colored[1].color)
        assertNull(colored[2].color)

        // renameOrMoveUri on second half updates both its URI/name AND first half's pair pointer
        val renamedSecond = TabManager.renameOrMoveUri(
            colored,
            oldUri = "auth|folder/sub/b.pdf",
            newUri = "auth|folder/sub/b_new.pdf",
            newName = "b_new.pdf",
        )
        assertEquals("auth|folder/sub/b_new.pdf", renamedSecond[0].pair)
        assertEquals("auth|folder/sub/b_new.pdf", renamedSecond[1].uri)
        assertEquals("b_new.pdf", renamedSecond[1].name)
        assertNotNull(TabManager.tabPair(renamedSecond, "auth|folder/a.xnote"))

        // Folder move rewrites descendant URIs and descendant pair pointers together
        val folderMoved = TabManager.renameOrMoveUri(
            renamedSecond,
            oldUri = "auth|folder",
            newUri = "auth|archive/folder",
            rewriteDescendantUri = { uri -> DocKeys.moved(uri, "auth|folder", "auth|archive/folder") },
        )
        assertEquals("auth|archive/folder/a.xnote", folderMoved[0].uri)
        assertEquals("auth|archive/folder/sub/b_new.pdf", folderMoved[0].pair)
        assertEquals("auth|archive/folder/sub/b_new.pdf", folderMoved[1].uri)
        assertEquals("auth|folder2/c.xcanvas", folderMoved[2].uri)

        // dropUrisWithin removes folder descendants without touching sibling prefix "folder2"
        val afterDropSub = TabManager.dropUrisWithin(base, "auth|folder/sub")
        assertEquals(
            listOf("auth|folder/a.xnote", "auth|folder2/c.xcanvas", "auth|root/d.xnote"),
            afterDropSub.map { it.uri },
        )
        // Surviving partner "a" is cleanly unpaired
        assertNull(afterDropSub[0].pair)

        val afterDropFolder = TabManager.dropUrisWithin(base, "auth|folder")
        assertEquals(
            listOf("auth|folder2/c.xcanvas", "auth|root/d.xnote"),
            afterDropFolder.map { it.uri },
        )

        // keepOnlyTabs drops everything else and unpairs partial survivors
        val kept = TabManager.keepOnlyTabs(base, listOf("auth|folder/a.xnote", "auth|root/d.xnote"))
        assertEquals(listOf("auth|folder/a.xnote", "auth|root/d.xnote"), kept.map { it.uri })
        assertNull(kept[0].pair)
    }

    // --- TabReorderMath gap-opening geometry ---

    @Test
    fun reorderMathOpensExactNonOverlappingGapForEqualAndMixedWidths() {
        // Mixed widths: Single(120), Pair(200), Single(120), gap = 4, pad = 6
        val geom = TabReorderMath.layoutSlots(
            widthsPx = floatArrayOf(120f, 200f, 120f),
            startPadPx = 6f,
            endPadPx = 6f,
            gapPx = 4f,
        )
        assertEquals(6f, geom.leftPx[0], 1e-4f)
        assertEquals(130f, geom.leftPx[1], 1e-4f)
        assertEquals(334f, geom.leftPx[2], 1e-4f)

        // 1. Drag Pair(slot 1) to start: pos(0)=6, pos(1)=130 -> midpoint=68
        assertEquals(1, TabReorderMath.targetSlotIndex(geom, fromIndex = 1, draggedLeftContentX = 68.5f))
        val targetStart = TabReorderMath.targetSlotIndex(geom, fromIndex = 1, draggedLeftContentX = 67.5f)
        assertEquals(0, targetStart)
        val s0Shift = TabReorderMath.siblingDisplacementPx(geom, fromIndex = 1, targetIndex = 0, index = 0)
        val s2Shift = TabReorderMath.siblingDisplacementPx(geom, fromIndex = 1, targetIndex = 0, index = 2)
        assertEquals(204f, s0Shift, 1e-4f) // Single(0) slides right by 200 + 4
        assertEquals(0f, s2Shift, 1e-4f)
        val gapStart = TabReorderMath.gapLeftPx(geom, fromIndex = 1, targetIndex = 0)
        assertEquals(6f, gapStart, 1e-4f)
        // Gap right edge (6 + 200 = 206) + gap (4) == shifted Single(0) left edge (6 + 204 = 210)
        assertEquals(geom.leftPx[0] + s0Shift, gapStart + geom.widthPx[1] + geom.gapPx, 1e-4f)

        // 2. Drag Single(slot 0) past Pair(slot 1) to slot 1: pos(0)=6, pos(1)=210 -> midpoint=108
        assertEquals(0, TabReorderMath.targetSlotIndex(geom, fromIndex = 0, draggedLeftContentX = 107.5f))
        val targetMid = TabReorderMath.targetSlotIndex(geom, fromIndex = 0, draggedLeftContentX = 108.5f)
        assertEquals(1, targetMid)
        val pairShift = TabReorderMath.siblingDisplacementPx(geom, fromIndex = 0, targetIndex = 1, index = 1)
        assertEquals(-124f, pairShift, 1e-4f) // Pair slides left to x = 6
        val gapMid = TabReorderMath.gapLeftPx(geom, fromIndex = 0, targetIndex = 1)
        assertEquals(210f, gapMid, 1e-4f)
        // Shifted Pair right edge (6 + 200 = 206) + gap (4) == gapMid (210)
        assertEquals(gapMid, geom.leftPx[1] + pairShift + geom.widthPx[1] + geom.gapPx, 1e-4f)
        // Gap right edge (210 + 120 = 330) + gap (4) == unshifted Single(2) left edge (334)
        assertEquals(geom.leftPx[2], gapMid + geom.widthPx[0] + geom.gapPx, 1e-4f)

        // 3. Drag Single(slot 0) to very end (slot 2): pos(1)=210, pos(2)=334 -> midpoint=272
        assertEquals(1, TabReorderMath.targetSlotIndex(geom, fromIndex = 0, draggedLeftContentX = 271.5f))
        val targetEnd = TabReorderMath.targetSlotIndex(geom, fromIndex = 0, draggedLeftContentX = 272.5f)
        assertEquals(2, targetEnd)
        val gapEnd = TabReorderMath.gapLeftPx(geom, fromIndex = 0, targetIndex = 2)
        assertEquals(334f, gapEnd, 1e-4f)
        val s2LeftShift = TabReorderMath.siblingDisplacementPx(geom, fromIndex = 0, targetIndex = 2, index = 2)
        assertEquals(gapEnd, geom.leftPx[2] + s2LeftShift + geom.widthPx[2] + geom.gapPx, 1e-4f)
    }

    @Test
    fun mixedWidthTwoSlotReorderFlipsAtExactHalfTravel() {
        // [Single(216), Pair(356.4)] -> dragging Pair left reaches index 0 at 50% travel (and near bezel)
        val singleThenPair = TabReorderMath.layoutSlots(
            widthsPx = floatArrayOf(216f, 356.4f),
            startPadPx = 6f,
            endPadPx = 6f,
            gapPx = 4f,
        )
        // pos(0) = 6, pos(1) = 226 -> exact 50% travel midpoint = 116
        assertEquals(1, TabReorderMath.targetSlotIndex(singleThenPair, fromIndex = 1, draggedLeftContentX = 117f))
        assertEquals(0, TabReorderMath.targetSlotIndex(singleThenPair, fromIndex = 1, draggedLeftContentX = 115f))
        // Grabbing Pair's left tab (grabOffsetX = 40) and dragging to left bezel (fingerContentX = 0) easily hits index 0
        val bezelClampedLeft = TabReorderMath.clampedDraggedLeftPx(
            singleThenPair, fromIndex = 1, rawLeftPx = 0f - 40f, startPadPx = 6f, endPadPx = 6f,
        )
        assertEquals(0, TabReorderMath.targetSlotIndex(singleThenPair, fromIndex = 1, draggedLeftContentX = bezelClampedLeft))

        // [Pair(356.4), Single(216)] -> dragging Pair right reaches lastIndex (1) at 50% travel
        val pairThenSingle = TabReorderMath.layoutSlots(
            widthsPx = floatArrayOf(356.4f, 216f),
            startPadPx = 6f,
            endPadPx = 6f,
            gapPx = 4f,
        )
        // pos(0) = 6, pos(1) = 366.4 + 216 - 356.4 = 226 -> exact 50% travel midpoint = 116
        assertEquals(0, TabReorderMath.targetSlotIndex(pairThenSingle, fromIndex = 0, draggedLeftContentX = 115f))
        assertEquals(1, TabReorderMath.targetSlotIndex(pairThenSingle, fromIndex = 0, draggedLeftContentX = 117f))

        // Equal-width tabs also flip cleanly at 50% travel (not >100%)
        val equal = TabReorderMath.layoutSlots(
            widthsPx = floatArrayOf(150f, 150f, 150f),
            startPadPx = 6f,
            endPadPx = 6f,
            gapPx = 4f,
        )
        // pos = [6, 160, 314] -> midpoints = 83, 237
        assertEquals(1, TabReorderMath.targetSlotIndex(equal, fromIndex = 1, draggedLeftContentX = 83.5f))
        assertEquals(0, TabReorderMath.targetSlotIndex(equal, fromIndex = 1, draggedLeftContentX = 82.5f))
        assertEquals(1, TabReorderMath.targetSlotIndex(equal, fromIndex = 1, draggedLeftContentX = 236.5f))
        assertEquals(2, TabReorderMath.targetSlotIndex(equal, fromIndex = 1, draggedLeftContentX = 237.5f))
    }

    // --- ToolbarLayout integration for ToolbarItem.TABS ---

    @Test
    fun tabsItemIsLastInEnumAndDefaultsRightAfterHomeOnNoteAndCanvas() {
        assertEquals(ToolbarItem.TABS, ToolbarItem.entries.last())
        assertTrue(ToolbarItem.TABS in ToolbarLayout.NOTE_ITEMS)
        assertTrue(ToolbarItem.TABS in ToolbarLayout.CANVAS_ITEMS)

        assertEquals(
            listOf(ToolbarItem.HOME, ToolbarItem.TABS, ToolbarItem.TITLE),
            ToolbarLayout.DEFAULT.sections[0].entries.map { it.item },
        )
        assertEquals(
            listOf(ToolbarItem.HOME, ToolbarItem.TABS, ToolbarItem.TITLE),
            ToolbarLayout.CANVAS_DEFAULT.sections[0].entries.map { it.item },
        )
    }

    @Test
    fun legacyLayoutsMigrateTabsRightAfterHomeAndSupportHidingAndMoving() {
        // Legacy note layout stored before TABS existed (even with HOME moved into section 2)
        val legacyNoteRaw = ToolbarLayout.DEFAULT.sections.map { s ->
            s.entries.filterNot { it.item == ToolbarItem.TABS }.map { it.item.id to it.visible }
        }
        val migratedNote = ToolbarLayout.fromRaw(legacyNoteRaw)
        val noteSec0 = migratedNote.sections[0].entries.map { it.item }
        assertEquals(noteSec0.indexOf(ToolbarItem.HOME) + 1, noteSec0.indexOf(ToolbarItem.TABS))
        assertTrue(migratedNote.sections[0].entries.single { it.item == ToolbarItem.TABS }.visible)

        // Legacy canvas layout stored before TABS existed
        val legacyCanvasRaw = ToolbarLayout.CANVAS_DEFAULT.sections.map { s ->
            s.entries.filterNot { it.item == ToolbarItem.TABS }.map { it.item.id to it.visible }
        }
        val migratedCanvas = ToolbarLayout.fromRaw(
            legacyCanvasRaw,
            ToolbarLayout.CANVAS_ITEMS,
            ToolbarLayout.CANVAS_DEFAULT,
        )
        val canvasSec0 = migratedCanvas.sections[0].entries.map { it.item }
        assertEquals(canvasSec0.indexOf(ToolbarItem.HOME) + 1, canvasSec0.indexOf(ToolbarItem.TABS))

        // Minimal legacy canvas layout preserves [WAND, TAPE, SHAPE] prefix AND inserts TABS after HOME
        val minimalCanvas = ToolbarLayout.fromRaw(
            listOf(listOf("wand" to true, "shape" to true)),
            ToolbarLayout.CANVAS_ITEMS,
            ToolbarLayout.CANVAS_DEFAULT,
        )
        val minimalItems = minimalCanvas.sections.flatMap { it.entries }.map { it.item }
        assertEquals(listOf(ToolbarItem.WAND, ToolbarItem.TAPE, ToolbarItem.SHAPE), minimalItems.take(3))
        assertEquals(minimalItems.indexOf(ToolbarItem.HOME) + 1, minimalItems.indexOf(ToolbarItem.TABS))

        // Hiding TABS persists cleanly through raw serialization
        val tabsIdx = migratedNote.sections[0].entries.indexOfFirst { it.item == ToolbarItem.TABS }
        val hidden = migratedNote.toggleVisible(0, tabsIdx)
        assertFalse(hidden.sections[0].entries[tabsIdx].visible)
        val roundTrippedHidden = ToolbarLayout.fromRaw(
            hidden.sections.map { s -> s.entries.map { it.item.id to it.visible } },
        )
        assertFalse(roundTrippedHidden.sections[0].entries.single { it.item == ToolbarItem.TABS }.visible)

        // Moving TABS to another section persists cleanly through raw serialization
        val moved = migratedNote.moveItem(fromSection = 0, fromIndex = tabsIdx, toSection = 1, toIndex = 0)
        assertTrue(moved.sections[0].entries.none { it.item == ToolbarItem.TABS })
        assertEquals(ToolbarItem.TABS, moved.sections[1].entries[0].item)
        val roundTrippedMoved = ToolbarLayout.fromRaw(
            moved.sections.map { s -> s.entries.map { it.item.id to it.visible } },
        )
        assertEquals(ToolbarItem.TABS, roundTrippedMoved.sections[1].entries[0].item)
    }
}
