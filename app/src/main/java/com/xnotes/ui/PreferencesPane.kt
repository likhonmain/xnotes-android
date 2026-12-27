package com.xnotes.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.model.Orientation
import com.xnotes.core.model.PageSize
import com.xnotes.core.model.Rgba
import com.xnotes.custom.ui.SwatchContrast
import com.xnotes.custom.ui.swatchOuterGlow
import com.xnotes.platform.AppIcons
import com.xnotes.settings.ExplorerLayout
import com.xnotes.core.tools.InkPalette
import com.xnotes.core.tools.ToolbarItem
import com.xnotes.core.tools.ToolbarLayout
import com.xnotes.core.util.NameTemplate
import com.xnotes.settings.Preferences
import com.xnotes.settings.MaterialStyle
import com.xnotes.settings.CornerStyle
import com.xnotes.settings.ToolbarPosition
import com.xnotes.settings.ToolbarSize
import com.xnotes.settings.MaterialColourMode
import com.xnotes.settings.SwatchRole
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.AppleInsetDivider
import com.xnotes.ui.theme.AppleInsetGroup
import com.xnotes.ui.theme.AppleInsetRow
import com.xnotes.ui.theme.AppleProminentButton
import com.xnotes.ui.theme.AppleSectionHeader
import com.xnotes.ui.theme.AppleSegmentedControl
import com.xnotes.ui.theme.AppleSquircleGradients
import com.xnotes.ui.theme.AppleSwitch
import com.xnotes.ui.theme.AppleTintedButton
import com.xnotes.ui.theme.LiquidGlassColorOrb
import com.xnotes.ui.theme.LiquidGlassPill
import com.xnotes.ui.theme.LiquidGlassSlider
import com.xnotes.ui.theme.LocalAppleTokens
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.applePressClickable
import com.xnotes.ui.theme.liquidGlassSurface
import com.xnotes.ui.theme.nested
import com.xnotes.ui.theme.stylusHoverGlass
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.delay

/** One-tap filename templates offered beside the free-text field. */
private val NAME_TEMPLATE_PRESETS = listOf(
    NameTemplate.DEFAULT,
    "note_YYYY-MM-DD",
    "note_YYYY-MM-DD_HH-mm",
)
private val penButtonOptions = listOf("eraser" to R.string.tool_eraser, "pan" to R.string.tool_pan, "select" to R.string.tool_select, "none" to R.string.none)
private val tapGestureOptions = listOf(
    "none" to R.string.none,
    "undo" to R.string.undo,
    "redo" to R.string.redo,
    "toggle_pan" to R.string.toggle_pan,
    "toggle_eraser" to R.string.toggle_eraser,
    "toggle_lasso" to R.string.toggle_lasso,
    "toggle_previous" to R.string.toggle_previous,
)

