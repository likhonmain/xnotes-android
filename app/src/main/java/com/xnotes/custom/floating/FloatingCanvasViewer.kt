package com.xnotes.custom.floating

import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.xnotes.R
import com.xnotes.canvas.CanvasView
import com.xnotes.canvas.InteractionController
import com.xnotes.core.geometry.Pt
import com.xnotes.core.history.History
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Plain Skia interactive read-only document viewer for [FloatingDocumentSession].
 *
 * - For paged `.pdf` / `.xnote` sessions: hosts a plain [CanvasView] (`android.view.View` — ZERO
 *   `SurfaceView`, ZERO `GlWetPad`) driven by a read-only [InteractionController] with smooth pan,
 *   pinch-zoom, fling, double-tap zoom toggle, PDF internal link jumping, and live page reporting.
 * - For `.xcanvas` sessions: renders on a plain Compose [Canvas] via Skia `AndroidRenderer` with
 *   smooth `detectTransformGestures` pan/pinch-zoom and double-tap zoom/reset (zero `GLSurfaceView`
 *   hole-punching).
 * - Displays a clean loading spinner while opening and a retryable error card if loading fails.
 */
@Composable
fun FloatingCanvasViewer(
    session: FloatingDocumentSession?,
    isLoading: Boolean,
    errorMessage: String?,
    onViewTelemetry: (pageIndex: Int, pageCount: Int, zoomPercent: Int) -> Unit,
    onContentTap: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg.toComposeColor()),
        contentAlignment = Alignment.Center,
    ) {
        when {
            isLoading -> FloatingLoadingState()
            errorMessage != null -> FloatingErrorState(
                message = errorMessage,
                onRetry = onRetry,
            )
            session is FloatingDocumentSession.Paged -> PagedFloatingViewer(
                session = session,
                onViewTelemetry = onViewTelemetry,
                onContentTap = onContentTap,
            )
            session is FloatingDocumentSession.Infinite -> InfiniteFloatingViewer(
                session = session,
                onViewTelemetry = onViewTelemetry,
                onContentTap = onContentTap,
            )
        }
    }
}

