package com.xnotes.custom.export

import com.xnotes.core.tools.ToolbarItem
import com.xnotes.core.tools.ToolbarLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageRangeParserTest {

    @Test
    fun parsesSinglePagesRangesAndMixedSyntax() {
        assertEquals(PageRangeParser.ParseResult.Valid(setOf(0)), PageRangeParser.parse("1", 10))
        assertEquals(PageRangeParser.ParseResult.Valid(setOf(1, 2, 3, 4, 7)), PageRangeParser.parse("2-5, 8", 10))
        assertEquals(PageRangeParser.ParseResult.Valid(setOf(0, 2, 3, 4, 8)), PageRangeParser.parse(" 1 ; 3 - 5 , 9 ", 10))
        assertEquals(PageRangeParser.ParseResult.Valid(setOf(1, 2, 3)), PageRangeParser.parse("2\u20134", 10))
        assertEquals(PageRangeParser.ParseResult.Valid(setOf(1, 2, 3)), PageRangeParser.parse("2\u20144", 10))
    }

    @Test
    fun deduplicatesAndSortsOutOfOrderRanges() {
        val result = PageRangeParser.parse("8, 2-5, 3, 4-6", 10)
        assertEquals(PageRangeParser.ParseResult.Valid(setOf(1, 2, 3, 4, 5, 7)), result)
        assertEquals(listOf(1, 2, 3, 4, 5, 7), (result as PageRangeParser.ParseResult.Valid).pages.toList())
    }

    @Test
    fun handlesBlankAndInProgressTypingGracefully() {
        assertEquals(PageRangeParser.ParseResult.Valid(emptySet()), PageRangeParser.parse("", 10))
        assertEquals(PageRangeParser.ParseResult.Valid(emptySet()), PageRangeParser.parse("   ", 10))
        assertEquals(PageRangeParser.ParseResult.Valid(setOf(1, 2, 3, 4)), PageRangeParser.parse("2-5, ", 10))
        assertEquals(PageRangeParser.ParseResult.Incomplete(emptySet()), PageRangeParser.parse("2-", 10))
        assertEquals(PageRangeParser.ParseResult.Incomplete(setOf(0, 2)), PageRangeParser.parse("1, 3, 5-", 10))
    }

    @Test
    fun rejectsOutOfRangeReversedAndMalformedInputs() {
        val zero = PageRangeParser.parse("0", 10)
        assertTrue(zero is PageRangeParser.ParseResult.Error && zero.kind == PageRangeParser.ErrorKind.OUT_OF_RANGE)

        val high = PageRangeParser.parse("2-11", 10)
        assertTrue(high is PageRangeParser.ParseResult.Error && high.kind == PageRangeParser.ErrorKind.OUT_OF_RANGE)

        val reversed = PageRangeParser.parse("5-2", 10)
        assertTrue(reversed is PageRangeParser.ParseResult.Error && reversed.kind == PageRangeParser.ErrorKind.REVERSED_RANGE)

        for (bad in listOf("abc", "2-3-4", "-2", "2,,5", ",2", "2-, 5", "1-x")) {
            val res = PageRangeParser.parse(bad, 10)
            assertTrue("Expected error for '$bad' but got $res", res is PageRangeParser.ParseResult.Error)
        }

        val emptyDoc = PageRangeParser.parse("1", 0)
        assertTrue(emptyDoc is PageRangeParser.ParseResult.Error && emptyDoc.kind == PageRangeParser.ErrorKind.OUT_OF_RANGE)
        assertEquals(PageRangeParser.ParseResult.Valid(emptySet()), PageRangeParser.parse("", 0))
    }

    @Test
    fun formatsAndRoundTripsCanonicalRanges() {
        assertEquals("", PageRangeParser.format(emptySet(), 10))
        assertEquals("3", PageRangeParser.format(setOf(2), 10))
        assertEquals("2-5, 8", PageRangeParser.format(setOf(7, 1, 3, 2, 4), 10))
        assertEquals("1-2, 4, 6-8", PageRangeParser.format(setOf(0, 1, 3, 5, 6, 7), 10))

        val cases = listOf(
            setOf(0),
            setOf(9),
            setOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9),
            setOf(0, 2, 4, 6, 8),
            setOf(1, 2, 3, 6, 7, 9),
        )
        for (c in cases) {
            val formatted = PageRangeParser.format(c, 10)
            assertEquals(PageRangeParser.ParseResult.Valid(c), PageRangeParser.parse(formatted, 10))
        }
    }

    @Test
    fun selectiveExportToolbarItemWorksInNoteAndCanvasCustomizers() {
        assertTrue(ToolbarItem.EXPORT in ToolbarLayout.NOTE_ITEMS)
        assertTrue(ToolbarItem.EXPORT in ToolbarLayout.CANVAS_ITEMS)

        val noteRawLegacy = ToolbarLayout.DEFAULT.sections.map { s ->
            s.entries.filterNot { it.item == ToolbarItem.EXPORT }.map { it.item.id to it.visible }
        }
        val migratedNote = ToolbarLayout.fromRaw(noteRawLegacy)
        val noteSec = migratedNote.sections.first { s -> s.entries.any { it.item == ToolbarItem.IMAGE } }
        val noteItems = noteSec.entries.map { it.item }
        assertEquals(noteItems.indexOf(ToolbarItem.IMAGE) + 1, noteItems.indexOf(ToolbarItem.EXPORT))

        val canvasRawLegacy = ToolbarLayout.CANVAS_DEFAULT.sections.map { s ->
            s.entries.filterNot { it.item == ToolbarItem.EXPORT }.map { it.item.id to it.visible }
        }
        val migratedCanvas = ToolbarLayout.fromRaw(canvasRawLegacy, ToolbarLayout.CANVAS_ITEMS, ToolbarLayout.CANVAS_DEFAULT)
        val canvasSec = migratedCanvas.sections.first { s -> s.entries.any { it.item == ToolbarItem.IMAGE } }
        val canvasItems = canvasSec.entries.map { it.item }
        assertEquals(canvasItems.indexOf(ToolbarItem.IMAGE) + 1, canvasItems.indexOf(ToolbarItem.EXPORT))

        // Verify toggling visibility persists cleanly
        val secIdx = migratedNote.sections.indexOf(noteSec)
        val exportIdx = noteItems.indexOf(ToolbarItem.EXPORT)
        val hidden = migratedNote.toggleVisible(secIdx, exportIdx)
        assertFalse(hidden.sections[secIdx].entries[exportIdx].visible)
    }
}
