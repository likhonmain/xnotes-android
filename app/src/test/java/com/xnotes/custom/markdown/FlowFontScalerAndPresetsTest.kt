package com.xnotes.custom.markdown

import com.xnotes.core.model.Rgba
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.ParaAlign
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.Run
import com.xnotes.core.text.TextFlow
import com.xnotes.settings.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowFontScalerAndPresetsTest {

    private fun markdownSampleFlow(basePt: Double = 13.0, leadingEmpty: Boolean = true): TextFlow {
        return TextFlow().apply {
            defaultSizePt = basePt
            if (leadingEmpty) {
                // Reproduces the exact bug where an empty leading paragraph pinned the readout to 13pt
                paragraphs += Paragraph()
            }
            paragraphs += Paragraph(
                runs = mutableListOf(Run("Chapter Title", Paragraph.HEADING_STYLE)),
                headingLevel = 1,
            )
            paragraphs += Paragraph(
                runs = mutableListOf(Run("Section Heading", Paragraph.HEADING_STYLE)),
                headingLevel = 2,
            )
            paragraphs += Paragraph(
                runs = mutableListOf(Run("Subsection", Paragraph.HEADING_STYLE)),
                headingLevel = 3,
            )
            paragraphs += Paragraph(
                runs = mutableListOf(Run("Normal body text here.", CharStyle.DEFAULT)),
                headingLevel = 0,
            )
        }
    }

    @Test
    fun selectAll_repeatedDecrementAndIncrement_preservesProportionalHeadings() {
        val flow = markdownSampleFlow(basePt = 13.0, leadingEmpty = true)
        val all = FlowRange(FlowPos.START, flow.endPos())
        assertTrue(FlowFontScaler.coversAll(flow, all))
        assertEquals(13.0, FlowFontScaler.shownSizePt(flow, all, null), 1e-6)

        // Step down repeatedly: 13 -> 12 -> 11 -> 10
        val cmd1 = FlowFontScaler.adjustSize(flow, all, -1.0)
        assertNotNull(cmd1)
        assertEquals(12.0, flow.defaultSizePt, 1e-6)
        assertEquals(12.0, FlowFontScaler.shownSizePt(flow, all, null), 1e-6)
        assertEquals(24.0, flow.paragraphs[1].textSizePt(flow), 1e-6) // H1 = 2.0x
        assertEquals(21.0, flow.paragraphs[2].textSizePt(flow), 1e-6) // H2 = 1.75x
        assertEquals(12.0 * 1.32, flow.paragraphs[3].textSizePt(flow), 1e-6) // H3 = 1.32x
        assertEquals(12.0, flow.paragraphs[4].textSizePt(flow), 1e-6) // Body = 1.0x
        // Headings MUST keep sizePt == null (not flattened!)
        assertNull(flow.paragraphs[1].runs[0].style.sizePt)
        assertNull(flow.paragraphs[2].runs[0].style.sizePt)
        assertNull(flow.paragraphs[3].runs[0].style.sizePt)

        val cmd2 = FlowFontScaler.adjustSize(flow, all, -1.0)
        assertNotNull(cmd2)
        assertEquals(11.0, flow.defaultSizePt, 1e-6)
        assertEquals(22.0, flow.paragraphs[1].textSizePt(flow), 1e-6)

        val cmd3 = FlowFontScaler.adjustSize(flow, all, -1.0)
        assertNotNull(cmd3)
        assertEquals(10.0, flow.defaultSizePt, 1e-6)
        assertEquals(20.0, flow.paragraphs[1].textSizePt(flow), 1e-6)

        // Step back up: 10 -> 11 -> 12 -> 13 -> 14
        assertNotNull(FlowFontScaler.adjustSize(flow, all, 1.0))
        assertEquals(11.0, flow.defaultSizePt, 1e-6)
        assertNotNull(FlowFontScaler.adjustSize(flow, all, 1.0))
        assertEquals(12.0, flow.defaultSizePt, 1e-6)
        assertNotNull(FlowFontScaler.adjustSize(flow, all, 1.0))
        assertEquals(13.0, flow.defaultSizePt, 1e-6)
        assertNotNull(FlowFontScaler.adjustSize(flow, all, 1.0))
        assertEquals(14.0, flow.defaultSizePt, 1e-6)
        assertEquals(28.0, flow.paragraphs[1].textSizePt(flow), 1e-6)

        // Undo reverses cleanly
        cmd3!!.undo()
        assertEquals(11.0, flow.defaultSizePt, 1e-6)
        cmd3.redo()
        assertEquals(10.0, flow.defaultSizePt, 1e-6)
    }

    @Test
    fun selectAll_scalesExplicitPerRunOverridesProportionally() {
        val flow = markdownSampleFlow(basePt = 13.0, leadingEmpty = false)
        // Add an explicit larger footnote/callout run (e.g., 19.5pt = 1.5x base)
        flow.paragraphs += Paragraph(
            runs = mutableListOf(Run("Large callout", CharStyle(sizePt = 19.5))),
        )
        val all = FlowRange(FlowPos.START, flow.endPos())

        val cmd = FlowFontScaler.adjustSize(flow, all, -1.0)
        assertNotNull(cmd)
        assertEquals(12.0, flow.defaultSizePt, 1e-6)
        // 19.5 * (12 / 13) = 18.0
        assertEquals(18.0, flow.paragraphs.last().runs[0].style.sizePt!!, 1e-6)

        cmd!!.undo()
        assertEquals(13.0, flow.defaultSizePt, 1e-6)
        assertEquals(19.5, flow.paragraphs.last().runs[0].style.sizePt!!, 1e-6)
    }

    @Test
    fun partialSelection_spanningHeadingAndBody_scalesProportionallyWithoutFlattening() {
        val flow = markdownSampleFlow(basePt = 13.0, leadingEmpty = false)
        // Select only H2 (index 1, 22.75pt) + H3 (index 2, 17.16pt) + Body (index 3, 13.0pt), leaving H1 untouched
        val partial = FlowRange(FlowPos(1, 0), FlowPos(3, flow.paragraphs[3].length))
        assertFalse(FlowFontScaler.coversAll(flow, partial))

        val cmd = FlowFontScaler.adjustSize(flow, partial, -1.0)
        assertNotNull(cmd)
        // H1 was outside selection so base stays 13.0 and H1 stays 26.0
        assertEquals(13.0, flow.defaultSizePt, 1e-6)
        assertNull(flow.paragraphs[0].runs[0].style.sizePt)

        // Inside partial selection, H2 > H3 > Body strictly preserved!
        val h2Size = flow.paragraphs[1].runs[0].style.sizePt ?: flow.paragraphs[1].textSizePt(flow)
        val h3Size = flow.paragraphs[2].runs[0].style.sizePt ?: flow.paragraphs[2].textSizePt(flow)
        val bodySize = flow.paragraphs[3].runs[0].style.sizePt ?: flow.paragraphs[3].textSizePt(flow)
        assertTrue("H2 ($h2Size) should stay larger than H3 ($h3Size)", h2Size > h3Size)
        assertTrue("H3 ($h3Size) should stay larger than Body ($bodySize)", h3Size > bodySize)
        assertTrue("Body ($bodySize) should shrink below 13.0", bodySize < 13.0)
    }

    @Test
    fun partialSelection_skipsEmptyLeadingParagraphForSizeReadout() {
        val flow = markdownSampleFlow(basePt = 13.0, leadingEmpty = true)
        flow.paragraphs[4].runs[0].style = CharStyle(sizePt = 16.0)
        // Select empty paragraph 0 through paragraph 4 — should read 26pt (H1 at para 1), not default 13pt
        val partial = FlowRange(FlowPos(0, 0), FlowPos(1, 5))
        assertEquals(26.0, FlowFontScaler.shownSizePt(flow, partial, null), 1e-6)
    }

    @Test
    fun preset_colorOnly_appliesToEntireLineWithoutSelectingAndPreservesOtherProps() {
        val flow = TextFlow().apply {
            defaultSizePt = 13.0
            paragraphs += Paragraph(
                runs = mutableListOf(
                    Run("Key ", CharStyle(bold = true, sizePt = 18.0, highlight = Rgba(255, 241, 118))),
                    Run("concept", CharStyle(italic = true, sizePt = 15.0)),
                ),
                align = ParaAlign.RIGHT,
            )
        }
        val redOnly = TextStylePreset(
            id = "red_only",
            name = "Red",
            textColor = Rgba(211, 47, 47),
            // sizePt, backgroundColor, align, bold, italic are ALL null (Default -> unchanged)
        )
        // Collapsed caret sitting at the very end of the line (no selection!)
        val caretAtEnd = FlowRange.caret(FlowPos(0, flow.paragraphs[0].length))

        val (cmd, nextPending) = TextStylePreset.applyToFlow(flow, caretAtEnd, redOnly, CharStyle.DEFAULT)
        assertNotNull(cmd)
        assertNotNull(nextPending)
        assertEquals(Rgba(211, 47, 47), nextPending!!.color)

        val p = flow.paragraphs[0]
        // Entire line turned red while EVERY other attribute stayed completely intact!
        assertEquals(ParaAlign.RIGHT, p.align)
        assertEquals(2, p.runs.size)
        assertEquals(Rgba(211, 47, 47), p.runs[0].style.color)
        assertTrue(p.runs[0].style.bold)
        assertEquals(18.0, p.runs[0].style.sizePt!!, 1e-6)
        assertEquals(Rgba(255, 241, 118), p.runs[0].style.highlight)

        assertEquals(Rgba(211, 47, 47), p.runs[1].style.color)
        assertTrue(p.runs[1].style.italic)
        assertEquals(15.0, p.runs[1].style.sizePt!!, 1e-6)
        assertNull(p.runs[1].style.highlight)

        // Undo restores original colours cleanly
        cmd!!.undo()
        assertNull(p.runs[0].style.color)
        assertNull(p.runs[1].style.color)
    }

    @Test
    fun preset_alignmentOnly_doesNotTouchCharacterStyles() {
        val flow = TextFlow().apply {
            paragraphs += Paragraph(
                runs = mutableListOf(Run("Heading", Paragraph.HEADING_STYLE)),
                headingLevel = 1,
                align = ParaAlign.LEFT,
            )
        }
        val centerOnly = TextStylePreset(id = "center", name = "Center", align = ParaAlign.CENTER)
        val (cmd, nextPending) = TextStylePreset.applyToFlow(
            flow, FlowRange.caret(FlowPos(0, 0)), centerOnly, Paragraph.HEADING_STYLE,
        )
        assertNotNull(cmd)
        assertNull(nextPending) // no char changes
        assertEquals(ParaAlign.CENTER, flow.paragraphs[0].align)
        assertNull(flow.paragraphs[0].runs[0].style.sizePt)
        assertTrue(flow.paragraphs[0].runs[0].style.bold)
    }

    @Test
    fun preset_withActiveSelection_stylesOnlySelectedRange() {
        val flow = TextFlow().apply {
            paragraphs += Paragraph(runs = mutableListOf(Run("Hello world!", CharStyle.DEFAULT)))
        }
        val bgPreset = TextStylePreset(
            id = "bg",
            name = "Highlight",
            backgroundColor = Rgba(255, 241, 118),
        )
        val sel = FlowRange(FlowPos(0, 6), FlowPos(0, 11)) // "world"
        val (cmd, nextPending) = TextStylePreset.applyToFlow(flow, sel, bgPreset, CharStyle.DEFAULT)
        assertNotNull(cmd)
        assertNull(nextPending)
        val runs = flow.paragraphs[0].runs
        assertEquals(3, runs.size)
        assertNull(runs[0].style.highlight) // "Hello "
        assertEquals(Rgba(255, 241, 118), runs[1].style.highlight) // "world"
        assertNull(runs[2].style.highlight) // "!"
    }

    @Test
    fun settings_roundTripsCustomTextStylePresetsAndEmptyList() {
        val custom = listOf(
            TextStylePreset(
                id = "custom_1",
                name = "Formula Note",
                sizePt = 14.0,
                textColor = Rgba(25, 118, 210),
                backgroundColor = Rgba(227, 242, 253),
                align = ParaAlign.CENTER,
                bold = true,
                italic = false,
            ),
            TextStylePreset(
                id = "custom_2",
                name = "Just Red",
                textColor = Rgba(211, 47, 47),
            ),
        )
        val json = Settings(textStylePresets = custom).toJson()
        val restored = Settings.fromJson(json)
        assertEquals(custom, restored.textStylePresets)

        // Explicitly emptied preset list must stay empty after round-trip (not revert to defaults!)
        val emptyJson = Settings(textStylePresets = emptyList()).toJson()
        assertEquals(emptyList<TextStylePreset>(), Settings.fromJson(emptyJson).textStylePresets)

        // Default settings omit key and still restore defaults
        val defaultJson = Settings().toJson()
        assertFalse(defaultJson.has("text_style_presets"))
        assertEquals(TextStylePreset.DEFAULTS, Settings.fromJson(defaultJson).textStylePresets)
    }
}
