package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.model.Rgba
import com.xnotes.settings.SwatchRole
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/**
 * Direct in-toolbar 1-tap Page Colour button for paged notes (including imported PDFs).
 * Displays a miniature page swatch filled with the current page's live paper colour and opens
 * an instant **All Pages / This Page** colour switcher right over the note area.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NotePageColorButton(editor: Editor) {
    if (editor.readOnly) return
    val palette = LocalPalette.current
    // Read Compose-observable ticks so the swatch reflects page turns, style edits & preference changes live.
    @Suppress("UNUSED_VARIABLE")
    val tick = editor.contentVersion + editor.prefsVersion + editor.pageIndex
    val livePaper = editor.currentPagePaperColor()
    val defaultPaper = editor.defaultPaperColor()
    var open by remember { mutableStateOf(false) }

    Box {
        PageSwatchTrigger(
            paper = livePaper,
            active = open,
            label = stringResource(R.string.caption_page_colour),
            onClick = { open = !open },
        )
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = MaterialTheme.shapes.large,
            containerColor = panelColors().sheet,
        ) {
            ProvideTextStyle(LocalTextStyle.current.copy(lineHeight = 1.3.em)) {
                var scope by remember(open) { mutableIntStateOf(0) } // 0 = All Pages, 1 = Current Page
                var customOpen by remember(open) { mutableStateOf(false) }
                // Local reactive mirror so highlights update instantaneously on every tap inside the menu.
                var docColor by remember(open, tick) { mutableStateOf(editor.documentStyle.pageColor) }
                var pageColor by remember(open, tick) { mutableStateOf(editor.currentPageStyle.pageColor) }

                val activeColor = if (scope == 0) docColor else pageColor
                val effectiveShown = if (scope == 0) (docColor ?: defaultPaper) else (pageColor ?: docColor ?: defaultPaper)

                fun pick(next: Rgba?) {
                    if (scope == 0) {
                        editor.setAllPagesColor(next)
                        docColor = next
                        pageColor = null
                    } else {
                        editor.setCurrentPageColor(next)
                        pageColor = next
                    }
                }

                Column(Modifier.width(308.dp).padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.caption_page_colour),
                            color = palette.text.toComposeColor(),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(effectiveShown.toComposeColor())
                                .border(1.dp, palette.border.toComposeColor(), CircleShape),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    PanelSegmented(
                        options = listOf(
                            stringResource(R.string.all_pages),
                            "${stringResource(R.string.current_page)} (${editor.pageIndex + 1})",
                        ),
                        selected = scope,
                        onSelect = { scope = it },
                    )
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        PanelChip(
                            text = if (scope == 0) stringResource(R.string.default_choice) else stringResource(R.string.all_pages),
                            selected = activeColor == null,
                            onClick = { pick(null) },
                        )
                        SwatchCircles(editor, SwatchRole.PAPER, activeColor) { pick(it) }
                        Box {
                            PanelChip(
                                text = "Custom",
                                selected = activeColor != null && activeColor !in editor.swatches(SwatchRole.PAPER),
                                onClick = { customOpen = true },
                            )
                            if (customOpen) {
                                PageColorGridPopup(
                                    initial = effectiveShown,
                                    onDismiss = { customOpen = false },
                                    onPick = { pick(it) },
                                )
                            }
                        }
                    }
                    if (scope == 0 && docColor != null) {
                        Spacer(Modifier.height(10.dp))
                        val isDefault = editor.preferences.pageColor == docColor
                        PanelCheck(
                            label = stringResource(R.string.default_for_new_notes),
                            checked = isDefault,
                        ) { on ->
                            editor.applyPreferences(editor.preferences.copy(pageColor = if (on) docColor else null))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Direct in-toolbar 1-tap Paper Colour button for the Infinite Canvas.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CanvasPageColorButton(editor: InfiniteEditor) {
    val palette = LocalPalette.current
    @Suppress("UNUSED_VARIABLE")
    val tick = editor.backgroundVersion
    val bg = editor.document.background
    val livePaper = bg.paperColor ?: editor.defaultPaperColor()
    var open by remember { mutableStateOf(false) }

    Box {
        PageSwatchTrigger(
            paper = livePaper,
            active = open,
            label = stringResource(R.string.caption_paper),
            onClick = { open = !open },
        )
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = MaterialTheme.shapes.large,
            containerColor = panelColors().sheet,
        ) {
            ProvideTextStyle(LocalTextStyle.current.copy(lineHeight = 1.3.em)) {
                var customOpen by remember(open) { mutableStateOf(false) }
                var ownColor by remember(open, tick) { mutableStateOf(editor.document.background.paperColor) }
                val effective = ownColor ?: editor.defaultPaperColor()

                fun pick(next: Rgba?) {
                    ownColor = next
                    editor.setBackground(editor.document.background.copy(paperColor = next))
                }

                Column(Modifier.width(296.dp).padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.caption_paper),
                            color = palette.text.toComposeColor(),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(effective.toComposeColor())
                                .border(1.dp, palette.border.toComposeColor(), CircleShape),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        PanelChip(
                            text = stringResource(R.string.default_choice),
                            selected = ownColor == null,
                            onClick = { pick(null) },
                        )
                        SwatchCircles(editor.swatchStore, SwatchRole.PAPER, ownColor) { pick(it) }
                        Box {
                            PanelChip(
                                text = "Custom",
                                selected = ownColor != null && ownColor !in editor.swatchStore.swatches(SwatchRole.PAPER),
                                onClick = { customOpen = true },
                            )
                            if (customOpen) {
                                PageColorGridPopup(
                                    initial = effective,
                                    onDismiss = { customOpen = false },
                                    onPick = { pick(it) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Miniature page-shaped swatch button matching XNotes toolbar icon metrics. */
@Composable
private fun PageSwatchTrigger(
    paper: Rgba,
    active: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val outer = MaterialTheme.shapes.small
    val pageShape = RoundedCornerShape(3.dp)
    val ring = if (active) palette.accent.toComposeColor() else palette.textDim.toComposeColor().copy(alpha = 0.55f)
    Tooltip(label) {
        Box(
            Modifier
                .size(36.dp)
                .clip(outer)
                .background(if (active) palette.selectionBackground.toComposeColor() else androidx.compose.ui.graphics.Color.Transparent)
                .clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(16.dp, 21.dp)
                    .clip(pageShape)
                    .background(paper.toComposeColor())
                    .border(1.5.dp, ring, pageShape),
            )
        }
    }
}
