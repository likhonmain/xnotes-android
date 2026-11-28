package com.xnotes.custom.anchor

import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.Document
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.Orientation
import com.xnotes.core.model.Page
import com.xnotes.core.model.PageSize
import com.xnotes.core.model.Stroke
import com.xnotes.core.pal.FontSpec
import com.xnotes.core.pal.LineMetrics
import com.xnotes.core.pal.TextFlags
import com.xnotes.core.pal.TextMeasurer
import com.xnotes.core.stroke.Sample
import com.xnotes.core.text.CharStyle
import com.xnotes.core.text.FlowEditor
import com.xnotes.core.text.FlowLayout
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.MarkdownParser
import com.xnotes.core.text.PageBox
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.Run
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolConfig
import com.xnotes.format.FlowXml
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnchorEngineTest {

    /** Deterministic fixed-width measurer for fast, headless layout tests. */
    private val measurer = object : TextMeasurer {
        override fun measure(text: String, font: FontSpec, wrapWidth: Double, flags: TextFlags): Rect {
            val h = lineHeight(font)
            val w = advances(text, font).sum()
            return Rect(0.0, 0.0, wrapWidth, maxOf(h, kotlin.math.ceil(w / wrapWidth.coerceAtLeast(1.0)) * h))
        }

        override fun lineHeight(font: FontSpec): Double = metrics(font).height

        override fun advances(text: String, font: FontSpec): DoubleArray {
            val w = font.pointSize * 0.6 * (150.0 / 72.0)
            return DoubleArray(text.length) { w }
        }

        override fun metrics(font: FontSpec): LineMetrics {
            val px = font.pointSize * (150.0 / 72.0)
            return LineMetrics(ascent = px * 0.85, descent = px * 0.35)
        }
    }

    private fun layoutDoc(doc: Document): com.xnotes.core.text.FlowFrame {
        val layout = FlowLayout(measurer)
        var frame = layout.layout(doc.flow, doc.pages.map { PageBox(it.width, it.height) }, doc.dpi)
        while (frame.extraPagesNeeded > 0) {
            repeat(frame.extraPagesNeeded) {
                val (w, h) = doc.blankPageSize(doc.pages.lastOrNull())
                doc.pages.add(Page(w, h))
            }
            frame = layout.layout(doc.flow, doc.pages.map { PageBox(it.width, it.height) }, doc.dpi)
        }
        return frame
    }

    private fun circleStrokeAround(cx: Double, cy: Double, r: Double): Stroke {
        val samples = listOf(
            Sample(cx - r, cy, 0.5, 0.0),
            Sample(cx, cy - r, 0.5, 0.01),
            Sample(cx + r, cy, 0.5, 0.02),
            Sample(cx, cy + r, 0.5, 0.03),
            Sample(cx - r, cy, 0.5, 0.04),
        )
        return Stroke(Tool.PEN, ToolConfig(), samples)
    }

    private fun dummyImage(rect: Rect): ImageItem =
        ImageItem(ImageData(File("test.png"), 200, 120), rect)

    @Test
    fun page3InsertMovesPage7CircleImageOverlayStrokeAndMarginNoteToPage8AndUndoRestoresExactly() {
        // Build a 10-page-scale document where each page holds ~12 short lines (small custom page height).
        val doc = Document.blankPixels(count = 8, width = 800.0, height = 520.0, dpi = 150)
        for (i in 0 until 85) {
            val text = if (i == 62) "The target eigenvalue appears right here." else "Paragraph number $i with study content."
            doc.flow.paragraphs.add(Paragraph(mutableListOf(Run(text, CharStyle.DEFAULT))))
        }
        val frameBefore = layoutDoc(doc)
        val targetParaIdx = 62
        val targetWordStart = doc.flow.paragraphs[targetParaIdx].plainText().indexOf("eigenvalue")
        assertTrue(targetWordStart > 0)

        val (wordPageBefore, wordLineBefore) = frameBefore.placedLineFor(FlowPos(targetParaIdx, targetWordStart))!!
        assertTrue("Target word should sit deep in the note (page >= 5)", wordPageBefore >= 5)

        val wordXBefore = wordLineBefore.caretX(targetWordStart)
        val wordYBefore = wordLineBefore.baseline

        // 1. Circle the word "eigenvalue" on page 7
        val circle = circleStrokeAround(wordXBefore + 25.0, wordYBefore - 8.0, 22.0)
        doc.pages[wordPageBefore].items.add(circle)
        val circleOriginBefore = AnchorEngine.itemOrigin(circle)

        // 2. Insert an image right beside that paragraph
        val imgRectBefore = Rect(520.0, wordLineBefore.top + 10.0, 180.0, 100.0)
        val image = dummyImage(imgRectBefore)
        doc.pages[wordPageBefore].items.add(image)

        // 3. Draw an arrow/stroke ON TOP of that image
        val overlayStroke = circleStrokeAround(imgRectBefore.centerX, imgRectBefore.centerY, 12.0)
        doc.pages[wordPageBefore].items.add(overlayStroke)
        val overlayDeltaBeforeX = AnchorEngine.itemOrigin(overlayStroke).x - image.rect.left
        val overlayDeltaBeforeY = AnchorEngine.itemOrigin(overlayStroke).y - image.rect.top

        // 4. Write a 2-stroke margin note in the left margin beside that paragraph
        val tracker = AnchorEngine.ClusterTracker()
        val noteStroke1 = circleStrokeAround(25.0, wordLineBefore.top + 6.0, 8.0)
        val noteStroke2 = circleStrokeAround(45.0, wordLineBefore.top + 8.0, 8.0)
        doc.pages[wordPageBefore].items.add(noteStroke1)
        doc.pages[wordPageBefore].items.add(noteStroke2)

        // Bind everything at pen-up / insert time
        AnchorEngine.bindItems(doc, frameBefore, listOf(wordPageBefore to circle), isMove = false)
        AnchorEngine.bindItems(doc, frameBefore, listOf(wordPageBefore to image), isMove = false)
        AnchorEngine.bindItems(doc, frameBefore, listOf(wordPageBefore to overlayStroke), isMove = false)
        AnchorEngine.bindItems(doc, frameBefore, listOf(wordPageBefore to noteStroke1), isMove = false, tracker = tracker, nowMs = 1000L)
        AnchorEngine.bindItems(doc, frameBefore, listOf(wordPageBefore to noteStroke2), isMove = false, tracker = tracker, nowMs = 1400L)

        assertEquals(AnchorKind.CHAR, doc.anchors[circle]!!.kind)
        assertEquals(AnchorKind.PARA, doc.anchors[image]!!.kind)
        assertEquals(doc.anchors[image]!!.paraUid, doc.anchors[overlayStroke]!!.paraUid)
        assertEquals(doc.anchors[noteStroke1]!!.clusterId, doc.anchors[noteStroke2]!!.clusterId)

        // Now go back to Page 3 (paragraph 20) and press Enter 18 times to push content down past a page boundary!
        val (editCmd, _) = FlowEditor(doc.flow).replaceRange(FlowRange.caret(FlowPos(20, 0)), "\n".repeat(18))
        assertNotNull(editCmd)

        val frameAfter = layoutDoc(doc)
        val syncAfter = AnchorEngine.syncToFrame(doc, frameAfter)
        assertTrue("Items should have moved", syncAfter.movedCount >= 5)

        val newParaIdx = doc.flow.paragraphs.indexOfFirst { it.plainText().contains("eigenvalue") }
        val (wordPageAfter, wordLineAfter) = frameAfter.placedLineFor(FlowPos(newParaIdx, targetWordStart))!!
        assertTrue("Target word must have crossed onto a later page", wordPageAfter > wordPageBefore)

        // Verify ALL 5 items migrated off the old page and onto the new page!
        assertFalse(circle in doc.pages[wordPageBefore].items)
        assertTrue(circle in doc.pages[wordPageAfter].items)
        assertTrue(image in doc.pages[wordPageAfter].items)
        assertTrue(overlayStroke in doc.pages[wordPageAfter].items)
        assertTrue(noteStroke1 in doc.pages[wordPageAfter].items)
        assertTrue(noteStroke2 in doc.pages[wordPageAfter].items)

        // Verify circle stayed locked dead-center on "eigenvalue"
        val expectedCircleX = wordLineAfter.caretX(targetWordStart) + (circleOriginBefore.x - wordXBefore)
        val expectedCircleY = wordLineAfter.baseline + (circleOriginBefore.y - wordYBefore)
        val circleOriginAfter = AnchorEngine.itemOrigin(circle)
        assertEquals(expectedCircleX, circleOriginAfter.x, 0.05)
        assertEquals(expectedCircleY, circleOriginAfter.y, 0.05)

        // Verify stroke drawn on top of image kept its EXACT relative offset from the image!
        assertEquals(overlayDeltaBeforeX, AnchorEngine.itemOrigin(overlayStroke).x - image.rect.left, 0.05)
        assertEquals(overlayDeltaBeforeY, AnchorEngine.itemOrigin(overlayStroke).y - image.rect.top, 0.05)

        // Now UNDO the 18 Enters on Page 3 and verify ZERO DRIFT back to original page & coordinates!
        editCmd!!.undo()
        val frameUndo = layoutDoc(doc)
        AnchorEngine.syncToFrame(doc, frameUndo)

        assertTrue(circle in doc.pages[wordPageBefore].items)
        assertTrue(image in doc.pages[wordPageBefore].items)
        assertEquals(circleOriginBefore.x, AnchorEngine.itemOrigin(circle).x, 0.05)
        assertEquals(circleOriginBefore.y, AnchorEngine.itemOrigin(circle).y, 0.05)
        assertEquals(imgRectBefore.left, image.rect.left, 0.05)
        assertEquals(imgRectBefore.top, image.rect.top, 0.05)
    }

    @Test
    fun charAnchorFollowsWordHorizontallyAndVerticallyAcrossLineWrap() {
        val doc = Document.blankPixels(count = 2, width = 600.0, height = 800.0, dpi = 150)
        doc.flow.paragraphs.add(Paragraph(mutableListOf(Run("alpha beta gamma delta epsilon", CharStyle.DEFAULT))))
        val frame0 = layoutDoc(doc)
        val wordOff = doc.flow.paragraphs[0].plainText().indexOf("delta")
        val (p0, line0) = frame0.placedLineFor(FlowPos(0, wordOff))!!
        val x0 = line0.caretX(wordOff)
        val y0 = line0.baseline

        val circle = circleStrokeAround(x0 + 18.0, y0 - 6.0, 14.0)
        doc.pages[p0].items.add(circle)
        AnchorEngine.bindItems(doc, frame0, listOf(p0 to circle), isMove = false)
        val relX = AnchorEngine.itemOrigin(circle).x - x0
        val relY = AnchorEngine.itemOrigin(circle).y - y0

        // Insert a long prefix before "alpha" to force "delta" to wrap onto the next line!
        val prefix = "inserted prefix words pushing the rest onto a second wrapped line "
        FlowEditor(doc.flow).replaceRange(FlowRange.caret(FlowPos(0, 0)), prefix)
        val frame1 = layoutDoc(doc)
        AnchorEngine.syncToFrame(doc, frame1)

        val newWordOff = doc.flow.paragraphs[0].plainText().indexOf("delta")
        assertEquals(newWordOff, doc.anchors[circle]!!.charOffset)
        val (_, line1) = frame1.placedLineFor(FlowPos(0, newWordOff))!!
        assertTrue("Word should have wrapped down to a lower line", line1.baseline > y0 + 5.0)
        assertEquals(line1.caretX(newWordOff) + relX, AnchorEngine.itemOrigin(circle).x, 0.05)
        assertEquals(line1.baseline + relY, AnchorEngine.itemOrigin(circle).y, 0.05)
    }

    @Test
    fun enterAtStartOfAnchoredParagraphPushesAnchorDownWithText() {
        val doc = Document.blankPixels(count = 2, width = 600.0, height = 800.0, dpi = 150)
        doc.flow.paragraphs.add(Paragraph(mutableListOf(Run("First word anchored here", CharStyle.DEFAULT))))
        val originalUid = doc.flow.paragraphs[0].uid
        val frame0 = layoutDoc(doc)
        val (_, line0) = frame0.placedLineFor(FlowPos(0, 0))!!

        val stroke = circleStrokeAround(line0.caretX(0) + 12.0, line0.baseline - 5.0, 10.0)
        doc.pages[0].items.add(stroke)
        AnchorEngine.bindItems(doc, frame0, listOf(0 to stroke), isMove = false)
        val yBefore = AnchorEngine.itemOrigin(stroke).y

        // Press Enter at offset 0 (right before "First")
        FlowEditor(doc.flow).replaceRange(FlowRange.caret(FlowPos(0, 0)), "\n")
        assertEquals("", doc.flow.paragraphs[0].plainText())
        assertEquals("First word anchored here", doc.flow.paragraphs[1].plainText())
        assertEquals("Pushed-down paragraph should retain original UID", originalUid, doc.flow.paragraphs[1].uid)

        val frame1 = layoutDoc(doc)
        AnchorEngine.syncToFrame(doc, frame1)
        assertTrue("Stroke must move down with the pushed paragraph", AnchorEngine.itemOrigin(stroke).y > yBefore + 10.0)
    }

    @Test
    fun deletingAnchoredParagraphKeepsStrokeSafeAndUndoReconnects() {
        val doc = Document.blankPixels(count = 2, width = 600.0, height = 800.0, dpi = 150)
        doc.flow.paragraphs.add(Paragraph(mutableListOf(Run("Header line", CharStyle.DEFAULT))))
        doc.flow.paragraphs.add(Paragraph(mutableListOf(Run("Anchored line", CharStyle.DEFAULT))))
        val frame0 = layoutDoc(doc)
        val (_, line1) = frame0.placedLineFor(FlowPos(1, 0))!!

        val stroke = circleStrokeAround(line1.caretX(0) + 15.0, line1.baseline - 5.0, 12.0)
        doc.pages[0].items.add(stroke)
        AnchorEngine.bindItems(doc, frame0, listOf(0 to stroke), isMove = false)
        val beforeY = AnchorEngine.itemOrigin(stroke).y

        // Delete the entire second paragraph
        val (delCmd, _) = FlowEditor(doc.flow).replaceRange(FlowRange(FlowPos(0, 11), FlowPos(1, 13)), "")
        val frame1 = layoutDoc(doc)
        AnchorEngine.syncToFrame(doc, frame1)
        // Stroke must NOT be deleted or crash
        assertTrue(stroke in doc.pages[0].items)

        // Undo brings paragraph back and anchor reconnects!
        delCmd!!.undo()
        FlowEditor(doc.flow).replaceRange(FlowRange.caret(FlowPos(0, 0)), "\n\n")
        val frame2 = layoutDoc(doc)
        AnchorEngine.syncToFrame(doc, frame2)
        assertTrue("Reconnected anchor should move down after undo + enter", AnchorEngine.itemOrigin(stroke).y > beforeY + 20.0)
    }

    @Test
    fun flowXmlAndAnchorCodecRoundTripPersistUidsAndAnchors() {
        val doc = Document.blank(count = 1, size = PageSize.A4, orientation = Orientation.PORTRAIT)
        val p0 = Paragraph(mutableListOf(Run("First paragraph", CharStyle.DEFAULT)))
        val p1 = Paragraph(mutableListOf(Run("Second paragraph with math", CharStyle.DEFAULT)))
        doc.flow.paragraphs.addAll(listOf(p0, p1))
        val stroke = circleStrokeAround(150.0, 200.0, 15.0)
        val image = dummyImage(Rect(400.0, 220.0, 120.0, 80.0))
        doc.pages[0].items.addAll(listOf(stroke, image))
        doc.anchors[stroke] = FlowAnchor(AnchorKind.CHAR, p1.uid, 7, -12.5, -18.25, clusterId = 42L)
        doc.anchors[image] = FlowAnchor(AnchorKind.PARA, p0.uid, 0, 280.0, 14.0, clusterId = 99L)

        val xmlBytes = FlowXml.write(doc.flow)
        val anchorBytes = AnchorCodec.write(doc)

        // Reload into a brand-new Document
        val loaded = Document.blank(count = 1, size = PageSize.A4, orientation = Orientation.PORTRAIT)
        FlowXml.readInto(loaded.flow, xmlBytes)
        val loadedStroke = circleStrokeAround(150.0, 200.0, 15.0)
        val loadedImage = dummyImage(Rect(400.0, 220.0, 120.0, 80.0))
        loaded.pages[0].items.addAll(listOf(loadedStroke, loadedImage))
        AnchorCodec.readInto(loaded, anchorBytes)

        assertEquals(p0.uid, loaded.flow.paragraphs[0].uid)
        assertEquals(p1.uid, loaded.flow.paragraphs[1].uid)
        assertEquals(doc.anchors[stroke], loaded.anchors[loadedStroke])
        assertEquals(doc.anchors[image], loaded.anchors[loadedImage])
    }

    @Test
    fun flowXmlPreservesTableCellParagraphUidsOnReload() {
        val doc = Document.blank(count = 1, size = PageSize.A4, orientation = Orientation.PORTRAIT)
        val md = "| A | B |\n| --- | --- |\n| X | Y |"
        doc.flow.paragraphs.addAll(MarkdownParser.parse(md))
        // Anchor a stroke to each table cell paragraph so xnotes:uid is persisted for them
        for ((idx, cellPara) in doc.flow.paragraphs.withIndex()) {
            val s = circleStrokeAround(100.0 + idx * 40.0, 200.0, 10.0)
            doc.pages[0].items.add(s)
            doc.anchors[s] = FlowAnchor(AnchorKind.CHAR, cellPara.uid, 0, 0.0, 0.0)
        }
        val expectedUids = doc.flow.paragraphs.filter { it.table != null }.map { it.uid }

        val xml = FlowXml.write(doc.flow)
        val reloaded = Document.blank(count = 1, size = PageSize.A4, orientation = Orientation.PORTRAIT)
        FlowXml.readInto(reloaded.flow, xml)

        assertEquals(expectedUids, reloaded.flow.paragraphs.filter { it.table != null }.map { it.uid })
    }
}
