package com.xnotes.custom.floating

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.min

/**
 * Pixel bounds of the floating document window relative to the workspace container's top-left.
 */
data class FloatingWindowRect(
    val xPx: Float,
    val yPx: Float,
    val widthPx: Float,
    val heightPx: Float,
) {
    val rightPx: Float get() = xPx + widthPx
    val bottomPx: Float get() = yPx + heightPx
}

/**
 * Edges and corners supported for interactive floating-window resizing.
 */
enum class ResizeEdge {
    RIGHT,
    LEFT,
    BOTTOM,
    BOTTOM_RIGHT,
    BOTTOM_LEFT,
    TOP_RIGHT,
    TOP_LEFT,
}

/** Default minimum width (dp) for the floating document card. */
const val FLOATING_MIN_WIDTH_DP = 240f

/** Default minimum height (dp) for the floating document card. */
const val FLOATING_MIN_HEIGHT_DP = 220f

/** Minimum horizontal & top-header strip (dp) kept visible on screen so the window is always reachable. */
const val FLOATING_HEADER_KEEP_VISIBLE_DP = 72f

/** Maximum fraction of viewport width/height a non-fullscreen floating card may occupy. */
const val FLOATING_MAX_VIEWPORT_FRACTION = 0.95f

fun floatingMinWidthPx(density: Float = 1f): Float =
    FLOATING_MIN_WIDTH_DP * density.coerceAtLeast(0.5f)

fun floatingMinHeightPx(density: Float = 1f): Float =
    FLOATING_MIN_HEIGHT_DP * density.coerceAtLeast(0.5f)

fun floatingHeaderKeepVisiblePx(density: Float = 1f): Float =
    FLOATING_HEADER_KEEP_VISIBLE_DP * density.coerceAtLeast(0.5f)

/**
 * Computes a sensible initial floating card rect for the given viewport:
 * - Landscape (`viewportW >= viewportH`): ~44% width × 55% height, positioned near top-right with margin.
 * - Portrait (`viewportW < viewportH`): ~78% width × 46% height, positioned near top-right with margin.
 */
fun defaultRect(
    viewportW: Float,
    viewportH: Float,
    density: Float = 1f,
): FloatingWindowRect {
    val d = if (density.isFinite() && density > 0f) density else 1f
    val minW = floatingMinWidthPx(d)
    val minH = floatingMinHeightPx(d)
    val keepVisible = floatingHeaderKeepVisiblePx(d)

    if (!viewportW.isFinite() || !viewportH.isFinite() || viewportW <= 0f || viewportH <= 0f) {
        return FloatingWindowRect(
            xPx = 16f * d,
            yPx = 56f * d,
            widthPx = 360f * d,
            heightPx = 420f * d,
        )
    }

    val isLandscape = viewportW >= viewportH
    val targetW = viewportW * if (isLandscape) 0.44f else 0.78f
    val targetH = viewportH * if (isLandscape) 0.55f else 0.46f
    val maxW = (viewportW * FLOATING_MAX_VIEWPORT_FRACTION).coerceAtLeast(1f)
    val maxH = (viewportH * FLOATING_MAX_VIEWPORT_FRACTION).coerceAtLeast(1f)
    val w = targetW.coerceIn(minW.coerceAtMost(maxW), maxW)
    val h = targetH.coerceIn(minH.coerceAtMost(maxH), maxH)

    val margin = 16f * d
    val maxTopMargin = ((viewportH - h) * 0.25f).coerceAtLeast(margin)
    val topMargin = min(56f * d, maxTopMargin)
    val x = (viewportW - w - margin).coerceAtLeast(margin.coerceAtMost((viewportW - w).coerceAtLeast(0f)))
    val y = topMargin

    return clampRect(
        rect = FloatingWindowRect(xPx = x, yPx = y, widthPx = w, heightPx = h),
        viewportW = viewportW,
        viewportH = viewportH,
        minW = minW,
        minH = minH,
        headerKeepVisiblePx = keepVisible,
    )
}

/**
 * Clamps [rect] so its dimensions stay within `[minW..viewportW*0.95f]` × `[minH..viewportH*0.95f]`
 * and the top drag header remains reachable on screen (`y >= 0`, bottom header strip visible,
 * and at least [headerKeepVisiblePx] overlapping horizontally inside the viewport).
 */
