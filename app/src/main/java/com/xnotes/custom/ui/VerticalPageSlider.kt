package com.xnotes.custom.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Pure-JVM math helpers for [VerticalPageSlider], shared across paged notes, read-only PDFs,
 * and the floating document viewer.
 */
object PageSliderMath {

    /** True when the slider should be shown (either multiple pages or scrollable vertical span). */
    fun canScrub(
        minScrollY: Double,
        maxScrollY: Double,
        verticalScroll: Boolean,
        pageCount: Int,
    ): Boolean {
        if (pageCount <= 0) return false
        if (pageCount > 1) return true
        return verticalScroll && (maxScrollY - minScrollY) > 2.0
    }

    /** Normalized scroll position in `[0f, 1f]` for vertical continuous or horizontal paginated modes. */
    fun scrollFraction(
        scrollY: Double,
        minScrollY: Double,
        maxScrollY: Double,
        verticalScroll: Boolean,
        pageIndex: Int,
        pageCount: Int,
    ): Float {
        if (pageCount <= 0) return 0f
        if (verticalScroll) {
            val span = maxScrollY - minScrollY
            if (span > 1.0 && span.isFinite() && scrollY.isFinite()) {
                return ((scrollY - minScrollY) / span).toFloat().coerceIn(0f, 1f)
            }
        }
        if (pageCount <= 1) return 0f
        return (pageIndex.coerceIn(0, pageCount - 1).toFloat() / (pageCount - 1).toFloat()).coerceIn(0f, 1f)
    }

    /** Target `CanvasState.scrollY` for normalized [fraction] in `[0f, 1f]`. */
    fun scrollYForFraction(fraction: Float, minScrollY: Double, maxScrollY: Double): Double {
        val f = fraction.coerceIn(0f, 1f).toDouble()
        val span = (maxScrollY - minScrollY).coerceAtLeast(0.0)
        return minScrollY + f * span
    }

    /** Target 0-based page index for normalized [fraction] in `[0f, 1f]`. */
    fun pageIndexForFraction(fraction: Float, pageCount: Int): Int {
        if (pageCount <= 1) return 0
        return (fraction.coerceIn(0f, 1f) * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1)
    }

    /** Pixel Y offset of the top of the thumb hit box within a track of [trackHeightPx]. */
    fun thumbTopOffsetPx(fraction: Float, trackHeightPx: Float, thumbHeightPx: Float): Float {
        val usable = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)
        return fraction.coerceIn(0f, 1f) * usable
    }

    /** Normalized `[0f, 1f]` fraction for a thumb-center Y coordinate inside the track. */
    fun fractionFromTrackY(centerYInTrack: Float, trackHeightPx: Float, thumbHeightPx: Float): Float {
        val usable = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
        return ((centerYInTrack - thumbHeightPx / 2f) / usable).coerceIn(0f, 1f)
    }
}

/**
 * Right-edge draggable page navigation slider.
 *
 * Only the compact thumb hit target consumes touch events, leaving the rest of the right margin
 * completely unobstructed for S Pen handwriting and finger gestures. Pressing and holding the
 * thumb lets the user scrub smoothly up and down across all pages while showing a crisp floating
 * `current / total` page bubble beside the thumb.
 */
