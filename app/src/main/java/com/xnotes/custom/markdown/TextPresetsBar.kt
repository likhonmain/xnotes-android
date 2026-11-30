package com.xnotes.custom.markdown

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.FormatAlignRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.FormatAlignJustify
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xnotes.R
import com.xnotes.core.model.Rgba
import com.xnotes.core.text.ParaAlign
import com.xnotes.core.tools.Tool
import com.xnotes.ui.ColorPickerPopup
import com.xnotes.ui.Editor
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlin.math.abs
import kotlin.math.roundToInt

private val QUICK_TEXT_COLORS = listOf(
    Rgba(28, 28, 28),
    Rgba(211, 47, 47),
    Rgba(25, 118, 210),
    Rgba(46, 125, 50),
    Rgba(230, 81, 0),
    Rgba(123, 31, 162),
    Rgba(96, 125, 139),
)

private val QUICK_BG_COLORS = listOf(
    Rgba(255, 241, 118),
    Rgba(200, 230, 201),
    Rgba(187, 222, 251),
    Rgba(248, 187, 208),
    Rgba(255, 224, 178),
    Rgba(225, 190, 231),
)

private val QUICK_SIZES = listOf(10.0, 12.0, 14.0, 16.0, 18.0, 22.0)

/**
 * Floating style-presets strip shown at the top of the canvas whenever the user enters text format
 * mode (`Tool.TEXT` or live Markdown editing).
 *
 * - Tap any preset chip to apply it immediately to the current line (even with no selection!) or
 *   selected text, without closing the soft keyboard.
 * - Long-press any preset chip to edit or delete it.
 * - Tap `+` to create a new custom preset, or `✎` to manage / reorder / reset presets.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TextPresetsBar(
    editor: Editor,
    modifier: Modifier = Modifier,
) {
    if ((editor.tool != Tool.TEXT && !editor.flowEditingActive) || editor.boxBar || editor.editingField != null || editor.readOnly) {
        return
    }
    val palette = LocalPalette.current
    val presets = editor.textStylePresets
    var editingPreset by remember { mutableStateOf<TextStylePreset?>(null) }
    var creatingNew by remember { mutableStateOf(false) }
    var managerOpen by remember { mutableStateOf(false) }

    val pillShape = RoundedCornerShape(20.dp)
    Row(
        modifier = modifier
            .shadow(5.dp, pillShape)
            .clip(pillShape)
            .background(palette.menuBg.toComposeColor())
            .border(1.dp, palette.border.toComposeColor(), pillShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .height(40.dp)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        for (preset in presets) {
            PresetChip(
                preset = preset,
                onClick = { editor.applyTextStylePreset(preset) },
                onLongClick = { editingPreset = preset },
            )
        }

        if (presets.isNotEmpty()) {
            Box(
                Modifier
                    .padding(horizontal = 2.dp)
                    .width(1.dp)
                    .height(20.dp)
                    .background(palette.border.toComposeColor()),
            )
        }

        // Add new preset
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button) { creatingNew = true },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = stringResource(R.string.preset_new),
                tint = palette.textDim.toComposeColor(),
                modifier = Modifier.size(18.dp),
            )
        }

        // Manage presets (edit / reorder / delete / reset)
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button) { managerOpen = true },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Edit,
                contentDescription = stringResource(R.string.presets_manage),
                tint = palette.textDim.toComposeColor(),
                modifier = Modifier.size(16.dp),
            )
        }
    }

    if (creatingNew) {
        TextPresetEditorDialog(
            initial = null,
            recentColors = editor.recentColors,
            onDismiss = { creatingNew = false },
            onSave = { preset ->
                editor.saveTextStylePreset(preset)
                creatingNew = false
            },
            onDelete = null,
        )
    }

    editingPreset?.let { target ->
        TextPresetEditorDialog(
            initial = target,
            recentColors = editor.recentColors,
            onDismiss = { editingPreset = null },
            onSave = { updated ->
                editor.saveTextStylePreset(updated)
                editingPreset = null
            },
            onDelete = {
                editor.deleteTextStylePreset(target.id)
                editingPreset = null
            },
        )
    }

    if (managerOpen) {
        TextPresetsManagerDialog(
            presets = presets,
            onDismiss = { managerOpen = false },
            onAddNew = {
                managerOpen = false
                creatingNew = true
            },
            onEdit = { preset ->
                managerOpen = false
                editingPreset = preset
            },
            onDelete = { preset -> editor.deleteTextStylePreset(preset.id) },
            onMove = { index, delta -> editor.moveTextStylePreset(index, delta) },
            onReset = { editor.resetTextStylePresets() },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PresetChip(
    preset: TextStylePreset,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val chipShape = RoundedCornerShape(14.dp)
    val bgColor = preset.backgroundColor?.toComposeColor()?.copy(alpha = 0.88f)
        ?: palette.surface.toComposeColor()
    val textColor = when {
        preset.textColor != null -> preset.textColor.toComposeColor()
        preset.backgroundColor != null -> contrastInk(preset.backgroundColor)
        else -> palette.text.toComposeColor()
    }
    val borderColor = preset.textColor?.toComposeColor()?.copy(alpha = 0.45f)
        ?: palette.border.toComposeColor()

    Row(
        modifier = Modifier
            .height(28.dp)
            .clip(chipShape)
            .background(bgColor)
            .border(1.dp, borderColor, chipShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (preset.textColor != null && preset.backgroundColor == null) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(preset.textColor.toComposeColor()),
            )
        }
        Text(
            text = preset.name,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = if (preset.bold == true) FontWeight.Bold else FontWeight.Medium,
            fontStyle = if (preset.italic == true) FontStyle.Italic else FontStyle.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 96.dp),
        )
        preset.sizePt?.let { sz ->
            Text(
                text = sz.roundToInt().toString(),
                color = textColor.copy(alpha = 0.72f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
        preset.align?.let { al ->
            Icon(
                imageVector = alignGlyph(al),
                contentDescription = null,
                tint = textColor.copy(alpha = 0.78f),
                modifier = Modifier.size(12.dp),
            )
        }
    }
}

@Composable
private fun TextPresetEditorDialog(
    initial: TextStylePreset?,
    recentColors: List<Rgba>,
    onDismiss: () -> Unit,
    onSave: (TextStylePreset) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val palette = LocalPalette.current
    val accent = palette.accent.toComposeColor()

    var name by remember(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var sizePt by remember(initial?.id) { mutableStateOf(initial?.sizePt) }
    var textColor by remember(initial?.id) { mutableStateOf(initial?.textColor) }
    var bgColor by remember(initial?.id) { mutableStateOf(initial?.backgroundColor) }
    var align by remember(initial?.id) { mutableStateOf(initial?.align) }
    var bold by remember(initial?.id) { mutableStateOf(initial?.bold) }
    var italic by remember(initial?.id) { mutableStateOf(initial?.italic) }

    var textPickerOpen by remember { mutableStateOf(false) }
    var bgPickerOpen by remember { mutableStateOf(false) }

    val trimmedName = name.trim()
    val canSave = trimmedName.isNotEmpty()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val cardShape = RoundedCornerShape(22.dp)
        Column(
            modifier = Modifier
                .widthIn(min = 310.dp, max = 380.dp)
                .heightIn(max = 640.dp)
                .shadow(10.dp, cardShape)
                .clip(cardShape)
                .background(palette.menuBg.toComposeColor())
                .border(1.dp, palette.border.toComposeColor(), cardShape)
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Text(
                text = stringResource(if (initial == null) R.string.preset_new else R.string.preset_edit),
                color = palette.text.toComposeColor(),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )

            Spacer(Modifier.height(10.dp))

            // Live preview card
            val previewShape = RoundedCornerShape(12.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(previewShape)
                    .background(palette.bg.toComposeColor())
                    .border(1.dp, palette.border.toComposeColor(), previewShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                val previewAlign = when (align) {
                    ParaAlign.CENTER -> TextAlign.Center
                    ParaAlign.RIGHT -> TextAlign.End
                    ParaAlign.JUSTIFY -> TextAlign.Justify
                    else -> TextAlign.Start
                }
                val previewTextColor = textColor?.toComposeColor()
                    ?: bgColor?.let(::contrastInk)
                    ?: palette.text.toComposeColor()
                val previewFontSize = (sizePt ?: 14.0).coerceIn(10.0, 24.0).sp
                Text(
                    text = trimmedName.ifEmpty { stringResource(R.string.preset_preview_sample) },
                    color = previewTextColor,
                    fontSize = previewFontSize,
                    fontWeight = when (bold) {
                        true -> FontWeight.Bold
                        false -> FontWeight.Normal
                        null -> FontWeight.Medium
                    },
                    fontStyle = if (italic == true) FontStyle.Italic else FontStyle.Normal,
                    textAlign = previewAlign,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (bgColor != null) {
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(bgColor!!.toComposeColor())
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            } else {
                                Modifier
                            },
                        ),
                )
            }

            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Preset name input
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionLabel(stringResource(R.string.preset_name))
                    val fieldShape = RoundedCornerShape(10.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(fieldShape)
                            .background(palette.bg.toComposeColor())
                            .border(1.dp, palette.border.toComposeColor(), fieldShape)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (name.isEmpty()) {
                            Text(
                                text = stringResource(R.string.preset_name_hint),
                                color = palette.textDim.toComposeColor().copy(alpha = 0.65f),
                                fontSize = 14.sp,
                            )
                        }
                        BasicTextField(
                            value = name,
                            onValueChange = { if (it.length <= 24) name = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = palette.text.toComposeColor(),
                                fontSize = 14.sp,
                            ),
                            cursorBrush = SolidColor(accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.preset_default_hint),
                    color = palette.textDim.toComposeColor(),
                    fontSize = 11.sp,
                )

                // Font size
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SectionLabel(stringResource(R.string.preset_font_size))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OptionChip(
                                label = stringResource(R.string.preset_default),
                                selected = sizePt == null,
                                onClick = { sizePt = null },
                            )
                            val activeSize = sizePt
                            if (activeSize != null) {
                                StepPill(
                                    value = "${activeSize.roundToInt()}pt",
                                    onMinus = { sizePt = (activeSize - 1.0).coerceIn(6.0, 96.0) },
                                    onPlus = { sizePt = (activeSize + 1.0).coerceIn(6.0, 96.0) },
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (s in QUICK_SIZES) {
                            OptionChip(
                                label = "${s.roundToInt()}",
                                selected = sizePt != null && abs(sizePt!! - s) < 0.05,
                                onClick = { sizePt = s },
                            )
                        }
                    }
                }

                // Font colour
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel(stringResource(R.string.text_colour))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        OptionChip(
                            label = stringResource(R.string.preset_default),
                            selected = textColor == null,
                            onClick = { textColor = null },
                        )
                        for (c in QUICK_TEXT_COLORS) {
                            SwatchDot(
                                color = c,
                                selected = textColor == c,
                                onClick = { textColor = c },
                            )
                        }
                        Box {
                            CustomColorButton(
                                selected = textColor != null && textColor !in QUICK_TEXT_COLORS,
                                color = textColor,
                                onClick = { textPickerOpen = true },
                            )
                            if (textPickerOpen) {
                                ColorPickerPopup(
                                    initial = textColor ?: Rgba(211, 47, 47),
                                    recents = recentColors,
                                    onDismiss = { textPickerOpen = false },
                                    onPick = { textColor = it },
                                )
                            }
                        }
                    }
                }

                // Font background (highlight)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel(stringResource(R.string.preset_font_background))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        OptionChip(
                            label = stringResource(R.string.preset_default),
                            selected = bgColor == null,
                            onClick = { bgColor = null },
                        )
                        for (c in QUICK_BG_COLORS) {
                            SwatchDot(
                                color = c,
                                selected = bgColor == c,
                                onClick = { bgColor = c },
                            )
                        }
                        Box {
                            CustomColorButton(
                                selected = bgColor != null && bgColor !in QUICK_BG_COLORS,
                                color = bgColor,
                                onClick = { bgPickerOpen = true },
                            )
                            if (bgPickerOpen) {
                                ColorPickerPopup(
                                    initial = bgColor ?: Rgba(255, 241, 118),
                                    recents = recentColors,
                                    onDismiss = { bgPickerOpen = false },
                                    onPick = { bgColor = it },
                                )
                            }
                        }
                    }
                }

                // Paragraph alignment
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel(stringResource(R.string.alignment))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OptionChip(
                            label = stringResource(R.string.preset_default),
                            selected = align == null,
                            onClick = { align = null },
                        )
                        for ((al, labelRes) in listOf(
                            ParaAlign.LEFT to R.string.align_left,
                            ParaAlign.CENTER to R.string.align_center,
                            ParaAlign.RIGHT to R.string.align_right,
                            ParaAlign.JUSTIFY to R.string.align_justify,
                        )) {
                            OptionChip(
                                label = stringResource(labelRes),
                                selected = align == al,
                                onClick = { align = al },
                            )
                        }
                    }
                }

                // Optional Bold & Italic tri-state (Default / On / Off)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        SectionLabel(stringResource(R.string.bold))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OptionChip(stringResource(R.string.preset_default_short), bold == null) { bold = null }
                            OptionChip(stringResource(R.string.preset_on), bold == true) { bold = true }
                            OptionChip(stringResource(R.string.preset_off), bold == false) { bold = false }
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        SectionLabel(stringResource(R.string.italic))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OptionChip(stringResource(R.string.preset_default_short), italic == null) { italic = null }
                            OptionChip(stringResource(R.string.preset_on), italic == true) { italic = true }
                            OptionChip(stringResource(R.string.preset_off), italic == false) { italic = false }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text(
                            text = stringResource(R.string.delete),
                            color = palette.danger.toComposeColor(),
                            fontSize = 14.sp,
                        )
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onDismiss) {
                        Text(
                            text = stringResource(R.string.cancel),
                            color = palette.text.toComposeColor(),
                            fontSize = 14.sp,
                        )
                    }
                    TextButton(
                        enabled = canSave,
                        onClick = {
                            if (!canSave) return@TextButton
                            onSave(
                                TextStylePreset(
                                    id = initial?.id ?: TextStylePreset.newId(),
                                    name = trimmedName,
                                    sizePt = sizePt,
                                    textColor = textColor,
                                    backgroundColor = bgColor,
                                    align = align,
                                    bold = bold,
                                    italic = italic,
                                ),
                            )
                        },
                    ) {
                        Text(
                            text = stringResource(R.string.save),
                            color = if (canSave) accent else palette.disabled.toComposeColor(),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TextPresetsManagerDialog(
    presets: List<TextStylePreset>,
    onDismiss: () -> Unit,
    onAddNew: () -> Unit,
    onEdit: (TextStylePreset) -> Unit,
    onDelete: (TextStylePreset) -> Unit,
    onMove: (index: Int, delta: Int) -> Unit,
    onReset: () -> Unit,
) {
    val palette = LocalPalette.current
    val accent = palette.accent.toComposeColor()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val cardShape = RoundedCornerShape(22.dp)
        Column(
            modifier = Modifier
                .widthIn(min = 300.dp, max = 380.dp)
                .heightIn(max = 560.dp)
                .shadow(10.dp, cardShape)
                .clip(cardShape)
                .background(palette.menuBg.toComposeColor())
                .border(1.dp, palette.border.toComposeColor(), cardShape)
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.presets_manage),
                    color = palette.text.toComposeColor(),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                OptionChip(
                    label = stringResource(R.string.preset_new),
                    selected = true,
                    onClick = onAddNew,
                )
            }

            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (presets.isEmpty()) {
                    Text(
                        text = stringResource(R.string.presets_empty),
                        color = palette.textDim.toComposeColor(),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
                presets.forEachIndexed { idx, preset ->
                    val rowShape = RoundedCornerShape(12.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .background(palette.bg.toComposeColor())
                            .border(1.dp, palette.border.toComposeColor(), rowShape)
                            .clickable { onEdit(preset) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = preset.name,
                                color = preset.textColor?.toComposeColor() ?: palette.text.toComposeColor(),
                                fontSize = 14.sp,
                                fontWeight = if (preset.bold == true) FontWeight.Bold else FontWeight.Medium,
                                fontStyle = if (preset.italic == true) FontStyle.Italic else FontStyle.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = summarizePreset(preset),
                                color = palette.textDim.toComposeColor(),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        SmallIconButton(
                            icon = Icons.Filled.KeyboardArrowUp,
                            description = stringResource(R.string.preset_move_up),
                            enabled = idx > 0,
                            onClick = { onMove(idx, -1) },
                        )
                        SmallIconButton(
                            icon = Icons.Filled.KeyboardArrowDown,
                            description = stringResource(R.string.preset_move_down),
                            enabled = idx < presets.lastIndex,
                            onClick = { onMove(idx, 1) },
                        )
                        SmallIconButton(
                            icon = Icons.Filled.Edit,
                            description = stringResource(R.string.preset_edit),
                            enabled = true,
                            onClick = { onEdit(preset) },
                        )
                        SmallIconButton(
                            icon = Icons.Filled.Delete,
                            description = stringResource(R.string.delete),
                            enabled = true,
                            tint = palette.danger.toComposeColor(),
                            onClick = { onDelete(preset) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onReset) {
                    Text(
                        text = stringResource(R.string.reset),
                        color = palette.textDim.toComposeColor(),
                        fontSize = 14.sp,
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(
                        text = stringResource(R.string.done),
                        color = accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = LocalPalette.current.textDim.toComposeColor(),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun OptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(10.dp)
    val bg = if (selected) palette.selectionBackground.toComposeColor() else palette.surface.toComposeColor()
    val border = if (selected) palette.accent.toComposeColor() else palette.border.toComposeColor()
    val fg = if (selected) palette.selectionForeground.toComposeColor() else palette.text.toComposeColor()
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun StepPill(
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .height(30.dp)
            .clip(shape)
            .background(palette.surface.toComposeColor())
            .border(1.dp, palette.border.toComposeColor(), shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clickable(role = Role.Button, onClick = onMinus),
            contentAlignment = Alignment.Center,
        ) {
            Icon(XnotesIcons.minus, stringResource(R.string.smaller), tint = palette.text.toComposeColor(), modifier = Modifier.size(14.dp))
        }
        Text(value, color = palette.text.toComposeColor(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 4.dp))
        Box(
            Modifier
                .size(28.dp)
                .clickable(role = Role.Button, onClick = onPlus),
            contentAlignment = Alignment.Center,
        ) {
            Icon(XnotesIcons.plus, stringResource(R.string.larger), tint = palette.text.toComposeColor(), modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun SwatchDot(
    color: Rgba,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val ring = if (selected) palette.accent.toComposeColor() else palette.border.toComposeColor()
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .border(if (selected) 2.5.dp else 1.dp, ring, CircleShape)
            .padding(if (selected) 3.dp else 1.dp)
            .clip(CircleShape)
            .background(color.toComposeColor())
            .clickable(role = Role.Button, onClick = onClick),
    )
}

@Composable
private fun CustomColorButton(
    selected: Boolean,
    color: Rgba?,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val ring = if (selected) palette.accent.toComposeColor() else palette.border.toComposeColor()
    val bg = if (selected && color != null) color.toComposeColor() else palette.surface.toComposeColor()
    val tint = if (selected && color != null) contrastInk(color) else palette.textDim.toComposeColor()
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(bg)
            .border(if (selected) 2.dp else 1.dp, ring, CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Palette, stringResource(R.string.colour), tint = tint, modifier = Modifier.size(15.dp))
    }
}

@Composable
private fun SmallIconButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    tint: Color? = null,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val resolvedTint = when {
        !enabled -> palette.disabled.toComposeColor()
        tint != null -> tint
        else -> palette.textDim.toComposeColor()
    }
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = resolvedTint, modifier = Modifier.size(17.dp))
    }
}

private fun alignGlyph(align: ParaAlign): ImageVector = when (align) {
    ParaAlign.LEFT -> Icons.AutoMirrored.Filled.FormatAlignLeft
    ParaAlign.CENTER -> Icons.Filled.FormatAlignCenter
    ParaAlign.RIGHT -> Icons.AutoMirrored.Filled.FormatAlignRight
    ParaAlign.JUSTIFY -> Icons.Filled.FormatAlignJustify
}

private fun contrastInk(c: Rgba): Color =
    if (0.299 * c.r + 0.587 * c.g + 0.114 * c.b > 150) Color.Black else Color.White

private fun summarizePreset(p: TextStylePreset): String {
    val parts = mutableListOf<String>()
    p.sizePt?.let { parts += "${it.roundToInt()}pt" }
    p.textColor?.let { parts += Rgba.toHex(it).uppercase() }
    p.backgroundColor?.let { parts += "BG ${Rgba.toHex(it).uppercase()}" }
    p.align?.let { parts += it.id.replaceFirstChar(Char::uppercase) }
    p.bold?.let { parts += if (it) "Bold" else "Normal" }
    p.italic?.let { parts += if (it) "Italic" else "Upright" }
    return if (parts.isEmpty()) "All default (no change)" else parts.joinToString(" · ")
}
