package com.xnotes.custom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.xnotes.ui.theme.stylusHoverGlass
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xnotes.R
import com.xnotes.ui.Editor
import com.xnotes.ui.theme.AppleProminentButton
import com.xnotes.ui.theme.AppleTintedButton
import com.xnotes.ui.theme.FrostedModalSheet
import com.xnotes.ui.theme.LocalAppleTokens
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.applePressClickable
import com.xnotes.ui.theme.liquidGlassSurface
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.delay

/**
 * Notewise-style floating page-number & zoom pill anchored at the bottom-left of paged notes/PDFs.
 *
 * - Tapping the stacked `current / total` page counter opens [GoToPageDialog] to jump to any page.
 * - Tapping the zoom percentage snaps the viewport back to fit-width.
 */
@Composable
fun FloatingPageIndicator(
    editor: Editor,
    modifier: Modifier = Modifier,
) {
    if (editor.canvasOpen || editor.readOnly || editor.pageCount <= 0) return

    val tokens = LocalAppleTokens.current
    val currentPage = (editor.pageIndex + 1).coerceIn(1, editor.pageCount)
    val pageCount = editor.pageCount
    val zoomPercent = editor.zoomPercent
    var dialogOpen by remember { mutableStateOf(false) }

    // Screen 07: Compact horizontal floating Liquid Glass page/zoom capsule pill (3 / 114 | 126%)
    val pillShape = CircleShape
    val tabularStyle = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
    val goToPageLabel = stringResource(R.string.title_go_to_page)
    val fitWidthLabel = stringResource(R.string.fit_width)

    Row(
        modifier = modifier
            .liquidGlassSurface(shape = pillShape, elevation = 14.dp, strong = false, blurRadius = 16.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .height(38.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            com.xnotes.ui.theme.LocalInsideLiquidGlassSurface provides true,
        ) {
        // Left half: crisp `3 / 114` -> opens Go to page FrostedModalSheet
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .stylusHoverGlass(CircleShape)
                .applePressClickable(haptic = true, role = Role.Button) { dialogOpen = true }
                .semantics { contentDescription = "$goToPageLabel ($currentPage / $pageCount)" }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = currentPage.toString(),
                color = tokens.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                style = tabularStyle,
                maxLines = 1,
            )
            Text(
                text = "/",
                color = tokens.textMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
            )
            Text(
                text = pageCount.toString(),
                color = tokens.textSecondary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                style = tabularStyle,
                maxLines = 1,
            )
        }

        // Hairline divider between page fraction and zoom readout
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(18.dp)
                .background(tokens.separator),
        )

        // Right half: zoom percentage -> fit to width
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .stylusHoverGlass(CircleShape)
                .applePressClickable(haptic = true, role = Role.Button) { editor.fitWidth() }
                .semantics { contentDescription = "$fitWidthLabel ($zoomPercent%)" }
                .padding(horizontal = 13.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "$zoomPercent%",
                color = tokens.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                style = tabularStyle,
                maxLines = 1,
            )
        }
        }
    }

    if (dialogOpen) {
        GoToPageDialog(
            currentPage = currentPage,
            pageCount = pageCount,
            onDismiss = { dialogOpen = false },
            onGoTo = { page ->
                dialogOpen = false
                editor.goToPage((page - 1).coerceIn(0, editor.pageCount - 1))
            },
        )
    }
}

/**
 * Centered "Go to page" dialog matching the clean card style:
 * tinted underlined numeric input pre-selecting the current page beside `/ total`,
 * plus Cancel and OK buttons.
 */
@Composable
fun GoToPageDialog(
    currentPage: Int,
    pageCount: Int,
    onDismiss: () -> Unit,
    onGoTo: (Int) -> Unit,
) {
    val palette = LocalPalette.current
    val initialText = currentPage.coerceIn(1, pageCount.coerceAtLeast(1)).toString()
    var field by remember(currentPage, pageCount) {
        mutableStateOf(
            TextFieldValue(
                text = initialText,
                selection = TextRange(0, initialText.length),
            ),
        )
    }
    val focusRequester = remember { FocusRequester() }
    val maxDigits = (pageCount.toString().length + 1).coerceAtLeast(3)

    val parsed = field.text.toIntOrNull()
    val valid = parsed != null && parsed in 1..pageCount
    val showRangeError = field.text.isNotEmpty() && !valid

    fun submit() {
        val target = field.text.toIntOrNull() ?: return
        if (target in 1..pageCount) onGoTo(target)
    }

    LaunchedEffect(Unit) {
        delay(60)
        runCatching { focusRequester.requestFocus() }
    }

    val tokens = LocalAppleTokens.current
    FrostedModalSheet(
        title = stringResource(R.string.title_go_to_page),
        subtitle = "Enter a page between 1 and $pageCount",
        onDismiss = onDismiss,
        maxWidth = 380.dp,
        scrollable = false,
    ) { dismissAnimated ->
        val accent = tokens.accent
        val fieldShape = RoundedCornerShape(16.dp)

        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(fieldShape)
                    .background(tokens.glassInnerTile)
                    .border(
                        width = 1.2.dp,
                        color = if (showRangeError) tokens.red else tokens.glassInnerRim,
                        shape = fieldShape,
                    )
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                BasicTextField(
                    value = field,
                    onValueChange = { incoming ->
                        val digits = incoming.text.filter { it.isDigit() }.take(maxDigits)
                        val selStart = incoming.selection.start.coerceIn(0, digits.length)
                        val selEnd = incoming.selection.end.coerceIn(0, digits.length)
                        field = incoming.copy(
                            text = digits,
                            selection = TextRange(selStart, selEnd),
                        )
                    },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = tokens.textPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.End,
                        fontFeatureSettings = "tnum",
                    ),
                    cursorBrush = SolidColor(accent),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(
                        onGo = { submit() },
                        onDone = { submit() },
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "/ $pageCount",
                    color = tokens.textSecondary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
            }

            if (showRangeError) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.go_to_page_range_hint, pageCount),
                    color = tokens.red,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppleTintedButton(
                    text = stringResource(R.string.cancel),
                    onClick = { dismissAnimated() },
                    modifier = Modifier.weight(1f),
                )
                AppleProminentButton(
                    text = stringResource(R.string.go_to_page_ok),
                    onClick = { submit() },
                    enabled = valid,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