@Composable
fun VerticalPageSlider(
    visible: Boolean,
    fraction: Float,
    currentPage: Int,
    pageCount: Int,
    onScrubStart: () -> Unit,
    onScrubFraction: (Float) -> Unit,
    onScrubEnd: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (!visible || pageCount <= 0) return

    val palette = LocalPalette.current
    val density = LocalDensity.current
    val thumbHitHeightDp = 64.dp
    val thumbHitHeightPx = with(density) { thumbHitHeightDp.toPx() }

    var trackHeightPx by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(fraction.coerceIn(0f, 1f)) }
    var showBubble by remember { mutableStateOf(false) }

    // Actual laid-out Y of the thumb inside the non-moving parent track (immune to offset feedback loops).
    val layoutTopRef = remember { floatArrayOf(0f) }
    val latestOnStart = rememberUpdatedState(onScrubStart)
    val latestOnFraction = rememberUpdatedState(onScrubFraction)
    val latestOnEnd = rememberUpdatedState(onScrubEnd)

    LaunchedEffect(dragging) {
        if (dragging) {
            showBubble = true
        } else if (showBubble) {
            delay(350L)
            showBubble = false
        }
    }

    val shownFraction = (if (dragging) dragFraction else fraction).coerceIn(0f, 1f)
    val thumbTopPx = PageSliderMath.thumbTopOffsetPx(shownFraction, trackHeightPx, thumbHitHeightPx)

    val railAlpha by animateFloatAsState(
        targetValue = if (dragging) 0.42f else 0f,
        animationSpec = tween(160),
        label = "pageSliderRailAlpha",
    )
    val pillWidth by animateDpAsState(
        targetValue = if (dragging) 20.dp else 15.dp,
        animationSpec = tween(140),
        label = "pageSliderPillW",
    )
    val pillHeight by animateDpAsState(
        targetValue = if (dragging) 54.dp else 46.dp,
        animationSpec = tween(140),
        label = "pageSliderPillH",
    )

    val accent = palette.accent.toComposeColor()
    val menuBg = palette.menuBg.toComposeColor()
    val border = palette.border.toComposeColor()
    val textColor = palette.text.toComposeColor()
    val dimColor = palette.textDim.toComposeColor()
    val sliderDesc = stringResource(R.string.page_slider_desc, currentPage, pageCount)

    // Non-touch-consuming container spanning the vertical track on the right edge.
    Box(
        modifier = modifier
            .fillMaxHeight()
            .onSizeChanged { trackHeightPx = it.height.toFloat() },
        contentAlignment = Alignment.TopEnd,
    ) {
        // Subtle vertical rail shown only while scrubbing so idle pages stay spotless.
        if (railAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 9.dp, top = 20.dp, bottom = 20.dp)
                    .width(3.dp)
                    .fillMaxHeight()
                    .alpha(railAlpha)
                    .clip(RoundedCornerShape(2.dp))
                    .background(border),
            )
        }

        // Floating `current / total` bubble beside the thumb while actively scrubbing.
        val bubbleHeightPx = with(density) { 32.dp.toPx() }
        val bubbleOffsetY = (thumbTopPx + (thumbHitHeightPx - bubbleHeightPx) / 2f)
            .coerceIn(0f, (trackHeightPx - bubbleHeightPx).coerceAtLeast(0f))
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, bubbleOffsetY.roundToInt()) }
                .padding(end = 34.dp),
        ) {
            AnimatedVisibility(
                visible = showBubble,
                enter = fadeIn(tween(100)),
                exit = fadeOut(tween(180)),
            ) {
                val bubbleShape = RoundedCornerShape(16.dp)
                Box(
                    modifier = Modifier
                        .height(32.dp)
                        .shadow(5.dp, bubbleShape)
                        .clip(bubbleShape)
                        .background(menuBg.copy(alpha = 0.96f))
                        .border(1.dp, accent.copy(alpha = 0.75f), bubbleShape)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "$currentPage / $pageCount",
                        color = textColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                    )
                }
            }
        }

        // Only this compact thumb hit target consumes touch events — S Pen writes freely everywhere else.
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, thumbTopPx.roundToInt()) }
                .onGloballyPositioned { coords -> layoutTopRef[0] = coords.positionInParent().y }
                .width(34.dp)
                .height(thumbHitHeightDp)
                .semantics { contentDescription = sliderDesc }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val grabOffsetFromCenter = down.position.y - (thumbHitHeightPx / 2f)
                        dragging = true
                        val startPointerTrackY = layoutTopRef[0] + down.position.y
                        val startFrac = PageSliderMath.fractionFromTrackY(
                            centerYInTrack = startPointerTrackY - grabOffsetFromCenter,
                            trackHeightPx = trackHeightPx,
                            thumbHeightPx = thumbHitHeightPx,
                        )
                        dragFraction = startFrac
                        latestOnStart.value()
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                if (change.positionChanged()) {
                                    change.consume()
                                    val pointerTrackY = layoutTopRef[0] + change.position.y
                                    val nextFrac = PageSliderMath.fractionFromTrackY(
                                        centerYInTrack = pointerTrackY - grabOffsetFromCenter,
                                        trackHeightPx = trackHeightPx,
                                        thumbHeightPx = thumbHitHeightPx,
                                    )
                                    dragFraction = nextFrac
                                    latestOnFraction.value(nextFrac)
                                }
                            }
                        } finally {
                            dragging = false
                            latestOnEnd.value()
                        }
                    }
                },
            contentAlignment = Alignment.CenterEnd,
        ) {
            val pillShape = RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp, topEnd = 4.dp, bottomEnd = 4.dp)
            Box(
                modifier = Modifier
                    .padding(end = 2.dp)
                    .width(pillWidth)
                    .height(pillHeight)
                    .shadow(if (dragging) 6.dp else 2.dp, pillShape)
                    .clip(pillShape)
                    .background(
                        if (dragging) menuBg.copy(alpha = 0.96f) else menuBg.copy(alpha = 0.80f),
                    )
                    .border(
                        width = if (dragging) 1.5.dp else 1.dp,
                        color = if (dragging) accent else border.copy(alpha = 0.9f),
                        shape = pillShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val barColor = if (dragging) accent else dimColor.copy(alpha = 0.75f)
                    repeat(3) {
                        Box(
                            modifier = Modifier
                                .width(7.dp)
                                .height(1.5.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(barColor),
                        )
                    }
                }
            }
        }
    }
}
