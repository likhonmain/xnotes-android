package com.xnotes.custom.floating

import android.content.Context
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import com.xnotes.R
import com.xnotes.custom.ui.GoToPageDialog
import com.xnotes.ui.theme.LocalAppleTokens
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.applePressClickable
import com.xnotes.ui.theme.liquidGlassSurface
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * In-app movable, resizable Floating Document Window with Minimized Pill mode, 1-tap Dock to Split,
 * and 100% tool-free Full-Screen viewing mode.
 *
 * SurfaceFlinger / S Pen Architecture Guarantees:
 * - While floating, hosted in a non-focusable Compose [Popup]
 *   (`PopupProperties(focusable = false, clippingEnabled = false)`) so it always layers ABOVE the
 *   primary window's `setZOrderOnTop(true)` `GlWetPad`, lets S Pen strokes and touches outside the
 *   floating card pass straight through to the main note with zero latency, and allows smooth
 *   partial off-edge positioning matching [clampRect] (`y >= 0`, `>= 72dp` header always visible)
 *   without WindowManager dead-drag hysteresis.
 * - Floating Card and Full-Screen each host a freshly window-attached [FloatingCanvasViewer]
 *   bound to the exact same [FloatingDocumentSession] (preserving `CanvasState` zoom, scroll,
 *   page, PDF source, and `.xcanvas` camera without reloading, while avoiding cross-Popup
 *   `AndroidView` reparenting / `cacheExecutor` shutdown glitches).
 * - Drag and resize handles read hardware display-space `MotionEvent.rawX` / `rawY` directly
 *   via a native transparent touch [View] and compute geometry from a gesture-start rect snapshot,
 *   so moving or resizing the `Popup` window never oscillates or suffers WindowManager IPC lag.
 */
@Composable
fun FloatingWindowOverlay(
    controller: FloatingWindowController,
    onDockToSplit: (uri: String, title: String) -> Unit,
    modifier: Modifier = Modifier,
    renderConfig: FloatingRenderConfig? = null,
    loadSession: (suspend (uri: String, title: String) -> FloatingDocumentSession?)? = null,
) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val density = LocalDensity.current
    val latestOnDockToSplit by rememberUpdatedState(onDockToSplit)
    val latestLoadSession by rememberUpdatedState(loadSession)
    val defaultOpenError = stringResource(R.string.floating_error_open)

    // Ensure temp directories and PdfSource are always released if the host composition disposes.
    DisposableEffect(controller) {
        onDispose {
            controller.close()
        }
    }

    // Async document load driver (off the main thread via Dispatchers.IO inside FloatingDocumentSession.load).
    LaunchedEffect(controller.isOpen, controller.uri, controller.loadGeneration) {
        val targetUri = controller.uri
        if (!controller.isOpen || targetUri == null || !controller.isLoading || controller.session != null) {
            return@LaunchedEffect
        }
        val gen = controller.loadGeneration
        val targetTitle = controller.title
        val effectiveConfig = renderConfig ?: FloatingRenderConfig(
            palette = palette,
            devicePixelRatio = density.density.toDouble(),
        )
        try {
            val loaded = latestLoadSession?.invoke(targetUri, targetTitle)
                ?: FloatingDocumentSession.load(context, targetUri, targetTitle, effectiveConfig)
            if (loaded != null) {
                controller.attachSession(gen, loaded)
            } else {
                controller.failLoad(gen, defaultOpenError)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            controller.failLoad(gen, t.message?.takeIf { it.isNotBlank() } ?: defaultOpenError)
        }
    }

    // Keep open paged sessions in sync if the user switches light/dark/OLED theme live.
    LaunchedEffect(palette, renderConfig?.globalPageColor, controller.session) {
        val paged = controller.session as? FloatingDocumentSession.Paged ?: return@LaunchedEffect
        paged.updatePalette(palette, renderConfig?.globalPageColor ?: paged.state.pageColorOverride)
    }

    if (!controller.isOpen) return

    var goToPageOpen by remember(controller.uri) { mutableStateOf(false) }

    // Non-intercepting measurement host tracking live workspace bounds (handles rotation & multi-window).
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val viewportW = constraints.maxWidth.toFloat()
        val viewportH = constraints.maxHeight.toFloat()

        LaunchedEffect(viewportW, viewportH, density.density, controller.isOpen) {
            controller.ensureRectForViewport(viewportW, viewportH, density.density)
        }

        // System Back exits fullscreen back to the floating card at its exact saved rect.
        BackHandler(enabled = controller.isFullscreen) {
            controller.setFullscreen(false)
        }

        when {
            controller.isFullscreen -> {
                FullscreenFloatingPopup(
                    controller = controller,
                    viewportW = viewportW,
                    viewportH = viewportH,
                    goToPageOpen = goToPageOpen,
                    onOpenGoToPage = { goToPageOpen = true },
                )
            }

            controller.isMinimized -> {
                MinimizedFloatingPillPopup(
                    controller = controller,
                    viewportW = viewportW,
                    viewportH = viewportH,
                )
            }

            else -> {
                FloatingCardPopup(
                    controller = controller,
                    viewportW = viewportW,
                    viewportH = viewportH,
                    onOpenGoToPage = { goToPageOpen = true },
                    onDockToSplit = {
                        val u = controller.uri
                        val t = controller.title
                        controller.close()
                        if (u != null) latestOnDockToSplit(u, t)
                    },
                )
            }
        }
    }

    val pagedSession = controller.session as? FloatingDocumentSession.Paged
    if (goToPageOpen && pagedSession != null && controller.pageCount > 1) {
        GoToPageDialog(
            currentPage = (controller.pageIndex + 1).coerceIn(1, controller.pageCount),
            pageCount = controller.pageCount,
            onDismiss = { goToPageOpen = false },
            onGoTo = { page ->
                goToPageOpen = false
                pagedSession.jumpToPage((page - 1).coerceIn(0, controller.pageCount - 1))
            },
        )
    }
}