@Composable
private fun FloatingLoadingState() {
    val palette = LocalPalette.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.padding(24.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(28.dp),
            strokeWidth = 2.5.dp,
            color = palette.accent.toComposeColor(),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.floating_loading),
            color = palette.textDim.toComposeColor(),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun FloatingErrorState(
    message: String,
    onRetry: () -> Unit,
) {
    val palette = LocalPalette.current
    val accent = palette.accent.toComposeColor()
    val cardShape = RoundedCornerShape(12.dp)
    val buttonShape = RoundedCornerShape(8.dp)

    Column(
        modifier = Modifier
            .padding(20.dp)
            .clip(cardShape)
            .background(palette.menuBg.toComposeColor())
            .border(1.dp, palette.border.toComposeColor(), cardShape)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = FloatingIcons.alertCircle,
            contentDescription = null,
            tint = palette.danger.toComposeColor(),
            modifier = Modifier.size(26.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = message.ifBlank { stringResource(R.string.floating_error_open) },
            color = palette.text.toComposeColor(),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .clip(buttonShape)
                .background(accent.copy(alpha = 0.16f))
                .border(1.dp, accent.copy(alpha = 0.55f), buttonShape)
                .clickable(onClick = onRetry)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.floating_error_retry),
                color = accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun PagedFloatingViewer(
    session: FloatingDocumentSession.Paged,
    onViewTelemetry: (pageIndex: Int, pageCount: Int, zoomPercent: Int) -> Unit,
    onContentTap: () -> Unit,
) {
    val context = LocalContext.current
    val latestTelemetryState = rememberUpdatedState(onViewTelemetry)
    val latestContentTapState = rememberUpdatedState(onContentTap)
    var sliderVisible by remember(session) { androidx.compose.runtime.mutableStateOf(false) }
    var sliderFraction by remember(session) { mutableFloatStateOf(0f) }
    var sliderPage by remember(session) { androidx.compose.runtime.mutableIntStateOf(1) }
    var sliderCount by remember(session) { androidx.compose.runtime.mutableIntStateOf(session.pageCount.coerceAtLeast(1)) }

    val holder = remember(session) {
        val canvasView = CanvasView(context).apply {
            // Never steal IME focus from the main editor when hosted inside a floating Popup.
            isFocusable = false
            isFocusableInTouchMode = false
            scrollbarEnabled = false
            state = session.state
        }

        var lastWarmedPdfKey = Int.MIN_VALUE
        var lastTelemetryPage = -1
        var lastTelemetryCount = -1
        var lastTelemetryZoom = -1

        val reportView: () -> Unit = {
            if (!session.isClosed) {
                val pageIdx = session.currentPageIndex()
                val total = session.pageCount
                val zoomPct = session.zoomPercent()
                val st = session.state
                sliderCount = total.coerceAtLeast(1)
                sliderPage = (pageIdx + 1).coerceIn(1, sliderCount)
                sliderVisible = com.xnotes.custom.ui.PageSliderMath.canScrub(
                    minScrollY = st.minScrollY(),
                    maxScrollY = st.maxScrollY(),
                    verticalScroll = st.verticalScroll,
                    pageCount = total,
                )
                sliderFraction = com.xnotes.custom.ui.PageSliderMath.scrollFraction(
                    scrollY = st.scrollY,
                    minScrollY = st.minScrollY(),
                    maxScrollY = st.maxScrollY(),
                    verticalScroll = st.verticalScroll,
                    pageIndex = pageIdx,
                    pageCount = total,
                )
                val pdfKey = session.document.pages.getOrNull(pageIdx)?.pdfKey
                if (pdfKey != null && pdfKey != lastWarmedPdfKey) {
                    lastWarmedPdfKey = pdfKey
                    session.pdfSource?.warmLinks(pdfKey)
                }
                session.scheduleSaveViewState()
                if (pageIdx != lastTelemetryPage || total != lastTelemetryCount || zoomPct != lastTelemetryZoom) {
                    lastTelemetryPage = pageIdx
                    lastTelemetryCount = total
                    lastTelemetryZoom = zoomPct
                    latestTelemetryState.value(pageIdx, total, zoomPct)
                }
            }
        }

        val controller = InteractionController(
            state = session.state,
            history = History(limit = 1),
            textMeasurer = session.textMeasurer,
            requestRender = { canvasView.requestRender() },
            onViewChanged = reportView,
        ).apply {
            readOnly = true
        }

        var linkHandledOnTap = false
        controller.onLinkTap = link@{ pageIndex, pageLocal ->
            val src = session.pdfSource ?: return@link false
            val page = session.document.pages.getOrNull(pageIndex) ?: return@link false
            val pdfKey = page.pdfKey ?: return@link false
            val scale = session.document.dpi / 72.0
            if (scale <= 0.0) return@link false
            val xPts = (pageLocal.x / scale).toFloat()
            val yPts = (pageLocal.y / scale).toFloat()
            val hit = src.linkAt(pdfKey, xPts, yPts) ?: return@link false
            val dest = hit.destPage ?: return@link false
            val targetIdx = session.document.pages.indexOfFirst { it.pdfPage == dest }
            if (targetIdx in session.document.pages.indices) {
                linkHandledOnTap = true
                session.jumpToPage(targetIdx)
                return@link true
            }
            false
        }

        var doubleTapConsumed = false
        val gestureDetector = GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (linkHandledOnTap) {
                        linkHandledOnTap = false
                        return true
                    }
                    latestContentTapState.value()
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (session.isClosed) return false
                    doubleTapConsumed = true
                    val st = session.state
                    val fitW = st.fitWidthZoom().takeIf { it > 0.0 } ?: 1.0
                    if (st.zoom > fitW * 1.25) {
                        st.fitWidth()
                    } else {
                        val target = (fitW * 2.0).coerceIn(st.minZoom, st.maxZoom)
                        st.setZoomAnchored(Pt(e.x.toDouble(), e.y.toDouble()), target)
                    }
                    // Abort any partial pan gesture started on the second tap's ACTION_DOWN.
                    val cancel = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                    controller.onTouch(cancel)
                    cancel.recycle()
                    canvasView.requestRender()
                    reportView()
                    return true
                }
            },
        )

        canvasView.input = { event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                doubleTapConsumed = false
                linkHandledOnTap = false
            }
            gestureDetector.onTouchEvent(event)
            if (doubleTapConsumed) {
                true
            } else {
                controller.onTouch(event)
            }
        }
        canvasView.afterLayout = reportView

        val requestRender: () -> Unit = { canvasView.requestRender() }
        PagedViewerHolder(canvasView, controller, requestRender, reportView)
    }

    DisposableEffect(session, holder) {
        // Re-bind CanvasState hooks to this window's freshly attached CanvasView so cacheExecutor,
        // mainHandler, and onCacheReady always belong to the live Popup window.
        holder.canvasView.state = session.state
        session.onRequestRender = holder.requestRender
        session.onViewUpdated = holder.reportView
        holder.reportView()
        onDispose {
            if (session.onViewUpdated === holder.reportView) {
                session.onViewUpdated = null
            }
            if (session.onRequestRender === holder.requestRender) {
                session.onRequestRender = null
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = {
                (holder.canvasView.parent as? ViewGroup)?.removeView(holder.canvasView)
                holder.canvasView
            },
            modifier = Modifier.fillMaxSize(),
            update = { view ->
                if (view.state !== session.state) {
                    view.state = session.state
                }
            },
        )
        com.xnotes.custom.ui.VerticalPageSlider(
            visible = sliderVisible,
            fraction = sliderFraction,
            currentPage = sliderPage,
            pageCount = sliderCount,
            onScrubStart = { holder.controller.haltFling() },
            onScrubFraction = { f ->
                if (!session.isClosed) {
                    val st = session.state
                    val total = session.pageCount
                    if (st.verticalScroll && st.maxScrollY() - st.minScrollY() > 1.0) {
                        st.scrollY = com.xnotes.custom.ui.PageSliderMath.scrollYForFraction(f, st.minScrollY(), st.maxScrollY())
                        st.clampScroll()
                    } else if (total > 1) {
                        val target = com.xnotes.custom.ui.PageSliderMath.pageIndexForFraction(f, total)
                        if (target != st.currentPageIndex()) st.goToPage(target)
                    }
                    holder.canvasView.requestRender()
                    holder.reportView()
                }
            },
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(top = 16.dp, bottom = 16.dp, end = 10.dp),
        )
    }
}