/**
 * Preferences as a backstage pane (spec 10 §8). Edits apply live — each change is
 * pushed straight to the [Editor] (and persisted), so theme/page tweaks are seen
 * immediately, including in the surrounding backstage.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PreferencesPane(
    editor: Editor,
    compact: Boolean,
    sidebarOpen: Boolean,
    onShowSidebar: () -> Unit,
    onBackToHome: () -> Unit,
    onImportCodeTheme: () -> Unit = {},
    onImportFont: () -> Unit = {},
    onBackup: (export: Boolean) -> Unit = {},
) {
    val palette = LocalPalette.current
    val tokens = LocalAppleTokens.current
    val ctx = LocalContext.current
    val focusManager = LocalFocusManager.current
    var prefs by remember { mutableStateOf(editor.preferences) }
    var currentAppIcon by remember { mutableStateOf(AppIcons.current(ctx)) }
    var pickingAppIcon by remember { mutableStateOf(false) }
    fun update(p: Preferences) {
        prefs = p
        editor.applyPreferences(p)
    }
    // Home, explorer and export settings leave the open note alone, so they skip its canvas refresh.
    fun updateHome(p: Preferences) {
        prefs = p
        editor.applyHomePreferences(p)
    }
    var namingColor by remember { mutableStateOf<Rgba?>(null) }
    namingColor?.let { c -> ColorNameDialog(editor, c) { namingColor = null } }
    // Follow out-of-pane preference changes too (the .scm import round-trips a picker).
    LaunchedEffect(editor.prefsVersion) { prefs = editor.preferences }

    val listState = rememberLazyListState()
    // Which bar the toolbar section is arranging. The two are separate layouts, so the drag state
    // below always belongs to whichever is on screen.
    var canvasTab by remember { mutableStateOf(false) }
    val layout = if (canvasTab) editor.canvasToolbarLayout else editor.toolbarLayout
    // Toolbar drag state, hoisted here so the floating "ghost" chip can be drawn at the pane
    // root (above and outside the scroll, so it is never clipped). Bounds are plain maps read
    // only at drag time; observable state is just the dragged item, finger, and drop slot.
    var dragItem by remember { mutableStateOf<ToolbarItem?>(null) }
    var dragFinger by remember { mutableStateOf(Offset.Zero) }
    var dragGrab by remember { mutableStateOf(Offset.Zero) }
    var dropTarget by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val chipBounds = remember { mutableMapOf<ToolbarItem, Rect>() }
    val sectionBounds = remember { mutableMapOf<Int, Rect>() }
    val sectionGrabBounds = remember { mutableMapOf<Int, Rect>() }
    // Section-drag state (the whole card, by its grip handle); shares the finger/grab with the
    // chip drag since only one gesture runs at a time. The drop slot is an insertion index.
    var dragSection by remember { mutableStateOf<Int?>(null) }
    var sectionDropTarget by remember { mutableStateOf<Int?>(null) }
    var paneTopLeft by remember { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(Rect.Zero) }
    fun editedLayout(): ToolbarLayout = if (canvasTab) editor.canvasToolbarLayout else editor.toolbarLayout
    fun applyEdited(next: ToolbarLayout) {
        if (canvasTab) editor.applyCanvasToolbarLayout(next) else editor.applyToolbarLayout(next)
    }
    fun retarget() {
        dropTarget = toolbarDropTarget(editedLayout(), dragFinger, chipBounds, sectionBounds)
    }
    fun retargetSection() {
        sectionDropTarget = toolbarSectionDropTarget(editedLayout(), dragFinger, sectionBounds)
    }
    fun showTab(canvas: Boolean) {
        if (canvasTab == canvas) return
        canvasTab = canvas
        // The bounds maps are keyed by item and the two bars share most items, so stale entries
        // from the other tab would aim a drop at a chip that is no longer there.
        chipBounds.clear()
        sectionBounds.clear()
        sectionGrabBounds.clear()
        dragItem = null
        dragSection = null
        dropTarget = null
        sectionDropTarget = null
    }

    // A tap on empty space dismisses the template field's focus; children consume their own taps.
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } }
            .onGloballyPositioned { paneTopLeft = it.boundsInRoot().topLeft },
    ) {
    Column(Modifier.fillMaxSize()) {
        // Leading button inline with the title, at a constant row height so toggling the sidebar never
        // shifts the settings below: a back arrow to Home on compact, else a hamburger when hidden.
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            if (compact) {
                Tooltip(stringResource(R.string.back_to_home)) {
                    IconButton(onClick = onBackToHome) {
                        Icon(XnotesIcons.prev, stringResource(R.string.back_to_home), tint = tokens.textPrimary, modifier = Modifier.size(24.dp))
                    }
                }
                Spacer(Modifier.width(4.dp))
            } else if (!sidebarOpen) {
                Tooltip(stringResource(R.string.show_sidebar)) {
                    IconButton(onClick = onShowSidebar) {
                        Icon(XnotesIcons.menu, stringResource(R.string.show_sidebar), tint = tokens.textPrimary, modifier = Modifier.size(24.dp))
                    }
                }
                Spacer(Modifier.width(4.dp))
            }
            Text(
                stringResource(R.string.preferences),
                color = tokens.textPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp,
                letterSpacing = (-0.5).sp,
            )
            Spacer(Modifier.weight(1f))
            LiquidGlassPill(
                text = stringResource(R.string.reset_to_defaults),
                onClick = { update(Preferences()) },
            )
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(
            state = listState,
            // Ending at the keyboard's edge scrolls a focused field up out from under it.
            // Lazy section composition ensures opening Preferences only composes visible cards (120fps open!).
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .onGloballyPositioned { viewport = it.boundsInRoot() },
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "pref_general") {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            AppleSectionHeader(stringResource(R.string.pref_general))
            AppleInsetGroup {
                AppleInsetRow(
                    title = stringResource(R.string.app_icon),
                    subtitle = stringResource(currentAppIcon.label),
                    leadingIcon = XnotesIcons.palette,
                    iconGradient = AppleSquircleGradients.Blue,
                    onClick = { pickingAppIcon = true },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppIconImage(currentAppIcon, 30.dp, stringResource(R.string.app_icon))
                            Icon(XnotesIcons.next, null, tint = tokens.textMuted, modifier = Modifier.size(15.dp))
                        }
                    },
                )
                AppleInsetDivider()
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_ui_theme))
                    val appearances = listOf(
                        "system" to R.string.theme_system,
                        "light" to R.string.theme_light,
                        "dark" to R.string.theme_dark,
                        "oled" to R.string.theme_oled,
                    )
                    AppleSegmentedControl(
                        options = appearances,
                        selectedIndex = appearances.indexOfFirst { it.first == prefs.uiAppearance }.coerceAtLeast(0),
                        onSelect = { _, opt -> update(prefs.copy(uiAppearance = opt.first)) },
                        label = { stringResource(it.second) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    val systemColours = prefs.materialMode == MaterialColourMode.SYSTEM
                    FieldLabel(stringResource(R.string.material_tone))
                    val modes = listOf(
                        MaterialColourMode.SYSTEM to R.string.material_system_colours,
                        MaterialColourMode.SINGLE to R.string.material_single_tone,
                        MaterialColourMode.DUAL to R.string.material_dual_tone,
                    )
                    AppleSegmentedControl(
                        options = modes,
                        selectedIndex = modes.indexOfFirst { it.first == prefs.materialMode }.coerceAtLeast(0),
                        onSelect = { _, opt -> update(prefs.copy(materialMode = opt.first)) },
                        label = { stringResource(it.second) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!systemColours) {
                        key(prefs.materialMode) { MaterialColourPicker(prefs, ::update) }
                        CustomMaterialControls(prefs, ::update)
                    } else if (Build.VERSION.SDK_INT < 31) {
                        Text(stringResource(R.string.material_system_fallback), color = tokens.textSecondary, fontSize = 12.sp)
                    }
                }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_corners))
                    val corners = listOf(
                        CornerStyle.SHARP to R.string.corners_sharp,
                        CornerStyle.ROUNDED to R.string.corners_rounded,
                        CornerStyle.SOFT to R.string.corners_soft,
                    )
                    AppleSegmentedControl(
                        options = corners,
                        selectedIndex = corners.indexOfFirst { it.first == prefs.cornerStyle }.coerceAtLeast(0),
                        onSelect = { _, opt -> updateHome(prefs.copy(cornerStyle = opt.first)) },
                        label = { stringResource(it.second) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                AppleInsetDivider(indented = false)
                CheckRow(
                    label = stringResource(R.string.pref_liquid_glass),
                    checked = prefs.liquidGlassEnabled,
                    subtitle = stringResource(R.string.pref_liquid_glass_subtitle),
                ) { updateHome(prefs.copy(liquidGlassEnabled = it)) }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    LiquidGlassLivePreview(enabled = prefs.liquidGlassEnabled)
                    AnimatedVisibility(visible = prefs.liquidGlassEnabled) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val refractPct = (prefs.liquidGlassRefraction * 100f).toInt().coerceIn(0, 100)
                            FieldLabel(stringResource(R.string.pref_liquid_glass_refraction, refractPct))
                            LiquidGlassSlider(
                                value = prefs.liquidGlassRefraction,
                                onValueChange = {
                                    val snapped = (Math.round(it * 20f) / 20f).coerceIn(0f, 1f)
                                    updateHome(prefs.copy(liquidGlassRefraction = snapped))
                                },
                                valueRange = 0f..1f,
                                steps = 19,
                                modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth(),
                            )
                            val frostPct = (prefs.liquidGlassFrost * 100f).toInt().coerceIn(0, 100)
                            FieldLabel(stringResource(R.string.pref_liquid_glass_frost, frostPct))
                            LiquidGlassSlider(
                                value = prefs.liquidGlassFrost,
                                onValueChange = {
                                    val snapped = (Math.round(it * 20f) / 20f).coerceIn(0f, 1f)
                                    updateHome(prefs.copy(liquidGlassFrost = snapped))
                                },
                                valueRange = 0f..1f,
                                steps = 19,
                                modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth(),
                            )
                        }
                    }
                    val isGlassDefault = prefs.liquidGlassEnabled &&
                        kotlin.math.abs(prefs.liquidGlassRefraction - Preferences.DEFAULT_GLASS_REFRACTION) <= 1e-4f &&
                        kotlin.math.abs(prefs.liquidGlassFrost - Preferences.DEFAULT_GLASS_FROST) <= 1e-4f
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        AppleTintedButton(
                            text = stringResource(R.string.pref_liquid_glass_reset),
                            enabled = !isGlassDefault,
                            onClick = {
                                updateHome(
                                    prefs.copy(
                                        liquidGlassEnabled = true,
                                        liquidGlassRefraction = Preferences.DEFAULT_GLASS_REFRACTION,
                                        liquidGlassFrost = Preferences.DEFAULT_GLASS_FROST,
                                    ),
                                )
                            },
                        )
                    }
                }
                AppleInsetDivider(indented = false)
                CheckRow(stringResource(R.string.pref_start_fullscreen), editor.fullscreen) { editor.setFullscreenPref(it) }
            }
            }
            }

            item(key = "pref_input") {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            AppleSectionHeader(stringResource(R.string.pref_input))
            AppleInsetGroup {
                CheckRow(stringResource(R.string.pref_finger_draws), prefs.fingerDraws) { update(prefs.copy(fingerDraws = it)) }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_zoom_lock_pan))
                    val panOpts = listOf(
                        "single" to R.string.pan_single,
                        "double" to R.string.pan_two,
                        "none" to R.string.pan_none,
                    )
                    AppleSegmentedControl(
                        options = panOpts,
                        selectedIndex = panOpts.indexOfFirst { it.first == prefs.zoomLockPan }.coerceAtLeast(0),
                        onSelect = { _, opt -> update(prefs.copy(zoomLockPan = opt.first)) },
                        label = { stringResource(it.second) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                AppleInsetDivider(indented = false)
                CheckRow(stringResource(R.string.pref_detect_shapes), prefs.detectShapes) { update(prefs.copy(detectShapes = it)) }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_pen_button_hold))
                    AppleSegmentedControl(
                        options = penButtonOptions,
                        selectedIndex = penButtonOptions.indexOfFirst { it.first == prefs.penButtonTool }.coerceAtLeast(0),
                        onSelect = { _, opt -> update(prefs.copy(penButtonTool = opt.first)) },
                        label = { stringResource(it.second) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (prefs.penButtonTool == "eraser" || prefs.penButtonTool == "pan") {
                    AppleInsetDivider(indented = false)
                    CheckRow(stringResource(R.string.pref_pen_button_hover), prefs.penButtonHover) {
                        update(prefs.copy(penButtonHover = it))
                    }
                }
                val tapOptions = tapGestureOptions.map { (id, res) -> id to stringResource(res) }
                AppleInsetDivider(indented = false)
                InsetDropdownRow(stringResource(R.string.pref_two_finger_tap), tapOptions, prefs.twoFingerTap) { update(prefs.copy(twoFingerTap = it)) }
                AppleInsetDivider(indented = false)
                InsetDropdownRow(stringResource(R.string.pref_three_finger_tap), tapOptions, prefs.threeFingerTap) { update(prefs.copy(threeFingerTap = it)) }
                AppleInsetDivider(indented = false)
                InsetDropdownRow(stringResource(R.string.pref_stylus_double_tap), tapOptions, prefs.stylusDoubleTap) { update(prefs.copy(stylusDoubleTap = it)) }
                AppleInsetDivider(indented = false)
                InsetDropdownRow(stringResource(R.string.pref_stylus_button_tap), tapOptions, prefs.stylusButtonTap) { update(prefs.copy(stylusButtonTap = it)) }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_redmi_buttons))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.pen_button_1), color = tokens.textSecondary, fontSize = 12.sp)
                            OptionDropdown(tapOptions, prefs.stylusButton1Tap) { update(prefs.copy(stylusButton1Tap = it)) }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.pen_button_2), color = tokens.textSecondary, fontSize = 12.sp)
                            OptionDropdown(tapOptions, prefs.stylusButton2Tap) { update(prefs.copy(stylusButton2Tap = it)) }
                        }
                    }
                }
                AppleInsetDivider(indented = false)
                CheckRow(stringResource(R.string.pref_volume_keys_turn_pages), prefs.volumeKeysTurnPages) { update(prefs.copy(volumeKeysTurnPages = it)) }
            }
            }
            }

            item(key = "pref_new_notes") {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            AppleSectionHeader(stringResource(R.string.pref_new_notes))
            AppleInsetGroup {
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_filename_template))
                    Text(
                        stringResource(R.string.pref_filename_template_help),
                        color = tokens.textSecondary,
                        fontSize = 12.sp,
                    )
                    OutlinedTextField(
                        value = prefs.newNoteNameTemplate,
                        onValueChange = { update(prefs.copy(newNoteNameTemplate = it)) },
                        singleLine = true,
                        placeholder = { Text(NameTemplate.DEFAULT) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NAME_TEMPLATE_PRESETS.forEach { t ->
                            Chip(t, prefs.newNoteNameTemplate == t) { update(prefs.copy(newNoteNameTemplate = t)) }
                        }
                    }
                    Text(
                        stringResource(R.string.pref_next_note_named, "${editor.newNoteStem(emptySet())}.xnote"),
                        color = tokens.textSecondary,
                        fontSize = 12.sp,
                    )
                }
            }
            }
            }

            item(key = "pref_page") {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            AppleSectionHeader(stringResource(R.string.pref_page))
            AppleInsetGroup {
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_default_page_size))
                    SizeDropdown(prefs.defaultPageSize) { it?.let { size -> update(prefs.copy(defaultPageSize = size)) } }
                    if (prefs.defaultPageSize == PageSize.CUSTOM) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MillimetreField(stringResource(R.string.width_mm), prefs.customPageWidthMm) {
                                update(prefs.copy(customPageWidthMm = it))
                            }
                            MillimetreField(stringResource(R.string.height_mm), prefs.customPageHeightMm) {
                                update(prefs.copy(customPageHeightMm = it))
                            }
                        }
                    } else {
                        FieldLabel(stringResource(R.string.pref_orientation))
                        val orientations = listOf(
                            Orientation.PORTRAIT to R.string.orientation_portrait,
                            Orientation.LANDSCAPE to R.string.orientation_landscape,
                        )
                        AppleSegmentedControl(
                            options = orientations,
                            selectedIndex = if (prefs.defaultPageOrientation == Orientation.LANDSCAPE) 1 else 0,
                            onSelect = { _, opt -> update(prefs.copy(defaultPageOrientation = opt.first)) },
                            label = { stringResource(it.second) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                AppleInsetDivider(indented = false)
                CheckRow(stringResource(R.string.pref_hide_page_borders), prefs.hidePageBorders) {
                    update(prefs.copy(hidePageBorders = it))
                }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_side_margin_px, prefs.sideMargin.toInt()))
                    LiquidGlassSlider(
                        value = prefs.sideMargin.toFloat(),
                        onValueChange = { update(prefs.copy(sideMargin = it.toDouble())) },
                        valueRange = 0f..64f,
                        modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
                    )
                }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_page_colour))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SwatchCircles(editor, SwatchRole.PAPER, prefs.pageColor) { update(prefs.copy(pageColor = it)) }
                    }
                }
                AppleInsetDivider(indented = false)
                CheckRow(stringResource(R.string.pref_page_colour_follows_theme), prefs.pageColor == null) {
                    update(
                        prefs.copy(
                            pageColor = if (it) null else com.xnotes.custom.pagecolor.UnifiedPageColor.defaultUnfollowedPaper(
                                palette.paper,
                                editor.swatches(SwatchRole.PAPER),
                            ),
                        ),
                    )
                }
            }
            }
            }

            item(key = "pref_home_explorer") {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            AppleSectionHeader(stringResource(R.string.pref_home_explorer))
            AppleInsetGroup {
                InsetBlock {
                    Text(
                        stringResource(R.string.pref_home_explorer_help),
                        color = tokens.textSecondary,
                        fontSize = 12.sp,
                    )
                    FieldLabel(stringResource(R.string.pref_default_layout))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExplorerLayout.entries.forEach { l -> Chip(stringResource(l.labelRes), editor.explorerView.layout == l) { editor.setDefaultLayout(l) } }
                    }
                }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_switcher_layouts))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExplorerLayout.entries.forEach { l ->
                            val on = l in prefs.switcherLayouts
                            ExplorerChip(stringResource(l.labelRes), on, icon = if (on) XnotesIcons.check else XnotesIcons.plus) {
                                val next = if (on) prefs.switcherLayouts - l else prefs.switcherLayouts + l
                                if (next.isNotEmpty()) updateHome(prefs.copy(switcherLayouts = ExplorerLayout.entries.filter { it in next }))
                            }
                        }
                    }
                }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_sidebar_sections))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        @Composable
                        fun section(label: String, on: Boolean, flip: () -> Preferences) =
                            ExplorerChip(label, on, icon = if (on) XnotesIcons.check else XnotesIcons.plus) { updateHome(flip()) }
                        section(stringResource(R.string.recent), prefs.sidebarRecent) { prefs.copy(sidebarRecent = !prefs.sidebarRecent) }
                        section(stringResource(R.string.pinned), prefs.sidebarPinned) { prefs.copy(sidebarPinned = !prefs.sidebarPinned) }
                        section(stringResource(R.string.toolbar_colours), prefs.sidebarColours) { prefs.copy(sidebarColours = !prefs.sidebarColours) }
                        if (prefs.trashDays != 0) section(stringResource(R.string.trash), prefs.sidebarTrash) { prefs.copy(sidebarTrash = !prefs.sidebarTrash) }
                    }
                }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_home_opens_to))
                    val openOpts = listOf(
                        "top" to R.string.top_folder,
                        "last" to R.string.last_folder,
                        "shelves" to R.string.recent_and_pinned,
                    )
                    AppleSegmentedControl(
                        options = openOpts,
                        selectedIndex = openOpts.indexOfFirst { it.first == prefs.homeOpensTo }.coerceAtLeast(0),
                        onSelect = { _, opt -> updateHome(prefs.copy(homeOpensTo = opt.first)) },
                        label = { stringResource(it.second) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    val words = rememberExplorerWords()
                    FieldLabel(stringResource(R.string.pref_dates))
                    val dateOpts = listOf(
                        "relative" to words.daysAgo(2),
                        "day" to "${words.shortWeekday(java.time.DayOfWeek.WEDNESDAY)} ${clockText(words, java.time.LocalTime.of(17, 30), true)}",
                        "date" to words.dayMonthYear(16, java.time.Month.SEPTEMBER, 2026),
                    )
                    AppleSegmentedControl(
                        options = dateOpts,
                        selectedIndex = dateOpts.indexOfFirst { it.first == prefs.dateStyle }.coerceAtLeast(0),
                        onSelect = { _, opt -> updateHome(prefs.copy(dateStyle = opt.first)) },
                        label = { it.second },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_tapping_file))
                    val tapFileOpts = listOf(
                        false to R.string.tap_opens,
                        true to R.string.tap_previews,
                    )
                    AppleSegmentedControl(
                        options = tapFileOpts,
                        selectedIndex = if (prefs.tapPreviews) 1 else 0,
                        onSelect = { _, opt -> updateHome(prefs.copy(tapPreviews = opt.first)) },
                        label = { stringResource(it.second) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_keep_deleted))
                    val trashOpts = listOf(
                        0 to stringResource(R.string.off),
                        7 to pluralStringResource(R.plurals.days_count, 7, 7),
                        30 to pluralStringResource(R.plurals.days_count, 30, 30),
                        Preferences.TRASH_FOREVER to stringResource(R.string.until_emptied),
                    )
                    AppleSegmentedControl(
                        options = trashOpts,
                        selectedIndex = trashOpts.indexOfFirst { it.first == prefs.trashDays }.coerceAtLeast(0),
                        onSelect = { _, opt -> updateHome(prefs.copy(trashDays = opt.first)) },
                        label = { it.second },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (editor.browseRoot != null) {
                    AppleInsetDivider(indented = false)
                    InsetBlock {
                        FieldLabel(stringResource(R.string.pref_colour_names))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            editor.colorNames.entries.sortedBy { it.value.lowercase() }.forEach { (c, name) ->
                                Row(
                                    Modifier.clip(RoundedCornerShape(12.dp)).background(tokens.cardRaised)
                                        .border(0.75.dp, tokens.separator, RoundedCornerShape(12.dp))
                                        .applePressClickable { namingColor = c }.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(Modifier.size(10.dp).clip(CircleShape).background(codeTint(c, palette)))
                                    Text(name, color = tokens.textPrimary, fontSize = 14.sp, maxLines = 1)
                                }
                            }
                            var picking by remember { mutableStateOf(false) }
                            Box {
                                ExplorerChip(stringResource(R.string.name_a_colour), false, icon = XnotesIcons.plus) { picking = true }
                                DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                                    ColorCodeMenuContent { c -> picking = false; if (c != null) namingColor = c }
                                }
                            }
                        }
                    }
                }
                AppleInsetDivider(indented = false)
                CheckRow(stringResource(R.string.pref_per_folder_views), prefs.perFolderViews) { updateHome(prefs.copy(perFolderViews = it)) }
                AppleInsetDivider(indented = false)
                CheckRow(stringResource(R.string.pref_show_folder_counts), prefs.showFolderCounts) { updateHome(prefs.copy(showFolderCounts = it)) }
                AppleInsetDivider(indented = false)
                CheckRow(stringResource(R.string.pref_show_extensions), prefs.showExtensions) { updateHome(prefs.copy(showExtensions = it)) }
            }
            }
            }

            item(key = "pref_pdf_export") {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            AppleSectionHeader(stringResource(R.string.pref_pdf_export))
            AppleInsetGroup {
                CheckRow(stringResource(R.string.pref_pdf_heading_bookmarks), prefs.pdfHeadingBookmarks) {
                    updateHome(prefs.copy(pdfHeadingBookmarks = it))
                }
            }
            }
            }

            item(key = "pref_performance") {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            AppleSectionHeader(stringResource(R.string.pref_performance))
            AppleInsetGroup {
                InsetBlock {
                    val cacheMin = com.xnotes.canvas.CacheBudget.MIN_MB
                    val cacheStep = com.xnotes.canvas.CacheBudget.STEP_MB
                    val cacheStops = (editor.maxCacheMemoryMb() - cacheMin) / cacheStep + 1
                    val cacheStop = if (prefs.cacheMemoryMb <= 0) 0 else ((prefs.cacheMemoryMb - cacheMin) / cacheStep + 1).coerceIn(1, cacheStops)
                    FieldLabel(
                        if (cacheStop == 0) stringResource(R.string.pref_cache_memory_auto, (editor.automaticCacheBudget() shr 20).toInt())
                        else stringResource(R.string.pref_cache_memory_mb, cacheMin + (cacheStop - 1) * cacheStep),
                    )
                    LiquidGlassSlider(
                        value = cacheStop.toFloat(),
                        onValueChange = {
                            val stop = Math.round(it)
                            update(prefs.copy(cacheMemoryMb = if (stop == 0) 0 else cacheMin + (stop - 1) * cacheStep))
                        },
                        valueRange = 0f..cacheStops.toFloat(),
                        steps = (cacheStops - 1).coerceAtLeast(0),
                        modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
                    )
                    Text(
                        stringResource(R.string.pref_cache_help),
                        color = tokens.textSecondary,
                        fontSize = 12.sp,
                    )
                }
                AppleInsetDivider(indented = false)
                CheckRow(
                    label = stringResource(R.string.pref_disable_front_buffering),
                    checked = prefs.disableFrontBuffering,
                    subtitle = stringResource(R.string.pref_front_buffering_help),
                ) {
                    update(prefs.copy(disableFrontBuffering = it))
                }
            }
            }
            }

            if (editor.treeSitterAvailable) {
                item(key = "pref_code_highlighting") {
                Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
                AppleSectionHeader(stringResource(R.string.pref_code_highlighting))
                AppleInsetGroup {
                    val langOptions = editor.scmLanguages().map { it to it }
                    InsetDropdownRow(
                        label = stringResource(R.string.pref_default_code_language),
                        subtitle = stringResource(R.string.pref_code_language_help),
                        options = listOf("plain" to stringResource(R.string.code_plain)) + langOptions,
                        selectedId = prefs.defaultCodeLanguage,
                    ) { update(prefs.copy(defaultCodeLanguage = it)) }
                    AppleInsetDivider(indented = false)
                    InsetBlock {
                        FieldLabel(stringResource(R.string.pref_code_theme))
                        Text(
                            stringResource(R.string.pref_code_theme_help),
                            color = tokens.textSecondary,
                            fontSize = 12.sp,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppleTintedButton(stringResource(R.string.import_theme), onClick = onImportCodeTheme)
                            if (editor.hasCustomCodeTheme) {
                                Text(
                                    prefs.codeThemeName ?: stringResource(R.string.custom_theme),
                                    color = tokens.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                AppleTintedButton(stringResource(R.string.reset), destructive = true, onClick = { editor.resetCodeTheme() })
                            }
                        }
                    }
                }
                }
                }
            }

            item(key = "pref_fonts") {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            AppleSectionHeader(stringResource(R.string.pref_fonts))
            AppleInsetGroup {
                InsetBlock {
                    Text(
                        stringResource(R.string.pref_fonts_help),
                        color = tokens.textSecondary,
                        fontSize = 12.sp,
                    )
                    AppleTintedButton(stringResource(R.string.import_font), onClick = onImportFont)
                    for (font in editor.customFonts) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                font.label,
                                color = tokens.textPrimary,
                                fontSize = 14.sp,
                                style = TextStyle(fontFamily = font.face.toComposeFamily()),
                                modifier = Modifier.weight(1f),
                            )
                            if (font.mono) {
                                Text(stringResource(R.string.mono_suffix), color = tokens.accentText, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            AppleTintedButton(stringResource(R.string.remove), destructive = true, onClick = { editor.removeCustomFont(font.face) })
                        }
                    }
                }
            }
            }
            }

            item(key = "pref_toolbar") {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            AppleSectionHeader(stringResource(R.string.pref_toolbar))
            AppleInsetGroup {
                val look = prefs.toolbarLook
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_toolbar_style))
                    val styleOpts = listOf(
                        false to R.string.toolbar_docked,
                        true to R.string.toolbar_floating,
                    )
                    AppleSegmentedControl(
                        options = styleOpts,
                        selectedIndex = if (look.floating) 1 else 0,
                        onSelect = { _, opt -> updateHome(prefs.copy(toolbarLook = look.copy(floating = opt.first))) },
                        label = { stringResource(it.second) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_toolbar_position))
                    val posOpts = listOf(
                        ToolbarPosition.TOP to R.string.edge_top,
                        ToolbarPosition.BOTTOM to R.string.edge_bottom,
                        ToolbarPosition.LEFT to R.string.edge_left,
                        ToolbarPosition.RIGHT to R.string.edge_right,
                    )
                    AppleSegmentedControl(
                        options = posOpts,
                        selectedIndex = posOpts.indexOfFirst { it.first == look.position }.coerceAtLeast(0),
                        onSelect = { _, opt -> updateHome(prefs.copy(toolbarLook = look.copy(position = opt.first))) },
                        label = { stringResource(it.second) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_toolbar_size))
                    val sizeOpts = listOf(
                        ToolbarSize.COMPACT to R.string.toolbar_size_compact,
                        ToolbarSize.REGULAR to R.string.toolbar_size_regular,
                        ToolbarSize.COMFORTABLE to R.string.toolbar_size_comfortable,
                    )
                    AppleSegmentedControl(
                        options = sizeOpts,
                        selectedIndex = sizeOpts.indexOfFirst { it.first == look.size }.coerceAtLeast(0),
                        onSelect = { _, opt -> updateHome(prefs.copy(toolbarLook = look.copy(size = opt.first))) },
                        label = { stringResource(it.second) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    FieldLabel(stringResource(R.string.pref_toolbar_colours_n, editor.toolbarColorCount))
                    LiquidGlassSlider(
                        value = editor.toolbarColorCount.toFloat(),
                        onValueChange = { editor.applyToolbarColorCount(Math.round(it)) },
                        valueRange = 1f..InkPalette.MAX_SWATCHES.toFloat(),
                        steps = InkPalette.MAX_SWATCHES - 2,
                        modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
                    )
                }
                AppleInsetDivider(indented = false)
                InsetBlock {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val barKinds = listOf(false to stringResource(R.string.kind_note), true to stringResource(R.string.kind_canvas))
                        AppleSegmentedControl(
                            options = barKinds,
                            selectedIndex = if (canvasTab) 1 else 0,
                            onSelect = { _, opt -> showTab(opt.first) },
                            label = { it.second },
                            modifier = Modifier.width(210.dp),
                        )
                        Spacer(Modifier.weight(1f))
                        AppleTintedButton(
                            text = stringResource(R.string.reset),
                            onClick = { applyEdited(if (canvasTab) ToolbarLayout.CANVAS_DEFAULT else ToolbarLayout.DEFAULT) },
                        )
                    }
                    Text(
                        stringResource(R.string.pref_toolbar_help),
                        color = tokens.textSecondary,
                        fontSize = 12.sp,
                    )
                    ToolbarCustomizerBody(
                        layout = layout,
                        dragItem = dragItem,
                        dropTarget = dropTarget,
                        dragSection = dragSection,
                        sectionDropTarget = sectionDropTarget,
                        chipBounds = chipBounds,
                        sectionBounds = sectionBounds,
                        sectionGrabBounds = sectionGrabBounds,
                        onToggle = { s, i -> applyEdited(editedLayout().toggleVisible(s, i)) },
                        onDelete = { s -> applyEdited(editedLayout().removeSection(s)) },
                        onAdd = { applyEdited(editedLayout().addSection()) },
                        onDragStart = { item, local ->
                            dragItem = item
                            dragGrab = local
                            dragFinger = (chipBounds[item]?.topLeft ?: Offset.Zero) + local
                            retarget()
                        },
                        onDrag = { delta -> dragFinger += delta; retarget() },
                        onDrop = {
                            val target = dropTarget
                            val moving = dragItem
                            if (target != null && moving != null) {
                                val cur = editedLayout()
                                val fSec = cur.sections.indexOfFirst { s -> s.entries.any { it.item == moving } }
                                val fIdx = if (fSec >= 0) cur.sections[fSec].entries.indexOfFirst { it.item == moving } else -1
                                if (fSec >= 0 && fIdx >= 0) {
                                    applyEdited(cur.moveItem(fSec, fIdx, target.first, target.second))
                                }
                            }
                            dragItem = null
                            dropTarget = null
                        },
                        onCancel = {
                            dragItem = null
                            dropTarget = null
                        },
                        onSectionDragStart = { sec, local ->
                            dragSection = sec
                            val grab = sectionGrabBounds[sec]?.topLeft ?: sectionBounds[sec]?.topLeft ?: Offset.Zero
                            val card = sectionBounds[sec]?.topLeft ?: Offset.Zero
                            dragFinger = grab + local
                            dragGrab = dragFinger - card
                            retargetSection()
                        },
                        onSectionDrag = { delta -> dragFinger += delta; retargetSection() },
                        onSectionDrop = {
                            val from = dragSection
                            val insertAt = sectionDropTarget
                            if (from != null && insertAt != null) {
                                val cur = editedLayout()
                                val to = (if (insertAt > from) insertAt - 1 else insertAt).coerceIn(0, cur.sections.lastIndex)
                                if (to != from) applyEdited(cur.moveSection(from, to))
                            }
                            dragSection = null
                            sectionDropTarget = null
                        },
                        onSectionCancel = {
                            dragSection = null
                            sectionDropTarget = null
                        },
                    )
                }
            }
            }
            }

            item(key = "pref_backup") {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            AppleSectionHeader(stringResource(R.string.pref_backup))
            AppleInsetGroup {
                InsetBlock {
                    Text(stringResource(R.string.pref_backup_help), color = tokens.textSecondary, fontSize = 12.5.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AppleProminentButton(stringResource(R.string.export_settings), onClick = { onBackup(true) })
                        AppleTintedButton(stringResource(R.string.import_settings), onClick = { onBackup(false) })
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            }
            }
        }
    }
    if (pickingAppIcon) {
        IconPicker(
            current = currentAppIcon,
            onPick = { AppIcons.apply(ctx, it); currentAppIcon = it },
            onDismiss = { pickingAppIcon = false },
        )
    }
        // The dragged chip/section's floating copy: a pane-root sibling so the scroll never clips it.
        val gx = (dragFinger.x - dragGrab.x - paneTopLeft.x).toInt()
        val gy = (dragFinger.y - dragGrab.y - paneTopLeft.y).toInt()
        val ghostChip = dragItem
        val ghostSecIdx = dragSection
        if (ghostChip != null) {
            Box(Modifier.offset { IntOffset(gx, gy) }) { ToolbarDragGhost(ghostChip) }
        } else if (ghostSecIdx != null) {
            val sectionG = (if (canvasTab) editor.canvasToolbarLayout else editor.toolbarLayout)
                .sections.getOrNull(ghostSecIdx)
            val widthG = sectionBounds[ghostSecIdx]?.width
            if (sectionG != null && widthG != null) {
                Box(Modifier.offset { IntOffset(gx, gy) }) { SectionCardGhost(sectionG, widthG) }
            }
        }
    }

    // While dragging near a vertical edge of the scroll viewport, ease the list along so items
    // off-screen can be reached without lifting the finger.
    LaunchedEffect(dragItem != null || dragSection != null) {
        while (dragItem != null || dragSection != null) {
            val band = 90f
            val y = dragFinger.y
            val delta = when {
                y < viewport.top + band -> -((viewport.top + band - y) / band) * 14f
                y > viewport.bottom - band -> ((y - (viewport.bottom - band)) / band) * 14f
                else -> 0f
            }
            if (delta != 0f) {
                listState.scrollBy(delta)
                if (dragItem != null) retarget() else retargetSection()
            }
            delay(16L)
        }
    }
}

@Composable
private fun InsetBlock(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun InsetDropdownRow(
    label: String,
    options: List<Pair<String, String>>,
    selectedId: String,
    subtitle: String? = null,
    onSelect: (String) -> Unit,
) {
    val tokens = LocalAppleTokens.current
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = tokens.textPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = tokens.textSecondary, fontSize = 12.sp)
            }
        }
        OptionDropdown(options, selectedId, onSelect)
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, color = LocalAppleTokens.current.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomMaterialControls(prefs: Preferences, update: (Preferences) -> Unit) {
    val palette = LocalPalette.current
    val styles = listOf(
        MaterialStyle.TONAL_SPOT to R.string.material_style_soft,
        MaterialStyle.VIBRANT to R.string.material_style_vivid,
        MaterialStyle.FIDELITY to R.string.material_style_original,
        MaterialStyle.EXPRESSIVE to R.string.material_style_playful,
        MaterialStyle.FRUIT_SALAD to R.string.material_style_fresh,
        MaterialStyle.RAINBOW to R.string.material_style_clean,
        MaterialStyle.NEUTRAL to R.string.material_style_muted,
        MaterialStyle.MONOCHROME to R.string.material_style_grayscale,
    )
    FieldLabel(stringResource(R.string.material_style))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        styles.forEach { (style, label) ->
            Chip(stringResource(label), prefs.materialStyle == style) {
                update(prefs.copy(materialStyle = style))
            }
        }
    }
    val description = when (prefs.materialStyle) {
        MaterialStyle.TONAL_SPOT -> R.string.material_style_soft_description
        MaterialStyle.VIBRANT -> R.string.material_style_vivid_description
        MaterialStyle.FIDELITY -> R.string.material_style_original_description
        MaterialStyle.EXPRESSIVE -> R.string.material_style_playful_description
        MaterialStyle.FRUIT_SALAD -> R.string.material_style_fresh_description
        MaterialStyle.RAINBOW -> R.string.material_style_clean_description
        MaterialStyle.NEUTRAL -> R.string.material_style_muted_description
        MaterialStyle.MONOCHROME -> R.string.material_style_grayscale_description
    }
    Text(stringResource(description), color = palette.textDim.toComposeColor(), fontSize = 12.sp)
    val percent = Math.round(prefs.materialContrast * 100).toInt()
    FieldLabel(stringResource(R.string.material_contrast, if (percent > 0) "+$percent%" else "$percent%"))
    LiquidGlassSlider(
        value = prefs.materialContrast.toFloat(),
        onValueChange = { update(prefs.copy(materialContrast = Math.round(it * 10) / 10.0)) },
        valueRange = -1f..1f,
        steps = 19,
        modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
    )
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val tokens = LocalAppleTokens.current
    val shape = CircleShape
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) tokens.accentSoft else tokens.glassInnerTile)
            .border(if (selected) 1.2.dp else 0.85.dp, if (selected) tokens.accent.copy(alpha = 0.72f) else tokens.glassInnerRim, shape)
            .semantics { this.selected = selected }
            .stylusHoverGlass(shape)
            .applePressClickable(haptic = true, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            color = if (selected) tokens.accentText else tokens.textPrimary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
internal fun ColorDot(color: Color, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val tokens = LocalAppleTokens.current
    val swatchRgba = Rgba.fromArgb(color.toArgb())
    LiquidGlassColorOrb(
        color = color,
        selected = selected,
        onClick = onClick,
        size = 34.dp,
        enabled = enabled,
        ringColor = tokens.accent,
        label = Rgba.toHex(swatchRgba),
    )
}

/** A spectrum wheel signals that this dot opens the full picker. */
private val spectrumBrush = Brush.sweepGradient(
    listOf(
        Color(0xFFFF0000), Color(0xFFFFFF00), Color(0xFF00FF00),
        Color(0xFF00FFFF), Color(0xFF0000FF), Color(0xFFFF00FF), Color(0xFFFF0000),
    ),
)

