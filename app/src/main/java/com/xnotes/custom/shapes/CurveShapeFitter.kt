package com.xnotes.custom.shapes

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.stroke.CubicFit
import com.xnotes.core.stroke.RecognizedShape
import com.xnotes.core.vector.VectorContour
import com.xnotes.core.vector.VectorSeg
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Extended mathematical curve & closed-shape fitters for hold-to-shape recognition:
 *
 * 1. **Parabolas** (`y = a x² + b x + c` or `x = a y² + b y + c`) snapped to exact degree-elevated
 *    cubic Béziers (`ShapeKind.CURVE`, 4 control points) while staying strictly distinct from
 *    circular C-arcs.
 * 2. **Sine & Cosine Waves** (`y = y0 + A sin(ωx + φ)` or vertical `x = x0 + A sin(ωy + φ)`,
 *    from ~0.75 to 5 full cycles) fitted via frequency-swept linear least squares and emitted as
 *    C¹-smooth analytical quarter-wave cubic Bézier chains (`VectorContour`).
 * 3. **Smooth Multi-Bend Open Curves** (2–4 cubic segments split at inflection/curvature points)
 *    for clean damped waves, cubic graphs (`y = x³`), or double arches without false-triggering
 *    on rough scribbles.
 * 4. **Closed-Loop Reliability Helpers** — lap trimming for overshot circles/squares/rectangles,
 *    robust moment-based circle/ellipse fitting, and soft-corner rectangle outline fitting
 *    (with near-square squaring) so boxes, squares, circles, and ellipses snap reliably at all sizes.
 */
object CurveShapeFitter {

    private const val PARABOLA_MAX_RMS_FRAC = 0.045
    private const val PARABOLA_MAX_DEV_FRAC = 0.10
    private const val PARABOLA_MIN_SAGITTA_FRAC = 0.14
    private const val PARABOLA_BACKTRACK_FRAC = 0.07

    private const val WAVE_MIN_CYCLES = 0.72
    private const val WAVE_MAX_CYCLES = 5.2
    private const val WAVE_MIN_AMP_FRAC = 0.075
    private const val WAVE_MAX_RMS_DIAG_FRAC = 0.075
    private const val WAVE_MAX_RMS_AMP_FRAC = 0.28
    private const val WAVE_MAX_DEV_DIAG_FRAC = 0.17
    private const val WAVE_BACKTRACK_FRAC = 0.08
    private const val WAVE_PHASE_SNAP_RAD = 10.0 * PI / 180.0

    private const val MULTI_CUBIC_TOL_FRAC = 0.058

