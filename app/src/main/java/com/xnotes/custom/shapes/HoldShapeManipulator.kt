package com.xnotes.custom.shapes

import com.xnotes.canvas.HandleId
import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Obb
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.GeometrySnapshot
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.shapes.FreePath
import com.xnotes.core.shapes.ShapeKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure-JVM geometry engine for Notewise-style continuous Hold-to-Draw manipulation (keep pen down
 * after shape snap to resize & rotate every shape) AND matching corner resize+rotate for images,
 * with magnetic 45°-interval snapping (0°, 45°, 90°, 135°, 180°, 225°, 270°, 315°).
 */
object HoldShapeManipulator {

    const val SNAP_STEP_DEG = 45.0
    const val SNAP_ENTER_DEG = 5.5
    const val SNAP_EXIT_DEG = 8.0

    const val MIN_LINE_LENGTH = 12.0
    const val MIN_SCALE = 0.08
    const val MIN_RADIUS = 10.0
    const val MIN_OPEN_SPAN = 18.0

    private val SNAP_STEP_RAD = Math.toRadians(SNAP_STEP_DEG)
    private val SNAP_ENTER_RAD = Math.toRadians(SNAP_ENTER_DEG)
    private val SNAP_EXIT_RAD = Math.toRadians(SNAP_EXIT_DEG)

    /** Result of snapping an angle to 45° magnetic detents. */
    data class SnapResult(
        val angleRad: Double,
        val displayDeg: Int,
        val isSnapped: Boolean,
        val justSnapped: Boolean,
    )

    /**
     * Stateful 45° magnetic angle snapper with enter/exit hysteresis so angles catch gently
     * at ±5.5° ("pause slightly" on 0°, 45°, 90°, 135°, 180°, ...) and release smoothly past ±8.0°.
     */
    class AngleSnapper(
        initialAngleRad: Double,
        private val stepRad: Double = SNAP_STEP_RAD,
        private val enterRad: Double = SNAP_ENTER_RAD,
        private val exitRad: Double = SNAP_EXIT_RAD,
    ) {
        private var lockedStep: Int? = nearestStepWithin(initialAngleRad, enterRad)

        val isSnapped: Boolean get() = lockedStep != null

        fun snap(rawAngleRad: Double): SnapResult {
            val prevLocked = lockedStep
            val cur = lockedStep
            if (cur != null) {
                val target = cur * stepRad
                if (abs(angularDiff(rawAngleRad, target)) <= exitRad) {
                    return SnapResult(
                        angleRad = target,
                        displayDeg = displayDegrees(target),
                        isSnapped = true,
                        justSnapped = false,
                    )
                }
                lockedStep = null
            }

            val hit = nearestStepWithin(rawAngleRad, enterRad)
            if (hit != null) {
                lockedStep = hit
                val target = hit * stepRad
                return SnapResult(
                    angleRad = target,
                    displayDeg = displayDegrees(target),
                    isSnapped = true,
                    justSnapped = prevLocked != hit,
                )
            }

            return SnapResult(
                angleRad = rawAngleRad,
                displayDeg = displayDegrees(rawAngleRad),
                isSnapped = false,
                justSnapped = false,
            )
        }

        private fun nearestStepWithin(angleRad: Double, tolRad: Double): Int? {
            val step = round(angleRad / stepRad).toInt()
            val target = step * stepRad
            return if (abs(angularDiff(angleRad, target)) <= tolRad) step else null
        }
    }

    /** Normalized angle in `(-PI, PI]`. */
    fun normalizeRad(rad: Double): Double {
        var a = rad % (2.0 * PI)
        if (a > PI) a -= 2.0 * PI
        if (a <= -PI) a += 2.0 * PI
        return a
    }

    /** Shortest signed angular difference `a - b` in `(-PI, PI]`. */
    fun angularDiff(a: Double, b: Double): Double = normalizeRad(a - b)

    /** Clean non-negative readout in `0..359` degrees (`0°`, `45°`, `90°`, ..., `315°`). */
    fun displayDegrees(rad: Double): Int {
        var deg = Math.toDegrees(rad).roundToInt() % 360
        if (deg < 0) deg += 360
        return deg
    }

    /** Result of one live update frame while dragging a held shape. */
    data class HoldUpdate(
        val pivot: Pt,
        val handle: Pt,
        val displayDeg: Int,
        val isSnapped: Boolean,
        val justSnapped: Boolean,
        val transform: Affine?,
    )