/**
 * A spectrum dot that opens [grid], a popup of colour swatches — shared by the accent and
 * page-colour rows. Until a colour outside the row's presets is chosen the dot shows the
 * spectrum wheel; once one is, it fills with that colour and reads as selected.
 */
@Composable
internal fun ColorPickerDot(
    current: Rgba?,
    custom: Boolean,
    onPick: (Rgba) -> Unit,
    dismissOnPick: Boolean = true,
    enabled: Boolean = true,
    grid: @Composable (onDismiss: () -> Unit, onPick: (Rgba) -> Unit) -> Unit,
) {
    val palette = LocalPalette.current
    val label = stringResource(R.string.material_custom_colour)
    var open by remember { mutableStateOf(false) }
    Box {
        val surface = Rgba.fromArgb(panelColors().card.toArgb())
        val discBorder = if (custom && current != null) {
            SwatchContrast.discBorderColor(current, surface).toComposeColor()
        } else {
            palette.border.toComposeColor()
        }
        val ringColor = SwatchContrast.selectionRingColor(palette.accent, surface).toComposeColor()
        val glowAlpha = SwatchContrast.outerGlowAlpha(surface)
        Box(
            Modifier
                .size(30.dp)
                .alpha(if (enabled) 1f else 0.4f)
                .semantics { contentDescription = label }
                .then(
                    if (custom) {
                        Modifier
                            .swatchOuterGlow(ringColor, glowAlpha, spread = 4.dp)
                            .border(2.dp, ringColor, CircleShape)
                    } else {
                        Modifier
                    },
                )
                .padding(4.dp)
                .clip(CircleShape)
                .then(if (custom && current != null) Modifier.background(current.toComposeColor()) else Modifier.background(spectrumBrush))
                .border(1.dp, discBorder, CircleShape)
                .clickable(enabled = enabled) { open = true },
            contentAlignment = Alignment.Center,
        ) {
            if (custom && current != null) {
                Box(
                    Modifier
                        .size(4.5.dp)
                        .clip(CircleShape)
                        .background(com.xnotes.custom.ui.SwatchContrast.centerIndicatorColor(current).toComposeColor()),
                )
            }
        }
        // A live picker (e.g. the page/ink popup) edits across several taps, so it stays open until a
        // tap outside; a one-shot grid (the accent swatches) closes the moment a colour is chosen.
        if (open) grid({ open = false }, { onPick(it); if (dismissOnPick) open = false })
    }
}

