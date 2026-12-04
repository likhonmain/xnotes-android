package com.xnotes.custom.ui

import com.xnotes.canvas.CanvasState
import com.xnotes.canvas.InteractionController
import com.xnotes.core.FakeSurfaceFactory
import com.xnotes.core.FakeTextMeasurer
import com.xnotes.core.geometry.Pt
import com.xnotes.core.history.History
import com.xnotes.core.model.Document
import com.xnotes.core.model.Page
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.Stroke
import com.xnotes.core.model.TextItem
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.stroke.Sample
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolConfig
import com.xnotes.core.tools.ToolDefaults
import com.xnotes.custom.shapes.ShapeStyleSnapshot
import com.xnotes.ui.theme.Palette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionRotateTest {

    private fun horizontalStroke(): Stroke = Stroke(
        tool = Tool.PEN,
        config = ToolDefaults.configFor(Tool.PEN),
        samples = mutableListOf(
            Sample(100.0, 200.0, 1.0),
            Sample(200.0, 200.0, 1.0),
        ),
    )

    private fun setupWith(vararg items: com.xnotes.core.model.CanvasItem): Triple<CanvasState, History, InteractionController> {
        val page = Page(500.0, 500.0, items.toMutableList())
        val doc = Document(mutableListOf(page))
        val st = CanvasState(doc, FakeSurfaceFactory(), Palette.DEFAULT).apply {
            viewportW = 1000
            viewportH = 1000
            relayout()
        }
        val history = History()
        val ctrl = InteractionController(st, history, FakeTextMeasurer(), requestRender = {})
        return Triple(st, history, ctrl)
    }

    @Test
    fun sliderRotationPreviewsLiveAndCommitsAsSingleUndoStep() {
        val stroke = horizontalStroke()
        val (_, history, ctrl) = setupWith(stroke)
        ctrl.selectAll()

        assertTrue(ctrl.canRotateSelection())
        assertEquals(0.0, ctrl.selectionRotationDegrees(), 1e-3)

        val beforeStart = Pt(stroke.samples.first().x, stroke.samples.first().y)
        val beforeEnd = Pt(stroke.samples.last().x, stroke.samples.last().y)

        // Live preview across multiple slider ticks does not push undo history yet
        ctrl.rotateSelectionBy(30.0, preview = true)
        ctrl.rotateSelectionBy(60.0, preview = true)
        ctrl.rotateSelectionBy(90.0, preview = true)
        assertFalse("Preview drag must not push history", history.canUndo)

        // Commit on slider release pushes exactly ONE undo step
        ctrl.rotateSelectionBy(90.0, preview = false)
        assertTrue(history.canUndo)
        assertEquals(90.0, ctrl.selectionRotationDegrees(), 0.5)

        // Horizontal segment (100,200)-(200,200) rotated 90° CW about (150,200) becomes vertical (150,150)-(150,250)
        assertEquals(150.0, stroke.samples.first().x, 1.5)
        assertEquals(150.0, stroke.samples.first().y, 1.5)
        assertEquals(150.0, stroke.samples.last().x, 1.5)
        assertEquals(250.0, stroke.samples.last().y, 1.5)

        // Undo restores exact pre-rotation geometry in one step
        history.undo()
        assertFalse("Entire slider drag must be a single undo step", history.canUndo)
        assertEquals(beforeStart.x, stroke.samples.first().x, 1e-3)
        assertEquals(beforeStart.y, stroke.samples.first().y, 1e-3)
        assertEquals(beforeEnd.x, stroke.samples.last().x, 1e-3)
        assertEquals(beforeEnd.y, stroke.samples.last().y, 1e-3)

        // Redo re-applies the 90° rotation
        history.redo()
        assertEquals(150.0, stroke.samples.first().x, 1.5)
        assertEquals(150.0, stroke.samples.first().y, 1.5)
    }

    @Test
    fun zeroDeltaAndTextSelectionsAreGuardedCleanly() {
        val stroke = horizontalStroke()
        val (_, history, ctrl) = setupWith(stroke)
        ctrl.selectAll()

        // Dragging out and back to 0° before releasing must not push a no-op undo command
        ctrl.rotateSelectionBy(45.0, preview = true)
        ctrl.rotateSelectionBy(0.0, preview = false)
        assertFalse("Returning to 0° should not push an empty undo entry", history.canUndo)

        // TextItem selections cannot be rotated
        val text = TextItem(pos = Pt(100.0, 100.0), text = "Hello", measurer = FakeTextMeasurer())
        val (_, _, textCtrl) = setupWith(text)
        textCtrl.selectAll()
        assertFalse(textCtrl.canRotateSelection())
    }

    @Test
    fun activePenShapeStyleAndAtomicApplyUndoInOneStep() {
        val rect = ShapeItem(ShapeKind.RECTANGLE, Pt(50.0, 50.0), Pt(200.0, 160.0), Rgba(200, 0, 0, 255), 2.0)
        val (_, history, ctrl) = setupWith(rect)

        val purple = Rgba(156, 39, 176, 255)
        ctrl.inkColor = purple
        ctrl.setToolConfig(
            Tool.PEN,
            ToolConfig(baseWidth = 6.0, neon = true, neonStrength = 0.82),
        )
        ctrl.setTool(Tool.PEN)
        // Switch away to LASSO to select an existing shape: activePenShapeStyle still remembers Tool.PEN
        ctrl.setTool(Tool.LASSO)
        ctrl.selectAll()

        val pen = ctrl.activePenShapeStyle()
        assertEquals(purple, pen.color)
        assertEquals(6.0 * InteractionController.SHAPE_PEN_PARITY, pen.shapeWidth, 1e-6)
        assertTrue(pen.neon)
        assertEquals(0.82, pen.neonStrength, 1e-6)

        val snap = ShapeStyleSnapshot(
            strokeColor = pen.color,
            strokeWidth = pen.shapeWidth,
            hasClosedShape = true,
            fill = false,
            fillColor = null,
            fillAlpha = 0.18,
            dashed = pen.dashed,
            dashLength = pen.dashLength,
            dashGap = pen.dashGap,
            neon = pen.neon,
            neonStrength = pen.neonStrength,
        )
        ctrl.applyShapeStyleAtomically(snap)

        assertEquals(purple, rect.strokeRgba)
        assertEquals(pen.shapeWidth, rect.strokeWidth, 1e-6)
        assertTrue(rect.neon)
        assertEquals(0.82, rect.neonStrength, 1e-6)
        assertTrue(history.canUndo)

        // Single undo restores BOTH colour/width AND neon state together
        history.undo()
        assertFalse("Atomic pen-style match must undo in one single step", history.canUndo)
        assertEquals(Rgba(200, 0, 0, 255), rect.strokeRgba)
        assertEquals(2.0, rect.strokeWidth, 1e-6)
        assertFalse(rect.neon)
    }
}
