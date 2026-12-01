package com.xnotes.custom.floating

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/**
 * Target zone for a tab dragged out of the Tab Bar into the workspace container:
 * - [NONE]: pointer is outside the container bounds (no split/floating action on release).
 * - [LEFT]: left pane in landscape, or top pane in portrait.
 * - [RIGHT]: right pane in landscape, or bottom pane in portrait.
 * - [FLOATING]: centered pocket that opens the document in an in-app floating window.
 */
enum class SplitDropZone {
    NONE,
    LEFT,
    RIGHT,
    FLOATING,
}

/**
 * Pure geometry resolver mapping a pointer offset inside the split host container to its
 * active [SplitDropZone].
 *
 * Keeps left/right (or top/bottom in portrait) drop zones generous and effortless to hit,
 * while reserving a clear centered pocket for launching a floating window.
 */
fun resolveSplitDropZone(
    offsetInContainer: Offset,
    width: Float,
    height: Float,
    isLandscape: Boolean,
): SplitDropZone {
    if (width <= 0f || height <= 0f) return SplitDropZone.NONE
    val x = offsetInContainer.x
    val y = offsetInContainer.y
    if (!x.isFinite() || !y.isFinite()) return SplitDropZone.NONE
    if (x < 0f || y < 0f || x > width || y > height) return SplitDropZone.NONE

    val nx = x / width
    val ny = y / height

    val inFloatingPocket = if (isLandscape) {
        nx in 0.38f..0.62f && ny in 0.28f..0.72f
    } else {
        nx in 0.35f..0.65f && ny in 0.38f..0.62f
    }
    if (inFloatingPocket) return SplitDropZone.FLOATING

    return if (isLandscape) {
        if (nx < 0.5f) SplitDropZone.LEFT else SplitDropZone.RIGHT
    } else {
        if (ny < 0.5f) SplitDropZone.LEFT else SplitDropZone.RIGHT
    }
}

/**
 * Non-intercepting animated visual overlay rendered over the split host while the user drags
 * a tab downward out of the Tab Bar. Smoothly morphs a rounded translucent highlight between
 * Left/Top split, Right/Bottom split, and the centered Floating Window pocket.
 */
