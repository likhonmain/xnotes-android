package com.xnotes.custom.shapes

import com.xnotes.core.geometry.Pt
import com.xnotes.core.infinite.InkPass
import com.xnotes.core.infinite.ShapeTessellator
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.Stroke
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.stroke.CubicFit
import com.xnotes.core.stroke.Sample
import com.xnotes.core.stroke.ShapeRecognizer
import com.xnotes.core.tools.ShapeConfig
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolConfig
import com.xnotes.settings.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class HoldShapeAndCurvesTest {

    private val rnd = Random(12345)
    private fun jit(amp: Double) = (rnd.nextDouble() * 2.0 - 1.0) * amp

    // --- HoldShapeStyle & Settings persistence ---

    @Test
    fun holdShapeStyle_factoryDefaultMatchesExactPenWithoutLeakingShapeConfigFill() {
        val style = HoldShapeStyle.DEFAULT
        val penColor = Rgba(25, 118, 210, 255)
        val cfg = ShapeConfig(fill = true, fillAlpha = 0.30)
        val resolved = style.resolveForHold(
            kind = ShapeKind.RECTANGLE,
            penColor = penColor,
            penShapeWidth = 4.0,
            penNeon = true,
            penNeonStrength = 0.7,
            penDashed = false,
            penDashLength = 12.0,
            penDashGap = 6.0,
            shapeConfig = cfg,
        )
        assertEquals(penColor, resolved.color)
        assertEquals(4.0, resolved.width, 1e-6)
        assertNull("Default pen matching must not leak standalone ShapeConfig fill", resolved.fill)
        assertTrue(resolved.neon)
        assertEquals(0.7, resolved.neonStrength, 1e-6)
        assertFalse(resolved.dashed)
    }

    @Test
    fun exactPenHoldWidthAndColorPreserveFullWidthPressureAndOpacity() {
        val red = Rgba(229, 57, 53, 255)
        // Pressure OFF: exact 1.0x baseWidth (no 0.675 shrinkage)
        val noPressure = Stroke(
            tool = Tool.PEN,
            config = ToolConfig(baseWidth = 5.0, pressureEnabled = false, rgba = red, neon = true, neonStrength = 0.75),
            samples = MutableList(12) { i -> Sample(i * 10.0, 50.0, 0.4) },
        )
        assertEquals(5.0, HoldShapeStyle.exactPenHoldWidth(noPressure), 1e-6)
        assertEquals(red, HoldShapeStyle.exactPenHoldColor(noPressure))

        // Pressure ON at full pressure: exact 1.0x baseWidth
        val firmPressure = Stroke(
            tool = Tool.PEN,
            config = ToolConfig(baseWidth = 5.0, pressureEnabled = true, pressureMinFactor = 0.35, rgba = red, neon = true),
            samples = MutableList(12) { i -> Sample(i * 10.0, 50.0, 1.0) },
        )
        assertEquals(5.0, HoldShapeStyle.exactPenHoldWidth(firmPressure), 0.15)

        // Pressure ON at light pressure: stays thinner than firm pressure (matches drawn pressure ribbon)
        val lightPressure = Stroke(
            tool = Tool.PEN,
            config = ToolConfig(baseWidth = 5.0, pressureEnabled = true, pressureMinFactor = 0.35, rgba = red, neon = false, opacityEnabled = true, opacity = 0.5),
            samples = MutableList(12) { i -> Sample(i * 10.0, 50.0, 0.2) },
        )
        val lightW = HoldShapeStyle.exactPenHoldWidth(lightPressure)
        assertTrue("Light pressure width ($lightW) should reflect light drawn ribbon (< 3.5)", lightW < 3.5)
        assertTrue("Light pressure width ($lightW) should stay above min floor", lightW >= 1.5)
        assertEquals(red.scaleAlpha(0.5), HoldShapeStyle.exactPenHoldColor(lightPressure))

        // Neon shape on infinite canvas emits InkPass.GLOW matching Stroke's 4-layer glow spec
        val neonRect = ShapeItem(ShapeKind.RECTANGLE, Pt(0.0, 0.0), Pt(100.0, 80.0), red, 5.0, neon = true, neonStrength = 0.8)
        val parts = ShapeTessellator.tessellate(neonRect, 0.5)
        val glowPart = parts.singleOrNull { it.pass == InkPass.GLOW }
        assertNotNull("Neon ShapeItem on infinite canvas must emit InkPass.GLOW", glowPart)
        assertNotNull(glowPart?.glow)
        assertEquals(Stroke.NEON_CORE_FRAC, glowPart!!.glow!!.coreScale, 1e-6)
    }

    @Test
    fun holdShapeStyle_customDefaultOverridesPenAndRespectsFollowPenColor() {
        val snap = ShapeStyleSnapshot(
            strokeColor = Rgba(211, 47, 47, 255),
            strokeWidth = 2.5,
            hasClosedShape = true,
            fill = true,
            fillColor = null, // match outline
            fillAlpha = 0.20,
            dashed = true,
            dashLength = 14.0,
            dashGap = 7.0,
            neon = false,
            neonStrength = 0.6,
        )
        val savedFixed = HoldShapeStyle.fromSnapshot(snap, followPenColor = false)
        val bluePen = Rgba(25, 118, 210, 255)

        val fixedRect = savedFixed.resolveForHold(
            kind = ShapeKind.RECTANGLE,
            penColor = bluePen,
            penShapeWidth = 6.0,
            penNeon = true,
            penNeonStrength = 0.9,
            penDashed = false,
            penDashLength = 10.0,
            penDashGap = 8.0,
            shapeConfig = ShapeConfig(),
        )
        assertEquals(Rgba(211, 47, 47, 255), fixedRect.color)
        assertEquals(2.5, fixedRect.width, 1e-6)
        assertNotNull(fixedRect.fill)
        assertEquals(211, fixedRect.fill!!.r)
        assertTrue(fixedRect.dashed)
        assertEquals(14.0, fixedRect.dashLength, 1e-6)
        assertFalse(fixedRect.neon)

        // Open shape (LINE / CURVE) must never get a fill even if fill=true in defaults
        val openLine = savedFixed.resolveForHold(
            kind = ShapeKind.LINE,
            penColor = bluePen,
            penShapeWidth = 6.0,
            penNeon = false,
            penNeonStrength = 0.6,
            penDashed = false,
            penDashLength = 10.0,
            penDashGap = 8.0,
            shapeConfig = ShapeConfig(),
        )
        assertNull(openLine.fill)

        // With followPenColor=true, outline & match-outline fill adopt the active pen colour while keeping width/dash
        val savedFollow = HoldShapeStyle.fromSnapshot(snap, followPenColor = true)
        val followRect = savedFollow.resolveForHold(
            kind = ShapeKind.RECTANGLE,
            penColor = bluePen,
            penShapeWidth = 6.0,
            penNeon = false,
            penNeonStrength = 0.6,
            penDashed = false,
            penDashLength = 10.0,
            penDashGap = 8.0,
            shapeConfig = ShapeConfig(),
        )
        assertEquals(bluePen, followRect.color)
        assertEquals(25, followRect.fill!!.r)
        assertEquals(2.5, followRect.width, 1e-6)
        assertTrue(followRect.dashed)
    }

    @Test
    fun settings_roundTripsHoldShapeStyleAndOmitsFactoryDefault() {
        val defaultJson = Settings().toJson()
        assertFalse(defaultJson.has("hold_shape_style"))
        assertEquals(HoldShapeStyle.DEFAULT, Settings.fromJson(defaultJson).holdShapeStyle)

        val custom = HoldShapeStyle(
            enabled = true,
            followPenColor = true,
            strokeColor = Rgba(0, 150, 136, 255),
            strokeWidth = 2.0,
            fill = true,
            fillColor = Rgba(255, 241, 118, 255),
            fillAlpha = 0.35,
            dashed = true,
            dashLength = 15.0,
            dashGap = 9.0,
            neon = true,
            neonStrength = 0.75,
        )
        val json = Settings(holdShapeStyle = custom).toJson()
        assertTrue(json.has("hold_shape_style"))
        assertEquals(custom, Settings.fromJson(json).holdShapeStyle)
    }

    @Test
    fun holdShapeStyle_followPenStyleTracksLivePenColorWidthNeonAndIntensity() {
        val snap = ShapeStyleSnapshot(
            strokeColor = Rgba(211, 47, 47, 255),
            strokeWidth = 2.0,
            hasClosedShape = true,
            fill = true,
            fillColor = null,
            fillAlpha = 0.25,
            dashed = false,
            dashLength = 10.0,
            dashGap = 8.0,
            neon = false,
            neonStrength = 0.3,
        )
        val style = HoldShapeStyle.fromSnapshot(snap, followPenColor = false, followPenStyle = true)
        assertTrue(style.enabled)
        assertTrue(style.followPenStyle)
        assertTrue(style.followPenColor)

        val cyanPen = Rgba(0, 188, 212, 255)
        val neonRect = style.resolveForHold(
            kind = ShapeKind.RECTANGLE,
            penColor = cyanPen,
            penShapeWidth = 5.4,
            penNeon = true,
            penNeonStrength = 0.85,
            penDashed = false,
            penDashLength = 10.0,
            penDashGap = 8.0,
            shapeConfig = ShapeConfig(),
        )
        assertEquals(cyanPen, neonRect.color)
        assertEquals(5.4, neonRect.width, 1e-6)
        assertTrue(neonRect.neon)
        assertEquals(0.85, neonRect.neonStrength, 1e-6)
        assertFalse(neonRect.dashed)
        // Fill stays honoured and inherits live pen outline colour
        assertNotNull(neonRect.fill)
        assertEquals(cyanPen.r, neonRect.fill!!.r)
        assertEquals(cyanPen.g, neonRect.fill!!.g)
        assertEquals(cyanPen.b, neonRect.fill!!.b)

        // Switching pen to non-neon dashed pen immediately updates resolved hold-to-shape style
        val greenPen = Rgba(76, 175, 80, 255)
        val dashedLine = style.resolveForHold(
            kind = ShapeKind.LINE,
            penColor = greenPen,
            penShapeWidth = 2.7,
            penNeon = false,
            penNeonStrength = 0.2,
            penDashed = true,
            penDashLength = 14.0,
            penDashGap = 6.0,
            shapeConfig = ShapeConfig(),
        )
        assertEquals(greenPen, dashedLine.color)
        assertEquals(2.7, dashedLine.width, 1e-6)
        assertFalse(dashedLine.neon)
        assertEquals(0.2, dashedLine.neonStrength, 1e-6)
        assertTrue(dashedLine.dashed)
        assertEquals(14.0, dashedLine.dashLength, 1e-6)
        assertEquals(6.0, dashedLine.dashGap, 1e-6)
        assertNull(dashedLine.fill)

        // Round-trips cleanly through Settings JSON
        val json = Settings(holdShapeStyle = style).toJson()
        val restored = Settings.fromJson(json).holdShapeStyle
        assertEquals(style, restored)
        assertTrue(restored.followPenStyle)
    }

    @Test
    fun restyleShapeExtras_appliesAndUndoesCleanly() {
        val box = ShapeItem(ShapeKind.RECTANGLE, Pt(0.0, 0.0), Pt(100.0, 60.0), Rgba(200, 0, 0, 255), 3.0)
        val before = ShapeAppearance.of(box)
        val target = ShapeStyleSnapshot(
            strokeColor = box.strokeRgba,
            strokeWidth = box.strokeWidth,
            hasClosedShape = true,
            fill = true,
            fillColor = Rgba(255, 235, 59, 255),
            fillAlpha = 0.40,
            dashed = true,
            dashLength = 12.0,
            dashGap = 6.0,
            neon = true,
            neonStrength = 0.8,
        )
        target.applyExtrasTo(box)
        val after = ShapeAppearance.of(box)
        val cmd = RestyleShapeExtras(listOf(RestyleShapeExtras.Entry(box, before, after)))

        assertNotNull(box.fillRgba)
        assertTrue(box.dashed)
        assertTrue(box.neon)

        cmd.undo()
        assertNull(box.fillRgba)
        assertFalse(box.dashed)
        assertFalse(box.neon)

        cmd.redo()
        assertNotNull(box.fillRgba)
        assertTrue(box.dashed)
        assertTrue(box.neon)
    }

    // --- Improved closed shapes: overshot circles, rounded-corner boxes, small boxes, squares ---

    @Test
    fun overshotHandDrawnCircleWithBumpSnapsToTrueCircle() {
        // 1.18 laps around a circle with jitter and a small bump on one side
        val pts = (0..75).map { i ->
            val a = 2.0 * PI * 1.18 * i / 75.0
            val bump = if (i in 18..24) 12.0 else 0.0
            Pt(250.0 + (110.0 + bump) * cos(a) + jit(3.5), 250.0 + 106.0 * sin(a) + jit(3.5))
        }
        val rec = ShapeRecognizer.recognizePoints(pts)
        assertNotNull("overshot circle should snap", rec)
        assertEquals(ShapeKind.ELLIPSE, rec!!.kind)
        val w = abs(rec.end.x - rec.start.x)
        val h = abs(rec.end.y - rec.start.y)
        assertEquals("circle should square up", w, h, 2.0)
    }

    @Test
    fun softRoundedCornerRectangleAndSmallFormulaBoxSnapToRectangle() {
        fun softBox(w: Double, h: Double, cornerFrac: Double = 0.22): List<Pt> {
            val r = minOf(w, h) * cornerFrac
            val corners = listOf(Pt(0.0, 0.0), Pt(w, 0.0), Pt(w, h), Pt(0.0, h))
            val out = ArrayList<Pt>()
            for (e in 0..3) {
                val a = corners[e]
                val b = corners[(e + 1) % 4]
                val c = corners[(e + 2) % 4]
                val len1 = hypot(b.x - a.x, b.y - a.y)
                val len2 = hypot(c.x - b.x, c.y - b.y)
                val u1 = Pt((b.x - a.x) / len1, (b.y - a.y) / len1)
                val u2 = Pt((c.x - b.x) / len2, (c.y - b.y) / len2)
                val pStart = a + u1 * r
                val pEnd = b - u1 * r
                for (s in 0..10) {
                    val t = s / 10.0
                    out += Pt(pStart.x + t * (pEnd.x - pStart.x) + jit(1.5), pStart.y + t * (pEnd.y - pStart.y) + jit(1.5))
                }
                val qEnd = b + u2 * r
                for (s in 1..6) {
                    val t = s / 6.0
                    val m = 1.0 - t
                    out += Pt(
                        m * m * pEnd.x + 2 * m * t * b.x + t * t * qEnd.x,
                        m * m * pEnd.y + 2 * m * t * b.y + t * t * qEnd.y,
                    )
                }
            }
            return out
        }

        // Small formula box (64 x 34)
        val smallRec = ShapeRecognizer.recognizePoints(softBox(64.0, 34.0))
        assertNotNull("small formula box should snap", smallRec)
        assertEquals(ShapeKind.RECTANGLE, smallRec!!.kind)

        // Wide equation box with soft rounded corners (380 x 72)
        val wideRec = ShapeRecognizer.recognizePoints(softBox(380.0, 72.0))
        assertNotNull("wide equation box should snap", wideRec)
        assertEquals(ShapeKind.RECTANGLE, wideRec!!.kind)

        // Near-square (150 x 140, aspect 0.93) snaps to a true square
        val sqRec = ShapeRecognizer.recognizePoints(softBox(150.0, 140.0))
        assertNotNull("near-square should snap", sqRec)
        assertEquals(ShapeKind.RECTANGLE, sqRec!!.kind)
        assertEquals("near-square squares up", abs(sqRec.end.x - sqRec.start.x), abs(sqRec.end.y - sqRec.start.y), 1e-6)
    }

    // --- Parabolas ---

    @Test
    fun upwardDownwardAndSidewaysParabolasSnapToExactCurve() {
        // Upward U parabola: y = 300 - 0.012 * (x - 200)^2 (screen y-down -> opens upward visually when - becomes +)
        val up = (0..50).map { i ->
            val x = 80.0 + 240.0 * i / 50.0
            val dx = (x - 200.0) / 120.0
            Pt(x + jit(2.0), 300.0 - 160.0 * dx * dx + jit(2.0))
        }
        val recUp = ShapeRecognizer.recognizePoints(up)
        assertNotNull("parabola should snap", recUp)
        assertEquals(ShapeKind.CURVE, recUp!!.kind)
        assertEquals(4, recUp.controls!!.size)
        val sampled = CubicFit.sample(recUp.controls!!, 40)
        // Midpoint of symmetric parabola must hit the vertex (200, 300) closely
        val mid = sampled[sampled.size / 2]
        assertEquals(200.0, mid.x, 12.0)
        assertEquals(300.0, mid.y, 12.0)

        // Sideways parabola: x = 100 + 180 * ((y - 200)/120)^2
        val side = (0..50).map { i ->
            val y = 80.0 + 240.0 * i / 50.0
            val dy = (y - 200.0) / 120.0
            Pt(100.0 + 180.0 * dy * dy + jit(2.0), y + jit(2.0))
        }
        val recSide = ShapeRecognizer.recognizePoints(side)
        assertNotNull("sideways parabola should snap", recSide)
        assertEquals(ShapeKind.CURVE, recSide!!.kind)
        assertEquals(4, recSide.controls!!.size)
    }

    // --- Sine & Cosine waves ---

    @Test
    fun multiCycleSineAndCosineWavesSnapToSmoothCubicChain() {
        // 2 full sine cycles horizontally
        val sine2 = (0..120).map { i ->
            val t = i / 120.0
            val x = 40.0 + 480.0 * t
            val y = 200.0 - 70.0 * sin(2.0 * PI * 2.0 * t)
            Pt(x + jit(2.0), y + jit(2.0))
        }
        val recSin = ShapeRecognizer.recognizePoints(sine2)
        assertNotNull("2-cycle sine wave should snap", recSin)
        assertEquals(ShapeKind.CURVE, recSin!!.kind)
        assertNotNull("multi-cycle sine wave emits smooth VectorContour", recSin.contours)
        assertTrue(recSin.contours!!.first().segments.size >= 4)

        // Verify toShape produces a valid ShapeItem with non-empty normalized path
        val shape = recSin.toShape(Rgba(0, 0, 0, 255), 3.0, null, false, 0.6, false, 10.0, 8.0)
        assertEquals(ShapeKind.CURVE, shape.shape)
        assertNotNull(shape.path)
        assertTrue(shape.box.w > 400.0)
        assertTrue(shape.box.h > 100.0)

        // 1.5 cosine cycles starting at peak
        val cos15 = (0..100).map { i ->
            val t = i / 100.0
            val x = 60.0 + 420.0 * t
            val y = 220.0 - 80.0 * cos(2.0 * PI * 1.5 * t)
            Pt(x + jit(2.0), y + jit(2.0))
        }
        val recCos = ShapeRecognizer.recognizePoints(cos15)
        assertNotNull("1.5-cycle cosine wave should snap", recCos)
        assertEquals(ShapeKind.CURVE, recCos!!.kind)
        assertNotNull(recCos.contours)

        // 1 full cosine cycle (crest -> trough -> crest)
        val cos1 = (0..80).map { i ->
            val t = i / 80.0
            val x = 60.0 + 360.0 * t
            val y = 220.0 - 85.0 * cos(2.0 * PI * t)
            Pt(x + jit(2.0), y + jit(2.0))
        }
        val recCos1 = ShapeRecognizer.recognizePoints(cos1)
        assertNotNull("1-cycle cosine wave should snap", recCos1)
        assertEquals(ShapeKind.CURVE, recCos1!!.kind)
    }

    @Test
    fun chaoticScribbleStaysInk() {
        // Back-and-forth chaotic loops across random directions should NOT snap
        val scribble = (0..90).map { i ->
            val t = i / 90.0
            Pt(
                150.0 + 90.0 * sin(13.0 * t) + 50.0 * cos(29.0 * t),
                150.0 + 80.0 * cos(17.0 * t) - 60.0 * sin(23.0 * t),
            )
        }
        assertNull("chaotic scribble must stay ink", ShapeRecognizer.recognizePoints(scribble))
    }

    @Test
    fun neonWithOpacityPreservesAlphaAcrossStrokeHoldShapeAndInfiniteGlow() {
        val cfg = com.xnotes.core.tools.ToolConfig(
            baseWidth = 4.0,
            rgba = Rgba(0, 210, 255, 255),
            neon = true,
            neonStrength = 0.7,
            opacityEnabled = true,
            opacity = 0.40,
        )
        val stroke = com.xnotes.core.model.Stroke(
            com.xnotes.core.tools.Tool.PEN,
            cfg,
            listOf(
                com.xnotes.core.stroke.Sample(0.0, 0.0, 0.5, 0.0),
                com.xnotes.core.stroke.Sample(40.0, 0.0, 0.5, 16.0),
            ),
        )
        // Pen renderColor applies opacity even when neon is on
        assertEquals(102, stroke.renderColor.a)
        // Hold-to-Draw preserves pen opacity when neon is on
        val holdColor = HoldShapeStyle.exactPenHoldColor(stroke)
        assertEquals(102, holdColor.a)
        // Infinite canvas GL GlowSpec scales bloom & body/core alpha proportionally
        val meshed = com.xnotes.core.infinite.ItemMesher.mesh(stroke)
        assertNotNull(meshed)
        val glowPart = meshed!!.parts.first { it.pass == com.xnotes.core.infinite.InkPass.GLOW }
        val glow = glowPart.glow!!
        assertEquals(102, glow.bodyColor.a)
        assertEquals(102, glow.coreColor.a)
        assertTrue(glow.wideAlpha < 0.25)

        // ShapeTessellator also preserves alpha on translucent neon shapes
        val shape = ShapeItem(ShapeKind.RECTANGLE, Pt(0.0, 0.0), Pt(80.0, 50.0), holdColor, 4.0, neon = true, neonStrength = 0.7)
        val shapeGlow = com.xnotes.core.infinite.ShapeTessellator.tessellate(shape)
            .first { it.pass == com.xnotes.core.infinite.InkPass.GLOW }.glow!!
        assertEquals(102, shapeGlow.bodyColor.a)
        assertEquals(102, shapeGlow.coreColor.a)
    }
}