/**
 * "None, or a colour" as one control: [noneLabel] (Off, Default, Auto) beside the colour, each a
 * tap away. A tap on the colour while it is chosen opens [picker]. While none is chosen the colour
 * side shows the one last used here, else [suggested], and a tap brings that back.
 */
@Composable
internal fun ColorOrNone(
    noneLabel: String,
    value: Rgba?,
    suggested: Rgba,
    onChange: (Rgba?) -> Unit,
    picker: @Composable (onDismiss: () -> Unit, onPick: (Rgba) -> Unit) -> Unit,
) {
    val palette = LocalPalette.current
    val label = stringResource(R.string.material_custom_colour)
    var kept by remember { mutableStateOf<Rgba?>(null) }
    var open by remember { mutableStateOf(false) }
    val on = value != null
    val shown = value ?: kept ?: suggested
    val outer = MaterialTheme.shapes.small
    val inner = outer.nested(3.dp, LocalDensity.current)
    val chosen = palette.selectionBackground.toComposeColor()
    val onChosen = palette.selectionForeground.toComposeColor()
    Row(
        Modifier
            .height(36.dp)
            .clip(outer)
            .background(palette.bg.toComposeColor())
            .border(1.dp, palette.border.toComposeColor(), outer)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .clip(inner)
                .background(if (on) Color.Transparent else chosen)
                .semantics { selected = !on }
                .clickable(role = Role.RadioButton) {
                    kept = value ?: kept
                    onChange(null)
                }
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                noneLabel,
                color = if (on) palette.textDim.toComposeColor() else onChosen,
                fontSize = 13.sp,
                fontWeight = if (on) FontWeight.Normal else FontWeight.Medium,
                maxLines = 1,
            )
        }
        Box {
            Row(
                Modifier
                    .width(52.dp)
                    .fillMaxHeight()
                    .clip(inner)
                    .background(if (on) chosen else Color.Transparent)
                    .semantics {
                        selected = on
                        contentDescription = label
                    }
                    .clickable(role = Role.RadioButton) { if (on) open = true else onChange(shown) },
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(18.dp).clip(CircleShape).background(shown.toComposeColor()).border(1.dp, palette.border.toComposeColor(), CircleShape))
                if (on) Icon(XnotesIcons.chevronDown, null, tint = onChosen, modifier = Modifier.size(12.dp))
            }
            // The picker edits live across several taps, so it stays until a tap outside.
            if (open) picker({ open = false }, { onChange(it) })
        }
    }
}