private class PagedViewerHolder(
    val canvasView: CanvasView,
    val controller: InteractionController,
    val requestRender: () -> Unit,
    val reportView: () -> Unit,
)

@Composable
private fun InfiniteFloatingViewer(
    session: FloatingDocumentSession.Infinite,
    onViewTelemetry: (pageIndex: Int, pageCount: Int, zoomPercent: Int) -> Unit,
    onContentTap: () -> Unit,
) {
    val latestTelemetry by rememberUpdatedState(onViewTelemetry)
    val latestContentTap by rememberUpdatedState(onContentTap)

    var scale by remember(session) { mutableFloatStateOf(session.cameraScale) }
    var offsetX by remember(session) { mutableFloatStateOf(session.cameraOffsetX) }
    var offsetY by remember(session) { mutableFloatStateOf(session.cameraOffsetY) }
    var viewW by remember(session) { mutableFloatStateOf(session.lastViewportW) }
    var viewH by remember(session) { mutableFloatStateOf(session.lastViewportH) }

    fun publishCamera(newScale: Float, newOx: Float, newOy: Float) {
        val clampedScale = newScale.coerceIn(INFINITE_MIN_SCALE, INFINITE_MAX_SCALE)
        scale = clampedScale
        offsetX = newOx
        offsetY = newOy
        session.cameraScale = clampedScale
        session.cameraOffsetX = newOx
        session.cameraOffsetY = newOy
        session.cameraInitialized = true
        session.scheduleSaveViewState()
        latestTelemetry(0, 1, (clampedScale * 100f).roundToInt().coerceIn(1, 9999))
    }

    fun computeFitCamera(w: Float, h: Float): Triple<Float, Float, Float> {
        val bounds = session.contentBounds
        if (bounds == null || bounds.w <= 0.0 || bounds.h <= 0.0) {
            return Triple(1f, w / 2f, h / 2f)
        }
        val margin = min(w, h) * 0.06f
        val availW = (w - 2f * margin).coerceAtLeast(16f)
        val availH = (h - 2f * margin).coerceAtLeast(16f)
        val fitScale = min(availW / bounds.w.toFloat(), availH / bounds.h.toFloat())
            .coerceIn(INFINITE_MIN_FIT_SCALE, INFINITE_MAX_FIT_SCALE)
        val ox = (w - bounds.w.toFloat() * fitScale) / 2f - bounds.left.toFloat() * fitScale
        val oy = (h - bounds.h.toFloat() * fitScale) / 2f - bounds.top.toFloat() * fitScale
        return Triple(fitScale, ox, oy)
    }

    fun resetToFit() {
        if (viewW <= 0f || viewH <= 0f) return
        val (fitScale, ox, oy) = computeFitCamera(viewW, viewH)
        publishCamera(fitScale, ox, oy)
    }

    DisposableEffect(session) {
        session.onResetView = { resetToFit() }
        latestTelemetry(0, 1, (scale * 100f).roundToInt().coerceIn(1, 9999))
        onDispose {
            session.onResetView = null
        }
    }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { newSize ->
                val nw = newSize.width.toFloat()
                val nh = newSize.height.toFloat()
                if (nw <= 0f || nh <= 0f) return@onSizeChanged
                val prevW = viewW
                val prevH = viewH
                viewW = nw
                viewH = nh
                session.lastViewportW = nw
                session.lastViewportH = nh

                if (!session.cameraInitialized) {
                    if (session.initialZoom > 0.0 && session.initialCenterX.isFinite() && session.initialCenterY.isFinite()) {
                        val s = session.initialZoom.toFloat().coerceIn(INFINITE_MIN_SCALE, INFINITE_MAX_SCALE)
                        val ox = nw / 2f - session.initialCenterX.toFloat() * s
                        val oy = nh / 2f - session.initialCenterY.toFloat() * s
                        publishCamera(s, ox, oy)
                    } else {
                        val (fitScale, ox, oy) = computeFitCamera(nw, nh)
                        publishCamera(fitScale, ox, oy)
                    }
                } else if (prevW > 0f && prevH > 0f && (prevW != nw || prevH != nh)) {
                    // Keep the exact world point at viewport center anchored across resizes / fullscreen.
                    val worldCx = (prevW / 2f - offsetX) / scale
                    val worldCy = (prevH / 2f - offsetY) / scale
                    publishCamera(scale, nw / 2f - worldCx * scale, nh / 2f - worldCy * scale)
                }
            }
            .pointerInput(session) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val targetScale = (scale * zoom).coerceIn(INFINITE_MIN_SCALE, INFINITE_MAX_SCALE)
                    val factor = targetScale / scale
                    val nextOx = centroid.x - (centroid.x - offsetX) * factor + pan.x
                    val nextOy = centroid.y - (centroid.y - offsetY) * factor + pan.y
                    publishCamera(targetScale, nextOx, nextOy)
                }
            }
            .pointerInput(session) {
                detectTapGestures(
                    onTap = { latestContentTap() },
                    onDoubleTap = { tap ->
                        if (viewW <= 0f || viewH <= 0f) return@detectTapGestures
                        val (fitScale, _, _) = computeFitCamera(viewW, viewH)
                        if (scale > fitScale * 1.25f) {
                            resetToFit()
                        } else {
                            val targetScale = (fitScale * 2.0f).coerceIn(INFINITE_MIN_SCALE, INFINITE_MAX_SCALE)
                            val factor = targetScale / scale
                            val nextOx = tap.x - (tap.x - offsetX) * factor
                            val nextOy = tap.y - (tap.y - offsetY) * factor
                            publishCamera(targetScale, nextOx, nextOy)
                        }
                    },
                )
            },
    ) {
        drawIntoCanvas { canvas ->
            session.renderOnto(
                canvas = canvas.nativeCanvas,
                widthPx = size.width.roundToInt(),
                heightPx = size.height.roundToInt(),
                offsetX = offsetX,
                offsetY = offsetY,
                scale = scale,
            )
        }
    }
}

private const val INFINITE_MIN_SCALE = 0.08f
private const val INFINITE_MAX_SCALE = 12f
private const val INFINITE_MIN_FIT_SCALE = 0.15f
private const val INFINITE_MAX_FIT_SCALE = 2.5f