    /** Kind of interactive drag anchor chosen for a recognized shape. */
    enum class AnchorMode {
        /** Line / Arrow: fixed far endpoint, active moving endpoint tracks pen with 45° snap. */
        ENDPOINT,
        /** Box / Polygon / Triangle: opposite corner (or opposite edge mid) anchored; grabbed corner scales + rotates. */
        CORNER,
        /** Circle / Ellipse / Capsule / smooth closed shape: center anchored; perimeter point scales + rotates. */
        CENTER_RADIAL,
        /** Open curve / parabola / sine wave / polyline: fixed far end; near end scales + rotates chord with 45° snap. */
        OPEN_CHORD,
    }

    /**
     * Live manipulation session active while the user keeps holding the pen down after a
     * hold-to-draw shape snaps. Always transforms from [initialSnapshot] so dragging never
     * accumulates floating-point drift.
     */
    class HoldSession private constructor(
        val shape: ShapeItem,
        val anchorMode: AnchorMode,
        val pivot: Pt,
        val initialHandle: Pt,
        private val initialSnapshot: GeometrySnapshot,
        private val draggingEnd: Boolean,
        private val refRadius: Double,
        private val refAngle: Double,
        private val baseOrientation: Double,
        private val snapper: AngleSnapper,
    ) {
        var lastUpdate: HoldUpdate = HoldUpdate(
            pivot = pivot,
            handle = initialHandle,
            displayDeg = displayDegrees(baseOrientation),
            isSnapped = snapper.isSnapped,
            justSnapped = false,
            transform = null,
        )
            private set

        /** Update [shape] live in place for page-local (or canvas-content) pointer [pointer]. */
        fun update(pointer: Pt): HoldUpdate {
            val res = when (anchorMode) {
                AnchorMode.ENDPOINT -> updateEndpoint(pointer)
                AnchorMode.CORNER, AnchorMode.CENTER_RADIAL, AnchorMode.OPEN_CHORD -> updateSimilarity(pointer)
            }
            lastUpdate = res
            return res
        }

        private fun updateEndpoint(pointer: Pt): HoldUpdate {
            val dx = pointer.x - pivot.x
            val dy = pointer.y - pivot.y
            val len = max(hypot(dx, dy), MIN_LINE_LENGTH)
            val rawAngle = if (hypot(dx, dy) > 1e-6) atan2(dy, dx) else refAngle
            val snapped = snapper.snap(rawAngle)
            val ux = cos(snapped.angleRad).let { if (abs(it) < 1e-12) 0.0 else it }
            val uy = sin(snapped.angleRad).let { if (abs(it) < 1e-12) 0.0 else it }
            val moved = Pt(pivot.x + ux * len, pivot.y + uy * len)
            shape.restoreGeometry(initialSnapshot)
            if (draggingEnd) {
                shape.start = pivot
                shape.end = moved
            } else {
                shape.start = moved
                shape.end = pivot
            }
            return HoldUpdate(
                pivot = pivot,
                handle = moved,
                displayDeg = snapped.displayDeg,
                isSnapped = snapped.isSnapped,
                justSnapped = snapped.justSnapped,
                transform = null,
            )
        }

        private fun updateSimilarity(pointer: Pt): HoldUpdate {
            val dx = pointer.x - pivot.x
            val dy = pointer.y - pivot.y
            val dist = hypot(dx, dy)
            val scale = max(dist / refRadius, MIN_SCALE)
            val rawAngle = if (dist > 1e-6) atan2(dy, dx) else refAngle
            val rawDelta = angularDiff(rawAngle, refAngle)
            val snapped = snapper.snap(baseOrientation + rawDelta)
            val appliedDelta = snapped.angleRad - baseOrientation
            val transform = Affine.rotateAbout(pivot, appliedDelta)
                .compose(Affine.scaleAbout(pivot, scale, scale))
            shape.restoreGeometry(initialSnapshot)
            shape.applyTransform(transform)
            val handleNow = transform.apply(initialHandle)
            return HoldUpdate(
                pivot = pivot,
                handle = handleNow,
                displayDeg = snapped.displayDeg,
                isSnapped = snapped.isSnapped,
                justSnapped = snapped.justSnapped,
                transform = transform,
            )
        }

        companion object {
            /**
             * Create a live hold-manipulation session for [shape] immediately after recognition,
             * anchored according to [shape]'s geometry and the pen tip [penAtSnap] (in the shape's
             * own page/content coordinate space).
             */
            fun start(shape: ShapeItem, penAtSnap: Pt): HoldSession {
                val snap = shape.snapshotGeometry()

                // 1. Lines and arrows: anchor the opposite endpoint, drag the pen-tip endpoint.
                if (shape.shape.isEndpointShape) {
                    val dStart = penAtSnap.distanceTo(shape.start)
                    val dEnd = penAtSnap.distanceTo(shape.end)
                    val dragEnd = dEnd <= dStart
                    val pivot = if (dragEnd) shape.start else shape.end
                    val handle = if (dragEnd) shape.end else shape.start
                    val angle = atan2(handle.y - pivot.y, handle.x - pivot.x)
                    return HoldSession(
                        shape = shape,
                        anchorMode = AnchorMode.ENDPOINT,
                        pivot = pivot,
                        initialHandle = handle,
                        initialSnapshot = snap,
                        draggingEnd = dragEnd,
                        refRadius = max(pivot.distanceTo(handle), MIN_LINE_LENGTH),
                        refAngle = angle,
                        baseOrientation = angle,
                        snapper = AngleSnapper(angle),
                    )
                }

                // 2. Round / smooth closed shapes (circle, ellipse, capsule, ring, pie, arc, cloud, heart):
                //    anchor center, scale radially & rotate smoothly around center.
                if (isRadialClosedKind(shape.shape)) {
                    val center = shape.box.center
                    val dPen = penAtSnap.distanceTo(center)
                    val rx = max(shape.box.w / 2.0, MIN_RADIUS)
                    val handle = if (dPen >= MIN_RADIUS) {
                        penAtSnap
                    } else {
                        Pt(center.x + rx * cos(shape.rotation), center.y + rx * sin(shape.rotation))
                    }
                    val refDist = max(handle.distanceTo(center), MIN_RADIUS)
                    val refAng = atan2(handle.y - center.y, handle.x - center.x)
                    return HoldSession(
                        shape = shape,
                        anchorMode = AnchorMode.CENTER_RADIAL,
                        pivot = center,
                        initialHandle = handle,
                        initialSnapshot = snap,
                        draggingEnd = true,
                        refRadius = refDist,
                        refAngle = refAng,
                        baseOrientation = shape.rotation,
                        snapper = AngleSnapper(shape.rotation),
                    )
                }

                // 3. Open non-line shapes (parabola, sine/cosine wave, smooth curves, zig-zag polylines):
                //    anchor far endpoint so moving forward/back scales and up/down rotates the whole curve.
                if (shape.shape.isOpen) {
                    val endpoints = openEndpoints(shape)
                    if (endpoints != null && endpoints.first.distanceTo(endpoints.second) >= MIN_OPEN_SPAN) {
                        val (p0, p1) = endpoints
                        val dragEnd = penAtSnap.distanceTo(p1) <= penAtSnap.distanceTo(p0)
                        val pivot = if (dragEnd) p0 else p1
                        val handle = if (dragEnd) p1 else p0
                        val chordAngle = atan2(handle.y - pivot.y, handle.x - pivot.x)
                        val usePen = penAtSnap.distanceTo(pivot) >= MIN_RADIUS
                        val refPt = if (usePen) penAtSnap else handle
                        return HoldSession(
                            shape = shape,
                            anchorMode = AnchorMode.OPEN_CHORD,
                            pivot = pivot,
                            initialHandle = handle,
                            initialSnapshot = snap,
                            draggingEnd = dragEnd,
                            refRadius = max(refPt.distanceTo(pivot), MIN_RADIUS),
                            refAngle = atan2(refPt.y - pivot.y, refPt.x - pivot.x),
                            baseOrientation = chordAngle,
                            snapper = AngleSnapper(chordAngle),
                        )
                    }
                    // Near-closed open arch: scale & rotate smoothly about center.
                    val center = shape.box.center
                    val refPt = if (penAtSnap.distanceTo(center) >= MIN_RADIUS) {
                        penAtSnap
                    } else {
                        Pt(center.x + max(shape.box.w / 2.0, MIN_RADIUS), center.y)
                    }
                    return HoldSession(
                        shape = shape,
                        anchorMode = AnchorMode.CENTER_RADIAL,
                        pivot = center,
                        initialHandle = refPt,
                        initialSnapshot = snap,
                        draggingEnd = true,
                        refRadius = max(refPt.distanceTo(center), MIN_RADIUS),
                        refAngle = atan2(refPt.y - center.y, refPt.x - center.x),
                        baseOrientation = shape.rotation,
                        snapper = AngleSnapper(shape.rotation),
                    )
                }

                // 4. Closed corner shapes (rectangle, square, triangle, diamond, polygon, etc.):
                //    select the corner nearest to the pen tip and anchor the opposite corner (or opposite edge mid).
                val corners = closedCorners(shape)
                val grabIdx = corners.indices.minByOrNull { corners[it].distanceTo(penAtSnap) } ?: 0
                val grabCorner = corners[grabIdx]
                val candidatePivot = when (corners.size) {
                    4 -> corners[(grabIdx + 2) % 4]
                    3 -> {
                        val a = corners[(grabIdx + 1) % 3]
                        val b = corners[(grabIdx + 2) % 3]
                        Pt((a.x + b.x) / 2.0, (a.y + b.y) / 2.0)
                    }
                    else -> if (corners.size >= 6 && corners.size % 2 == 0) {
                        corners[(grabIdx + corners.size / 2) % corners.size]
                    } else {
                        shape.box.center
                    }
                }
                val pivot = if (candidatePivot.distanceTo(grabCorner) >= MIN_RADIUS) candidatePivot else shape.box.center
                // Measure radial & angular deltas from penAtSnap (when safely away from pivot) so
                // the very first motion event has zero jump even if penAtSnap stopped slightly off the corner.
                val refPt = if (penAtSnap.distanceTo(pivot) >= MIN_RADIUS) penAtSnap else grabCorner
                val refDist = max(refPt.distanceTo(pivot), MIN_RADIUS)
                val refAng = atan2(refPt.y - pivot.y, refPt.x - pivot.x)
                val baseOrient = shape.rotation
                return HoldSession(
                    shape = shape,
                    anchorMode = AnchorMode.CORNER,
                    pivot = pivot,
                    initialHandle = grabCorner,
                    initialSnapshot = snap,
                    draggingEnd = true,
                    refRadius = refDist,
                    refAngle = refAng,
                    baseOrientation = baseOrient,
                    snapper = AngleSnapper(baseOrient),
                )
            }

            private fun isRadialClosedKind(kind: ShapeKind): Boolean =
                kind == ShapeKind.CIRCLE ||
                    kind == ShapeKind.ELLIPSE ||
                    kind == ShapeKind.CAPSULE ||
                    kind == ShapeKind.RING ||
                    kind == ShapeKind.PIE ||
                    kind == ShapeKind.ARC ||
                    kind == ShapeKind.CLOUD ||
                    kind == ShapeKind.HEART

            private fun closedCorners(shape: ShapeItem): List<Pt> {
                if (shape.isFree) {
                    val verts = shape.vertices()?.let(::dedupeClosedVertices)
                    if (verts != null && verts.size >= 3) return verts
                }
                val geomCorners = shape.localGeometry().corners
                if (geomCorners.size in 3..12 && shape.shape != ShapeKind.RECTANGLE && shape.shape != ShapeKind.SQUARE) {
                    return geomCorners.map(shape::toPage)
                }
                val b = shape.box
                return listOf(
                    shape.toPage(Pt(b.left, b.top)),
                    shape.toPage(Pt(b.right, b.top)),
                    shape.toPage(Pt(b.right, b.bottom)),
                    shape.toPage(Pt(b.left, b.bottom)),
                )
            }

            private fun dedupeClosedVertices(pts: List<Pt>): List<Pt> {
                if (pts.size < 2) return pts
                val out = ArrayList<Pt>(pts.size)
                for (p in pts) {
                    if (out.isEmpty() || out.last().distanceTo(p) > 1e-3) out.add(p)
                }
                if (out.size > 1 && out.first().distanceTo(out.last()) <= 1e-3) out.removeAt(out.lastIndex)
                return out
            }

            private fun openEndpoints(shape: ShapeItem): Pair<Pt, Pt>? {
                val contours = shape.path?.takeIf { it.isNotEmpty() }
                if (contours != null) {
                    val placed = FreePath.place(contours, shape.box)
                    val first = placed.first().start
                    val last = placed.last().segments.lastOrNull()?.end ?: placed.last().start
                    return shape.toPage(first) to shape.toPage(last)
                }
                val verts = shape.vertices()
                if (verts != null && verts.size >= 2) return verts.first() to verts.last()
                return null
            }
        }
    }