@Composable
private fun FloatingCardPopup(
    controller: FloatingWindowController,
    viewportW: Float,
    viewportH: Float,
    onOpenGoToPage: () -> Unit,
    onDockToSplit: () -> Unit,
) {
    val palette = LocalPalette.current
    val tokens = LocalAppleTokens.current
    val density = LocalDensity.current
    val rect = controller.rect
    val widthDp = with(density) { rect.widthPx.coerceAtLeast(1f).toDp() }
    val heightDp = with(density) { rect.heightPx.coerceAtLeast(1f).toDp() }
    val cardShape = RoundedCornerShape(20.dp)
    val accent = tokens.accent

    var activeInteractionCount by remember { mutableIntStateOf(0) }
    val activeInteraction = activeInteractionCount > 0

    Popup(
        popupPositionProvider = TopStartOffsetPositionProvider(
            xPx = rect.xPx.roundToInt(),
            yPx = rect.yPx.roundToInt(),
        ),
        properties = PopupProperties(
            focusable = false,
            clippingEnabled = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .size(width = widthDp, height = heightDp)
                .shadow(18.dp, cardShape, ambientColor = Color(0x28000000), spotColor = Color(0x36000000))
                .clip(cardShape)
                .background(tokens.cardBg)
                .border(
                    width = if (activeInteraction) 1.75.dp else 1.dp,
                    color = if (activeInteraction) accent else tokens.separator,
                    shape = cardShape,
                ),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                var moveStartRect by remember { mutableStateOf<FloatingWindowRect?>(null) }
                FloatingCardHeader(
                    controller = controller,
                    cardWidthDp = widthDp.value,
                    onMoveStart = {
                        moveStartRect = controller.rect
                        activeInteractionCount++
                    },
                    onMoveTotal = { totalDx, totalDy ->
                        val base = moveStartRect ?: controller.rect
                        controller.moveFrom(base, totalDx, totalDy, viewportW, viewportH, density.density)
                    },
                    onMoveEnd = {
                        moveStartRect = null
                        activeInteractionCount = (activeInteractionCount - 1).coerceAtLeast(0)
                    },
                    onOpenGoToPage = onOpenGoToPage,
                    onDockToSplit = onDockToSplit,
                )

                // Hairline separator between header bar and document canvas.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(palette.border.toComposeColor()),
                )

                // Plain Skia document body.
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds(),
                ) {
                    FloatingCanvasViewer(
                        session = controller.session,
                        isLoading = controller.isLoading,
                        errorMessage = controller.errorMessage,
                        onViewTelemetry = { page, count, zoom ->
                            controller.updateViewTelemetry(page, count, zoom)
                        },
                        onContentTap = {},
                        onRetry = { controller.retry() },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Left edge resize strip (below header, clear of bottom-left corner grip).
            FloatingResizeHandle(
                edge = ResizeEdge.LEFT,
                controller = controller,
                viewportW = viewportW,
                viewportH = viewportH,
                density = density.density,
                onInteractionStart = { activeInteractionCount++ },
                onInteractionEnd = { activeInteractionCount = (activeInteractionCount - 1).coerceAtLeast(0) },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .zIndex(2f)
                    .fillMaxHeight()
                    .padding(top = HEADER_HEIGHT_DP.dp, bottom = CORNER_GRIP_DP.dp)
                    .width(EDGE_GRIP_DP.dp),
            )

            // Right edge resize strip (below header, clear of bottom-right corner grip).
            FloatingResizeHandle(
                edge = ResizeEdge.RIGHT,
                controller = controller,
                viewportW = viewportW,
                viewportH = viewportH,
                density = density.density,
                onInteractionStart = { activeInteractionCount++ },
                onInteractionEnd = { activeInteractionCount = (activeInteractionCount - 1).coerceAtLeast(0) },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .zIndex(2f)
                    .fillMaxHeight()
                    .padding(top = HEADER_HEIGHT_DP.dp, bottom = CORNER_GRIP_DP.dp)
                    .width(EDGE_GRIP_DP.dp),
            )

            // Bottom edge resize strip (between bottom-left and bottom-right corner grips).
            FloatingResizeHandle(
                edge = ResizeEdge.BOTTOM,
                controller = controller,
                viewportW = viewportW,
                viewportH = viewportH,
                density = density.density,
                onInteractionStart = { activeInteractionCount++ },
                onInteractionEnd = { activeInteractionCount = (activeInteractionCount - 1).coerceAtLeast(0) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(2f)
                    .fillMaxWidth()
                    .padding(start = CORNER_GRIP_DP.dp, end = CORNER_GRIP_DP.dp)
                    .height(EDGE_GRIP_DP.dp),
            )

            // Bottom-left corner resize grip.
            FloatingResizeHandle(
                edge = ResizeEdge.BOTTOM_LEFT,
                controller = controller,
                viewportW = viewportW,
                viewportH = viewportH,
                density = density.density,
                onInteractionStart = { activeInteractionCount++ },
                onInteractionEnd = { activeInteractionCount = (activeInteractionCount - 1).coerceAtLeast(0) },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .zIndex(2f)
                    .size(CORNER_GRIP_DP.dp),
            )

            // Bottom-right tactile corner resize grip with subtle diagonal ribs.
            val resizeDesc = stringResource(R.string.floating_resize_handle)
            val gripColor = if (activeInteraction) accent else palette.textDim.toComposeColor().copy(alpha = 0.72f)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .zIndex(2f)
                    .size(CORNER_GRIP_DP.dp)
                    .semantics { contentDescription = resizeDesc },
                contentAlignment = Alignment.BottomEnd,
            ) {
                Canvas(
                    modifier = Modifier
                        .padding(end = 5.dp, bottom = 5.dp)
                        .size(12.dp),
                ) {
                    val strokePx = 1.6.dp.toPx()
                    drawLine(
                        color = gripColor,
                        start = Offset(size.width * 0.20f, size.height),
                        end = Offset(size.width, size.height * 0.20f),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = gripColor,
                        start = Offset(size.width * 0.58f, size.height),
                        end = Offset(size.width, size.height * 0.58f),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round,
                    )
                }
                FloatingResizeHandle(
                    edge = ResizeEdge.BOTTOM_RIGHT,
                    controller = controller,
                    viewportW = viewportW,
                    viewportH = viewportH,
                    density = density.density,
                    onInteractionStart = { activeInteractionCount++ },
                    onInteractionEnd = { activeInteractionCount = (activeInteractionCount - 1).coerceAtLeast(0) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun FloatingResizeHandle(
    edge: ResizeEdge,
    controller: FloatingWindowController,
    viewportW: Float,
    viewportH: Float,
    density: Float,
    onInteractionStart: () -> Unit,
    onInteractionEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var startRect by remember(edge) { mutableStateOf<FloatingWindowRect?>(null) }
    RawScreenDragOverlay(
        modifier = modifier,
        onDragStart = {
            startRect = controller.rect
            onInteractionStart()
        },
        onDragTotal = { totalDx, totalDy ->
            val base = startRect ?: controller.rect
            controller.resizeFrom(base, edge, totalDx, totalDy, viewportW, viewportH, density)
        },
        onDragEnd = {
            startRect = null
            onInteractionEnd()
        },
    )
}

@Composable
private fun FloatingCardHeader(
    controller: FloatingWindowController,
    cardWidthDp: Float,
    onMoveStart: () -> Unit,
    onMoveTotal: (totalDx: Float, totalDy: Float) -> Unit,
    onMoveEnd: () -> Unit,
    onOpenGoToPage: () -> Unit,
    onDockToSplit: () -> Unit,
) {
    val palette = LocalPalette.current
    val tokens = LocalAppleTokens.current
    val dragDesc = stringResource(R.string.floating_drag_handle)
    val shownTitle = controller.title.ifBlank { stringResource(R.string.floating_untitled) }
    val paged = controller.session as? FloatingDocumentSession.Paged
    val infinite = controller.session as? FloatingDocumentSession.Infinite
    val showPageNav = paged != null && controller.pageCount > 1
    val showPageChevrons = showPageNav && cardWidthDp >= 320f
    val tabularStyle = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(HEADER_HEIGHT_DP.dp)
            .background(Brush.verticalGradient(listOf(tokens.glassStrongTop, tokens.glassStrongBot)))
            .padding(start = 8.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Drag-to-move region: grip dots + truncated title backed by native raw-screen drag handle.
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .semantics { contentDescription = dragDesc },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = FloatingIcons.dragGrip,
                    contentDescription = null,
                    tint = palette.textDim.toComposeColor(),
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = shownTitle,
                    color = palette.text.toComposeColor(),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            RawScreenDragOverlay(
                modifier = Modifier.matchParentSize(),
                onDragStart = onMoveStart,
                onDragTotal = onMoveTotal,
                onDragEnd = onMoveEnd,
            )
        }

        // Compact page indicator (`3 / 12`) with quick prev/next chevrons & tap-to-jump dialog.
        if (showPageNav && paged != null) {
            val currentPage = (controller.pageIndex + 1).coerceIn(1, controller.pageCount)
            val pillShape = RoundedCornerShape(7.dp)

            Row(
                modifier = Modifier
                    .padding(end = 2.dp)
                    .clip(pillShape)
                    .background(palette.surface.toComposeColor().copy(alpha = 0.72f))
                    .border(0.75.dp, palette.border.toComposeColor(), pillShape)
                    .height(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showPageChevrons) {
                    val canPrev = controller.pageIndex > 0
                    HeaderSmallIconButton(
                        icon = FloatingIcons.chevronLeft,
                        contentDescription = stringResource(R.string.floating_prev_page),
                        tint = if (canPrev) palette.text.toComposeColor() else palette.disabled.toComposeColor(),
                        enabled = canPrev,
                        sizeDp = 22,
                        iconSizeDp = 13,
                        onClick = { paged.prevPage() },
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .clickable(role = Role.Button, onClick = onOpenGoToPage)
                        .padding(horizontal = if (showPageChevrons) 4.dp else 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "$currentPage / ${controller.pageCount}",
                        color = palette.text.toComposeColor(),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        style = tabularStyle,
                        maxLines = 1,
                    )
                }

                if (showPageChevrons) {
                    val canNext = controller.pageIndex < controller.pageCount - 1
                    HeaderSmallIconButton(
                        icon = FloatingIcons.chevronRight,
                        contentDescription = stringResource(R.string.floating_next_page),
                        tint = if (canNext) palette.text.toComposeColor() else palette.disabled.toComposeColor(),
                        enabled = canNext,
                        sizeDp = 22,
                        iconSizeDp = 13,
                        onClick = { paged.nextPage() },
                    )
                }
            }
        } else if (infinite != null && cardWidthDp >= 290f) {
            HeaderSmallIconButton(
                icon = FloatingIcons.fitReset,
                contentDescription = stringResource(R.string.floating_reset_view),
                tint = palette.textDim.toComposeColor(),
                onClick = { infinite.resetView() },
            )
        }

        // Action buttons: Minimize · Dock to Split · Full Screen · Close
        HeaderSmallIconButton(
            icon = FloatingIcons.minimize,
            contentDescription = stringResource(R.string.floating_minimize),
            tint = palette.textDim.toComposeColor(),
            onClick = { controller.toggleMinimized() },
        )
        HeaderSmallIconButton(
            icon = FloatingIcons.dockSplit,
            contentDescription = stringResource(R.string.floating_dock_split),
            tint = palette.textDim.toComposeColor(),
            onClick = onDockToSplit,
        )
        HeaderSmallIconButton(
            icon = FloatingIcons.fullscreen,
            contentDescription = stringResource(R.string.floating_fullscreen),
            tint = palette.textDim.toComposeColor(),
            onClick = { controller.setFullscreen(true) },
        )
        HeaderSmallIconButton(
            icon = FloatingIcons.close,
            contentDescription = stringResource(R.string.floating_close),
            tint = palette.text.toComposeColor(),
            onClick = { controller.close() },
        )
    }
}

@Composable
private fun MinimizedFloatingPillPopup(
    controller: FloatingWindowController,
    viewportW: Float,
    viewportH: Float,
) {
    val palette = LocalPalette.current
    val tokens = LocalAppleTokens.current
    val density = LocalDensity.current
    val pillShape = CircleShape
    val accent = tokens.accent
    val shownTitle = controller.title.ifBlank { stringResource(R.string.floating_untitled) }

    var pillW by remember { mutableFloatStateOf(with(density) { 210.dp.toPx() }) }
    var pillH by remember { mutableFloatStateOf(with(density) { 42.dp.toPx() }) }
    var dragging by remember { mutableStateOf(false) }

    val (clampedX, clampedY) = clampPillPosition(
        xPx = if (controller.hasPillPosition) controller.pillXPx else controller.rect.xPx,
        yPx = if (controller.hasPillPosition) controller.pillYPx else controller.rect.yPx,
        pillW = pillW,
        pillH = pillH,
        viewportW = viewportW,
        viewportH = viewportH,
    )

    var pillStartX by remember { mutableFloatStateOf(0f) }
    var pillStartY by remember { mutableFloatStateOf(0f) }

    Popup(
        popupPositionProvider = TopStartOffsetPositionProvider(
            xPx = clampedX.roundToInt(),
            yPx = clampedY.roundToInt(),
        ),
        properties = PopupProperties(
            focusable = false,
            clippingEnabled = true,
        ),
    ) {
        Row(
            modifier = Modifier
                .widthIn(min = 168.dp, max = 268.dp)
                .height(44.dp)
                .onSizeChanged { s ->
                    if (s.width > 0) pillW = s.width.toFloat()
                    if (s.height > 0) pillH = s.height.toFloat()
                }
                .liquidGlassSurface(shape = pillShape, elevation = 14.dp, strong = true)
                .then(if (dragging) Modifier.border(1.5.dp, accent, pillShape) else Modifier)
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Drag or tap the title portion of the pill to move or restore the floating card.
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = FloatingIcons.dragGrip,
                        contentDescription = null,
                        tint = palette.textDim.toComposeColor(),
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = shownTitle,
                        color = palette.text.toComposeColor(),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                RawScreenDragOverlay(
                    modifier = Modifier.matchParentSize(),
                    onDragStart = {
                        pillStartX = clampedX
                        pillStartY = clampedY
                        dragging = true
                    },
                    onDragTotal = { totalDx, totalDy ->
                        controller.movePillFrom(pillStartX, pillStartY, totalDx, totalDy, pillW, pillH, viewportW, viewportH)
                    },
                    onDragEnd = { dragging = false },
                    onTap = { controller.toggleMinimized() },
                )
            }

            HeaderSmallIconButton(
                icon = FloatingIcons.restoreFloating,
                contentDescription = stringResource(R.string.floating_restore),
                tint = accent,
                onClick = { controller.toggleMinimized() },
            )
            HeaderSmallIconButton(
                icon = FloatingIcons.close,
                contentDescription = stringResource(R.string.floating_close),
                tint = palette.text.toComposeColor(),
                onClick = { controller.close() },
            )
        }
    }
}

/**
 * 100% tool-free Full-Screen viewing mode:
 * - Zero toolbars, zero tab bar, zero drawing tools, zero header bar.
 * - Single tap toggles a tiny translucent top-right HUD pill (`Restore Floating` + `Close`)
 *   and (when multi-page) a subtle bottom-left page indicator, auto-hiding after 2.8 seconds.
 * - Pressing system Back restores the floating card at its exact saved `(x, y, width, height)`.
 */
@Composable
private fun FullscreenFloatingPopup(
    controller: FloatingWindowController,
    viewportW: Float,
    viewportH: Float,
    goToPageOpen: Boolean,
    onOpenGoToPage: () -> Unit,
) {
    val palette = LocalPalette.current
    val density = LocalDensity.current
    val tabularStyle = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")

    // Brief initial HUD hint when entering fullscreen so Restore/Close are immediately discoverable.
    var hudVisible by remember { mutableStateOf(true) }
    var hudTimerBump by remember { mutableIntStateOf(0) }

    LaunchedEffect(hudVisible, hudTimerBump, goToPageOpen) {
        if (hudVisible && !goToPageOpen) {
            delay(FULLSCREEN_HUD_AUTO_HIDE_MS)
            hudVisible = false
        }
    }

    val sizeModifier = if (viewportW > 0f && viewportH > 0f) {
        Modifier.size(
            width = with(density) { viewportW.toDp() },
            height = with(density) { viewportH.toDp() },
        )
    } else {
        Modifier.fillMaxSize()
    }

    Popup(
        popupPositionProvider = FullscreenPositionProvider,
        onDismissRequest = { controller.setFullscreen(false) },
        properties = PopupProperties(
            focusable = true,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            clippingEnabled = false,
        ),
    ) {
        Box(
            modifier = sizeModifier
                .background(palette.bg.toComposeColor()),
        ) {
            // Unobstructed full-bleed document viewer attached cleanly to this Popup window.
            FloatingCanvasViewer(
                session = controller.session,
                isLoading = controller.isLoading,
                errorMessage = controller.errorMessage,
                onViewTelemetry = { page, count, zoom ->
                    controller.updateViewTelemetry(page, count, zoom)
                },
                onContentTap = {
                    val nextVisible = !hudVisible
                    hudVisible = nextVisible
                    if (nextVisible) hudTimerBump++
                },
                onRetry = { controller.retry() },
                modifier = Modifier.fillMaxSize(),
            )

            // Subtle tap-to-reveal top-right Liquid Glass HUD pill with ONLY Restore Floating + Close.
            AnimatedVisibility(
                visible = hudVisible,
                enter = fadeIn(tween(160)) + scaleIn(spring(dampingRatio = 0.82f, stiffness = 460f), initialScale = 0.92f),
                exit = fadeOut(tween(200)) + scaleOut(tween(200), targetScale = 0.94f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 12.dp, end = 12.dp),
            ) {
                Row(
                    modifier = Modifier
                        .liquidGlassSurface(shape = CircleShape, elevation = 12.dp, strong = true)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    HeaderSmallIconButton(
                        icon = FloatingIcons.restoreFloating,
                        contentDescription = stringResource(R.string.floating_exit_fullscreen),
                        tint = palette.text.toComposeColor(),
                        sizeDp = 34,
                        iconSizeDp = 18,
                        onClick = { controller.setFullscreen(false) },
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(18.dp)
                            .background(palette.border.toComposeColor()),
                    )
                    HeaderSmallIconButton(
                        icon = FloatingIcons.close,
                        contentDescription = stringResource(R.string.floating_close),
                        tint = palette.text.toComposeColor(),
                        sizeDp = 34,
                        iconSizeDp = 18,
                        onClick = { controller.close() },
                    )
                }
            }

            // Subtle bottom-left Liquid Glass page indicator (only when multi-page), auto-hiding with the HUD.
            val paged = controller.session as? FloatingDocumentSession.Paged
            val showPagePill = paged != null && controller.pageCount > 1
            AnimatedVisibility(
                visible = hudVisible && showPagePill,
                enter = fadeIn(tween(160)) + scaleIn(spring(dampingRatio = 0.82f, stiffness = 460f), initialScale = 0.92f),
                exit = fadeOut(tween(200)) + scaleOut(tween(200), targetScale = 0.94f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, bottom = 12.dp),
            ) {
                if (paged != null) {
                    val currentPage = (controller.pageIndex + 1).coerceIn(1, controller.pageCount)
                    Row(
                        modifier = Modifier
                            .liquidGlassSurface(shape = CircleShape, elevation = 10.dp, strong = true)
                            .padding(horizontal = 5.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val canPrev = controller.pageIndex > 0
                        HeaderSmallIconButton(
                            icon = FloatingIcons.chevronLeft,
                            contentDescription = stringResource(R.string.floating_prev_page),
                            tint = if (canPrev) palette.text.toComposeColor() else palette.disabled.toComposeColor(),
                            enabled = canPrev,
                            sizeDp = 30,
                            iconSizeDp = 15,
                            onClick = {
                                hudTimerBump++
                                paged.prevPage()
                            },
                        )
                        Box(
                            modifier = Modifier
                                .clickable(role = Role.Button) {
                                    hudTimerBump++
                                    onOpenGoToPage()
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "$currentPage / ${controller.pageCount}",
                                color = palette.text.toComposeColor(),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                style = tabularStyle,
                                maxLines = 1,
                            )
                        }
                        val canNext = controller.pageIndex < controller.pageCount - 1
                        HeaderSmallIconButton(
                            icon = FloatingIcons.chevronRight,
                            contentDescription = stringResource(R.string.floating_next_page),
                            tint = if (canNext) palette.text.toComposeColor() else palette.disabled.toComposeColor(),
                            enabled = canNext,
                            sizeDp = 30,
                            iconSizeDp = 15,
                            onClick = {
                                hudTimerBump++
                                paged.nextPage()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderSmallIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
    sizeDp: Int = 28,
    iconSizeDp: Int = 16,
) {
    val shape = CircleShape
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(shape)
            .applePressClickable(
                enabled = enabled,
                pressedScale = 0.88f,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSizeDp.dp),
        )
    }
}

/**
 * Native transparent touch surface reading physical display-space `MotionEvent.rawX` / `rawY`
 * directly inside a moving/resizing Android `Popup`.
 *
 * Unlike Compose `pointerInput` (which reads window-relative `MotionEvent.x`/`y` and suffers
 * `LocalView`/WindowManager IPC lag oscillation whenever a `Popup` updates its window offset or
 * size), hardware `rawX`/`rawY` coordinates are 100% invariant to `Popup` relocation and resizing.
 */
@Composable
private fun RawScreenDragOverlay(
    modifier: Modifier = Modifier,
    onDragStart: () -> Unit = {},
    onDragTotal: (totalDx: Float, totalDy: Float) -> Unit,
    onDragEnd: () -> Unit = {},
    onTap: (() -> Unit)? = null,
) {
    AndroidView(
        factory = { ctx ->
            RawScreenDragView(
                context = ctx,
                callbacks = RawScreenDragCallbacks(
                    onDragStart = onDragStart,
                    onDragTotal = onDragTotal,
                    onDragEnd = onDragEnd,
                    onTap = onTap,
                ),
            )
        },
        update = { view ->
            view.callbacks.onDragStart = onDragStart
            view.callbacks.onDragTotal = onDragTotal
            view.callbacks.onDragEnd = onDragEnd
            view.callbacks.onTap = onTap
        },
        modifier = modifier,
    )
}

private class RawScreenDragCallbacks(
    var onDragStart: () -> Unit,
    var onDragTotal: (totalDx: Float, totalDy: Float) -> Unit,
    var onDragEnd: () -> Unit,
    var onTap: (() -> Unit)?,
)

private class RawScreenDragView(
    context: Context,
    val callbacks: RawScreenDragCallbacks,
) : View(context) {
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var startRawX = 0f
    private var startRawY = 0f
    private var dragging = false

    override fun onDetachedFromWindow() {
        if (dragging) {
            dragging = false
            activePointerId = MotionEvent.INVALID_POINTER_ID
            callbacks.onDragEnd()
        }
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                startRawX = rawXOf(event, 0)
                startRawY = rawYOf(event, 0)
                parent?.requestDisallowInterceptTouchEvent(true)
                if (callbacks.onTap == null) {
                    dragging = true
                    callbacks.onDragStart()
                } else {
                    dragging = false
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return false
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0) return true
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && idx != 0) return true
                val rx = rawXOf(event, idx)
                val ry = rawYOf(event, idx)
                val dx = rx - startRawX
                val dy = ry - startRawY
                if (!dragging) {
                    if (hypot(dx, dy) > touchSlop) {
                        dragging = true
                        startRawX = rx
                        startRawY = ry
                        callbacks.onDragStart()
                    }
                } else {
                    callbacks.onDragTotal(dx, dy)
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                if (event.getPointerId(idx) == activePointerId) {
                    finishGesture(asTap = false)
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                finishGesture(asTap = !dragging)
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                finishGesture(asTap = false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun finishGesture(asTap: Boolean) {
        val wasDragging = dragging
        dragging = false
        activePointerId = MotionEvent.INVALID_POINTER_ID
        if (wasDragging) {
            callbacks.onDragEnd()
        } else if (asTap) {
            performClick()
            callbacks.onTap?.invoke()
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun rawXOf(event: MotionEvent, index: Int): Float =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) event.getRawX(index) else event.rawX

    private fun rawYOf(event: MotionEvent, index: Int): Float =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) event.getRawY(index) else event.rawY
}

private data class TopStartOffsetPositionProvider(
    val xPx: Int,
    val yPx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset = IntOffset(
        x = anchorBounds.left + xPx,
        y = anchorBounds.top + yPx,
    )
}

private object FullscreenPositionProvider : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset = IntOffset(anchorBounds.left, anchorBounds.top)
}

private const val HEADER_HEIGHT_DP = 36
private const val EDGE_GRIP_DP = 14
private const val CORNER_GRIP_DP = 32
private const val FULLSCREEN_HUD_AUTO_HIDE_MS = 2800L