fun clampRect(
    rect: FloatingWindowRect,
    viewportW: Float,
    viewportH: Float,
    minW: Float,
    minH: Float,
    headerKeepVisiblePx: Float,
): FloatingWindowRect {
    val safeX = if (rect.xPx.isFinite()) rect.xPx else 0f
    val safeY = if (rect.yPx.isFinite()) rect.yPx else 0f
    val safeW = if (rect.widthPx.isFinite()) rect.widthPx else minW
    val safeH = if (rect.heightPx.isFinite()) rect.heightPx else minH

    if (!viewportW.isFinite() || !viewportH.isFinite() || viewportW <= 0f || viewportH <= 0f) {
        return FloatingWindowRect(
            xPx = safeX.coerceAtLeast(0f),
            yPx = safeY.coerceAtLeast(0f),
            widthPx = safeW.coerceAtLeast(minW.coerceAtLeast(1f)),
            heightPx = safeH.coerceAtLeast(minH.coerceAtLeast(1f)),
        )
    }

    val maxW = (viewportW * FLOATING_MAX_VIEWPORT_FRACTION).coerceAtLeast(1f)
    val maxH = (viewportH * FLOATING_MAX_VIEWPORT_FRACTION).coerceAtLeast(1f)
    val effectiveMinW = (if (minW.isFinite()) minW else 1f).coerceIn(1f, maxW)
    val effectiveMinH = (if (minH.isFinite()) minH else 1f).coerceIn(1f, maxH)

    val w = safeW.coerceIn(effectiveMinW, maxW)
    val h = safeH.coerceIn(effectiveMinH, maxH)

    val rawKeep = if (headerKeepVisiblePx.isFinite() && headerKeepVisiblePx > 0f) headerKeepVisiblePx else 1f
    val keepX = rawKeep.coerceIn(1f, min(w, viewportW))
    val keepY = rawKeep.coerceIn(1f, min(h, viewportH))

    val minX = -(w - keepX)
    val maxX = viewportW - keepX
    val x = safeX.coerceIn(min(minX, maxX), maxOf(minX, maxX))

    val minY = 0f
    val maxY = (viewportH - keepY).coerceAtLeast(0f)
    val y = safeY.coerceIn(minY, maxY)

    return FloatingWindowRect(xPx = x, yPx = y, widthPx = w, heightPx = h)
}

/**
 * Applies a drag delta `([dx], [dy])` to [edge] of [rect] while keeping the opposite edge/corner
 * cleanly anchored even when hitting min/max size limits, then clamps within viewport bounds.
 */
fun resizeRect(
    rect: FloatingWindowRect,
    edge: ResizeEdge,
    dx: Float,
    dy: Float,
    viewportW: Float,
    viewportH: Float,
    minW: Float,
    minH: Float,
    headerKeepVisiblePx: Float = FLOATING_HEADER_KEEP_VISIBLE_DP,
): FloatingWindowRect {
    val safeDx = if (dx.isFinite()) dx else 0f
    val safeDy = if (dy.isFinite()) dy else 0f

    if (!viewportW.isFinite() || !viewportH.isFinite() || viewportW <= 0f || viewportH <= 0f) {
        return clampRect(rect, viewportW, viewportH, minW, minH, headerKeepVisiblePx)
    }

    val maxW = (viewportW * FLOATING_MAX_VIEWPORT_FRACTION).coerceAtLeast(1f)
    val maxH = (viewportH * FLOATING_MAX_VIEWPORT_FRACTION).coerceAtLeast(1f)
    val effectiveMinW = (if (minW.isFinite()) minW else 1f).coerceIn(1f, maxW)
    val effectiveMinH = (if (minH.isFinite()) minH else 1f).coerceIn(1f, maxH)

    val cur = clampRect(rect, viewportW, viewportH, effectiveMinW, effectiveMinH, headerKeepVisiblePx)

    var newX = cur.xPx
    var newY = cur.yPx
    var newW = cur.widthPx
    var newH = cur.heightPx

    when (edge) {
        ResizeEdge.RIGHT, ResizeEdge.BOTTOM_RIGHT, ResizeEdge.TOP_RIGHT -> {
            newW = (cur.widthPx + safeDx).coerceIn(effectiveMinW, maxW)
        }
        ResizeEdge.LEFT, ResizeEdge.BOTTOM_LEFT, ResizeEdge.TOP_LEFT -> {
            val anchorRight = cur.xPx + cur.widthPx
            newW = (cur.widthPx - safeDx).coerceIn(effectiveMinW, maxW)
            newX = anchorRight - newW
        }
        ResizeEdge.BOTTOM -> Unit
    }

    when (edge) {
        ResizeEdge.BOTTOM, ResizeEdge.BOTTOM_RIGHT, ResizeEdge.BOTTOM_LEFT -> {
            newH = (cur.heightPx + safeDy).coerceIn(effectiveMinH, maxH)
        }
        ResizeEdge.TOP_LEFT, ResizeEdge.TOP_RIGHT -> {
            val anchorBottom = cur.yPx + cur.heightPx
            val proposedY = (cur.yPx + safeDy).coerceAtLeast(0f)
            val desiredH = anchorBottom - proposedY
            newH = desiredH.coerceIn(effectiveMinH, maxH)
            newY = (anchorBottom - newH).coerceAtLeast(0f)
        }
        ResizeEdge.LEFT, ResizeEdge.RIGHT -> Unit
    }

    return clampRect(
        rect = FloatingWindowRect(xPx = newX, yPx = newY, widthPx = newW, heightPx = newH),
        viewportW = viewportW,
        viewportH = viewportH,
        minW = effectiveMinW,
        minH = effectiveMinH,
        headerKeepVisiblePx = headerKeepVisiblePx,
    )
}

