package com.xnotes.custom.tabs

import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import com.xnotes.R
import com.xnotes.core.model.Rgba
import com.xnotes.core.util.DocumentKind
import com.xnotes.custom.ui.SwatchContrast
import com.xnotes.ui.DropdownMenu
import com.xnotes.ui.DropdownMenuItem
import com.xnotes.ui.MenuBack
import com.xnotes.ui.MenuDivider
import com.xnotes.ui.MenuItem
import com.xnotes.ui.Tooltip
import com.xnotes.ui.panelColors
import com.xnotes.ui.theme.AppleMotion
import com.xnotes.ui.theme.ColorMath
import com.xnotes.ui.theme.LocalAppleTokens
import com.xnotes.ui.theme.LocalInsideLiquidGlassSurface
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.Palette
import com.xnotes.ui.theme.applePressClickable
import com.xnotes.ui.theme.liquidGlassSurface
import com.xnotes.ui.theme.stylusHoverGlass
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

/** Standard height of [TabBar], exposed for callers computing viewport edge-move offsets. */
val TAB_BAR_HEIGHT: Dp = 44.dp

private val TAB_PILL_HEIGHT = 34.dp
private val TAB_MIN_WIDTH = 128.dp
private val TAB_MAX_WIDTH = 228.dp
private const val SPLIT_WIDTH_MULTIPLIER = 1.65f
private val TAB_GAP = 4.dp
private val STRIP_START_PAD = 6.dp
private val STRIP_END_PAD = 6.dp
private val TAB_FADE_WIDTH = 18.dp
private val AUTO_SCROLL_HOT_ZONE = 44.dp
private val DRAG_OUTSIDE_ENTER_THRESHOLD = 24.dp
private val DRAG_OUTSIDE_EXIT_THRESHOLD = 14.dp
private val INLINE_MENU_MIN_WIDTH = 148.dp
private val OVERFLOW_MENU_WIDTH = 292.dp

private val ACTIVE_PILL_SPRING = spring<Float>(
    dampingRatio = 0.78f,
    stiffness = 400f,
)

private val SIBLING_SLIDE_SPRING = spring<Float>(
    dampingRatio = 0.82f,
    stiffness = 520f,
)

private val GAP_INDICATOR_SPRING = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 500f,
)

private val TAB_COLOR_SWATCHES: List<Rgba> = listOf(
    Rgba(229, 77, 77),
    Rgba(240, 138, 43),
    Rgba(230, 179, 37),
    Rgba(52, 179, 113),
    Rgba(38, 166, 154),
    Rgba(56, 146, 243),
    Rgba(103, 108, 229),
    Rgba(162, 89, 230),
    Rgba(230, 87, 152),
    Rgba(120, 134, 150),
)

private val DRAG_GHOST_POPUP_PROPS = PopupProperties(
    flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
    dismissOnBackPress = false,
    dismissOnClickOutside = false,
    excludeFromSystemGesture = false,
)

internal enum class TabDragMode { NONE, REORDER, DRAG_OUTSIDE }

internal data class SlotGeometry(
    val leftPx: FloatArray,
    val widthPx: FloatArray,
    val centerPx: FloatArray,
    val gapPx: Float,
    val totalContentWidthPx: Float,
)

/**
 * Pure geometry helpers for animated gap-opening tab reordering.
 * Kept Android-free so unit tests verify every boundary condition directly on the JVM.
 */
internal object TabReorderMath {
    fun layoutSlots(
        widthsPx: FloatArray,
        startPadPx: Float,
        endPadPx: Float,
        gapPx: Float,
    ): SlotGeometry {
        val n = widthsPx.size
        val lefts = FloatArray(n)
        val centers = FloatArray(n)
        var x = startPadPx
        for (i in 0 until n) {
            lefts[i] = x
            centers[i] = x + widthsPx[i] * 0.5f
            x += widthsPx[i] + if (i < n - 1) gapPx else 0f
        }
        return SlotGeometry(
            leftPx = lefts,
            widthPx = widthsPx,
            centerPx = centers,
            gapPx = gapPx,
            totalContentWidthPx = x + endPadPx,
        )
    }

    /**
     * Compute live target slot index (`0..n-1`) from the dragged slot's visual left X in
     * scroll-content coordinates against the strictly increasing destination slots
     * `pos(t) = gapLeftPx(geometry, fromIndex, t)`, flipping at exact midpoints
     * `(pos(t) + pos(t + 1)) * 0.5f`.
     */
    fun targetSlotIndex(
        geometry: SlotGeometry,
        fromIndex: Int,
        draggedLeftContentX: Float,
    ): Int {
        val n = geometry.widthPx.size
        if (n <= 1 || fromIndex !in 0 until n) return 0
        var target = 0
        for (t in 0 until n - 1) {
            val mid = (gapLeftPx(geometry, fromIndex, t) + gapLeftPx(geometry, fromIndex, t + 1)) * 0.5f
            if (draggedLeftContentX >= mid) {
                target = t + 1
            } else {
                break
            }
        }
        return target
    }

    /**
     * Horizontal translation (px) non-dragged sibling [index] slides by so a clear physical gap
     * of the exact dragged slot's width opens at [targetIndex].
     */
    fun siblingDisplacementPx(
        geometry: SlotGeometry,
        fromIndex: Int,
        targetIndex: Int,
        index: Int,
    ): Float {
        if (index == fromIndex || fromIndex == targetIndex) return 0f
        if (fromIndex !in geometry.widthPx.indices || targetIndex !in geometry.widthPx.indices) return 0f
        val step = geometry.widthPx[fromIndex] + geometry.gapPx
        return when {
            fromIndex < targetIndex && index in (fromIndex + 1)..targetIndex -> -step
            targetIndex < fromIndex && index in targetIndex until fromIndex -> +step
            else -> 0f
        }
    }

    /** Clamp dragged slot's visual left X cleanly near strip bounds so it stays visible. */
    fun clampedDraggedLeftPx(
        geometry: SlotGeometry,
        fromIndex: Int,
        rawLeftPx: Float,
        startPadPx: Float,
        endPadPx: Float,
    ): Float {
        if (fromIndex !in geometry.widthPx.indices) return rawLeftPx
        val w = geometry.widthPx[fromIndex]
        val minLeft = startPadPx - w * 0.25f
        val maxLeft = (geometry.totalContentWidthPx - endPadPx - w * 0.75f).coerceAtLeast(minLeft)
        return rawLeftPx.coerceIn(minLeft, maxLeft)
    }

    /** Left X (in scroll-content coordinates) of the opened drop-slot gap at [targetIndex]. */
    fun gapLeftPx(
        geometry: SlotGeometry,
        fromIndex: Int,
        targetIndex: Int,
    ): Float {
        if (fromIndex !in geometry.leftPx.indices || targetIndex !in geometry.leftPx.indices) return 0f
        return when {
            targetIndex == fromIndex -> geometry.leftPx[fromIndex]
            targetIndex < fromIndex -> geometry.leftPx[targetIndex]
            else -> geometry.leftPx[targetIndex] + geometry.widthPx[targetIndex] - geometry.widthPx[fromIndex]
        }
    }
}

@Stable
private class TabBarDragState {
    var draggedKey by mutableStateOf<String?>(null)
    var grabbedTab by mutableStateOf<OpenTab?>(null)
    var mode by mutableStateOf(TabDragMode.NONE)
    var grabOffsetWithinSlotX by mutableFloatStateOf(0f)
    var pointerRoot by mutableStateOf(Offset.Zero)
    var tabBarRootRect by mutableStateOf(Rect.Zero)
    var viewportRootRect by mutableStateOf(Rect.Zero)
    /** True immediately after a committed reorder so siblings snap cleanly to 0 without double-sliding. */
    var snapOnIdle by mutableStateOf(false)
    var commitSeq by mutableIntStateOf(0)

    val isDragging: Boolean get() = draggedKey != null && mode != TabDragMode.NONE