@Composable
fun SplitDropOverlay(
    dragTitle: String?,
    pointerInContainer: Offset?,
    isLandscape: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val density = LocalDensity.current

    var lastZone by remember { mutableStateOf(SplitDropZone.LEFT) }
    var lastTitle by remember { mutableStateOf("") }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()

        val activeZone = if (dragTitle != null && pointerInContainer != null) {
            resolveSplitDropZone(pointerInContainer, widthPx, heightPx, isLandscape)
        } else {
            SplitDropZone.NONE
        }

        if (activeZone != SplitDropZone.NONE) {
            lastZone = activeZone
        }
        if (!dragTitle.isNullOrBlank()) {
            lastTitle = dragTitle
        }

        val visible = activeZone != SplitDropZone.NONE
        val overlayAlpha by animateFloatAsState(
            targetValue = if (visible) 1f else 0f,
            animationSpec = tween(durationMillis = if (visible) 130 else 110),
            label = "splitDropAlpha",
        )

        if (overlayAlpha <= 0.01f) return@BoxWithConstraints

        val shownZone = if (visible) activeZone else lastZone
        val insetDp = 12.dp
        val maxW = with(density) { widthPx.toDp() }
        val maxH = with(density) { heightPx.toDp() }

        val (targetLeft, targetTop, targetW, targetH) = when (shownZone) {
            SplitDropZone.LEFT -> if (isLandscape) {
                Quad(
                    insetDp,
                    insetDp,
                    ((maxW / 2f) - insetDp * 1.5f).coerceAtLeast(48.dp),
                    (maxH - insetDp * 2f).coerceAtLeast(48.dp),
                )
            } else {
                Quad(
                    insetDp,
                    insetDp,
                    (maxW - insetDp * 2f).coerceAtLeast(48.dp),
                    ((maxH / 2f) - insetDp * 1.5f).coerceAtLeast(48.dp),
                )
            }

            SplitDropZone.RIGHT -> if (isLandscape) {
                val paneW = ((maxW / 2f) - insetDp * 1.5f).coerceAtLeast(48.dp)
                Quad(
                    (maxW - insetDp - paneW).coerceAtLeast(0.dp),
                    insetDp,
                    paneW,
                    (maxH - insetDp * 2f).coerceAtLeast(48.dp),
                )
            } else {
                val paneH = ((maxH / 2f) - insetDp * 1.5f).coerceAtLeast(48.dp)
                Quad(
                    insetDp,
                    (maxH - insetDp - paneH).coerceAtLeast(0.dp),
                    (maxW - insetDp * 2f).coerceAtLeast(48.dp),
                    paneH,
                )
            }

            SplitDropZone.FLOATING, SplitDropZone.NONE -> {
                val maxCardW = (maxW - insetDp * 2f).coerceAtLeast(48.dp)
                val maxCardH = (maxH - insetDp * 2f).coerceAtLeast(48.dp)
                val cardW = (maxW * if (isLandscape) 0.44f else 0.72f).coerceIn(minOf(180.dp, maxCardW), maxCardW)
                val cardH = (maxH * if (isLandscape) 0.52f else 0.42f).coerceIn(minOf(160.dp, maxCardH), maxCardH)
                Quad(
                    ((maxW - cardW) / 2f).coerceAtLeast(0.dp),
                    ((maxH - cardH) / 2f).coerceAtLeast(0.dp),
                    cardW,
                    cardH,
                )
            }
        }

        val morphSpec = spring<androidx.compose.ui.unit.Dp>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        )
        val animLeft by animateDpAsState(targetLeft, animationSpec = morphSpec, label = "dropLeft")
        val animTop by animateDpAsState(targetTop, animationSpec = morphSpec, label = "dropTop")
        val animW by animateDpAsState(targetW, animationSpec = morphSpec, label = "dropWidth")
        val animH by animateDpAsState(targetH, animationSpec = morphSpec, label = "dropHeight")

        val accent = palette.accent.toComposeColor()
        val scrim = palette.bg.toComposeColor().copy(alpha = 0.22f * overlayAlpha)

        // Subtle dim behind the active target zone so the highlight pops cleanly.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrim),
        )

        // Passive center cue when hovering Left/Right so users discover the Floating drop pocket.
        val floatingCueAlpha by animateFloatAsState(
            targetValue = if (visible && activeZone != SplitDropZone.FLOATING) 0.78f else 0f,
            animationSpec = tween(durationMillis = 140),
            label = "floatingCueAlpha",
        )
        if (floatingCueAlpha > 0.02f) {
            val cueShape = RoundedCornerShape(16.dp)
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .alpha(floatingCueAlpha * overlayAlpha)
                    .clip(cueShape)
                    .background(palette.menuBg.toComposeColor().copy(alpha = 0.86f))
                    .border(1.dp, palette.border.toComposeColor(), cueShape)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = FloatingIcons.floatingWindow,
                    contentDescription = null,
                    tint = palette.textDim.toComposeColor(),
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(R.string.split_drop_floating),
                    color = palette.textDim.toComposeColor(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }

        val highlightShape = RoundedCornerShape(16.dp)
        val badgeShape = RoundedCornerShape(14.dp)

        val zoneIcon = when (shownZone) {
            SplitDropZone.LEFT -> if (isLandscape) FloatingIcons.splitLeft else FloatingIcons.splitTop
            SplitDropZone.RIGHT -> if (isLandscape) FloatingIcons.splitRight else FloatingIcons.splitBottom
            SplitDropZone.FLOATING, SplitDropZone.NONE -> FloatingIcons.floatingWindow
        }
        val zoneLabel = when (shownZone) {
            SplitDropZone.LEFT -> stringResource(if (isLandscape) R.string.split_drop_left else R.string.split_drop_top)
            SplitDropZone.RIGHT -> stringResource(if (isLandscape) R.string.split_drop_right else R.string.split_drop_bottom)
            SplitDropZone.FLOATING, SplitDropZone.NONE -> stringResource(R.string.split_drop_floating)
        }
        val shownTitle = lastTitle.ifBlank { stringResource(R.string.floating_untitled) }

        // Morphing drop zone highlight frame
        Box(
            modifier = Modifier
                .offset(x = animLeft, y = animTop)
                .size(width = animW, height = animH)
                .alpha(overlayAlpha)
                .clip(highlightShape)
                .background(accent.copy(alpha = 0.16f))
                .border(2.dp, accent.copy(alpha = 0.90f), highlightShape),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 144.dp, max = 260.dp)
                    .padding(horizontal = 16.dp)
                    .shadow(6.dp, badgeShape)
                    .clip(badgeShape)
                    .background(palette.menuBg.toComposeColor().copy(alpha = 0.96f))
                    .border(1.dp, accent.copy(alpha = 0.55f), badgeShape)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = zoneIcon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    text = zoneLabel,
                    color = palette.text.toComposeColor(),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Spacer(Modifier.size(2.dp))
                Text(
                    text = shownTitle,
                    color = palette.textDim.toComposeColor(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private data class Quad<T>(val first: T, val second: T, val third: T, val fourth: T)