/**
 * Clamps a minimized floating pill's top-left position so the entire pill stays inside the viewport.
 */
fun clampPillPosition(
    xPx: Float,
    yPx: Float,
    pillW: Float,
    pillH: Float,
    viewportW: Float,
    viewportH: Float,
    marginPx: Float = 8f,
): Pair<Float, Float> {
    if (!viewportW.isFinite() || !viewportH.isFinite() || viewportW <= 0f || viewportH <= 0f) {
        return (if (xPx.isFinite()) xPx else 0f).coerceAtLeast(0f) to (if (yPx.isFinite()) yPx else 0f).coerceAtLeast(0f)
    }
    val safeX = if (xPx.isFinite()) xPx else marginPx
    val safeY = if (yPx.isFinite()) yPx else marginPx
    val maxX = (viewportW - pillW - marginPx).coerceAtLeast(0f)
    val maxY = (viewportH - pillH - marginPx).coerceAtLeast(0f)
    val minX = marginPx.coerceAtMost(maxX)
    val minY = marginPx.coerceAtMost(maxY)
    return safeX.coerceIn(minX, maxX) to safeY.coerceIn(minY, maxY)
}

/**
 * Compose-observable state holder for the in-app Floating Document Window and its tool-free
 * Full-Screen viewing mode.
 *
 * Preserves the user's exact floating [rect] across entering/exiting fullscreen and minimizing/restoring.
 */