/** Where each [SwatchRole]'s circles are kept: the settings file, shared by every row of that role. */
interface SwatchStore {
    fun swatches(role: SwatchRole): List<Rgba>
    fun setSwatch(role: SwatchRole, index: Int, color: Rgba)
}

/**
 * A role's five colour circles. A tap applies one; a tap on the one already [selected] opens the
 * picker and recolours that circle, as the toolbar's pen swatches do. Emits the circles straight
 * into the caller's row, so a Default chip can sit before them.
 */
@Composable
internal fun SwatchCircles(store: SwatchStore, role: SwatchRole, selected: Rgba?, onPick: (Rgba) -> Unit) {
    var swatches by remember(role) { mutableStateOf(store.swatches(role)) }
    var editing by remember { mutableStateOf<Int?>(null) }
    swatches.forEachIndexed { i, c ->
        Box {
            ColorDot(c.toComposeColor(), selected == c) { if (selected == c) editing = i else onPick(c) }
            if (editing == i) PageColorGridPopup(c, onDismiss = { editing = null }) { picked ->
                swatches = swatches.toMutableList().also { it[i] = picked }
                store.setSwatch(role, i, picked)
                onPick(picked)
            }
        }
    }
}

/** One tappable colour cell in a picker grid. */
/**
 * The colour-code picker shown inside a note/folder's overflow menu: a None row to clear the colour,
 * then the picker's full matrix (pale tints through near-black plus the greyscale row). [onPick] is
 * called with null for None. Rendered directly inside the menu's own dropdown column, under a row
 * leading back to the menu's own rows when it has them ([onBack]).
 */