    /** Result of a corner polar resize+rotate frame on a selected image (content space). */
    data class CornerTransformResult(
        val transform: Affine,
        val obb: Obb,
        val pivot: Pt,
        val handle: Pt,
        val displayDeg: Int,
        val isSnapped: Boolean,
        val justSnapped: Boolean,
    )

    /**
     * Polar corner resize + 45°-snapped rotation for a selected image (both push-text and overlay),
     * matching the exact Notewise hold-gesture interaction:
     * - Opposite corner stays anchored.
     * - Dragging back/forth along the diagonal resizes proportionally (stays dead-level inside the
     *   ±8° magnetic release zone when starting upright at 0°/90°/180°/270°).
     * - Swinging up/down rotates smoothly around the anchored corner with magnetic 45° snaps.
     */
    class CornerTransformSession(
        private val obb0: Obb,
        private val handle: HandleId,
        pointerStart: Pt,
        private val margin: Double = 0.0,
    ) {
        private val cornerLocal: Pt = cornerLocalOf(obb0, handle)
        private val pivotLocal: Pt = Pt(-cornerLocal.x, -cornerLocal.y)
        val pivot: Pt = obb0.localToWorld(pivotLocal)
        private val grabCorner: Pt = obb0.localToWorld(cornerLocal)
        private val refRadius: Double
        private val refAngle: Double
        private val snapper: AngleSnapper

        init {
            val effectiveStart = if (margin > 0.0) pullBackByMargin(obb0, handle, pointerStart, margin) else pointerStart
            val refPt = if (effectiveStart.distanceTo(pivot) >= MIN_RADIUS) effectiveStart else grabCorner
            refRadius = max(refPt.distanceTo(pivot), MIN_RADIUS)
            refAngle = atan2(refPt.y - pivot.y, refPt.x - pivot.x)
            snapper = AngleSnapper(obb0.angle)
        }

        fun update(pointer: Pt): CornerTransformResult {
            val pt = if (margin > 0.0) pullBackByMargin(obb0, handle, pointer, margin) else pointer
            val dx = pt.x - pivot.x
            val dy = pt.y - pivot.y
            val dist = hypot(dx, dy)
            val scale = max(dist / refRadius, MIN_SCALE)
            val rawAngle = if (dist > 1e-6) atan2(dy, dx) else refAngle
            val rawDelta = angularDiff(rawAngle, refAngle)
            val snapped = snapper.snap(obb0.angle + rawDelta)
            val appliedDelta = snapped.angleRad - obb0.angle
            val transform = Affine.rotateAbout(pivot, appliedDelta)
                .compose(Affine.scaleAbout(pivot, scale, scale))
            val newCenter = transform.apply(obb0.center)
            val newObb = Obb(newCenter, obb0.halfW * scale, obb0.halfH * scale, snapped.angleRad)
            val handleNow = transform.apply(grabCorner)
            return CornerTransformResult(
                transform = transform,
                obb = newObb,
                pivot = pivot,
                handle = handleNow,
                displayDeg = snapped.displayDeg,
                isSnapped = snapped.isSnapped,
                justSnapped = snapped.justSnapped,
            )
        }

        companion object {
            fun isCorner(handle: HandleId): Boolean =
                handle == HandleId.TL || handle == HandleId.TR || handle == HandleId.BL || handle == HandleId.BR

            private fun cornerLocalOf(obb: Obb, handle: HandleId): Pt = when (handle) {
                HandleId.TL -> Pt(-obb.halfW, -obb.halfH)
                HandleId.TR -> Pt(obb.halfW, -obb.halfH)
                HandleId.BL -> Pt(-obb.halfW, obb.halfH)
                else -> Pt(obb.halfW, obb.halfH)
            }

            private fun pullBackByMargin(obb: Obb, handle: HandleId, pointer: Pt, margin: Double): Pt {
                val local = obb.worldToLocal(pointer)
                val sx = if (handle == HandleId.TL || handle == HandleId.BL) -1.0 else 1.0
                val sy = if (handle == HandleId.TL || handle == HandleId.TR) -1.0 else 1.0
                return obb.localToWorld(Pt(local.x - sx * margin, local.y - sy * margin))
            }
        }
    }
}