    /**
     * Trim an overshot closing tail from a freehand closed loop so double-traced ends never inject
     * fake corners on circles/ellipses or distort the corners of squares/rectangles.
     */
    fun trimClosingLap(points: List<Pt>, diag: Double, gapFrac: Double): List<Pt>? {
        if (points.size < 8 || diag < 1e-6) return null
        val total = pathLength(points)
        if (total < 1e-6) return null

        val directGap = points.first().distanceTo(points.last())
        var walked = 0.0
        var bestIdx = points.size - 1
        var bestDist = directGap
        for (i in 1 until points.size) {
            walked += points[i - 1].distanceTo(points[i])
            if (walked < total * 0.55) continue
            val d = points[i].distanceTo(points.first())
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        val tailLen = pathLength(points.subList(bestIdx, points.size))
        // Accept either a direct closure or a genuine overshot return (tail <= 28% of total stroke)
        if (bestDist <= gapFrac * diag && tailLen <= total * 0.28 && bestIdx >= 6) {
            return points.subList(0, bestIdx + 1)
        }
        return if (directGap <= gapFrac * diag) points else null
    }

    /**
     * Fit a clean parabola (`y = a x² + b x + c` or `x = a y² + b y + c`) to an open [path].
     * Returns the exact degree-elevated 4-point cubic Bézier, or `null` when the stroke is not a
     * clear parabola (e.g., straight line, circular C-arc, S-curve, or sharp V-angle).
     */
    fun fitParabola(path: List<Pt>, bbox: Rect, diag: Double): RecognizedShape? {
        if (path.size < 12 || diag < 1e-6) return null
        val vertical = tryFitParabolaAxis(path, diag, swapped = false)
        val horizontal = tryFitParabolaAxis(path, diag, swapped = true)
        val best = when {
            vertical != null && horizontal != null -> if (vertical.rms <= horizontal.rms) vertical else horizontal
            vertical != null -> vertical
            else -> horizontal
        } ?: return null

        // Never steal a clean circular C-arc (e.g. a 150° arc where the circle fits far tighter than a parabola).
        val circleRms = circularArcRms(path)
        if (circleRms != null && circleRms < best.rms * 0.90) return null

        val box = Rect.bounding(CubicFit.sample(best.controls, 64))
        return RecognizedShape(ShapeKind.CURVE, box.topLeft, Pt(box.right, box.bottom), controls = best.controls)
    }

    private class ParabolaFit(val controls: List<Pt>, val rms: Double)

    private fun tryFitParabolaAxis(path: List<Pt>, diag: Double, swapped: Boolean): ParabolaFit? {
        // Independent variable u, dependent variable v.
        val us = DoubleArray(path.size) { if (swapped) path[it].y else path[it].x }
        val vs = DoubleArray(path.size) { if (swapped) path[it].x else path[it].y }

        val uFirst = us.first()
        val uLast = us.last()
        val span = abs(uLast - uFirst)
        if (span < diag * 0.35) return null
        val dir = if (uLast >= uFirst) 1.0 else -1.0

        // Must progress monotonically along u (with small pen-jitter allowance).
        var maxSoFar = us[0] * dir
        val backtrackLimit = span * PARABOLA_BACKTRACK_FRAC
        for (i in 1 until us.size) {
            val cur = us[i] * dir
            if (cur < maxSoFar - backtrackLimit) return null
            if (cur > maxSoFar) maxSoFar = cur
        }

        // Normalize u into [-1, 1] for rock-solid numerical conditioning of the 3×3 normal matrix.
        val uMid = (uFirst + uLast) / 2.0
        val halfSpan = span / 2.0
        var s0 = 0.0
        var s1 = 0.0
        var s2 = 0.0
        var s3 = 0.0
        var s4 = 0.0
        var t0 = 0.0
        var t1 = 0.0
        var t2 = 0.0
        for (i in us.indices) {
            val x = (us[i] - uMid) / halfSpan
            val x2 = x * x
            val y = vs[i]
            s0 += 1.0
            s1 += x
            s2 += x2
            s3 += x2 * x
            s4 += x2 * x2
            t0 += y
            t1 += x * y
            t2 += x2 * y
        }
        val coeff = solve3x3(
            s4, s3, s2, t2,
            s3, s2, s1, t1,
            s2, s1, s0, t0,
        ) ?: return null
        val a = coeff[0]
        val b = coeff[1]
        val c = coeff[2]

        // Midpoint sagitta of a parabola y = a x^2 + b x + c on [-1, 1] is |a|!
        if (abs(a) < span * PARABOLA_MIN_SAGITTA_FRAC) return null

        // Check fit error against the stroke.
        var sumSq = 0.0
        var maxErr = 0.0
        for (i in us.indices) {
            val x = (us[i] - uMid) / halfSpan
            val pred = (a * x + b) * x + c
            val err = abs(vs[i] - pred)
            sumSq += err * err
            if (err > maxErr) maxErr = err
        }
        val rms = sqrt(sumSq / us.size)
        if (rms > PARABOLA_MAX_RMS_FRAC * diag || maxErr > PARABOLA_MAX_DEV_FRAC * diag) return null

        // Make sure the vertex actually lies inside (or very close to) the drawn arch so an asymmetric
        // S-tail or quarter-bend doesn't pretend to be a parabola.
        val xVertex = -b / (2.0 * a)
        if (abs(xVertex) > 0.72) return null

        // Reject sharp V-corners: compare against a 2-segment V through the vertex.
        val vPeak = (a * xVertex + b) * xVertex + c
        val u0 = uFirst
        val u2 = uLast
        val x0 = (u0 - uMid) / halfSpan
        val x2 = (u2 - uMid) / halfSpan
        val v0 = (a * x0 + b) * x0 + c
        val v2 = (a * x2 + b) * x2 + c
        val pStart = if (swapped) Pt(v0, u0) else Pt(u0, v0)
        val pEnd = if (swapped) Pt(v2, u2) else Pt(u2, v2)
        val uV = uMid + xVertex * halfSpan
        val pApex = if (swapped) Pt(vPeak, uV) else Pt(uV, vPeak)
        val vErrSq = path.sumOf { p ->
            val d = min(
                com.xnotes.core.geometry.Geometry.distancePointToSegment(p, pStart, pApex),
                com.xnotes.core.geometry.Geometry.distancePointToSegment(p, pApex, pEnd),
            )
            d * d
        }
        val vRms = sqrt(vErrSq / path.size)
        if (vRms < rms * 0.92) return null

        // Exact quadratic Bézier for v(x) = a x^2 + b x + c on [x0, x2]:
        // Control point Q = ((x0 + x2)/2, v(x0) + v'(x0) * (x2 - x0) / 2).
        val dv0 = 2.0 * a * x0 + b
        val qU = (u0 + u2) / 2.0
        val qV = v0 + dv0 * (x2 - x0) / 2.0
        val qPt = if (swapped) Pt(qV, qU) else Pt(qU, qV)

        // Exact degree elevation from quadratic (P0, Q, P2) to cubic (P0, C1, C2, P2).
        val c1 = pStart + (qPt - pStart) * (2.0 / 3.0)
        val c2 = pEnd + (qPt - pEnd) * (2.0 / 3.0)
        return ParabolaFit(listOf(pStart, c1, c2, pEnd), rms)
    }

    /** Fit a circle to an open arc using algebraic Kåsa least squares and return radial RMS, or null. */
    private fun circularArcRms(path: List<Pt>): Double? {
        if (path.size < 8) return null
        val mx = path.sumOf { it.x } / path.size
        val my = path.sumOf { it.y } / path.size
        var sxx = 0.0
        var sxy = 0.0
        var syy = 0.0
        var sxz = 0.0
        var syz = 0.0
        for (p in path) {
            val x = p.x - mx
            val y = p.y - my
            val z = x * x + y * y
            sxx += x * x
            sxy += x * y
            syy += y * y
            sxz += x * z
            syz += y * z
        }
        val det = sxx * syy - sxy * sxy
        if (abs(det) < 1e-9) return null
        val cx = (sxz * syy - syz * sxy) / (2.0 * det) + mx
        val cy = (sxx * syz - sxy * sxz) / (2.0 * det) + my
        var rSum = 0.0
        for (p in path) rSum += hypot(p.x - cx, p.y - cy)
        val r = rSum / path.size
        if (r < 1e-6) return null
        var errSq = 0.0
        for (p in path) {
            val d = hypot(p.x - cx, p.y - cy) - r
            errSq += d * d
        }
        return sqrt(errSq / path.size)
    }

    /**
     * Fit a periodic sine or cosine wave (`y = y0 + A sin(ωx + φ)` or vertical `x = x0 + A sin(ωy + φ)`)
     * to an open [path] and return a C¹-smooth multi-cubic [RecognizedShape], or `null`.
     *
     * Pass [minCycles] > 1.1 when running BEFORE single-cubic [CubicFit] so multi-cycle sine/cosine
     * waves (1.5+ cycles) aren't crushed into a loose 1-cubic approximation, while preserving
     * single-cubic fits for 1-period S-curves.
     */
    fun fitSineWave(path: List<Pt>, bbox: Rect, diag: Double, minCycles: Double = WAVE_MIN_CYCLES): RecognizedShape? =
        fitSineWaveWithRms(path, bbox, diag, minCycles)?.first

    /** Same as [fitSineWave], also returning its RMS residual so callers can disambiguate waves vs. zig-zags. */
    fun fitSineWaveWithRms(
        path: List<Pt>,
        bbox: Rect,
        diag: Double,
        minCycles: Double = WAVE_MIN_CYCLES,
    ): Pair<RecognizedShape, Double>? {
        if (path.size < 16 || diag < 1e-6) return null
        val horiz = tryFitWaveAxis(path, diag, swapped = false, minCycles = minCycles)
        val vert = tryFitWaveAxis(path, diag, swapped = true, minCycles = minCycles)
        val best = when {
            horiz != null && vert != null -> if (horiz.rms <= vert.rms) horiz else vert
            horiz != null -> horiz
            else -> vert
        } ?: return null

        val box = com.xnotes.core.shapes.FreePath.bounds(listOf(best.contour)) ?: bbox
        val shape = RecognizedShape(
            kind = ShapeKind.CURVE,
            start = box.topLeft,
            end = Pt(box.right, box.bottom),
            contours = listOf(best.contour),
        )
        return shape to best.rms
    }

    /** RMS perpendicular distance from [path] to the open polyline through [verts]. */
    fun polylineRms(path: List<Pt>, verts: List<Pt>): Double {
        if (path.isEmpty() || verts.size < 2) return Double.MAX_VALUE
        var sumSq = 0.0
        for (p in path) {
            var best = Double.MAX_VALUE
            for (i in 0 until verts.size - 1) {
                val d = com.xnotes.core.geometry.Geometry.distancePointToSegment(p, verts[i], verts[i + 1])
                if (d < best) best = d
            }
            sumSq += best * best
        }
        return sqrt(sumSq / path.size)
    }

    private class WaveFit(val contour: VectorContour, val rms: Double)

    private fun tryFitWaveAxis(path: List<Pt>, diag: Double, swapped: Boolean, minCycles: Double): WaveFit? {
        val us = DoubleArray(path.size) { if (swapped) path[it].y else path[it].x }
        val vs = DoubleArray(path.size) { if (swapped) path[it].x else path[it].y }

        val uStart = us.first()
        val uEnd = us.last()
        val span = abs(uEnd - uStart)
        if (span < diag * 0.45) return null
        val dir = if (uEnd >= uStart) 1.0 else -1.0

        // Must move predominantly monotonically along the wave's propagation axis.
        var maxAlong = us[0] * dir
        val backtrackLimit = span * WAVE_BACKTRACK_FRAC
        for (i in 1 until us.size) {
            val cur = us[i] * dir
            if (cur < maxAlong - backtrackLimit) return null
            if (cur > maxAlong) maxAlong = cur
        }

        // Smooth dependent values slightly to count genuine alternating crests & troughs.
        val smoothV = DoubleArray(vs.size) { i ->
            val a = vs[(i - 1).coerceAtLeast(0)]
            val b = vs[i]
            val c = vs[(i + 1).coerceAtMost(vs.lastIndex)]
            (a + 2.0 * b + c) / 4.0
        }
        val vMin = smoothV.minOrNull() ?: return null
        val vMax = smoothV.maxOrNull() ?: return null
        val vRange = vMax - vMin
        if (vRange < span * (WAVE_MIN_AMP_FRAC * 1.5)) return null

        val extremaCount = countAlternatingExtrema(smoothV, vRange * 0.16)
        if (extremaCount < 2) return null

        // Map u linearly to t in [0, 1] along the stroke direction.
        val ts = DoubleArray(us.size) { (us[it] - uStart) / (uEnd - uStart) }

        // Coarse frequency sweep over cycles in [WAVE_MIN_CYCLES, WAVE_MAX_CYCLES], followed by local refinement.
        var bestCycles = 1.0
        var bestRes = Double.MAX_VALUE
        var bestC0 = 0.0
        var bestC1 = 0.0
        var bestC2 = 0.0

        fun evalCycles(cycles: Double) {
            val omega = 2.0 * PI * cycles
            val fit = solveTrigLinear(ts, vs, omega) ?: return
            if (fit.rms < bestRes) {
                bestRes = fit.rms
                bestCycles = cycles
                bestC0 = fit.c0
                bestC1 = fit.c1
                bestC2 = fit.c2
            }
        }

        val steps = 90
        for (s in 0..steps) {
            val cyc = WAVE_MIN_CYCLES + (WAVE_MAX_CYCLES - WAVE_MIN_CYCLES) * s / steps
            evalCycles(cyc)
        }
        // Fine refinement around bestCycles
        var step = (WAVE_MAX_CYCLES - WAVE_MIN_CYCLES) / steps
        repeat(6) {
            val center = bestCycles
            for (k in -3..3) {
                val cand = (center + k * step * 0.5).coerceIn(WAVE_MIN_CYCLES, WAVE_MAX_CYCLES)
                evalCycles(cand)
            }
            step *= 0.4
        }

        val amp = hypot(bestC1, bestC2)
        if (amp < span * WAVE_MIN_AMP_FRAC) return null
        if (bestCycles < minCycles) return null

        // Re-check RMS and max deviation with the refined frequency.
        val omegaRaw = 2.0 * PI * bestCycles
        // Express c0 + c1*cos(w*t) + c2*sin(w*t) as y0 + amp * sin(w*t + phi)
        var phi = atan2(bestC1, bestC2)
        var omega = omegaRaw

        var sumSq = 0.0
        var maxErr = 0.0
        for (i in ts.indices) {
            val pred = bestC0 + amp * sin(omega * ts[i] + phi)
            val err = abs(vs[i] - pred)
            sumSq += err * err
            if (err > maxErr) maxErr = err
        }
        val rms = sqrt(sumSq / ts.size)
        if (rms > WAVE_MAX_RMS_DIAG_FRAC * diag || rms > WAVE_MAX_RMS_AMP_FRAC * amp || maxErr > WAVE_MAX_DEV_DIAG_FRAC * diag) {
            return null
        }

        // Gently snap phase to canonical 0 / ±π/2 / π (pure sin / cos) if very close AND error stays tight.
        val snappedPhi = snapAngleMultiple(phi, PI / 2.0, WAVE_PHASE_SNAP_RAD)
        val snappedCycles = snapQuarterCycle(bestCycles, 0.06)
        val candOmega = 2.0 * PI * snappedCycles
        val snappedRms = rmsWave(ts, vs, bestC0, amp, candOmega, snappedPhi)
        if (snappedRms <= min(WAVE_MAX_RMS_DIAG_FRAC * diag, rms * 1.25)) {
            phi = snappedPhi
            omega = candOmega
        }

        // Build C¹-smooth analytical cubic Bézier chain (one cubic per <= π/2 quarter-period).
        val contour = buildWaveContour(
            uStart = uStart,
            uEnd = uEnd,
            y0 = bestC0,
            amp = amp,
            omega = omega,
            phi = phi,
            swapped = swapped,
        )
        return WaveFit(contour, rms)
    }

    private class TrigFit(val c0: Double, val c1: Double, val c2: Double, val rms: Double)

    private fun solveTrigLinear(ts: DoubleArray, vs: DoubleArray, omega: Double): TrigFit? {
        var s00 = 0.0
        var s01 = 0.0
        var s02 = 0.0
        var s11 = 0.0
        var s12 = 0.0
        var s22 = 0.0
        var b0 = 0.0
        var b1 = 0.0
        var b2 = 0.0
        for (i in ts.indices) {
            val c = cos(omega * ts[i])
            val s = sin(omega * ts[i])
            val y = vs[i]
            s00 += 1.0
            s01 += c
            s02 += s
            s11 += c * c
            s12 += c * s
            s22 += s * s
            b0 += y
            b1 += c * y
            b2 += s * y
        }
        val sol = solve3x3(
            s00, s01, s02, b0,
            s01, s11, s12, b1,
            s02, s12, s22, b2,
        ) ?: return null
        val c0 = sol[0]
        val c1 = sol[1]
        val c2 = sol[2]
        var errSq = 0.0
        for (i in ts.indices) {
            val pred = c0 + c1 * cos(omega * ts[i]) + c2 * sin(omega * ts[i])
            val d = vs[i] - pred
            errSq += d * d
        }
        return TrigFit(c0, c1, c2, sqrt(errSq / ts.size))
    }

    private fun buildWaveContour(
        uStart: Double,
        uEnd: Double,
        y0: Double,
        amp: Double,
        omega: Double,
        phi: Double,
        swapped: Boolean,
    ): VectorContour {
        val totalPhase = abs(omega)
        val segCount = ceil(totalPhase / (PI / 2.0)).toInt().coerceIn(2, 24)
        val du = uEnd - uStart
        fun ptAt(t: Double): Pt {
            val u = uStart + t * du
            val v = y0 + amp * sin(omega * t + phi)
            return if (swapped) Pt(v, u) else Pt(u, v)
        }
        fun derivAt(t: Double): Pt {
            val dv = amp * omega * cos(omega * t + phi)
            return if (swapped) Pt(dv, du) else Pt(du, dv)
        }
        val start = ptAt(0.0)
        val segs = ArrayList<VectorSeg>(segCount)
        for (i in 0 until segCount) {
            val t0 = i.toDouble() / segCount
            val t1 = (i + 1).toDouble() / segCount
            val dt = t1 - t0
            val p0 = ptAt(t0)
            val p3 = ptAt(t1)
            val d0 = derivAt(t0)
            val d1 = derivAt(t1)
            // Hermite-to-cubic Bézier conversion (exact C¹ match of value and slope at every knot!)
            val c1 = p0 + d0 * (dt / 3.0)
            val c2 = p3 - d1 * (dt / 3.0)
            segs.add(VectorSeg.Cubic(c1, c2, p3))
        }
        return VectorContour(start, segs, closed = false)
    }

    /**
     * Fallback smooth multi-cubic Bézier spline (2–4 segments) for smooth multi-bend open curves
     * that aren't strict sine waves (e.g., damped sinusoids, cubic graphs, smooth arches/waves).
     * Rejects strokes with sharp kinks so jagged scribbles stay ink.
     */
    fun fitMultiCubic(path: List<Pt>, bbox: Rect, diag: Double): RecognizedShape? {
        if (path.size < 20 || diag < 1e-6) return null
        val tol = MULTI_CUBIC_TOL_FRAC * diag
        for (segments in 2..4) {
            val contour = tryPiecewiseCubic(path, segments, tol)
            if (contour != null) {
                val box = com.xnotes.core.shapes.FreePath.bounds(listOf(contour)) ?: bbox
                return RecognizedShape(
                    kind = ShapeKind.CURVE,
                    start = box.topLeft,
                    end = Pt(box.right, box.bottom),
                    contours = listOf(contour),
                )
            }
        }
        return null
    }

    private fun tryPiecewiseCubic(path: List<Pt>, segments: Int, tol: Double): VectorContour? {
        val n = path.size
        val segs = ArrayList<VectorSeg>(segments)
        var startPt: Pt? = null
        var prevEnd: Pt? = null
        for (s in 0 until segments) {
            val i0 = (s * (n - 1)) / segments
            val i1 = ((s + 1) * (n - 1)) / segments
            if (i1 - i0 < 4) return null
            val sub = path.subList(i0, i1 + 1)
            val ctrl = CubicFit.fit(sub, tol) ?: return null
            if (startPt == null) startPt = ctrl[0]
            var c1 = ctrl[1]
            // Enforce smooth C¹ tangent transition across internal knots when adjacent handles roughly align
            if (prevEnd != null && segs.isNotEmpty()) {
                val prev = segs.last() as VectorSeg.Cubic
                val tIn = (prev.end - prev.c2).normalized()
                val tOut = (c1 - ctrl[0]).normalized()
                // If the two segments meet at a sharp kink (< 120°), this isn't a smooth curve
                if (tIn.x * tOut.x + tIn.y * tOut.y < 0.5) return null
                val avg = (tIn + tOut).normalized()
                if (avg.length() > 1e-6) {
                    val lenOut = ctrl[0].distanceTo(c1)
                    val lenIn = prev.end.distanceTo(prev.c2)
                    segs[segs.lastIndex] = VectorSeg.Cubic(prev.c1, prev.end - avg * lenIn, prev.end)
                    c1 = ctrl[0] + avg * lenOut
                }
            }
            segs.add(VectorSeg.Cubic(c1, ctrl[2], ctrl[3]))
            prevEnd = ctrl[3]
        }
        val first = startPt ?: return null
        return VectorContour(first, segs, closed = false)
    }

    /**
     * Moment-based (centroid + RMS semi-axis) ellipse estimate for a closed loop: far less
     * sensitive to single-side hand bumps than raw bounding-box edges!
     */
    fun momentEllipseBox(loop: List<Pt>): Rect? {
        if (loop.size < 8) return null
        var sx = 0.0
        var sy = 0.0
        for (p in loop) {
            sx += p.x
            sy += p.y
        }
        val cx = sx / loop.size
        val cy = sy / loop.size
        var sxx = 0.0
        var syy = 0.0
        for (p in loop) {
            val dx = p.x - cx
            val dy = p.y - cy
            sxx += dx * dx
            syy += dy * dy
        }
        val rx = sqrt(2.0 * sxx / loop.size)
        val ry = sqrt(2.0 * syy / loop.size)
        if (rx < 4.0 || ry < 4.0) return null
        return Rect(cx - rx, cy - ry, 2.0 * rx, 2.0 * ry)
    }

    /**
     * Fallback outline-distance rectangle fitter for hand-drawn boxes & squares with rounded corners
     * that were too soft to trigger sharp corner peaks. Strictly verifies:
     * - all 4 sides of the rectangle are genuinely covered (rejecting diamonds & triangles),
     * - the stroke fits the box outline tightly AND clearly better than an oval/ellipse,
     * - minimum side length is at least 18 px (rejecting hair-thin back-and-forth strike-throughs).
     */
    fun fitRectOutline(
        localLoop: List<Pt>,
        localBox: Rect,
        turnRad: Double,
        axisSnapRad: Double,
        squareAspectMin: Double = 0.88,
    ): RecognizedShape? {
        val shortSide = min(localBox.w, localBox.h)
        if (shortSide < 18.0) return null
        val halfShort = shortSide / 2.0

        val boxRms = rmsDist(localLoop) { toBox(it, localBox) }
        val ovalRms = rmsDist(localLoop) { toOval(it, localBox) }

        // Must closely trace the rectangle perimeter AND beat an ellipse decisively.
        if (boxRms > 0.22 * halfShort) return null
        if (boxRms > 0.78 * ovalRms) return null

        // Verify substantial coverage along all 4 distinct edges (excludes diamonds, triangles, C-loops).
        val edgeBand = max(0.28 * halfShort, 4.0)
        var topHits = 0
        var bottomHits = 0
        var leftHits = 0
        var rightHits = 0
        val midXMin = localBox.left + localBox.w * 0.20
        val midXMax = localBox.right - localBox.w * 0.20
        val midYMin = localBox.top + localBox.h * 0.20
        val midYMax = localBox.bottom - localBox.h * 0.20
        for (p in localLoop) {
            if (p.x in midXMin..midXMax) {
                if (abs(p.y - localBox.top) <= edgeBand) topHits++
                if (abs(p.y - localBox.bottom) <= edgeBand) bottomHits++
            }
            if (p.y in midYMin..midYMax) {
                if (abs(p.x - localBox.left) <= edgeBand) leftHits++
                if (abs(p.x - localBox.right) <= edgeBand) rightHits++
            }
        }
        val minEdgeHits = 2
        if (topHits < minEdgeHits || bottomHits < minEdgeHits || leftHits < minEdgeHits || rightHits < minEdgeHits) {
            return null
        }

        val c = localBox.center
        val cs = cos(turnRad)
        val sn = sin(turnRad)
        val pageCx = c.x * cs - c.y * sn
        val pageCy = c.x * sn + c.y * cs
        val aspect = shortSide / max(localBox.w, localBox.h)
        val finalW = if (aspect >= squareAspectMin) (localBox.w + localBox.h) / 2.0 else localBox.w
        val finalH = if (aspect >= squareAspectMin) finalW else localBox.h

        if (abs(turnRad) <= axisSnapRad) {
            return RecognizedShape(
                ShapeKind.RECTANGLE,
                Pt(pageCx - finalW / 2.0, pageCy - finalH / 2.0),
                Pt(pageCx + finalW / 2.0, pageCy + finalH / 2.0),
            )
        }
        // Clearly tilted rectangle -> keep as crisp 4-vertex rotated rectangle polygon
        val hw = finalW / 2.0
        val hh = finalH / 2.0
        val corners = listOf(Pt(-hw, -hh), Pt(hw, -hh), Pt(hw, hh), Pt(-hw, hh)).map { p ->
            Pt(pageCx + p.x * cs - p.y * sn, pageCy + p.x * sn + p.y * cs)
        }
        val box = Rect.bounding(corners)
        return RecognizedShape(ShapeKind.POLYGON, box.topLeft, Pt(box.right, box.bottom), vertices = corners)
    }

    /** Square up a near-square upright rectangle (`aspect >= 0.88`) about its centre. */
    fun maybeSquareRect(box: Rect, squareAspectMin: Double = 0.88): Rect {
        val longAxis = max(box.w, box.h)
        val shortAxis = min(box.w, box.h)
        if (longAxis < 1e-6 || shortAxis / longAxis < squareAspectMin) return box
        val side = (box.w + box.h) / 2.0
        return Rect(box.centerX - side / 2.0, box.centerY - side / 2.0, side, side)
    }

    // --- internal math utilities ---

    private fun countAlternatingExtrema(v: DoubleArray, minProminence: Double): Int {
        var count = 0
        var lastKind = 0 // +1 peak, -1 trough
        var lastVal = v[0]
        var extremeVal = v[0]
        for (i in 1 until v.size) {
            val cur = v[i]
            when (lastKind) {
                0 -> {
                    if (cur > lastVal + minProminence) {
                        lastKind = 1
                        extremeVal = cur
                    } else if (cur < lastVal - minProminence) {
                        lastKind = -1
                        extremeVal = cur
                    }
                }
                1 -> {
                    if (cur > extremeVal) {
                        extremeVal = cur
                    } else if (cur < extremeVal - minProminence) {
                        count++
                        lastKind = -1
                        extremeVal = cur
                    }
                }
                -1 -> {
                    if (cur < extremeVal) {
                        extremeVal = cur
                    } else if (cur > extremeVal + minProminence) {
                        count++
                        lastKind = 1
                        extremeVal = cur
                    }
                }
            }
        }
        if (lastKind != 0) count++
        return count
    }

    private fun snapAngleMultiple(angle: Double, step: Double, tol: Double): Double {
        val nearest = round(angle / step) * step
        return if (abs(angle - nearest) <= tol) nearest else angle
    }

    private fun snapQuarterCycle(cycles: Double, tol: Double): Double {
        val nearest = round(cycles * 4.0) / 4.0
        return if (abs(cycles - nearest) <= tol && nearest >= WAVE_MIN_CYCLES) nearest else cycles
    }

    private fun rmsWave(ts: DoubleArray, vs: DoubleArray, y0: Double, amp: Double, omega: Double, phi: Double): Double {
        var errSq = 0.0
        for (i in ts.indices) {
            val d = vs[i] - (y0 + amp * sin(omega * ts[i] + phi))
            errSq += d * d
        }
        return sqrt(errSq / ts.size)
    }

    private fun toBox(p: Pt, box: Rect): Double {
        val dx = abs(p.x - box.centerX) - box.w / 2.0
        val dy = abs(p.y - box.centerY) - box.h / 2.0
        return if (dx <= 0.0 && dy <= 0.0) max(dx, dy) else hypot(max(dx, 0.0), max(dy, 0.0))
    }

    private fun toOval(p: Pt, box: Rect): Double {
        val rx = (box.w / 2.0).coerceAtLeast(1e-6)
        val ry = (box.h / 2.0).coerceAtLeast(1e-6)
        val x = p.x - box.centerX
        val y = p.y - box.centerY
        val grad = 2.0 * hypot(x / (rx * rx), y / (ry * ry))
        return if (grad > 1e-12) (x * x / (rx * rx) + y * y / (ry * ry) - 1.0) / grad else min(rx, ry)
    }

    private inline fun rmsDist(points: List<Pt>, dist: (Pt) -> Double): Double {
        var sumSq = 0.0
        for (p in points) {
            val d = dist(p)
            sumSq += d * d
        }
        return sqrt(sumSq / points.size)
    }

    private fun pathLength(points: List<Pt>): Double {
        var len = 0.0
        for (i in 1 until points.size) len += points[i - 1].distanceTo(points[i])
        return len
    }

    /** Cramer's-rule / Gaussian-elimination solver for a 3×3 linear system A x = b. */
    private fun solve3x3(
        a00: Double, a01: Double, a02: Double, b0: Double,
        a10: Double, a11: Double, a12: Double, b1: Double,
        a20: Double, a21: Double, a22: Double, b2: Double,
    ): DoubleArray? {
        val m = arrayOf(
            doubleArrayOf(a00, a01, a02, b0),
            doubleArrayOf(a10, a11, a12, b1),
            doubleArrayOf(a20, a21, a22, b2),
        )
        for (col in 0 until 3) {
            var pivot = col
            for (r in col + 1 until 3) {
                if (abs(m[r][col]) > abs(m[pivot][col])) pivot = r
            }
            if (abs(m[pivot][col]) < 1e-12) return null
            if (pivot != col) {
                val tmp = m[col]
                m[col] = m[pivot]
                m[pivot] = tmp
            }
            val div = m[col][col]
            for (c in col..3) m[col][c] /= div
            for (r in 0 until 3) {
                if (r == col) continue
                val f = m[r][col]
                for (c in col..3) m[r][c] -= f * m[col][c]
            }
        }
        return doubleArrayOf(m[0][3], m[1][3], m[2][3])
    }
}