    fun startDrag(
        key: String,
        tab: OpenTab,
        grabOffsetX: Float,
        startPointerRoot: Offset,
    ) {
        snapOnIdle = false
        draggedKey = key
        grabbedTab = tab
        grabOffsetWithinSlotX = grabOffsetX
        pointerRoot = startPointerRoot
        mode = TabDragMode.REORDER
    }

    fun updatePointer(
        nextPointerRoot: Offset,
        allowDragOutside: Boolean,
        outsideEnterPx: Float,
        outsideExitPx: Float,
        onOutsideUpdate: (OpenTab, Offset) -> Unit,
        onOutsideCancel: () -> Unit,
    ) {
        pointerRoot = nextPointerRoot
        val tab = grabbedTab ?: return
        if (!allowDragOutside) {
            if (mode != TabDragMode.REORDER) mode = TabDragMode.REORDER
            return
        }
        val stripBottom = tabBarRootRect.bottom
        if (stripBottom <= 0f) return
        when (mode) {
            TabDragMode.REORDER -> {
                if (nextPointerRoot.y > stripBottom + outsideEnterPx) {
                    mode = TabDragMode.DRAG_OUTSIDE
                    onOutsideUpdate(tab, nextPointerRoot)
                }
            }
            TabDragMode.DRAG_OUTSIDE -> {
                if (nextPointerRoot.y < stripBottom + outsideExitPx) {
                    mode = TabDragMode.REORDER
                    onOutsideCancel()
                } else {
                    onOutsideUpdate(tab, nextPointerRoot)
                }
            }
            TabDragMode.NONE -> Unit
        }
    }

    fun endDrag(commitReorder: Boolean) {
        snapOnIdle = commitReorder
        if (commitReorder) commitSeq++
        draggedKey = null
        grabbedTab = null
        mode = TabDragMode.NONE
    }
}

/**
 * Top browser-style horizontal tab bar for XNotes MD.
 *
 * Features:
 * - Single document tabs (`.xnote`, `.pdf`, `.xcanvas`) and paired split tabs (two clickable
 *   halves with a center divider and unsplit action).
 * - Spring-animated gap-opening horizontal tab reordering with live drop-slot indicator and
 *   smooth edge auto-scrolling.
 * - Drag-down-outside gesture hooks (`onDragOutsideUpdate`, `onDragOutsideDrop`,
 *   `onDragOutsideCancel`) for drag-to-split and drag-to-floating window flows.
 * - Right-side boxed tab counter with overflow menu (Open note, Close split screen, Close all tabs,
 *   full vertical tab list with per-tab 3-dot actions including Open in split screen, Open in
 *   floating window, Swap split sides / Unsplit, Move to first, Colour code, and Close tab).
 */
