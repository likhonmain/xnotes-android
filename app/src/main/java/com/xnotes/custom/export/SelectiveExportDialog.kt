package com.xnotes.custom.export

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xnotes.R
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.AppleProminentButton
import com.xnotes.ui.theme.AppleTintedButton
import com.xnotes.ui.theme.FrostedModalSheet
import com.xnotes.ui.theme.LocalAppleTokens
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.applePressClickable
import com.xnotes.ui.theme.toComposeColor

/** Target output format offered by [SelectiveExportDialog]. */
enum class SelectiveExportFormat { PDF, IMAGE }

/**
 * Abstract page source consumed by [SelectiveExportDialog] so both open notes/canvases and
 * closed explorer files drive the exact same UI.
 */
interface SelectiveExportSource {
    val title: String
    val pageCount: Int
    val isCanvas: Boolean
    fun aspectRatio(index: Int): Float
    fun cachedThumbnail(index: Int): ImageBitmap?
    suspend fun loadThumbnail(index: Int, heightPx: Int): ImageBitmap?
}

/**
 * Selective export modal dialog:
 * - Page thumbnail strip with 1-tap toggle and Select all / Deselect all (all selected by default)
 * - Standard page-range text field (e.g. `2-5, 8`) synced live with thumbnails
 * - Format chooser restricted to PDF and Image (no scaling, invert, rasterization, or bundle options)
 */
