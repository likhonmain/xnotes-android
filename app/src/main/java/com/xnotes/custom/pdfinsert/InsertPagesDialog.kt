package com.xnotes.custom.pdfinsert

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.ui.ConfirmButtons
import com.xnotes.ui.SheetDialog
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/**
 * Modal dialog opened from the Side Panel's Pages tab allowing the user to insert either an entire
 * PDF (all pages) or one/more images as whole page(s) at the beginning, at the end, or right after
 * any specific page number.
 */
@Composable
fun InsertPagesDialog(
    currentPageOneBased: Int,
    pageCount: Int,
    hasCover: Boolean,
    initialKind: PageInsertKind = PageInsertKind.PDF,
    onDismiss: () -> Unit,
    onConfirm: (kind: PageInsertKind, insertIndex: Int) -> Unit,
) {
    val palette = LocalPalette.current
    val safeCount = pageCount.coerceAtLeast(1)
    val defaultAfter = currentPageOneBased.coerceIn(1, safeCount)

    var kind by remember { mutableStateOf(initialKind) }
    var position by remember { mutableStateOf(PageInsertPosition.AFTER_PAGE) }
    var afterPageText by remember { mutableStateOf(defaultAfter.toString()) }

    val parsedAfter = afterPageText.trim().toIntOrNull()
    val afterValid = position != PageInsertPosition.AFTER_PAGE || (parsedAfter != null && parsedAfter in 1..safeCount)

    fun submit() {
        if (!afterValid) return
        val index = PageInsertMath.resolveInsertIndex(
            position = position,
            afterPageOneBased = parsedAfter ?: defaultAfter,
            pageCount = pageCount,
            hasCover = hasCover,
        )
        onConfirm(kind, index)
    }

    val confirmLabel = stringResource(
        if (kind == PageInsertKind.PDF) R.string.insert_pages_choose_pdf else R.string.insert_pages_choose_image,
    )

    SheetDialog(
        title = stringResource(R.string.insert_pages_title),
        onDismiss = onDismiss,
        width = 360.dp,
        gap = 12.dp,
        foot = {
            ConfirmButtons(
                confirm = confirmLabel,
                onCancel = onDismiss,
                enabled = afterValid,
                onConfirm = ::submit,
            )
        },
    ) {
        // Source chooser: PDF vs Image as whole page
        Text(
            text = stringResource(R.string.insert_pages_source_label),
            color = palette.textDim.toComposeColor(),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SourceOptionCard(
                icon = XnotesIcons.pdfFile,
                title = stringResource(R.string.insert_pages_kind_pdf),
                subtitle = stringResource(R.string.insert_pages_kind_pdf_sub),
                selected = kind == PageInsertKind.PDF,
                modifier = Modifier.weight(1f),
                onClick = { kind = PageInsertKind.PDF },
            )
            SourceOptionCard(
                icon = XnotesIcons.image,
                title = stringResource(R.string.insert_pages_kind_image),
                subtitle = stringResource(R.string.insert_pages_kind_image_sub),
                selected = kind == PageInsertKind.IMAGE,
                modifier = Modifier.weight(1f),
                onClick = { kind = PageInsertKind.IMAGE },
            )
        }

        // Position chooser: Beginning / After specific page / End
        Text(
            text = stringResource(R.string.insert_pages_position_label),
            color = palette.textDim.toComposeColor(),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PositionOptionRow(
                label = stringResource(R.string.insert_pages_pos_beginning),
                detail = stringResource(if (hasCover) R.string.insert_pages_pos_beginning_after_cover else R.string.insert_pages_pos_beginning_detail),
                selected = position == PageInsertPosition.BEGINNING,
                onClick = { position = PageInsertPosition.BEGINNING },
            )
            PositionOptionRow(
                label = stringResource(R.string.insert_pages_pos_after_page),
                detail = stringResource(R.string.insert_pages_pos_after_range, safeCount),
                selected = position == PageInsertPosition.AFTER_PAGE,
                onClick = { position = PageInsertPosition.AFTER_PAGE },
                trailing = {
                    val cur = (parsedAfter ?: defaultAfter).coerceIn(1, safeCount)
                    PageNumberStepper(
                        text = afterPageText,
                        canLess = cur > 1,
                        canMore = cur < safeCount,
                        invalid = !afterValid,
                        onTextChange = { raw ->
                            val filtered = raw.filter { it.isDigit() }.take(5)
                            afterPageText = filtered
                            position = PageInsertPosition.AFTER_PAGE
                        },
                        onStep = { delta ->
                            val next = (cur + delta).coerceIn(1, safeCount)
                            afterPageText = next.toString()
                            position = PageInsertPosition.AFTER_PAGE
                        },
                    )
                },
            )
            PositionOptionRow(
                label = stringResource(R.string.insert_pages_pos_end),
                detail = stringResource(R.string.insert_pages_pos_end_detail, safeCount),
                selected = position == PageInsertPosition.END,
                onClick = { position = PageInsertPosition.END },
            )
        }
        if (!afterValid) {
            Text(
                text = stringResource(R.string.insert_pages_invalid_page, safeCount),
                color = palette.danger.toComposeColor(),
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun SourceOptionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(10.dp)
    val bg = (if (selected) palette.selectionBackground else palette.bg).toComposeColor()
    val border = (if (selected) palette.accent else palette.border).toComposeColor()
    val titleColor = (if (selected) palette.selectionForeground else palette.text).toComposeColor()
    val subColor = (if (selected) palette.selectionForeground else palette.textDim).toComposeColor().copy(alpha = if (selected) 0.85f else 1f)

    Column(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(if (selected) 1.5.dp else 1.dp, border, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = titleColor, modifier = Modifier.size(18.dp))
            Text(title, color = titleColor, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Text(subtitle, color = subColor, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2)
    }
}

@Composable
private fun PositionOptionRow(
    label: String,
    detail: String,
    selected: Boolean,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(10.dp)
    val bg = (if (selected) palette.selectionBackground.withAlpha(110) else palette.bg).toComposeColor()
    val border = (if (selected) palette.accent else palette.border).toComposeColor()
    val accent = palette.accent.toComposeColor()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(if (selected) 1.5.dp else 1.dp, border, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .border(1.5.dp, if (selected) accent else palette.textDim.toComposeColor(), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(accent))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, color = palette.text.toComposeColor(), fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(detail, color = palette.textDim.toComposeColor(), fontSize = 11.sp, maxLines = 1)
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
private fun PageNumberStepper(
    text: String,
    canLess: Boolean,
    canMore: Boolean,
    invalid: Boolean,
    onTextChange: (String) -> Unit,
    onStep: (Int) -> Unit,
) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.small
    val borderColor = (if (invalid) palette.danger else palette.border).toComposeColor()
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(shape)
            .background(palette.panel.toComposeColor())
            .border(1.dp, borderColor, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp, 34.dp)
                .clickable(enabled = canLess, role = Role.Button) { onStep(-1) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                XnotesIcons.minus,
                contentDescription = stringResource(R.string.previous_page),
                tint = (if (canLess) palette.text else palette.disabled).toComposeColor(),
                modifier = Modifier.size(14.dp),
            )
        }
        BasicTextField(
            value = text,
            onValueChange = onTextChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            cursorBrush = SolidColor(palette.accent.toComposeColor()),
            textStyle = TextStyle(
                color = palette.text.toComposeColor(),
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                fontFeatureSettings = "tnum",
            ),
            modifier = Modifier.width(44.dp),
        )
        Box(
            modifier = Modifier
                .size(30.dp, 34.dp)
                .clickable(enabled = canMore, role = Role.Button) { onStep(1) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                XnotesIcons.plus,
                contentDescription = stringResource(R.string.next_page),
                tint = (if (canMore) palette.text else palette.disabled).toComposeColor(),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}