@Composable
internal fun ColorCodeMenuContent(onBack: (() -> Unit)? = null, onPick: (Rgba?) -> Unit) {
    val palette = LocalPalette.current
    if (onBack != null) MenuBack(stringResource(R.string.colour_code), onBack)
    DropdownMenuItem(
        text = { Text(stringResource(R.string.none)) },
        onClick = { onPick(null) },
        leadingIcon = { Box(Modifier.size(18.dp).border(1.5.dp, palette.textDim.toComposeColor(), CircleShape)) },
    )
    Box(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp)) { FullSwatchGrid { onPick(it) } }
}

/**
 * Page/pattern colour picker: the shared [ColorPickerPopup] (Swatches + Spectrum tabs, full
 * 13×13 range from pale tint to near-black plus a greyscale row, and HEX/RGB fields), so paper-like
 * and muted page backgrounds are reachable, not just the saturated ones. It keeps no recents list.
 */
@Composable
internal fun PageColorGridPopup(initial: Rgba?, onDismiss: () -> Unit, onPick: (Rgba) -> Unit) {
    ColorPickerPopup(initial = initial, recents = emptyList(), onDismiss = onDismiss, onPick = onPick)
}

@Composable
private fun CheckRow(label: String, checked: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit) {
    val tokens = LocalAppleTokens.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Switch) { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = tokens.textPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = tokens.textSecondary, fontSize = 12.sp, lineHeight = 16.sp)
            }
        }
        AppleSwitch(checked = checked, onCheckedChange = onChange)
    }
}

