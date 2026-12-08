package com.xnotes.custom.shapes

import com.xnotes.canvas.HandleId
import com.xnotes.core.geometry.Obb
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.infinite.CanvasSelection
import com.xnotes.core.infinite.InfiniteDocument
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.vector.VectorContour
import com.xnotes.core.vector.VectorSeg
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HoldShapeManipulatorTest {

    private val black = Rgba(0, 0, 0, 255)

    @Test
    fun angleSnapperSnapsAt45DegreeIntervalsWithMagneticHysteresis() {
        val snapper = HoldShapeManipulator.AngleSnapper(Math.toRadians(22.0))
        assertFalse(snapper.isSnapped)

        // Approaching 45° within 5.5° triggers magnetic snap & justSnapped=true
        val enter = snapper.snap(Math.toRadians(41.0))
        assertTrue(enter.isSnapped)
        assertTrue(enter.justSnapped)
        assertEquals(45, enter.displayDeg)
        assertEquals(Math.toRadians(45.0), enter.angleRad, 1e-9)

        // Moving 7.0° past 45° stays magnetically held ("pauses") within 8.0° exit hysteresis
        val held = snapper.snap(Math.toRadians(52.0))
        assertTrue(held.isSnapped)
        assertFalse(held.justSnapped)
        assertEquals(45, held.displayDeg)

        // Moving 9.5° past 45° releases cleanly
        val released = snapper.snap(Math.toRadians(54.5))
        assertFalse(released.isSnapped)
        assertFalse(released.justSnapped)
        assertEquals(55, released.displayDeg)

        // Snap at 90°, 180°, and 0°
        val snap90 = snapper.snap(Math.toRadians(87.0))
        assertTrue(snap90.isSnapped)
        assertTrue(snap90.justSnapped)
        assertEquals(90, snap90.displayDeg)

        val snap180 = snapper.snap(Math.toRadians(177.0))
        assertTrue(snap180.isSnapped)
        assertEquals(180, snap180.displayDeg)

        val snap0 = snapper.snap(Math.toRadians(-3.0))
        assertTrue(snap0.isSnapped)
        assertEquals(0, snap0.displayDeg)
    }

    @Test
    fun lineHoldSessionLengthensShortensAndSnapsTo45DegreeIntervals() {
        val line = ShapeItem(ShapeKind.LINE, Pt(100.0, 100.0), Pt(200.0, 100.0), black, 3.0)
        val session = HoldShapeManipulator.HoldSession.start(line, penAtSnap = Pt(200.0, 100.0))
        assertEquals(HoldShapeManipulator.AnchorMode.ENDPOINT, session.anchorMode)
        assertEquals(Pt(100.0, 100.0), session.pivot)

        // Move pen forward along 0° (with slight 3° vertical wobble) -> lengthens cleanly & stays flat 0°
        val uLen = session.update(Pt(260.0, 106.0))
        assertTrue(uLen.isSnapped)
        assertEquals(0, uLen.displayDeg)
        assertEquals(100.0, line.start.x, 1e-6)
        assertEquals(100.0, line.start.y, 1e-6)
        assertEquals(100.0, line.end.y, 1e-6)
        assertTrue("Line should have lengthened", line.end.x > 255.0)

        // Move pen toward ~43° -> snaps cleanly to 45°
        val r = 150.0
        val u45 = session.update(Pt(100.0 + r * cos(Math.toRadians(43.0)), 100.0 + r * sin(Math.toRadians(43.0))))
        assertTrue(u45.isSnapped)
        assertEquals(45, u45.displayDeg)
        assertEquals(line.end.x - 100.0, line.end.y - 100.0, 1e-6)

        // Move pen toward ~88° -> snaps cleanly to 90° vertical
        val u90 = session.update(Pt(105.0, 260.0))
        assertTrue(u90.isSnapped)
        assertEquals(90, u90.displayDeg)
        assertEquals(100.0, line.end.x, 1e-6)
        assertTrue(line.end.y > 250.0)
    }

    @Test
    fun rectangleHoldSessionResizesFromCornerWithoutTiltAndRotatesWith45DegSnap() {
        val box = ShapeItem(ShapeKind.RECTANGLE, Pt(100.0, 100.0), Pt(200.0, 150.0), black, 3.0)
        val session = HoldShapeManipulator.HoldSession.start(box, penAtSnap = Pt(198.0, 148.0))
        assertEquals(HoldShapeManipulator.AnchorMode.CORNER, session.anchorMode)
        assertEquals(Pt(100.0, 100.0), session.pivot)

        // Pull outward along diagonal to 2x size (with slight hand drift inside ±8° snap zone) -> pure 2x resize, 0° tilt!
        val uResize = session.update(Pt(300.0, 204.0))
        assertTrue(uResize.isSnapped)
        assertEquals(0, uResize.displayDeg)
        assertEquals(ShapeKind.RECTANGLE, box.shape)
        assertEquals(0.0, box.rotation, 1e-6)
        assertTrue("Width should roughly double", box.box.w in 195.0..210.0)
        assertTrue("Height should roughly double", box.box.h in 95.0..108.0)
        // Top-left corner stays anchored at pivot (100, 100)
        assertEquals(100.0, box.box.left, 1.5)
        assertEquals(100.0, box.box.top, 1.5)

        // Swing corner by ~46° clockwise about pivot -> snaps cleanly to 45° rotation!
        val diagAngle = kotlin.math.atan2(48.0, 98.0)
        val diagLen = hypot(98.0, 48.0)
        val rotAngle = diagAngle + Math.toRadians(46.0)
        val uRot = session.update(Pt(100.0 + diagLen * cos(rotAngle), 100.0 + diagLen * sin(rotAngle)))
        assertTrue(uRot.isSnapped)
        assertEquals(45, uRot.displayDeg)
        assertEquals(ShapeKind.RECTANGLE, box.shape)
        assertEquals(PI / 4.0, box.rotation, 1e-6)
    }

    @Test
    fun circleAndEllipseHoldSessionResizesAndRotatesAboutCenter() {
        val ellipse = ShapeItem(ShapeKind.ELLIPSE, Pt(100.0, 150.0), Pt(260.0, 230.0), black, 3.0)
        val center0 = ellipse.box.center
        val session = HoldShapeManipulator.HoldSession.start(ellipse, penAtSnap = Pt(260.0, 190.0))
        assertEquals(HoldShapeManipulator.AnchorMode.CENTER_RADIAL, session.anchorMode)
        assertEquals(center0, session.pivot)

        // Double radial distance -> doubles both axes while keeping center fixed
        val uGrow = session.update(Pt(center0.x + 160.0, center0.y))
        assertTrue(uGrow.isSnapped)
        assertEquals(center0.x, ellipse.box.center.x, 1e-6)
        assertEquals(center0.y, ellipse.box.center.y, 1e-6)
        assertEquals(320.0, ellipse.box.w, 1e-4)
        assertEquals(160.0, ellipse.box.h, 1e-4)

        // Rotate 44° around center -> snaps to 45°
        val uRot = session.update(Pt(center0.x + 80.0 * cos(Math.toRadians(44.0)), center0.y + 80.0 * sin(Math.toRadians(44.0))))
        assertTrue(uRot.isSnapped)
        assertEquals(45, uRot.displayDeg)
        assertEquals(PI / 4.0, ellipse.rotation, 1e-6)
    }

    @Test
    fun triangleAndOpenWaveHoldSessionsScaleAndRotateCleanly() {
        val tri = ShapeItem.poly(
            ShapeKind.POLYGON,
            listOf(Pt(100.0, 200.0), Pt(200.0, 200.0), Pt(150.0, 100.0)),
            black,
            3.0,
        )
        val triSession = HoldShapeManipulator.HoldSession.start(tri, penAtSnap = Pt(150.0, 100.0))
        assertEquals(HoldShapeManipulator.AnchorMode.CORNER, triSession.anchorMode)
        // Opposite edge midpoint is (150, 200)
        assertEquals(Pt(150.0, 200.0), triSession.pivot)
        val uTri = triSession.update(Pt(150.0, 0.0)) // 2x taller straight up
        assertTrue(uTri.isSnapped)
        assertEquals(200.0, tri.box.h, 1.0)

        // Open cubic curve (parabola / sine wave)
        val contour = VectorContour(Pt(100.0, 200.0), listOf(VectorSeg.Cubic(Pt(150.0, 120.0), Pt(250.0, 280.0), Pt(300.0, 200.0))), closed = false)
        val wave = ShapeItem.free(ShapeKind.CURVE, listOf(contour), black, 3.0)
        val waveSession = HoldShapeManipulator.HoldSession.start(wave, penAtSnap = Pt(300.0, 200.0))
        assertEquals(HoldShapeManipulator.AnchorMode.OPEN_CHORD, waveSession.anchorMode)
        assertEquals(Pt(100.0, 200.0), waveSession.pivot)
        val uWave = waveSession.update(Pt(100.0, 400.0)) // rotated 90° downward
        assertTrue(uWave.isSnapped)
        assertEquals(90, uWave.displayDeg)
        assertTrue("Wave rotated 90° should become taller than wide", wave.bounds().h > wave.bounds().w)
    }

    @Test
    fun imageCornerPolarTransformResizesAndRotatesAndCanvasSelectionTracksRotatedImageBox() {
        val img = ImageItem(ImageData(File("photo.png"), 200, 100), Rect(100.0, 100.0, 200.0, 100.0))
        val obb0 = Obb(img.rect.center, img.rect.w / 2.0, img.rect.h / 2.0, img.angle)
        val session = HoldShapeManipulator.CornerTransformSession(obb0, HandleId.BR, Pt(300.0, 200.0))
        assertEquals(Pt(100.0, 100.0), session.pivot)

        // Diagonal drag to 1.5x with small wobble stays locked at 0° (pure proportional resize!)
        val resScale = session.update(Pt(400.0, 254.0))
        assertTrue(resScale.isSnapped)
        assertEquals(0, resScale.displayDeg)
        img.applyTransform(resScale.transform)
        assertEquals(0.0, img.angle, 1e-6)
        assertTrue("Width should scale ~1.5x", abs(img.rect.w - 300.0) < 5.0)
        assertTrue("Height should scale ~1.5x", abs(img.rect.h - 150.0) < 5.0)

        // Reset and rotate 45° from corner
        val img2 = ImageItem(ImageData(File("photo.png"), 200, 100), Rect(100.0, 100.0, 200.0, 100.0))
        val diagAng = kotlin.math.atan2(100.0, 200.0)
        val diagLen = hypot(200.0, 100.0)
        val session2 = HoldShapeManipulator.CornerTransformSession(obb0, HandleId.BR, Pt(300.0, 200.0))
        val resRot = session2.update(Pt(100.0 + diagLen * cos(diagAng + PI / 4.0), 100.0 + diagLen * sin(diagAng + PI / 4.0)))
        assertTrue(resRot.isSnapped)
        assertEquals(45, resRot.displayDeg)
        img2.applyTransform(resRot.transform)
        assertEquals(PI / 4.0, img2.angle, 1e-6)
        assertEquals(resRot.obb.center.x, img2.rect.center.x, 1e-6)
        assertEquals(resRot.obb.center.y, img2.rect.center.y, 1e-6)

        // CanvasSelection must preserve the rotated image's own turned frame
        val doc = InfiniteDocument().apply { add(img2) }
        val sel = CanvasSelection(doc).apply { select(listOf(img2)) }
        assertTrue(sel.isFramedImage)
        assertEquals(PI / 4.0, sel.box!!.angle, 1e-6)
        assertEquals(img2.rect.w / 2.0, sel.box!!.halfW, 1e-6)
        assertEquals(img2.rect.h / 2.0, sel.box!!.halfH, 1e-6)
    }
}
