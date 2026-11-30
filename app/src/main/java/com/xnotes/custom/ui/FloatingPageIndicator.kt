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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.xnotes.ui.theme.LocalPalette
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

    val palette = LocalPalette.current
    val currentPage = (editor.pageIndex + 1).coerceIn(1, editor.pageCount)
    val pageCount = editor.pageCount
    val zoomPercent = editor.zoomPercent
    var dialogOpen by remember { mutableStateOf(false) }

    val pillShape = RoundedCornerShape(22.dp)
    val tabularStyle = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
    val goToPageLabel = stringResource(R.string.title_go_to_page)
    val fitWidthLabel = stringResource(R.string.fit_width)

    Row(
        modifier = modifier
            .shadow(4.dp, pillShape)
            .clip(pillShape)
            .background(palette.menuBg.toComposeColor())
            .border(1.dp, palette.border.toComposeColor(), pillShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left half: stacked current / total page fraction -> opens Go to page dialog
        Column(
            modifier = Modifier
                .widthIn(min = 52.dp)
                .clickable(role = Role.Button) { dialogOpen = true }
                .semantics { contentDescription = "$goToPageLabel ($currentPage / $pageCount)" }
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = currentPage.toString(),
                color = palette.text.toComposeColor(),
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                style = tabularStyle,
                maxLines = 1,
            )
            Box(
                modifier = Modifier
                    .padding(vertical = 2.dp)
                    .width(24.dp)
                    .height(1.dp)
                    .background(palette.border.toComposeColor()),
            )
            Text(
                text = pageCount.toString(),
                color = palette.textDim.toComposeColor(),
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Normal,
                style = tabularStyle,
                maxLines = 1,
            )
        }

        // Hairline divider between page fraction and zoom readout
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(22.dp)
                .background(palette.border.toComposeColor()),
        )

        // Right half: zoom percentage -> fit to width
        Box(
            modifier = Modifier
                .clickable(role = Role.Button) { editor.fitWidth() }
                .semantics { contentDescription = "$fitWidthLabel ($zoomPercent%)" }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "$zoomPercent%",
                color = palette.text.toComposeColor(),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                style = tabularStyle,
                maxLines = 1,
            )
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val cardShape = RoundedCornerShape(24.dp)
        val accent = palette.accent.toComposeColor()
        val fieldShape = RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)

        Column(
            modifier = Modifier
                .width(296.dp)
                .shadow(10.dp, cardShape)
                .clip(cardShape)
                .background(palette.menuBg.toComposeColor())
                .border(1.dp, palette.border.toComposeColor(), cardShape)
                .padding(horizontal = 24.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.title_go_to_page),
                color = palette.text.toComposeColor(),
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(20.dp))

            // Tinted underlined page input pill with `/ total`
            Column(
                modifier = Modifier
                    .width(176.dp)
                    .clip(fieldShape)
                    .background(accent.copy(alpha = 0.12f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(horizontal = 14.dp),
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
                            color = palette.text.toComposeColor(),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Medium,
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
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "/ $pageCount",
                        color = palette.textDim.toComposeColor(),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Normal,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(if (showRangeError) palette.danger.toComposeColor() else accent),
                )
            }

            if (showRangeError) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.go_to_page_range_hint, pageCount),
                    color = palette.danger.toComposeColor(),
                    fontSize = 12.sp,
                )
            } else {
                Spacer(Modifier.height(14.dp))
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(
                        text = stringResource(R.string.cancel),
                        color = palette.text.toComposeColor(),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Spacer(Modifier.width(6.dp))
                TextButton(
                    onClick = { submit() },
                    enabled = valid,
                ) {
                    Text(
                        text = stringResource(R.string.go_to_page_ok),
                        color = if (valid) accent else palette.disabled.toComposeColor(),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