/**
 * One side of a custom page, in millimetres. The field keeps whatever is typed so a number can be
 * cleared and retyped; only a value that parses inside the settable range reaches the preference.
 */
@Composable
private fun MillimetreField(label: String, value: Double, onChange: (Double) -> Unit) {
    var text by remember { mutableStateOf(formatMm(value)) }
    // Adopt an outside change (Reset to defaults) without ever rewriting what is being typed.
    LaunchedEffect(value) { if (text.trim().toDoubleOrNull() != value) text = formatMm(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            text = raw
            parseMm(raw)?.let(onChange)
        },
        singleLine = true,
        label = { Text(label, fontSize = 12.sp) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        modifier = Modifier.width(136.dp),
    )
}

@Composable
private fun OptionDropdown(options: List<Pair<String, String>>, selectedId: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val tokens = LocalAppleTokens.current
    val label = options.firstOrNull { it.first == selectedId }?.second ?: options.first().second
    val shape = RoundedCornerShape(12.dp)
    Box {
        Row(
            Modifier
                .clip(shape)
                .background(tokens.cardRaised)
                .border(0.75.dp, tokens.separator, shape)
                .applePressClickable { expanded = true }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(label, color = tokens.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            Icon(XnotesIcons.chevronDown, null, tint = tokens.textSecondary, modifier = Modifier.size(14.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, lbl) ->
                ChoiceMenuItem(id == selectedId, onClick = { onSelect(id); expanded = false }) { fg -> Text(lbl, color = fg) }
            }
        }
    }
}

/**
 * Interactive live preview card inside Settings -> General -> Liquid Glass.
 * Uses the exact same [com.xnotes.ui.theme.liquidGlassSurface] shader & [LocalAppleTokens] as the
 * Editor's TabBar and Floating Toolbar so toggling Liquid Glass or adjusting Lens refraction /
 * Glass frost produces instant 120fps visual feedback right in Preferences.
 */
@Composable
private fun LiquidGlassLivePreview(enabled: Boolean) {
    val tokens = LocalAppleTokens.current
    val previewBackdrop = com.xnotes.ui.theme.rememberLiquidGlassBackdropState()
    val cardShape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
            .clip(cardShape)
            .border(0.75.dp, tokens.separator, cardShape),
        contentAlignment = Alignment.Center,
    ) {
        com.xnotes.ui.theme.LiquidGlassBackdropSourceBox(
            state = previewBackdrop,
            modifier = Modifier.fillMaxSize(),
        ) {
            val bg = if (tokens.isDark) Color(0xFF131824) else Color(0xFFF8FAFF)
            Box(Modifier.fillMaxSize().background(bg)) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    val stripes = listOf(
                        Color(0xFFDC2658),
                        Color(0xFF2563EB),
                        Color(0xFF10B981),
                        Color(0xFFF59E0B),
                        Color(0xFF8B5CF6),
                    )
                    val stripeW = size.width / 12f
                    for (i in 0..11) {
                        val c = stripes[i % stripes.size]
                        drawRect(
                            color = c.copy(alpha = if (tokens.isDark) 0.72f else 0.78f),
                            topLeft = Offset(i * stripeW + stripeW * 0.24f, 0f),
                            size = androidx.compose.ui.geometry.Size(stripeW * 0.42f, size.height),
                        )
                    }
                }
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Chapter 34 · Squirrel-Cage & Slip-Ring Flux · f(x) = ∫ e⁻ˣ dx",
                        color = if (tokens.isDark) Color(0xFFF8FAFC) else Color(0xFF0F172A),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Text(
                        text = "Starting Torque · Starting Current · Rotor Resistance · VFD Control",
                        color = if (tokens.isDark) Color(0xFFE2E8F0) else Color(0xFF1E293B),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Text(
                        text = "BrokenNote · Live Optical Lens · 120 Hz Liquid Glass Surface",
                        color = if (tokens.isDark) Color(0xFFCBD5E1) else Color(0xFF334155),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(
            com.xnotes.ui.theme.LocalLiquidGlassBackdrop provides previewBackdrop,
            com.xnotes.ui.theme.LocalInsideLiquidGlassSurface provides false,
        ) {
            Row(
                modifier = Modifier
                    .height(46.dp)
                    .liquidGlassSurface(
                        shape = CircleShape,
                        elevation = 14.dp,
                        strong = false,
                        blurRadius = 18.dp,
                        explicitBackdrop = previewBackdrop,
                    )
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                androidx.compose.runtime.CompositionLocalProvider(
                    com.xnotes.ui.theme.LocalInsideLiquidGlassSurface provides true,
                ) {
                    Icon(XnotesIcons.palette, null, tint = tokens.accent, modifier = Modifier.size(18.dp))
                    Icon(XnotesIcons.eraser, null, tint = tokens.textPrimary, modifier = Modifier.size(18.dp))
                    Icon(XnotesIcons.lasso, null, tint = tokens.textPrimary, modifier = Modifier.size(18.dp))
                    Icon(XnotesIcons.shape, null, tint = tokens.textPrimary, modifier = Modifier.size(18.dp))
                    Text(
                        text = stringResource(
                            if (enabled) R.string.pref_liquid_glass_preview_label else R.string.pref_liquid_glass_preview_off,
                        ),
                        color = tokens.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