@Composable
fun SelectiveExportDialog(
    source: SelectiveExportSource?,
    loading: Boolean,
    loadError: String?,
    onDismiss: () -> Unit,
    onExport: (pages: List<Int>, format: SelectiveExportFormat) -> Unit,
) {
    val palette = LocalPalette.current
    val focusManager = LocalFocusManager.current
    val pageCount = source?.pageCount ?: 0

    // All pages selected by default once the source is ready.
    var selectedPages by remember(source) {
        mutableStateOf(if (pageCount > 0) (0 until pageCount).toSet() else emptySet())
    }
    var rangeText by remember(source) { mutableStateOf("") }
    var rangeError by remember(source) { mutableStateOf<PageRangeParser.ParseResult.Error?>(null) }
    var rangeIncomplete by remember(source) { mutableStateOf(false) }
    var format by remember { mutableStateOf(SelectiveExportFormat.PDF) }
    var fieldFocused by remember { mutableStateOf(false) }

    LaunchedEffect(source, pageCount) {
        if (source != null && pageCount > 0) {
            selectedPages = (0 until pageCount).toSet()
            rangeText = ""
            rangeError = null
            rangeIncomplete = false
        }
    }

    fun applyThumbnailSelection(next: Set<Int>) {
        selectedPages = next
        rangeError = null
        rangeIncomplete = false
        rangeText = when {
            next.isEmpty() || next.size == pageCount -> ""
            else -> PageRangeParser.format(next, pageCount)
        }
    }

    fun onRangeChanged(nextText: String) {
        rangeText = nextText
        if (nextText.isBlank()) {
            selectedPages = emptySet()
            rangeError = null
            rangeIncomplete = false
            return
        }
        when (val parsed = PageRangeParser.parse(nextText, pageCount)) {
            is PageRangeParser.ParseResult.Valid -> {
                selectedPages = parsed.pages
                rangeError = null
                rangeIncomplete = false
            }
            is PageRangeParser.ParseResult.Incomplete -> {
                selectedPages = parsed.partialPages
                rangeError = null
                rangeIncomplete = true
            }
            is PageRangeParser.ParseResult.Error -> {
                rangeError = parsed
                rangeIncomplete = false
            }
        }
    }

    val canExport = !loading && loadError == null && source != null &&
        selectedPages.isNotEmpty() && rangeError == null && !rangeIncomplete

    val tokens = LocalAppleTokens.current
    val sheetSubtitle = source?.let { src ->
        if (src.isCanvas) src.title
        else "${src.title} · ${pluralStringResource(R.plurals.pages_count, pageCount, pageCount)}"
    }

    FrostedModalSheet(
        title = stringResource(R.string.selective_export_title),
        subtitle = sheetSubtitle,
        onDismiss = onDismiss,
        maxWidth = 540.dp,
        scrollable = false,
    ) { dismissAnimated ->
        when {
            loading -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 44.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(32.dp),
                        color = tokens.accent,
                        strokeWidth = 3.dp,
                    )
                    Text(
                        text = stringResource(R.string.selective_export_loading),
                        color = tokens.textSecondary,
                        fontSize = 13.sp,
                    )
                }
            }
            loadError != null || source == null -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = loadError ?: stringResource(R.string.err_selective_export_load),
                        color = tokens.red,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            else -> {
                Column(
                    modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    // Section 1: Select pages
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        if (source.isCanvas) R.string.selective_export_preview
                                        else R.string.selective_export_select_pages,
                                    ),
                                    color = tokens.textPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                if (!source.isCanvas && pageCount > 1) {
                                    Text(
                                        text = "${selectedPages.size} / $pageCount",
                                        color = tokens.textSecondary,
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                            if (!source.isCanvas && pageCount > 0) {
                                val allSelected = selectedPages.size == pageCount
                                val noneSelected = selectedPages.isEmpty()
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (!allSelected) {
                                        Text(
                                            text = stringResource(R.string.select_all),
                                            color = tokens.accentText,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .applePressClickable(role = Role.Button) {
                                                    applyThumbnailSelection((0 until pageCount).toSet())
                                                }
                                                .padding(horizontal = 6.dp, vertical = 3.dp),
                                        )
                                    }
                                    if (!noneSelected) {
                                        Text(
                                            text = stringResource(R.string.selective_export_deselect_all),
                                            color = if (allSelected) tokens.textPrimary else tokens.textSecondary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .applePressClickable(role = Role.Button) {
                                                    applyThumbnailSelection(emptySet())
                                                }
                                                .padding(horizontal = 6.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // Horizontal scrollable page thumbnail strip
                        val thumbHeightDp = 114.dp
                        val thumbHeightPx = with(LocalDensity.current) { thumbHeightDp.roundToPx() }
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(vertical = 2.dp),
                        ) {
                            items(pageCount, key = { it }) { idx ->
                                val isSelected = idx in selectedPages
                                PageSelectCard(
                                    source = source,
                                    index = idx,
                                    selected = isSelected,
                                    heightPx = thumbHeightPx,
                                    showNumber = !source.isCanvas,
                                    onToggle = {
                                        if (source.isCanvas) {
                                            val next = if (isSelected) emptySet() else setOf(0)
                                            applyThumbnailSelection(next)
                                        } else {
                                            val next = if (isSelected) selectedPages - idx else selectedPages + idx
                                            applyThumbnailSelection(next)
                                        }
                                    },
                                )
                            }
                        }

                        // Page range input (for paged notes & PDFs)
                        if (!source.isCanvas) {
                            val accentColor = tokens.accent
                            val dangerColor = tokens.red
                            val fieldShape = RoundedCornerShape(14.dp)
                            val borderColor = when {
                                rangeError != null -> dangerColor
                                fieldFocused -> accentColor
                                else -> tokens.glassInnerRim
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(fieldShape)
                                        .background(tokens.glassInnerTile)
                                        .border(if (fieldFocused || rangeError != null) 1.5.dp else 1.dp, borderColor, fieldShape)
                                        .padding(start = 14.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(Modifier.weight(1f)) {
                                        if (rangeText.isEmpty()) {
                                            Text(
                                                text = stringResource(R.string.selective_export_range_hint),
                                                color = tokens.textMuted,
                                                fontSize = 14.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        BasicTextField(
                                            value = rangeText,
                                            onValueChange = ::onRangeChanged,
                                            singleLine = true,
                                            textStyle = TextStyle(
                                                color = tokens.textPrimary,
                                                fontSize = 14.sp,
                                            ),
                                            cursorBrush = SolidColor(accentColor),
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = KeyboardType.Text,
                                                imeAction = ImeAction.Done,
                                            ),
                                            keyboardActions = KeyboardActions(
                                                onDone = { focusManager.clearFocus() },
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .onFocusChanged { fieldFocused = it.isFocused },
                                        )
                                    }
                                    if (rangeText.isNotEmpty()) {
                                        IconButton(
                                            onClick = { onRangeChanged("") },
                                            modifier = Modifier.size(28.dp),
                                        ) {
                                            Icon(
                                                imageVector = XnotesIcons.close,
                                                contentDescription = stringResource(R.string.selective_export_deselect_all),
                                                tint = tokens.textSecondary,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                                rangeError?.let { err ->
                                    val msg = when (err.kind) {
                                        PageRangeParser.ErrorKind.OUT_OF_RANGE ->
                                            stringResource(R.string.selective_export_err_range, err.maxPage)
                                        PageRangeParser.ErrorKind.REVERSED_RANGE ->
                                            stringResource(R.string.selective_export_err_reversed, err.token)
                                        PageRangeParser.ErrorKind.INVALID_SYNTAX ->
                                            stringResource(R.string.selective_export_err_syntax)
                                    }
                                    Text(
                                        text = msg,
                                        color = dangerColor,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(start = 4.dp),
                                    )
                                }
                            }
                        }
                    }

                    // Section 2: Export as (PDF or Image only)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.selective_export_as),
                            color = tokens.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            FormatTile(
                                icon = XnotesIcons.pdfFile,
                                label = "PDF",
                                selected = format == SelectiveExportFormat.PDF,
                                onClick = { format = SelectiveExportFormat.PDF },
                                modifier = Modifier.weight(1f),
                            )
                            FormatTile(
                                icon = XnotesIcons.image,
                                label = stringResource(R.string.selective_export_format_image),
                                selected = format == SelectiveExportFormat.IMAGE,
                                onClick = { format = SelectiveExportFormat.IMAGE },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // Footer: Cancel + Export
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppleTintedButton(
                text = stringResource(R.string.cancel),
                onClick = dismissAnimated,
            )
            val exportLabel = if (source != null && !source.isCanvas && selectedPages.isNotEmpty() && selectedPages.size < pageCount) {
                stringResource(R.string.selective_export_confirm_count, selectedPages.size)
            } else {
                stringResource(R.string.selective_export_confirm)
            }
            AppleProminentButton(
                text = exportLabel,
                enabled = canExport,
                onClick = { onExport(selectedPages.sorted(), format) },
            )
        }
    }
}

@Composable
private fun PageSelectCard(
    source: SelectiveExportSource,
    index: Int,
    selected: Boolean,
    heightPx: Int,
    showNumber: Boolean,
    onToggle: () -> Unit,
) {
    val palette = LocalPalette.current
    val tokens = LocalAppleTokens.current
    val ratio = source.aspectRatio(index).coerceIn(0.45f, 1.8f)
    val thumbH = 114.dp
    val thumbW = (thumbH * ratio).coerceIn(66.dp, 148.dp)
    val shape = RoundedCornerShape(12.dp)

    val img by produceState(initialValue = source.cachedThumbnail(index), source, index, heightPx) {
        if (value == null) {
            value = source.loadThumbnail(index, heightPx)
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .applePressClickable(haptic = true, role = Role.Checkbox, onClick = onToggle)
            .padding(2.dp),
    ) {
        Box(
            modifier = Modifier
                .size(thumbW, thumbH)
                .clip(shape)
                .background(palette.paper.toComposeColor())
                .border(
                    width = if (selected) 2.2.dp else 1.dp,
                    color = if (selected) tokens.accent else tokens.separator,
                    shape = shape,
                ),
        ) {
            if (img != null) {
                Image(
                    bitmap = img!!,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (selected) 1f else 0.52f),
                )
            } else {
                Icon(
                    imageVector = XnotesIcons.file,
                    contentDescription = null,
                    tint = palette.textDim.toComposeColor().copy(alpha = 0.35f),
                    modifier = Modifier.size(22.dp).align(Alignment.Center),
                )
            }

            // Bottom-center circular selection badge
            val badgeBg = if (selected) palette.accent.toComposeColor() else Color.Black.copy(alpha = 0.28f)
            val badgeBorder = if (selected) palette.accent.toComposeColor() else Color.White.copy(alpha = 0.85f)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(badgeBg)
                    .border(1.5.dp, badgeBorder, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(
                        imageVector = XnotesIcons.check,
                        contentDescription = null,
                        tint = palette.onAccent.toComposeColor(),
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
        if (showNumber) {
            Text(
                text = "${index + 1}",
                color = (if (selected) palette.text else palette.textDim).toComposeColor(),
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            )
        }
    }
}

@Composable
private fun FormatTile(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalAppleTokens.current
    val shape = RoundedCornerShape(18.dp)
    val bg = if (selected) t.accentSoft else t.glassInnerTile
    val border = if (selected) t.accent else t.glassInnerRim
    val fg = if (selected) t.accentText else t.textPrimary
    val iconTint = if (selected) t.accentText else t.textSecondary

    Column(
        modifier = modifier
            .height(82.dp)
            .clip(shape)
            .background(bg)
            .border(if (selected) 1.5.dp else 1.dp, border, shape)
            .applePressClickable(haptic = true, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = iconTint,
            modifier = Modifier.size(26.dp),
        )
        Text(
            text = label,
            color = fg,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}
