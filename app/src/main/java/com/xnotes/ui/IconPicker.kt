package com.xnotes.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.xnotes.platform.AppIcon
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.FrostedModalSheet
import com.xnotes.ui.theme.LocalAppleTokens
import com.xnotes.ui.theme.applePressClickable
import com.xnotes.ui.theme.stylusHoverGlass

private const val PICKER_HOLD_MS = 1200L

/** Opens the BrokenNote app icon picker on long-press. */
internal fun Modifier.holdForIconPicker(onOpen: () -> Unit): Modifier = pointerInput(onOpen) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val letGo = withTimeoutOrNull(PICKER_HOLD_MS) {
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
            }
        }
        if (letGo == null) onOpen()
    }
}

@Composable
internal fun AppIconImage(icon: AppIcon, size: Dp, contentDescription: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap = remember(icon, px) {
        runCatching { context.getDrawable(icon.icon)?.toBitmap(px, px)?.asImageBitmap() }.getOrNull()
    }
    val squircle = RoundedCornerShape((size.value * 0.23f).dp)
    if (bitmap != null) {
        Image(bitmap, contentDescription, modifier.size(size).clip(squircle))
    } else {
        Box(modifier.size(size).clip(squircle))
    }
}

/** Frosted Liquid Glass App Icon picker sheet for BrokenNote's curated icon collection. */
@Composable
internal fun IconPicker(current: AppIcon, onPick: (AppIcon) -> Unit, onDismiss: () -> Unit) {
    FrostedModalSheet(
        title = "App Icon",
        subtitle = "Choose your BrokenNote home screen icon",
        onDismiss = onDismiss,
        maxWidth = 440.dp,
    ) { _ ->
        Column(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppIcon.entries.chunked(3).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    row.forEach { icon ->
                        IconChoice(icon, icon == current, Modifier.weight(1f)) { onPick(icon) }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun IconChoice(icon: AppIcon, selected: Boolean, modifier: Modifier, onPick: () -> Unit) {
    val tokens = LocalAppleTokens.current
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .shadow(
                elevation = if (selected) 10.dp else 4.dp,
                shape = shape,
                ambientColor = if (selected) tokens.accent.copy(alpha = 0.28f) else Color(0x0E0F172A),
                spotColor = if (selected) tokens.accent.copy(alpha = 0.36f) else Color(0x160F172A),
            )
            .clip(shape)
            .background(if (selected) tokens.accentSoft else tokens.glassInnerTile)
            .border(
                width = if (selected) 1.8.dp else 0.9.dp,
                color = if (selected) tokens.accent else tokens.glassSpecularTop,
                shape = shape,
            )
            .stylusHoverGlass(shape)
            .applePressClickable(haptic = true, role = Role.RadioButton, onClick = onPick)
            .padding(vertical = 14.dp, horizontal = 8.dp),
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(tokens.accentFill),
                contentAlignment = Alignment.Center,
            ) {
                Icon(XnotesIcons.check, null, tint = tokens.accentFillInk, modifier = Modifier.size(11.dp))
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppIconImage(icon, 60.dp, stringResource(icon.label))
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(icon.label),
                color = if (selected) tokens.accentText else tokens.textPrimary,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