class FloatingWindowController(
    initialRect: FloatingWindowRect = FloatingWindowRect(0f, 0f, 360f, 420f),
) {
    var isOpen: Boolean by mutableStateOf(false)
        private set

    var uri: String? by mutableStateOf(null)
        private set

    var title: String by mutableStateOf("")
        private set

    var isFullscreen: Boolean by mutableStateOf(false)
        @JvmName("setFullscreenState")
        private set

    var isMinimized: Boolean by mutableStateOf(false)
        @JvmName("setMinimizedState")
        private set

    var rect: FloatingWindowRect by mutableStateOf(initialRect)
        private set

    /** True once [rect] has been placed/sized against a real viewport or moved/resized by the user. */
    var hasInitializedRect: Boolean by mutableStateOf(false)
        private set

    /** Independent position for the collapsed minimized pill so moving the pill never alters [rect]. */
    var pillXPx: Float by mutableStateOf(initialRect.xPx)
        private set

    var pillYPx: Float by mutableStateOf(initialRect.yPx)
        private set

    var hasPillPosition: Boolean by mutableStateOf(false)
        private set

    var pageIndex: Int by mutableIntStateOf(0)
        private set

    var pageCount: Int by mutableIntStateOf(0)
        private set

    var zoomPercent: Int by mutableIntStateOf(100)
        private set

    var isLoading: Boolean by mutableStateOf(false)
        private set

    var errorMessage: String? by mutableStateOf(null)
        private set

    var session: FloatingDocumentSession? by mutableStateOf(null)
        private set

    /** Monotonic token guarding against stale async load completions after close or document switch. */
    var loadGeneration: Int by mutableIntStateOf(0)
        private set

    /**
     * Opens [uri] in the floating window (or restores it from minimized if the same [uri] is
     * already loaded without error). Resets fullscreen/minimized flags and triggers async load.
     */
    fun open(uri: String, title: String) {
        val cleanTitle = title.trim()
        if (isOpen && this.uri == uri && errorMessage == null && (session != null || isLoading)) {
            if (cleanTitle.isNotEmpty()) this.title = cleanTitle
            isMinimized = false
            return
        }
        closeCurrentSession()
        loadGeneration++
        this.uri = uri
        this.title = cleanTitle
        this.isOpen = true
        this.isFullscreen = false
        this.isMinimized = false
        this.isLoading = true
        this.errorMessage = null
        this.pageIndex = 0
        this.pageCount = 0
        this.zoomPercent = 100
    }

    /** Retries loading the currently targeted floating document after a failure. */
    fun retry() {
        if (!isOpen || uri == null) return
        closeCurrentSession()
        loadGeneration++
        isLoading = true
        errorMessage = null
        pageIndex = 0
        pageCount = 0
    }

    /**
     * Attaches a freshly loaded [FloatingDocumentSession] if [generation] still matches the
     * active request. If stale or closed, immediately closes [loaded] to prevent leaks.
     */
    fun attachSession(generation: Int, loaded: FloatingDocumentSession): Boolean {
        if (!isOpen || generation != loadGeneration) {
            runCatching { loaded.close() }
            return false
        }
        closeCurrentSession()
        session = loaded
        if (title.isBlank() && loaded.title.isNotBlank()) {
            title = loaded.title
        }
        isLoading = false
        errorMessage = null
        pageCount = loaded.pageCount
        pageIndex = 0
        return true
    }

    /** Records a load error for [generation] if still current. */
    fun failLoad(generation: Int, message: String) {
        if (!isOpen || generation != loadGeneration) return
        closeCurrentSession()
        isLoading = false
        errorMessage = message
    }

    /** Closes the floating window, cancels any in-flight load, and disposes the active session. */
    fun close() {
        loadGeneration++
        closeCurrentSession()
        isOpen = false
        uri = null
        title = ""
        isFullscreen = false
        isMinimized = false
        isLoading = false
        errorMessage = null
        pageIndex = 0
        pageCount = 0
        zoomPercent = 100
        hasPillPosition = false
    }

    /** Toggles tool-free fullscreen mode while preserving the exact floating [rect]. */
    fun toggleFullscreen() {
        setFullscreen(!isFullscreen)
    }

    /** Enters or exits tool-free fullscreen mode while preserving the exact floating [rect]. */
    fun setFullscreen(fullscreen: Boolean) {
        if (!isOpen) {
            isFullscreen = false
            return
        }
        val target = fullscreen
        if (target == isFullscreen && (!target || !isMinimized)) return
        // Capture current viewport content anchor before the Popup swaps between card and fullscreen.
        (session as? FloatingDocumentSession.Paged)?.prepareViewportTransition()
        if (target) {
            isMinimized = false
            isFullscreen = true
        } else {
            isFullscreen = false
        }
    }

    /** Collapses to a compact draggable pill or restores the floating window, preserving [rect]. */
    fun toggleMinimized() {
        setMinimized(!isMinimized)
    }

    /** Sets minimized state while preserving the exact floating [rect]. */
    fun setMinimized(minimized: Boolean) {
        if (!isOpen) {
            isMinimized = false
            return
        }
        if (minimized) {
            if (isFullscreen) {
                (session as? FloatingDocumentSession.Paged)?.prepareViewportTransition()
            }
            isFullscreen = false
            if (!hasPillPosition) {
                pillXPx = rect.xPx
                pillYPx = rect.yPx
                hasPillPosition = true
            }
            isMinimized = true
        } else {
            isMinimized = false
        }
    }

    /**
     * Initializes [rect] from [defaultRect] on the first known viewport size, or re-clamps the
     * existing [rect] when the viewport changes (e.g. rotation or multi-window resize).
     */
    fun ensureRectForViewport(viewportW: Float, viewportH: Float, density: Float = 1f) {
        if (!viewportW.isFinite() || !viewportH.isFinite() || viewportW <= 0f || viewportH <= 0f) return
        if (!hasInitializedRect) {
            rect = defaultRect(viewportW, viewportH, density)
            hasInitializedRect = true
        } else {
            rect = clampRect(
                rect = rect,
                viewportW = viewportW,
                viewportH = viewportH,
                minW = floatingMinWidthPx(density),
                minH = floatingMinHeightPx(density),
                headerKeepVisiblePx = floatingHeaderKeepVisiblePx(density),
            )
        }
    }

    /** Translates the floating window by `([dx], [dy])`, clamped to keep the header reachable. */
    fun moveBy(
        dx: Float,
        dy: Float,
        viewportW: Float,
        viewportH: Float,
        density: Float = 1f,
    ) = moveFrom(rect, dx, dy, viewportW, viewportH, density)

    /**
     * Translates the floating window from a gesture-start [startRect] snapshot by total delta
     * `([totalDx], [totalDy])` in physical screen pixels, preventing incremental drift or feedback.
     */
    fun moveFrom(
        startRect: FloatingWindowRect,
        totalDx: Float,
        totalDy: Float,
        viewportW: Float,
        viewportH: Float,
        density: Float = 1f,
    ) {
        val safeDx = if (totalDx.isFinite()) totalDx else 0f
        val safeDy = if (totalDy.isFinite()) totalDy else 0f
        hasInitializedRect = true
        rect = clampRect(
            rect = startRect.copy(xPx = startRect.xPx + safeDx, yPx = startRect.yPx + safeDy),
            viewportW = viewportW,
            viewportH = viewportH,
            minW = floatingMinWidthPx(density),
            minH = floatingMinHeightPx(density),
            headerKeepVisiblePx = floatingHeaderKeepVisiblePx(density),
        )
    }

    /** Resizes the floating window from [edge] by `([dx], [dy])`, honoring min/max bounds. */
    fun resizeBy(
        edge: ResizeEdge,
        dx: Float,
        dy: Float,
        viewportW: Float,
        viewportH: Float,
        density: Float = 1f,
    ) = resizeFrom(rect, edge, dx, dy, viewportW, viewportH, density)

    /**
     * Resizes the floating window from a gesture-start [startRect] snapshot along [edge] by total
     * delta `([totalDx], [totalDy])` in physical screen pixels, preventing runaway feedback loops.
     */
    fun resizeFrom(
        startRect: FloatingWindowRect,
        edge: ResizeEdge,
        totalDx: Float,
        totalDy: Float,
        viewportW: Float,
        viewportH: Float,
        density: Float = 1f,
    ) {
        hasInitializedRect = true
        rect = resizeRect(
            rect = startRect,
            edge = edge,
            dx = totalDx,
            dy = totalDy,
            viewportW = viewportW,
            viewportH = viewportH,
            minW = floatingMinWidthPx(density),
            minH = floatingMinHeightPx(density),
            headerKeepVisiblePx = floatingHeaderKeepVisiblePx(density),
        )
    }

    /** Moves the minimized pill independently without modifying the saved floating [rect]. */
    fun movePillBy(
        dx: Float,
        dy: Float,
        pillW: Float,
        pillH: Float,
        viewportW: Float,
        viewportH: Float,
    ) {
        val baseX = if (hasPillPosition) pillXPx else rect.xPx
        val baseY = if (hasPillPosition) pillYPx else rect.yPx
        movePillFrom(baseX, baseY, dx, dy, pillW, pillH, viewportW, viewportH)
    }

    /** Moves the minimized pill from a gesture-start `([startX], [startY])` by total screen delta. */
    fun movePillFrom(
        startX: Float,
        startY: Float,
        totalDx: Float,
        totalDy: Float,
        pillW: Float,
        pillH: Float,
        viewportW: Float,
        viewportH: Float,
    ) {
        val safeDx = if (totalDx.isFinite()) totalDx else 0f
        val safeDy = if (totalDy.isFinite()) totalDy else 0f
        val (nx, ny) = clampPillPosition(
            xPx = startX + safeDx,
            yPx = startY + safeDy,
            pillW = pillW,
            pillH = pillH,
            viewportW = viewportW,
            viewportH = viewportH,
        )
        pillXPx = nx
        pillYPx = ny
        hasPillPosition = true
    }

    /** Updates live viewer telemetry (0-based [pageIndex], total [pageCount], and [zoomPercent]). */
    fun updateViewTelemetry(pageIndex: Int, pageCount: Int, zoomPercent: Int = this.zoomPercent) {
        this.pageCount = pageCount.coerceAtLeast(0)
        this.pageIndex = if (this.pageCount > 0) pageIndex.coerceIn(0, this.pageCount - 1) else 0
        this.zoomPercent = zoomPercent.coerceIn(1, 9999)
    }

    private fun closeCurrentSession() {
        val prev = session
        session = null
        if (prev != null) {
            runCatching { prev.close() }
        }
    }
}