@Composable
fun TabBar(
    tabs: List<OpenTab>,
    activeUri: String?,
    visibleUris: List<String> = listOfNotNull(activeUri),
    sameDocument: (String, String) -> Boolean = { a, b -> a == b },
    onSelectTab: (OpenTab) -> Unit,
    onCloseTab: (OpenTab) -> Unit,
    onMoveTab: (fromSlotIndex: Int, toSlotIndex: Int) -> Unit,
    onMoveTabFirst: (OpenTab) -> Unit,
    onOpenInSplit: (OpenTab) -> Unit,
    onOpenInFloating: ((OpenTab) -> Unit)? = null,
    onSwapSplitSides: (OpenTab) -> Unit,
    onUnsplitTab: (OpenTab) -> Unit,
    onCloseSplit: (() -> Unit)? = null,
    onColorTab: (OpenTab, Rgba?) -> Unit,
    onCloseAllTabs: () -> Unit,
    onOpenNote: () -> Unit,
    canDragOutside: (OpenTab) -> Boolean = { true },
    canOpenInFloating: (OpenTab) -> Boolean = { true },
    onDragOutsideUpdate: ((tab: OpenTab, pointerRootOffset: Offset) -> Unit)? = null,
    onDragOutsideDrop: ((tab: OpenTab, pointerRootOffset: Offset) -> Unit)? = null,
    onDragOutsideCancel: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val tokens = LocalAppleTokens.current
    val density = LocalDensity.current
    val slots = remember(tabs, sameDocument) { TabManager.displayEntriesMatching(tabs, sameDocument) }
    val activeSlotIndex = remember(slots, activeUri, sameDocument) {
        if (activeUri == null) -1
        else slots.indexOfFirst { slot ->
            slot.tabs.any { sameDocument(it.uri, activeUri) }
        }
    }
    val dragState = remember { TabBarDragState() }
    val latestOutsideCancel by rememberUpdatedState(onDragOutsideCancel)

    // Cancel drag gracefully if the dragged tab disappears from the list mid-gesture.
    LaunchedEffect(slots) {
        val key = dragState.draggedKey
        if (key != null && slots.none { it.primaryUri == key }) {
            val wasOutside = dragState.mode == TabDragMode.DRAG_OUTSIDE
            dragState.endDrag(commitReorder = false)
            if (wasOutside) latestOutsideCancel?.invoke()
        }
    }

    val scroll = rememberScrollState()
    val outsideEnterPx = with(density) { DRAG_OUTSIDE_ENTER_THRESHOLD.toPx() }
    val outsideExitPx = with(density) { DRAG_OUTSIDE_EXIT_THRESHOLD.toPx() }
    val hotZonePx = with(density) { AUTO_SCROLL_HOT_ZONE.toPx() }
    val minScrollSpeedPxPerSec = with(density) { 180.dp.toPx() }
    val maxScrollSpeedPxPerSec = with(density) { 740.dp.toPx() }

    // Continuous frame-synced edge auto-scroll while dragging horizontally near viewport ends.
    LaunchedEffect(dragState.draggedKey, dragState.mode) {
        if (dragState.draggedKey == null || dragState.mode != TabDragMode.REORDER) return@LaunchedEffect
        var lastNanos = 0L
        while (isActive) {
            withFrameNanos { now ->
                val dt = if (lastNanos == 0L) 0f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = now
                if (dt > 0f) {
                    val vp = dragState.viewportRootRect
                    if (vp.width > hotZonePx * 2f) {
                        val px = dragState.pointerRoot.x
                        val leftDepth = ((vp.left + hotZonePx) - px).coerceAtLeast(0f)
                        val rightDepth = (px - (vp.right - hotZonePx)).coerceAtLeast(0f)
                        val delta = when {
                            leftDepth > 0f && scroll.value > 0 -> {
                                val t = (leftDepth / hotZonePx).coerceIn(0f, 1f)
                                -(minScrollSpeedPxPerSec + (maxScrollSpeedPxPerSec - minScrollSpeedPxPerSec) * t) * dt
                            }
                            rightDepth > 0f && scroll.value < scroll.maxValue -> {
                                val t = (rightDepth / hotZonePx).coerceIn(0f, 1f)
                                +(minScrollSpeedPxPerSec + (maxScrollSpeedPxPerSec - minScrollSpeedPxPerSec) * t) * dt
                            }
                            else -> 0f
                        }
                        if (delta != 0f) {
                            scroll.dispatchRawDelta(delta)
                        }
                    }
                }
            }
        }
    }

    val barShape = CircleShape
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(TAB_BAR_HEIGHT)
            .onGloballyPositioned { dragState.tabBarRootRect = it.boundsInRoot() },
    ) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .liquidGlassSurface(shape = barShape, elevation = 14.dp, strong = false, blurRadius = 16.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalInsideLiquidGlassSurface provides true) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onGloballyPositioned { dragState.viewportRootRect = it.boundsInRoot() },
            ) {
                if (slots.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = stringResource(R.string.tabs_empty_hint),
                            color = palette.textDim.toComposeColor().copy(alpha = 0.75f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    val stripViewportWidth = maxWidth
                    val totalUnits = slots.sumOf {
                        if (it is TabSlot.Pair) SPLIT_WIDTH_MULTIPLIER.toDouble() else 1.0
                    }.coerceAtLeast(1.0)
                    val totalGapsDp = TAB_GAP * (slots.size - 1).coerceAtLeast(0)
                    val availableDp = (stripViewportWidth - STRIP_START_PAD - STRIP_END_PAD - totalGapsDp)
                        .coerceAtLeast(TAB_MIN_WIDTH)
                    val baseTabWidth = (availableDp / totalUnits.toFloat()).coerceIn(TAB_MIN_WIDTH, TAB_MAX_WIDTH)
                    val startPadPx = with(density) { STRIP_START_PAD.toPx() }
                    val endPadPx = with(density) { STRIP_END_PAD.toPx() }
                    val gapPx = with(density) { TAB_GAP.toPx() }
                    val slotWidthsDp = remember(slots, baseTabWidth) {
                        slots.map { slot ->
                            if (slot is TabSlot.Pair) baseTabWidth * SPLIT_WIDTH_MULTIPLIER else baseTabWidth
                        }
                    }
                    val geometry = remember(slotWidthsDp, startPadPx, endPadPx, gapPx, density) {
                        val pxWidths = FloatArray(slotWidthsDp.size) { i ->
                            with(density) { slotWidthsDp[i].toPx() }
                        }
                        TabReorderMath.layoutSlots(pxWidths, startPadPx, endPadPx, gapPx)
                    }

                    // Keep the active tab in view only when it is clipped outside the viewport.
                    val viewportWidthPx = with(density) { maxWidth.toPx() }
                    LaunchedEffect(activeSlotIndex, slots.size, viewportWidthPx) {
                        if (dragState.isDragging) return@LaunchedEffect
                        if (activeSlotIndex !in geometry.leftPx.indices) return@LaunchedEffect
                        val slotLeft = geometry.leftPx[activeSlotIndex]
                        val slotRight = slotLeft + geometry.widthPx[activeSlotIndex]
                        val viewLeft = scroll.value.toFloat()
                        val viewRight = viewLeft + viewportWidthPx
                        val pad = with(density) { 24.dp.toPx() }
                        when {
                            slotLeft < viewLeft -> scroll.animateScrollTo((slotLeft - pad).roundToInt().coerceAtLeast(0))
                            slotRight > viewRight -> scroll.animateScrollTo((slotRight - viewportWidthPx + pad).roundToInt().coerceAtLeast(0))
                        }
                    }

                    val draggedIndex = dragState.draggedKey?.let { key ->
                        slots.indexOfFirst { it.primaryUri == key }.takeIf { it >= 0 }
                    }
                    val fingerContentX = (dragState.pointerRoot.x - dragState.viewportRootRect.left) + scroll.value.toFloat()
                    val draggedClampedLeft = if (draggedIndex != null && dragState.mode == TabDragMode.REORDER) {
                        val rawLeft = fingerContentX - dragState.grabOffsetWithinSlotX
                        TabReorderMath.clampedDraggedLeftPx(
                            geometry, draggedIndex, rawLeft, startPadPx, endPadPx,
                        )
                    } else {
                        0f
                    }
                    val draggedTranslationX = if (draggedIndex != null && dragState.mode == TabDragMode.REORDER) {
                        draggedClampedLeft - geometry.leftPx[draggedIndex]
                    } else {
                        0f
                    }
                    val targetSlotIndex = if (draggedIndex != null && dragState.mode == TabDragMode.REORDER) {
                        TabReorderMath.targetSlotIndex(geometry, draggedIndex, draggedClampedLeft)
                    } else {
                        draggedIndex ?: -1
                    }

                    // Nectarlink-inspired zero-recomposition sliding active tab pill:
                    // Animates left X and width with interruptible spring physics and draws strictly
                    // inside drawBehind so switching tabs causes ZERO recomposition or relayout!
                    val activePillX = remember { Animatable(0f) }
                    val activePillW = remember { Animatable(0f) }
                    var activePillInit by remember { mutableStateOf(false) }
                    val activeGeomLeft = if (activeSlotIndex in geometry.leftPx.indices) geometry.leftPx[activeSlotIndex] else null
                    val activeGeomWidth = if (activeSlotIndex in geometry.widthPx.indices) geometry.widthPx[activeSlotIndex] else null
                    LaunchedEffect(activeSlotIndex, activeGeomLeft, activeGeomWidth, dragState.isDragging) {
                        val tx = activeGeomLeft ?: return@LaunchedEffect
                        val tw = activeGeomWidth ?: return@LaunchedEffect
                        if (!activePillInit || tokens.reduceMotion || dragState.isDragging) {
                            activePillX.snapTo(tx)
                            activePillW.snapTo(tw)
                            activePillInit = true
                        } else {
                            launch { activePillX.animateTo(tx, ACTIVE_PILL_SPRING) }
                            launch { activePillW.animateTo(tw, ACTIVE_PILL_SPRING) }
                        }
                    }

                    val pillTopColor = if (tokens.isDark) Color(0xD6363C4E) else Color(0xF5FFFFFF)
                    val pillBotColor = if (tokens.isDark) Color(0xC2252A38) else Color(0xE8EFF5FF)
                    val pillAccentTint = tokens.accent.copy(alpha = if (tokens.isDark) 0.16f else 0.08f)
                    val pillRimColor = tokens.glassSpecularTop
                    val pillAccentRim = tokens.accent.copy(alpha = if (tokens.isDark) 0.38f else 0.24f)
                    val pillShadowColor = if (tokens.isDark) Color(0x45000000) else Color(0x1C0F172A)
                    val dividerColor = tokens.separator.copy(alpha = if (tokens.isDark) 0.55f else 0.45f)

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .fadeEdges(scroll)
                            .horizontalScroll(scroll),
                    ) {
                        Box(
                            modifier = Modifier
                                .widthIn(min = stripViewportWidth)
                                .fillMaxHeight()
                                .drawBehind {
                                    // Subtle hairline vertical separators between adjacent inactive tabs (Safari/iPadOS style)
                                    if (!dragState.isDragging && slots.size > 1) {
                                        val divH = 16.dp.toPx()
                                        val divTop = (size.height - divH) * 0.5f
                                        val divW = 1.dp.toPx()
                                        for (i in 0 until slots.size - 1) {
                                            if (i == activeSlotIndex || i + 1 == activeSlotIndex) continue
                                            val cx = geometry.leftPx[i] + geometry.widthPx[i] + geometry.gapPx * 0.5f
                                            drawRoundRect(
                                                color = dividerColor,
                                                topLeft = Offset(cx - divW * 0.5f, divTop),
                                                size = Size(divW, divH),
                                                cornerRadius = CornerRadius(divW * 0.5f, divW * 0.5f),
                                            )
                                        }
                                    }

                                    // Smoothly gliding active pill drawn strictly in draw phase (0 recomposition!)
                                    if (activePillInit && activeSlotIndex in geometry.leftPx.indices && !dragState.isDragging) {
                                        val pw = activePillW.value
                                        if (pw > 2f) {
                                            val ph = TAB_PILL_HEIGHT.toPx()
                                            val px = activePillX.value
                                            val py = (size.height - ph) * 0.5f
                                            val r = ph * 0.5f
                                            val cr = CornerRadius(r, r)
                                            // Soft ambient elevation under the active pill
                                            drawRoundRect(
                                                color = pillShadowColor,
                                                topLeft = Offset(px, py + 1.5.dp.toPx()),
                                                size = Size(pw, ph),
                                                cornerRadius = cr,
                                            )
                                            // Luminous vertical glass pill fill + subtle accent sheen
                                            drawRoundRect(
                                                brush = Brush.verticalGradient(
                                                    colors = listOf(pillTopColor, pillBotColor),
                                                    startY = py,
                                                    endY = py + ph,
                                                ),
                                                topLeft = Offset(px, py),
                                                size = Size(pw, ph),
                                                cornerRadius = cr,
                                            )
                                            drawRoundRect(
                                                color = pillAccentTint,
                                                topLeft = Offset(px, py),
                                                size = Size(pw, ph),
                                                cornerRadius = cr,
                                            )
                                            // Crisp top-left specular rim + subtle accent ring
                                            val strokePx = 1.dp.toPx()
                                            drawRoundRect(
                                                color = pillRimColor,
                                                topLeft = Offset(px + strokePx * 0.5f, py + strokePx * 0.5f),
                                                size = Size((pw - strokePx).coerceAtLeast(0f), (ph - strokePx).coerceAtLeast(0f)),
                                                cornerRadius = cr,
                                                style = Stroke(width = strokePx),
                                            )
                                            drawRoundRect(
                                                color = pillAccentRim,
                                                topLeft = Offset(px + strokePx * 0.5f, py + strokePx * 0.5f),
                                                size = Size((pw - strokePx).coerceAtLeast(0f), (ph - strokePx).coerceAtLeast(0f)),
                                                cornerRadius = cr,
                                                style = Stroke(width = 0.6.dp.toPx()),
                                            )
                                        }
                                    }
                                },
                        ) {

                            // Subtle tinted drop-slot pill seated inside the opened physical gap.
                            if (draggedIndex != null && dragState.mode == TabDragMode.REORDER && targetSlotIndex in geometry.leftPx.indices) {
                                val rawGapLeft = TabReorderMath.gapLeftPx(geometry, draggedIndex, targetSlotIndex)
                                val animatedGapLeft by animateFloatAsState(
                                    targetValue = rawGapLeft,
                                    animationSpec = GAP_INDICATOR_SPRING,
                                    label = "tabDropGapX",
                                )
                                val gapWidthDp = slotWidthsDp[draggedIndex]
                                DropSlotIndicator(
                                    width = gapWidthDp,
                                    offsetXPx = animatedGapLeft,
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .zIndex(0f),
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .zIndex(1f)
                                    .padding(start = STRIP_START_PAD, end = STRIP_END_PAD),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(TAB_GAP),
                            ) {
                                slots.forEachIndexed { slotIndex, slot ->
                                    key(slot.primaryUri) {
                                        val isDragged = draggedIndex == slotIndex
                                        val targetDisp = if (draggedIndex != null && dragState.mode == TabDragMode.REORDER && !isDragged) {
                                            TabReorderMath.siblingDisplacementPx(geometry, draggedIndex, targetSlotIndex, slotIndex)
                                        } else {
                                            0f
                                        }
                                        val siblingAnim = remember { Animatable(0f) }
                                        LaunchedEffect(dragState.isDragging, dragState.mode, dragState.commitSeq, targetDisp) {
                                            if (!dragState.isDragging && dragState.snapOnIdle) {
                                                siblingAnim.snapTo(0f)
                                            } else {
                                                siblingAnim.animateTo(targetDisp, SIBLING_SLIDE_SPRING)
                                            }
                                        }

                                        val scaleTarget = when {
                                            isDragged && dragState.mode == TabDragMode.REORDER -> 1.04f
                                            isDragged && dragState.mode == TabDragMode.DRAG_OUTSIDE -> 0.92f
                                            else -> 1f
                                        }
                                        val animatedScale by animateFloatAsState(
                                            targetValue = scaleTarget,
                                            animationSpec = spring(dampingRatio = 0.78f, stiffness = 560f),
                                            label = "tabDragScale",
                                        )
                                        val alphaTarget = if (isDragged && dragState.mode == TabDragMode.DRAG_OUTSIDE) 0.28f else 1f
                                        val animatedAlpha by animateFloatAsState(
                                            targetValue = alphaTarget,
                                            animationSpec = tween(140),
                                            label = "tabDragAlpha",
                                        )

                                        val latestSlot by rememberUpdatedState(slot)
                                        val latestIndex by rememberUpdatedState(slotIndex)
                                        val latestGeometry by rememberUpdatedState(geometry)
                                        val latestSlotsSize by rememberUpdatedState(slots.size)
                                        val latestOnMoveTab by rememberUpdatedState(onMoveTab)
                                        val latestCanDragOutside by rememberUpdatedState(canDragOutside)
                                        val latestOutsideUpdate by rememberUpdatedState(onDragOutsideUpdate)
                                        val latestOutsideDrop by rememberUpdatedState(onDragOutsideDrop)
                                        val latestOutsideCancelCb by rememberUpdatedState(onDragOutsideCancel)
                                        var slotCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

                                        // Outer un-translated box owns coordinates & pointerInput so
                                        // graphicsLayer transforms never feed back into pointer deltas.
                                        Box(
                                            modifier = Modifier
                                                .width(slotWidthsDp[slotIndex])
                                                .height(TAB_PILL_HEIGHT)
                                                .zIndex(if (isDragged) 10f else 1f)
                                                .onGloballyPositioned { slotCoords = it }
                                                .pointerInput(slot.primaryUri) {
                                                    detectDragGesturesAfterLongPress(
                                                        onDragStart = { localStart ->
                                                            val coords = slotCoords?.takeIf { it.isAttached }
                                                            val idx = latestIndex
                                                            val geom = latestGeometry
                                                            val startRoot = coords?.localToRoot(localStart) ?: Offset(
                                                                dragState.viewportRootRect.left +
                                                                    (geom.leftPx.getOrElse(idx) { 0f } - scroll.value) + localStart.x,
                                                                dragState.tabBarRootRect.center.y,
                                                            )
                                                            val slotWidth = geom.widthPx.getOrElse(idx) { size.width.toFloat() }
                                                            val grabbed = when (val s = latestSlot) {
                                                                is TabSlot.Single -> s.tab
                                                                is TabSlot.Pair -> if (localStart.x < slotWidth * 0.5f) s.leftTab else s.rightTab
                                                            }
                                                            dragState.startDrag(
                                                                key = latestSlot.primaryUri,
                                                                tab = grabbed,
                                                                grabOffsetX = localStart.x.coerceIn(0f, slotWidth),
                                                                startPointerRoot = startRoot,
                                                            )
                                                        },
                                                        onDragEnd = {
                                                            val mode = dragState.mode
                                                            val grabbed = dragState.grabbedTab
                                                            val pointer = dragState.pointerRoot
                                                            val fromIdx = latestIndex
                                                            val geom = latestGeometry
                                                            val currentFingerContentX =
                                                                (pointer.x - dragState.viewportRootRect.left) + scroll.value.toFloat()
                                                            val liveTarget = if (mode == TabDragMode.REORDER && fromIdx in geom.leftPx.indices) {
                                                                val rawLeft = currentFingerContentX - dragState.grabOffsetWithinSlotX
                                                                val clampedLeft = TabReorderMath.clampedDraggedLeftPx(
                                                                    geom, fromIdx, rawLeft, startPadPx, endPadPx,
                                                                )
                                                                TabReorderMath.targetSlotIndex(geom, fromIdx, clampedLeft)
                                                            } else {
                                                                fromIdx
                                                            }
                                                            val shouldCommit = mode == TabDragMode.REORDER &&
                                                                latestSlotsSize > 1 &&
                                                                liveTarget != fromIdx
                                                            dragState.endDrag(commitReorder = shouldCommit)
                                                            when {
                                                                mode == TabDragMode.DRAG_OUTSIDE && grabbed != null -> {
                                                                    latestOutsideDrop?.invoke(grabbed, pointer)
                                                                }
                                                                shouldCommit -> {
                                                                    latestOnMoveTab(fromIdx, liveTarget)
                                                                }
                                                            }
                                                        },
                                                        onDragCancel = {
                                                            val wasOutside = dragState.mode == TabDragMode.DRAG_OUTSIDE
                                                            dragState.endDrag(commitReorder = false)
                                                            if (wasOutside) latestOutsideCancelCb?.invoke()
                                                        },
                                                    ) { change, dragAmount ->
                                                        change.consume()
                                                        val coords = slotCoords?.takeIf { it.isAttached }
                                                        val nextRoot = coords?.localToRoot(change.position)
                                                            ?: (dragState.pointerRoot + dragAmount)
                                                        val grabbedForDrag = dragState.grabbedTab
                                                        val allowOutside = (latestOutsideUpdate != null || latestOutsideDrop != null) &&
                                                            (grabbedForDrag == null || latestCanDragOutside(grabbedForDrag))
                                                        dragState.updatePointer(
                                                            nextPointerRoot = nextRoot,
                                                            allowDragOutside = allowOutside,
                                                            outsideEnterPx = outsideEnterPx,
                                                            outsideExitPx = outsideExitPx,
                                                            onOutsideUpdate = { tab, pt -> latestOutsideUpdate?.invoke(tab, pt) },
                                                            onOutsideCancel = { latestOutsideCancelCb?.invoke() },
                                                        )
                                                    }
                                                },
                                        ) {
                                            val visualTx = when {
                                                isDragged && dragState.mode == TabDragMode.REORDER -> draggedTranslationX
                                                isDragged -> 0f
                                                !dragState.isDragging && dragState.snapOnIdle -> 0f
                                                else -> siblingAnim.value
                                            }
                                            val showInlineMenu = slotWidthsDp[slotIndex] >= INLINE_MENU_MIN_WIDTH
                                            var inlineMenuOpen by remember { mutableStateOf(false) }

                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .graphicsLayer {
                                                        translationX = visualTx
                                                        scaleX = animatedScale
                                                        scaleY = animatedScale
                                                        alpha = animatedAlpha
                                                    }
                                                    .then(
                                                        if (isDragged && dragState.mode == TabDragMode.REORDER) {
                                                            Modifier
                                                                .shadow(8.dp, MaterialTheme.shapes.small)
                                                                .clip(MaterialTheme.shapes.small)
                                                                .background(LocalAppleTokens.current.glassStrongTop)
                                                        } else {
                                                            Modifier
                                                        },
                                                    ),
                                            ) {
                                                when (slot) {
                                                    is TabSlot.Single -> {
                                                        val isFocused = activeUri != null && sameDocument(slot.tab.uri, activeUri)
                                                        val isOnScreen = visibleUris.any { sameDocument(slot.tab.uri, it) }
                                                        SingleTabPill(
                                                            tab = slot.tab,
                                                            focused = isFocused,
                                                            lifted = isDragged && dragState.mode == TabDragMode.REORDER,
                                                            showMore = isFocused && showInlineMenu,
                                                            onSelect = { onSelectTab(slot.tab) },
                                                            onMore = { inlineMenuOpen = true },
                                                            onClose = { onCloseTab(slot.tab) },
                                                        )
                                                        if (inlineMenuOpen) {
                                                            InlineTabDropdown(
                                                                slot = slot,
                                                                slotIndex = slotIndex,
                                                                canSplit = activeUri != null && !isOnScreen,
                                                                canFloat = !isOnScreen && canOpenInFloating(slot.tab),
                                                                focusedUri = activeUri,
                                                                sameDocument = sameDocument,
                                                                onDismiss = { inlineMenuOpen = false },
                                                                onOpenInSplit = onOpenInSplit,
                                                                onOpenInFloating = onOpenInFloating,
                                                                onSwapSplitSides = onSwapSplitSides,
                                                                onUnsplitTab = onUnsplitTab,
                                                                onMoveTabFirst = onMoveTabFirst,
                                                                onColorTab = onColorTab,
                                                                onCloseTab = onCloseTab,
                                                            )
                                                        }
                                                    }
                                                    is TabSlot.Pair -> {
                                                        val left = slot.leftTab
                                                        val right = slot.rightTab
                                                        val focusedHalf = when {
                                                            activeUri != null && sameDocument(left.uri, activeUri) -> 0
                                                            activeUri != null && sameDocument(right.uri, activeUri) -> 1
                                                            else -> -1
                                                        }
                                                        val pairOnScreen = slot.tabs.any { t -> visibleUris.any { sameDocument(t.uri, it) } }
                                                        PairedTabPill(
                                                            left = left,
                                                            right = right,
                                                            focusedHalf = focusedHalf,
                                                            lifted = isDragged && dragState.mode == TabDragMode.REORDER,
                                                            showMore = focusedHalf >= 0 && showInlineMenu,
                                                            onSelect = onSelectTab,
                                                            onMore = { inlineMenuOpen = true },
                                                            onUnsplit = { onUnsplitTab(slot.first) },
                                                        )
                                                        if (inlineMenuOpen) {
                                                            InlineTabDropdown(
                                                                slot = slot,
                                                                slotIndex = slotIndex,
                                                                canSplit = false,
                                                                canFloat = !pairOnScreen && canOpenInFloating(slot.lead),
                                                                focusedUri = activeUri,
                                                                sameDocument = sameDocument,
                                                                onDismiss = { inlineMenuOpen = false },
                                                                onOpenInSplit = onOpenInSplit,
                                                                onOpenInFloating = onOpenInFloating,
                                                                onSwapSplitSides = onSwapSplitSides,
                                                                onUnsplitTab = onUnsplitTab,
                                                                onMoveTabFirst = onMoveTabFirst,
                                                                onColorTab = onColorTab,
                                                                onCloseTab = onCloseTab,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            TabCounterButton(
                tabs = tabs,
                slots = slots,
                activeUri = activeUri,
                visibleUris = visibleUris,
                sameDocument = sameDocument,
                onSelectTab = onSelectTab,
                onCloseTab = onCloseTab,
                onMoveTabFirst = onMoveTabFirst,
                onOpenInSplit = onOpenInSplit,
                onOpenInFloating = onOpenInFloating,
                canOpenInFloating = canOpenInFloating,
                onSwapSplitSides = onSwapSplitSides,
                onUnsplitTab = onUnsplitTab,
                onCloseSplit = onCloseSplit,
                onColorTab = onColorTab,
                onCloseAllTabs = onCloseAllTabs,
                onOpenNote = onOpenNote,
            )
        }
        }
    }

    // Floating translucent ghost badge when dragging a tab downward outside the strip.
    // Anchored inside the same root Box whose boundsInRoot() provides tabBarRootRect so
    // anchorBounds aligns 1-to-1 with tabBarRootTopLeft across edge-to-edge and inset windows.
    val outsideTab = dragState.grabbedTab
    if (dragState.mode == TabDragMode.DRAG_OUTSIDE && outsideTab != null) {
        DragOutsideGhostPopup(
            tab = outsideTab,
            pointerRoot = dragState.pointerRoot,
            tabBarRootTopLeft = dragState.tabBarRootRect.topLeft,
        )
    }
    }
}

/** Subtle accent-tinted rounded drop-slot pill rendered inside the opened reorder gap. */
@Composable
private fun DropSlotIndicator(
    width: Dp,
    offsetXPx: Float,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val accent = palette.accent.toComposeColor()
    val fill = accent.copy(alpha = if (palette.isDark) 0.16f else 0.11f)
    val strokeColor = accent.copy(alpha = 0.65f)
    Box(
        modifier = modifier
            .graphicsLayer { translationX = offsetXPx }
            .width(width)
            .height(TAB_PILL_HEIGHT)
            .drawBehind {
                val radius = 8.dp.toPx()
                val dash = 5.dp.toPx()
                val gap = 4.dp.toPx()
                val inset = 1.dp.toPx()
                val rectSize = Size(
                    (size.width - inset * 2f).coerceAtLeast(0f),
                    (size.height - inset * 2f).coerceAtLeast(0f),
                )
                drawRoundRect(
                    color = fill,
                    topLeft = Offset(inset, inset),
                    size = rectSize,
                    cornerRadius = CornerRadius(radius, radius),
                )
                drawRoundRect(
                    color = strokeColor,
                    topLeft = Offset(inset, inset),
                    size = rectSize,
                    cornerRadius = CornerRadius(radius, radius),
                    style = Stroke(
                        width = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, gap), 0f),
                    ),
                )
            },
    )
}

/** Compact floating translucent ghost badge shown under the pointer when dragging outside the strip. */
@Composable
private fun DragOutsideGhostPopup(
    tab: OpenTab,
    pointerRoot: Offset,
    tabBarRootTopLeft: Offset,
) {
    val palette = LocalPalette.current
    val accent = palette.accent.toComposeColor()
    val density = LocalDensity.current
    val yLiftPx = with(density) { 44.dp.roundToPx() }
    val positionProvider = remember(pointerRoot, tabBarRootTopLeft, yLiftPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val pointerWindowX = pointerRoot.x + (anchorBounds.left - tabBarRootTopLeft.x)
                val pointerWindowY = pointerRoot.y + (anchorBounds.top - tabBarRootTopLeft.y)
                val x = (pointerWindowX.roundToInt() - popupContentSize.width / 2)
                    .coerceIn(8, (windowSize.width - popupContentSize.width - 8).coerceAtLeast(8))
                val y = (pointerWindowY.roundToInt() - popupContentSize.height / 2 - yLiftPx)
                    .coerceIn(8, (windowSize.height - popupContentSize.height - 8).coerceAtLeast(8))
                return IntOffset(x, y)
            }
        }
    }
    Popup(
        popupPositionProvider = positionProvider,
        properties = DRAG_GHOST_POPUP_PROPS,
    ) {
        val shape = RoundedCornerShape(16.dp)
        Row(
            modifier = Modifier
                .widthIn(min = 136.dp, max = 236.dp)
                .liquidGlassSurface(shape = shape, elevation = 14.dp, strong = true)
                .border(1.5.dp, accent, shape)
                .padding(horizontal = 13.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = docKindIcon(tab.name),
                contentDescription = null,
                tint = tab.color?.let { tabTint(it, palette) } ?: accent,
                modifier = Modifier.size(16.dp),
            )
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = cleanTabTitle(tab.name, stringResource(R.string.untitled)),
                    color = palette.text.toComposeColor(),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.tabs_drag_to_split_hint),
                    color = accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SingleTabPill(
    tab: OpenTab,
    focused: Boolean,
    lifted: Boolean,
    showMore: Boolean,
    onSelect: () -> Unit,
    onMore: () -> Unit,
    onClose: () -> Unit,
) {
    val palette = LocalPalette.current
    val tokens = LocalAppleTokens.current
    val shape = CircleShape
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale = animateFloatAsState(
        targetValue = if (pressed && !tokens.reduceMotion) 0.96f else 1f,
        animationSpec = AppleMotion.press(),
        label = "tabPressScale",
    )
    val bgColor = when {
        lifted -> tokens.glassStrongTop
        else -> Color.Transparent // active pill glides smoothly underneath via drawBehind
    }
    val borderColor = when {
        lifted -> tokens.accent
        else -> Color.Transparent
    }
    val fgColor by animateColorAsState(
        targetValue = if (focused) tokens.textPrimary else tokens.textSecondary,
        animationSpec = tween(160),
        label = "tabFg",
    )
    val iconTint by animateColorAsState(
        targetValue = tab.color?.let { tabTint(it, palette) } ?: if (focused) tokens.accentText else tokens.textSecondary,
        animationSpec = tween(160),
        label = "tabIcon",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val s = pressScale.value
                scaleX = s
                scaleY = s
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(bgColor)
                .then(if (lifted) Modifier.border(1.5.dp, borderColor, shape) else Modifier)
                .stylusHoverGlass(shape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Tab,
                    onClick = onSelect,
                )
                .padding(start = 10.dp, end = if (focused) 4.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = docKindIcon(tab.name),
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(14.5.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = cleanTabTitle(tab.name, stringResource(R.string.untitled)),
                color = fgColor,
                fontSize = 12.5.sp,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // Keep inactive tabs clean & spacious so titles stay readable; show quick options & close on the active tab.
            if (focused && showMore) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .stylusHoverGlass(CircleShape)
                        .clickable(role = Role.Button, onClick = onMore),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = TabIcons.more,
                        contentDescription = stringResource(R.string.tabs_options),
                        tint = fgColor.copy(alpha = 0.72f),
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
            if (focused) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .stylusHoverGlass(CircleShape)
                        .clickable(role = Role.Button, onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = TabIcons.close,
                        contentDescription = stringResource(R.string.tabs_close_tab),
                        tint = fgColor.copy(alpha = 0.72f),
                        modifier = Modifier.size(12.5.dp),
                    )
                }
            }
        }
        tab.color?.let { c ->
            TabColorStripe(
                color = tabTint(c, palette),
                modifier = Modifier.align(Alignment.TopCenter),
                horizontalInset = 14.dp,
            )
        }
    }
}

@Composable
private fun PairedTabPill(
    left: OpenTab,
    right: OpenTab,
    focusedHalf: Int,
    lifted: Boolean,
    showMore: Boolean,
    onSelect: (OpenTab) -> Unit,
    onMore: () -> Unit,
    onUnsplit: () -> Unit,
) {
    val palette = LocalPalette.current
    val tokens = LocalAppleTokens.current
    val shape = CircleShape
    val shown = focusedHalf >= 0
    val bgColor = when {
        lifted -> tokens.glassStrongTop
        else -> Color.Transparent
    }
    val borderColor = when {
        lifted -> tokens.accent
        else -> Color.Transparent
    }
    val activeFg = tokens.textPrimary
    val dimFg = tokens.textSecondary

    Row(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(bgColor)
            .then(if (lifted) Modifier.border(1.5.dp, borderColor, shape) else Modifier)
            .stylusHoverGlass(shape)
            .padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        @Composable
        fun HalfCell(tab: OpenTab, active: Boolean) {
            val cellFg = if (active) activeFg else dimFg
            val halfBg = if (shown && active) {
                palette.accent.toComposeColor().copy(alpha = if (palette.isDark) 0.14f else 0.09f)
            } else {
                Color.Transparent
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(halfBg)
                    .clickable(role = Role.Tab) { onSelect(tab) },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 8.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = docKindIcon(tab.name),
                        contentDescription = null,
                        tint = tab.color?.let { tabTint(it, palette) } ?: cellFg,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = cleanTabTitle(tab.name, stringResource(R.string.untitled)),
                        color = cellFg,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                tab.color?.let { c ->
                    TabColorStripe(
                        color = tabTint(c, palette),
                        modifier = Modifier.align(Alignment.TopCenter),
                        horizontalInset = 8.dp,
                    )
                }
            }
        }

        HalfCell(left, focusedHalf == 0)
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(16.dp)
                .background(palette.border.toComposeColor().copy(alpha = 0.85f)),
        )
        HalfCell(right, focusedHalf == 1)

        if (showMore) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onMore),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = TabIcons.more,
                    contentDescription = stringResource(R.string.tabs_options),
                    tint = dimFg,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onUnsplit),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = TabIcons.close,
                contentDescription = stringResource(R.string.tabs_unsplit_tab),
                tint = dimFg,
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

@Composable
private fun TabColorStripe(
    color: Color,
    modifier: Modifier = Modifier,
    horizontalInset: Dp = 10.dp,
) {
    Box(
        modifier = modifier
            .padding(horizontal = horizontalInset)
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(bottomStart = 2.dp, bottomEnd = 2.dp))
            .background(color),
    )
}

@Composable
private fun InlineTabDropdown(
    slot: TabSlot,
    slotIndex: Int,
    canSplit: Boolean,
    canFloat: Boolean,
    focusedUri: String?,
    sameDocument: (String, String) -> Boolean,
    onDismiss: () -> Unit,
    onOpenInSplit: (OpenTab) -> Unit,
    onOpenInFloating: ((OpenTab) -> Unit)?,
    onSwapSplitSides: (OpenTab) -> Unit,
    onUnsplitTab: (OpenTab) -> Unit,
    onMoveTabFirst: (OpenTab) -> Unit,
    onColorTab: (OpenTab, Rgba?) -> Unit,
    onCloseTab: (OpenTab) -> Unit,
) {
    var pickingColor by remember { mutableStateOf(false) }
    DropdownMenu(
        expanded = true,
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        containerColor = panelColors().sheet,
    ) {
        if (pickingColor) {
            TabColorSwatchMenuContent(
                currentColor = slot.lead.color ?: (slot as? TabSlot.Pair)?.second?.color,
                hasAnyColor = slot.tabs.any { it.color != null },
                onBack = { pickingColor = false },
                onPick = { color ->
                    onDismiss()
                    applyColorToSlot(slot, color, onColorTab)
                },
            )
        } else {
            TabActionMenuContent(
                slot = slot,
                slotIndex = slotIndex,
                canSplit = canSplit,
                canFloat = canFloat,
                focusedUri = focusedUri,
                sameDocument = sameDocument,
                onBack = null,
                onOpenInSplit = { onDismiss(); onOpenInSplit(it) },
                onOpenInFloating = onOpenInFloating?.let { cb -> { tab -> onDismiss(); cb(tab) } },
                onSwapSplitSides = { onDismiss(); onSwapSplitSides(it) },
                onUnsplitTab = { onDismiss(); onUnsplitTab(it) },
                onMoveTabFirst = { onDismiss(); onMoveTabFirst(it) },
                onShowColors = { pickingColor = true },
                onCloseTab = { onDismiss(); onCloseTab(it) },
            )
        }
    }
}

/** Right-side boxed tab counter button + overflow menu listing all tabs and per-tab 3-dot actions. */
@Composable
private fun TabCounterButton(
    tabs: List<OpenTab>,
    slots: List<TabSlot>,
    activeUri: String?,
    visibleUris: List<String>,
    sameDocument: (String, String) -> Boolean,
    onSelectTab: (OpenTab) -> Unit,
    onCloseTab: (OpenTab) -> Unit,
    onMoveTabFirst: (OpenTab) -> Unit,
    onOpenInSplit: (OpenTab) -> Unit,
    onOpenInFloating: ((OpenTab) -> Unit)?,
    canOpenInFloating: (OpenTab) -> Boolean,
    onSwapSplitSides: (OpenTab) -> Unit,
    onUnsplitTab: (OpenTab) -> Unit,
    onCloseSplit: (() -> Unit)?,
    onColorTab: (OpenTab, Rgba?) -> Unit,
    onCloseAllTabs: () -> Unit,
    onOpenNote: () -> Unit,
) {
    val palette = LocalPalette.current
    val density = LocalDensity.current
    var menuOpen by remember { mutableStateOf(false) }
    var actingSlotUri by remember { mutableStateOf<String?>(null) }
    var pickingColors by remember { mutableStateOf(false) }

    LaunchedEffect(menuOpen) {
        if (!menuOpen) {
            actingSlotUri = null
            pickingColors = false
        }
    }

    val tokens = LocalAppleTokens.current
    val textColor = tokens.textPrimary
    val countText = if (tabs.size > 99) "\u221E" else tabs.size.toString()

    Row(
        modifier = Modifier
            .fillMaxHeight()
            .padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .padding(end = 4.dp)
                .width(1.dp)
                .height(18.dp)
                .background(tokens.separator.copy(alpha = 0.7f)),
        )
        Box(contentAlignment = Alignment.Center) {
        Tooltip(stringResource(R.string.tabs_all_tabs)) {
            Row(
                modifier = Modifier
                    .height(30.dp)
                    .clip(CircleShape)
                    .background(tokens.glassInnerTile.copy(alpha = if (tokens.isDark) 0.52f else 0.65f))
                    .border(0.75.dp, tokens.glassInnerRim.copy(alpha = if (tokens.isDark) 0.45f else 0.75f), CircleShape)
                    .stylusHoverGlass(CircleShape)
                    .applePressClickable(pressedScale = 0.94f, haptic = true, role = Role.Button) { menuOpen = true }
                    .padding(start = 9.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = countText,
                    color = textColor,
                    fontSize = if (tabs.size > 99) 13.sp else 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(
                        fontFeatureSettings = "tnum",
                        lineHeight = if (tabs.size > 99) 14.sp else 13.sp,
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both,
                        ),
                    ),
                )
                Icon(
                    imageVector = TabIcons.chevronDown,
                    contentDescription = null,
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }

        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            shape = MaterialTheme.shapes.large,
            containerColor = panelColors().sheet,
        ) {
            val actingIndex = actingSlotUri?.let { uri ->
                slots.indexOfFirst { sameDocument(it.primaryUri, uri) }.takeIf { it >= 0 }
            }
            val actingSlot = actingIndex?.let { slots[it] }

            when {
                actingSlot != null && pickingColors -> {
                    TabColorSwatchMenuContent(
                        currentColor = actingSlot.lead.color ?: (actingSlot as? TabSlot.Pair)?.second?.color,
                        hasAnyColor = actingSlot.tabs.any { it.color != null },
                        onBack = { pickingColors = false },
                        onPick = { color ->
                            menuOpen = false
                            applyColorToSlot(actingSlot, color, onColorTab)
                        },
                    )
                }
                actingSlot != null -> {
                    val isOnScreen = actingSlot.tabs.any { t -> visibleUris.any { sameDocument(t.uri, it) } }
                    TabActionMenuContent(
                        slot = actingSlot,
                        slotIndex = actingIndex,
                        canSplit = activeUri != null && !isOnScreen,
                        canFloat = !isOnScreen && canOpenInFloating(actingSlot.lead),
                        focusedUri = activeUri,
                        sameDocument = sameDocument,
                        onBack = { actingSlotUri = null },
                        onOpenInSplit = { menuOpen = false; onOpenInSplit(it) },
                        onOpenInFloating = onOpenInFloating?.let { cb -> { tab -> menuOpen = false; cb(tab) } },
                        onSwapSplitSides = { menuOpen = false; onSwapSplitSides(it) },
                        onUnsplitTab = { menuOpen = false; onUnsplitTab(it) },
                        onMoveTabFirst = { menuOpen = false; onMoveTabFirst(it) },
                        onShowColors = { pickingColors = true },
                        onCloseTab = { menuOpen = false; onCloseTab(it) },
                    )
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .width(OVERFLOW_MENU_WIDTH)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OverflowActionRow(
                            icon = TabIcons.openFolder,
                            label = stringResource(R.string.tabs_open_note),
                            onClick = { menuOpen = false; onOpenNote() },
                        )
                        if (onCloseSplit != null) {
                            OverflowActionRow(
                                icon = TabIcons.unsplit,
                                label = stringResource(R.string.tabs_close_split),
                                onClick = { menuOpen = false; onCloseSplit() },
                            )
                        }
                        if (tabs.isNotEmpty()) {
                            OverflowActionRow(
                                icon = TabIcons.close,
                                label = stringResource(R.string.tabs_close_all),
                                danger = true,
                                onClick = { menuOpen = false; onCloseAllTabs() },
                            )
                        }
                        if (slots.isNotEmpty()) {
                            MenuDivider()
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 360.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                slots.forEach { slot ->
                                    val isSelected = slot.tabs.any { t ->
                                        (activeUri != null && sameDocument(t.uri, activeUri)) ||
                                            visibleUris.any { sameDocument(t.uri, it) }
                                    }
                                    val title = when (slot) {
                                        is TabSlot.Single -> cleanTabTitle(slot.tab.name, stringResource(R.string.untitled))
                                        is TabSlot.Pair -> pairTitle(slot.leftTab, slot.rightTab, stringResource(R.string.untitled))
                                    }
                                    val icon = when (slot) {
                                        is TabSlot.Single -> docKindIcon(slot.tab.name)
                                        is TabSlot.Pair -> TabIcons.splitScreen
                                    }
                                    val tint = (slot.lead.color ?: (slot as? TabSlot.Pair)?.second?.color)?.let { tabTint(it, palette) }
                                    OverflowActionRow(
                                        icon = icon,
                                        label = title,
                                        tint = tint,
                                        selected = isSelected,
                                        onMore = { actingSlotUri = slot.primaryUri },
                                        onClick = { menuOpen = false; onSelectTab(slot.lead) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun TabActionMenuContent(
    slot: TabSlot,
    slotIndex: Int,
    canSplit: Boolean,
    canFloat: Boolean,
    focusedUri: String?,
    sameDocument: (String, String) -> Boolean,
    onBack: (() -> Unit)?,
    onOpenInSplit: (OpenTab) -> Unit,
    onOpenInFloating: ((OpenTab) -> Unit)?,
    onSwapSplitSides: (OpenTab) -> Unit,
    onUnsplitTab: (OpenTab) -> Unit,
    onMoveTabFirst: (OpenTab) -> Unit,
    onShowColors: () -> Unit,
    onCloseTab: (OpenTab) -> Unit,
) {
    val untitled = stringResource(R.string.untitled)
    when (slot) {
        is TabSlot.Single -> {
            val tab = slot.tab
            if (onBack != null) {
                MenuBack(cleanTabTitle(tab.name, untitled), onBack)
            }
            MenuItem(
                label = stringResource(R.string.tabs_open_in_split),
                icon = TabIcons.splitScreen,
                enabled = canSplit,
                onClick = { onOpenInSplit(tab) },
            )
            if (onOpenInFloating != null) {
                MenuItem(
                    label = stringResource(R.string.tabs_open_in_floating),
                    icon = TabIcons.floatingWindow,
                    enabled = canFloat,
                    onClick = { onOpenInFloating(tab) },
                )
            }
            MenuItem(
                label = stringResource(R.string.tabs_move_to_first),
                icon = TabIcons.moveFirst,
                enabled = slotIndex > 0,
                onClick = { onMoveTabFirst(tab) },
            )
            MenuItem(
                label = stringResource(R.string.tabs_colour_code),
                icon = TabIcons.palette,
                more = true,
                onClick = onShowColors,
            )
            MenuDivider()
            MenuItem(
                label = stringResource(R.string.tabs_close_tab),
                icon = TabIcons.close,
                danger = true,
                onClick = { onCloseTab(tab) },
            )
        }
        is TabSlot.Pair -> {
            if (onBack != null) {
                MenuBack(pairTitle(slot.leftTab, slot.rightTab, untitled), onBack)
            }
            if (onOpenInFloating != null) {
                val targetForFloat = when {
                    focusedUri != null && sameDocument(slot.second.uri, focusedUri) -> slot.second
                    else -> slot.first
                }
                MenuItem(
                    label = stringResource(R.string.tabs_open_in_floating),
                    icon = TabIcons.floatingWindow,
                    enabled = canFloat,
                    onClick = { onOpenInFloating(targetForFloat) },
                )
            }
            MenuItem(
                label = stringResource(R.string.tabs_swap_sides),
                icon = TabIcons.swapSides,
                onClick = { onSwapSplitSides(slot.first) },
            )
            MenuItem(
                label = stringResource(R.string.tabs_unsplit_tab),
                icon = TabIcons.unsplit,
                onClick = { onUnsplitTab(slot.first) },
            )
            MenuItem(
                label = stringResource(R.string.tabs_move_to_first),
                icon = TabIcons.moveFirst,
                enabled = slotIndex > 0,
                onClick = { onMoveTabFirst(slot.first) },
            )
            MenuItem(
                label = stringResource(R.string.tabs_colour_code),
                icon = TabIcons.palette,
                more = true,
                onClick = onShowColors,
            )
        }
    }
}

/** Compact swatch row grid + Clear colour action for tab colour coding. */
@Composable
private fun TabColorSwatchMenuContent(
    currentColor: Rgba?,
    hasAnyColor: Boolean = currentColor != null,
    onBack: () -> Unit,
    onPick: (Rgba?) -> Unit,
) {
    val palette = LocalPalette.current
    val surface = panelColors().sheet
    val surfaceRgba = if (palette.isDark && palette.menuBg != palette.bg) palette.bg else palette.menuBg

    MenuBack(stringResource(R.string.tabs_colour_code), onBack)
    Column(
        modifier = Modifier
            .width(236.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TAB_COLOR_SWATCHES.chunked(5).forEach { rowColors ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                rowColors.forEach { rgba ->
                    val selected = currentColor == rgba
                    val ring = SwatchContrast.selectionRingColor(rgba, surfaceRgba).toComposeColor()
                    val discBorder = SwatchContrast.discBorderColor(rgba, surfaceRgba).toComposeColor()
                    val checkTint = SwatchContrast.centerIndicatorColor(rgba).toComposeColor()
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .then(
                                if (selected) Modifier.border(2.dp, ring, CircleShape)
                                else Modifier,
                            )
                            .padding(3.dp)
                            .clip(CircleShape)
                            .background(rgba.toComposeColor())
                            .border(1.dp, discBorder, CircleShape)
                            .clickable(role = Role.Button) { onPick(rgba) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                imageVector = TabIcons.check,
                                contentDescription = null,
                                tint = checkTint,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    MenuDivider()
    DropdownMenuItem(
        text = { Text(stringResource(R.string.tabs_clear_colour)) },
        onClick = { onPick(null) },
        leadingIcon = {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .background(surface, CircleShape)
                    .border(1.5.dp, palette.textDim.toComposeColor(), CircleShape),
            )
        },
        enabled = hasAnyColor,
    )
}

@Composable
private fun OverflowActionRow(
    icon: ImageVector,
    label: String,
    tint: Color? = null,
    selected: Boolean = false,
    danger: Boolean = false,
    onMore: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val fg = when {
        selected -> palette.selectionForeground
        danger -> palette.danger
        else -> palette.text
    }.toComposeColor()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) palette.selectionBackground.toComposeColor() else panelColors().card)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 12.dp, end = if (onMore != null) 4.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint ?: if (selected || danger) fg else palette.textDim.toComposeColor(),
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            color = fg,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (onMore != null) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onMore),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = TabIcons.more,
                    contentDescription = stringResource(R.string.tabs_options),
                    tint = palette.textDim.toComposeColor(),
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

private fun applyColorToSlot(
    slot: TabSlot,
    color: Rgba?,
    onColorTab: (OpenTab, Rgba?) -> Unit,
) {
    when (slot) {
        is TabSlot.Single -> onColorTab(slot.tab, color)
        is TabSlot.Pair -> {
            onColorTab(slot.first, color)
            onColorTab(slot.second, color)
        }
    }
}

private fun docKindIcon(name: String): ImageVector = when (DocumentKind.ofName(name)) {
    DocumentKind.CANVAS -> TabIcons.canvasDoc
    DocumentKind.PDF -> TabIcons.pdfDoc
    else -> TabIcons.noteDoc
}

private fun cleanTabTitle(name: String, fallback: String): String =
    DocumentKind.stripSuffix(name).trim().ifEmpty { fallback }

private fun pairTitle(left: OpenTab, right: OpenTab, fallback: String): String =
    "${cleanTabTitle(left.name, fallback)} | ${cleanTabTitle(right.name, fallback)}"

private fun tabTint(color: Rgba, palette: Palette): Color =
    (if (palette.isDark) color else ColorMath.darkenForLight(color)).toComposeColor()

/** Soft horizontal edge fades whenever tabs scroll past the viewport boundaries (zero offscreen FBO when all tabs fit). */
private fun Modifier.fadeEdges(scroll: ScrollState): Modifier =
    if (scroll.maxValue <= 0) {
        this
    } else {
        graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
            drawContent()
            val fade = TAB_FADE_WIDTH.toPx()
            if (scroll.value > 0) {
                drawRect(
                    brush = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), endX = fade),
                    size = Size(fade, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
            if (scroll.value < scroll.maxValue) {
                val start = (size.width - fade).coerceAtLeast(0f)
                drawRect(
                    brush = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = start),
                    topLeft = Offset(start, 0f),
                    size = Size(fade, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
        }
    }
