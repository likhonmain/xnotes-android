package com.xnotes.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.outlined.GridOff
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.xnotes.R
import com.xnotes.core.model.DrawStyle
import com.xnotes.core.model.Rgba
import com.xnotes.core.tools.ToolConversions
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.AnchoredLiquidGlassOverlay
import com.xnotes.ui.theme.AppleMotion
import com.xnotes.ui.theme.AppleTintedButton
import com.xnotes.ui.theme.LiquidGlassCobaltPill
import com.xnotes.ui.theme.LiquidGlassPopoverCard
import com.xnotes.ui.theme.LiquidGlassSlider
import com.xnotes.ui.theme.LocalAppleTokens
import com.xnotes.ui.theme.LocalLiquidGlassOverlay
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.applePressClickable
import com.xnotes.ui.theme.stylusHoverGlass
import com.xnotes.ui.theme.toComposeColor
import kotlin.math.roundToInt

/**
 * What the selection menu needs from whichever editor is open.
 *
 * The bar is the same bar on either canvas, so it is the same composable rather than a second one
 * that resembles it. Taking the few members it reads through an interface is what makes "identical"
 * a property of the code rather than something to keep checking, exactly as [ToolPopupHost] does
 * for the tool popups.
 */
interface SelectionMenuHost : SwatchHost {
    /** Where the settled selection sits in viewport pixels, or null to hide the bar. */
    val selectionMenuRect: com.xnotes.core.geometry.Rect?

    fun deleteSelection()
    fun cutSelection()
    fun copySelection()
    /** Move the selection up or down the stack of items it sits in, as one undo step. */
    fun arrange(how: com.xnotes.core.model.Arrange)
    fun duplicateSelection()

    /** The text box selected on its own, which the bar offers to open and to frame. */
    fun selectedTextBox(): com.xnotes.core.model.TextItem? = null

    /** Open [selectedTextBox] for typing, arming the Text box tool. */
    fun editSelectedTextBox() {}

    /**
     * Give [selectedTextBox] the frame [style]. A [preview] call skips history, and the next call
     * without it records everything since as one undo step.
     */
    fun setSelectedBoxStyle(style: com.xnotes.core.model.BoxStyle, preview: Boolean = false) {}

    /** The audio pill selected on its own, which the bar offers to play. */
    fun selectedAudio(): com.xnotes.core.model.AudioItem?

    /** Play or pause [selectedAudio]: the way to play it when a finger draws rather than pans. */
    fun playSelectedAudio()

    /** Give [selectedAudio] a new name, undoably. */
    fun renameSelectedAudio(name: String)

    /** Untie the ink written during [selectedAudio] from it, undoably, with Undo on the message. */
    fun unlinkSelectedAudio()
    fun dismissSelectionMenu()

    /** Pin the selection where it is and put it away; a held finger over it offers to release it. */
    fun lockSelection()

    /** The colour and width of every selected stroke/shape, for the restyle popup to open on. */
    fun selectionStyles(): List<DrawStyle>

    /**
     * Recolour and/or re-thicken the selection; a null [color] or [width] leaves that half alone.
     * A [preview] call skips history, and the next call without it records everything since as one
     * undo step, so dragging the thickness slider is a single edit rather than one per sample.
     */
    fun restyleSelection(color: Rgba?, width: Double?, preview: Boolean = false)

    /** Revert any active Change Style live preview edits back to their pre-preview baseline on cancel/dismiss. */
    fun cancelRestylePreview() {}

    /** The fills of the selected shapes that have one, for the restyle popup to open on. */
    fun selectionFills(): List<Rgba>

    /** The first selected tape's pattern, for the restyle popup to open on; null when no tape is selected. */
    fun selectionTapePattern(): com.xnotes.core.model.TapePattern?

    /** Print [pattern] on every selected tape, as one undo step. */
    fun setSelectionTapePattern(pattern: com.xnotes.core.model.TapePattern)

    /**
     * Recolour the selected shapes' fills in [color], each keeping its opacity; null fills each in
     * its outline's colour. A [preview] call skips history, and the next call without it records
     * everything since as one undo step, so a drag through the picker is a single edit.
     */
    fun refillSelection(color: Rgba?, preview: Boolean = false)

    /** A lone selected star's points or polygon's sides and the counts it can take; null otherwise. */
    fun selectionCount(): ShapeCount?

    /** Set that count, as one undo step. */
    fun setSelectionCount(n: Int)

    // [FORK:shapes] Full shape appearance restyling + "Make default" / "Match current pen" / "Reset default" for hold-to-shape
    fun selectionShapeStyle(): com.xnotes.custom.shapes.ShapeStyleSnapshot? = null
    fun restyleSelectionShapes(style: com.xnotes.custom.shapes.ShapeStyleSnapshot?, preview: Boolean = false) {}
    fun activePenShapeStyle(): com.xnotes.custom.shapes.ActivePenStyle? = null
    fun applyShapeStyleAtomically(style: com.xnotes.custom.shapes.ShapeStyleSnapshot) {}
    val holdShapeDefaultActive: Boolean get() = false
    val holdShapeFollowsPenColor: Boolean get() = false
    val holdShapeFollowsPenStyle: Boolean get() = false
    fun saveHoldShapeDefault(
        style: com.xnotes.custom.shapes.ShapeStyleSnapshot,
        followPenColor: Boolean,
        followPenStyle: Boolean = false,
    ) {}
    fun resetHoldShapeDefault() {}

    /** True when the lone selection is a shape that can take a typed label. */
    fun canLabelSelection(): Boolean

    /** Open the editor on that shape's label. */
    fun labelSelection()

    /** True when the lone selection is a connector whose route can be planned afresh. */
    fun canRerouteSelection(): Boolean

    /** Plan that connector's route afresh round what is in its way, as one undo step. */
    fun rerouteSelection()

    /** True when the selection can be mirrored: it holds no text, which would read backwards. */
    fun canMirrorSelection(): Boolean

    /** Mirror the selection about its own centre, left to right or [upsideDown], as one undo step. */
    fun mirrorSelection(upsideDown: Boolean)

    // [FORK:ui] Selection Rotate slider (0°–360°) with live preview and single-step undo
    fun canRotateSelection(): Boolean = false
    fun selectionRotationDegrees(): Double = 0.0
    fun rotateSelectionBy(deltaDeg: Double?, preview: Boolean = false) {}
    fun finishRotateSelection() {}

    /** Put the selection, drawn alone over what lies beneath it and cut to its bounds, on the clipboard as a picture. */
    fun copySelectionAsImage()

    /** That picture as a PNG ready for the share sheet, or null (with a message) when it could not be made. */
    fun selectionImageForShare(): java.io.File?

    /** True when the selection is two or more items not already one group. */
    fun canGroupSelection(): Boolean

    /** True when the selection holds a group. */
    fun canUngroupSelection(): Boolean

    /** Put the selection in one group, any groups in it merged, as one undo step. */
    fun groupSelection()

    /** Free every item of the groups in the selection, as one undo step. */
    fun ungroupSelection()

    /** True when the selection is a lone picture, which the bar offers to crop. */
    fun canCropSelection(): Boolean

    /** Put that picture in crop mode, the frame standing over it. */
    fun startCrop()

    // [FORK:anchor] Optional pin/unpin controls for text-anchored ink & images
    fun canToggleAnchorSelection(): Boolean = false
    fun isSelectionAnchored(): Boolean = false
    fun toggleAnchorSelection() {}
}

/**
 * Floating action bar shown above a settled selection (spec-adjacent): delete,
 * cut, copy, arrange, duplicate, and an overflow menu for the rest.
 * Hidden while moving/resizing. Rotation is not here: everything the bar can be
 * shown over turns by its own grip.
 */
@Composable
fun SelectionMenu(
    host: SelectionMenuHost,
    onSaveAudio: ((com.xnotes.core.model.AudioItem) -> Unit)? = null,
    onShareAudio: ((com.xnotes.core.model.AudioItem) -> Unit)? = null,
    onShareImage: ((java.io.File) -> Unit)? = null,
) {
    val rect = host.selectionMenuRect ?: return
    val tokens = LocalAppleTokens.current
    val density = LocalDensity.current
    val topChromeClearancePx = with(density) { LocalToolbarCover.current.calculateTopPadding().toPx() + 8.dp.toPx() }
    var overflowOpen by remember { mutableStateOf(false) }
    var arrangeOpen by remember { mutableStateOf(false) }
    var rotateOpen by remember { mutableStateOf(false) }
    var styleOpen by remember { mutableStateOf(false) }
    var boxStyleOpen by remember { mutableStateOf(false) }
    var renamingAudio by remember { mutableStateOf<com.xnotes.core.model.AudioItem?>(null) }
    var barRectInRoot by remember { mutableStateOf(ComposeRect.Zero) }

    // Screen 09: Spring-pop the Floating Liquid Glass Mini Action Pill directly above (or below) the selection
    val popAnim = remember { Animatable(if (tokens.reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!tokens.reduceMotion) {
            popAnim.animateTo(1f, AppleMotion.snappy())
        }
    }

    val audio = host.selectedAudio()
    val crops = host.canCropSelection()
    val rotates = host.canRotateSelection()
    val textBox = host.selectedTextBox()
    val barHeightPx = with(density) { 48.dp.toPx() }
    val barWidthPx = with(density) { ((6 + (if (audio != null) 1 else 0) + (if (crops) 1 else 0) + (if (rotates) 1 else 0) + (if (textBox != null) 2 else 0)) * 46 + 12).dp.toPx() }
    val gap = with(density) { 12.dp.toPx() }
    val marginPx = with(density) { 8.dp.toPx() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxXPx = (constraints.maxWidth.toFloat() - barWidthPx - marginPx).coerceAtLeast(marginPx)
        val centerX = ((rect.left + rect.right) / 2.0).toFloat()
        val xPx = (centerX - barWidthPx / 2f).coerceIn(marginPx, maxXPx)
        // Auto-flip cleanly below the selection whenever the bar would collide with the top floating TabBar/Toolbar.
        val barAbove = rect.top.toFloat() - barHeightPx - gap >= topChromeClearancePx
        val yPx = if (barAbove) {
            rect.top.toFloat() - barHeightPx - gap
        } else {
            (rect.bottom.toFloat() + gap).coerceAtMost((constraints.maxHeight.toFloat() - barHeightPx - marginPx).coerceAtLeast(marginPx))
        }
        val xDp = with(density) { xPx.toDp() }
        val yDp = with(density) { yPx.toDp() }
        val p = popAnim.value

        CompositionLocalProvider(LocalTipSide provides tipSideFor(barAbove)) {
            Box(
                modifier = Modifier
                    .offset(xDp, yDp)
                    .onGloballyPositioned { barRectInRoot = it.boundsInRoot() }
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, if (barAbove) 1f else 0f)
                        val s = if (tokens.reduceMotion) 1f else lerp(0.86f, 1f, p)
                        scaleX = s
                        scaleY = s
                        alpha = if (tokens.reduceMotion) 1f else (p * 1.4f).coerceIn(0f, 1f)
                    },
            ) {
                Row(
                    modifier = Modifier
                        .floatingBar(CircleShape)
                        .padding(horizontal = 6.dp),
                ) {
                if (audio != null) {
                    val playing = AudioPlayback.session?.let { it.item === audio && it.playing } == true
                    ActionIcon(if (playing) XnotesIcons.pause else XnotesIcons.play, stringResource(if (playing) R.string.audio_pause else R.string.audio_play)) { host.playSelectedAudio() }
                }
                if (crops) ActionIcon(XnotesIcons.crop, stringResource(R.string.crop)) { host.startCrop() }
                if (textBox != null) {
                    ActionIcon(XnotesIcons.edit, stringResource(R.string.edit_text)) { host.editSelectedTextBox() }
                    Box {
                        ActionIcon(XnotesIcons.palette, stringResource(R.string.box_style)) { boxStyleOpen = true }
                        if (boxStyleOpen) BoxStylePopup(host) { boxStyleOpen = false }
                    }
                }
                ActionIcon(XnotesIcons.trash, stringResource(R.string.delete), shortcut = Keys.DELETE) { host.deleteSelection() }
                ActionIcon(XnotesIcons.cut, stringResource(R.string.cut)) { host.cutSelection() }
                ActionIcon(XnotesIcons.copy, stringResource(R.string.copy)) { host.copySelection(); host.dismissSelectionMenu() }
                Box {
                    ActionIcon(XnotesIcons.front, stringResource(R.string.arrange)) {
                        if (rotateOpen) { host.finishRotateSelection(); rotateOpen = false }
                        arrangeOpen = true
                    }
                    DropdownMenu(
                        expanded = arrangeOpen,
                        onDismissRequest = { arrangeOpen = false },
                        properties = PopupProperties(focusable = false),
                    ) {
                        for ((how, label) in ARRANGE_ROWS) {
                            MenuItem(stringResource(label), onClick = { arrangeOpen = false; host.arrange(how) })
                        }
                    }
                }
                ActionIcon(XnotesIcons.duplicate, stringResource(R.string.duplicate)) { host.duplicateSelection() }
                // [FORK:ui] Direct Rotate button toggling the above-bar 0°–360° live slider
                if (rotates) {
                    ActionIcon(XnotesIcons.rotateRight, stringResource(R.string.rotate)) {
                        if (rotateOpen) {
                            host.finishRotateSelection()
                            rotateOpen = false
                        } else {
                            arrangeOpen = false
                            overflowOpen = false
                            styleOpen = false
                            rotateOpen = true
                        }
                    }
                }
                Box {
                    ActionIcon(XnotesIcons.more, stringResource(R.string.more)) {
                        if (rotateOpen) { host.finishRotateSelection(); rotateOpen = false }
                        overflowOpen = true
                    }
                    DropdownMenu(
                        expanded = overflowOpen,
                        onDismissRequest = { overflowOpen = false },
                        properties = PopupProperties(focusable = false),
                    ) {
                        // A lone recording's own actions come first.
                        if (audio != null) {
                            MenuItem(stringResource(R.string.rename), XnotesIcons.edit) { overflowOpen = false; renamingAudio = audio }
                            onSaveAudio?.let { save ->
                                MenuItem(stringResource(R.string.audio_save), XnotesIcons.download) { overflowOpen = false; save(audio) }
                            }
                            onShareAudio?.let { share ->
                                MenuItem(stringResource(R.string.audio_share), XnotesIcons.share) { overflowOpen = false; share(audio) }
                            }
                            MenuItem(stringResource(R.string.audio_unlink), XnotesIcons.unlink) { overflowOpen = false; host.unlinkSelectedAudio() }
                            MenuDivider()
                        }
                        // Empty when nothing selected carries ink or a fill: an image or a text box has
                        // no colour-and-width pair to restyle.
                        val styles = host.selectionStyles()
                        MenuItem(stringResource(R.string.change_style), XnotesIcons.palette, enabled = styles.isNotEmpty() || host.selectionFills().isNotEmpty()) {
                            overflowOpen = false; styleOpen = true
                        }
                        if (host.canLabelSelection()) {
                            MenuItem(stringResource(R.string.shape_label), XnotesIcons.text) { overflowOpen = false; host.labelSelection() }
                        }
                        if (host.canRerouteSelection()) {
                            MenuItem(stringResource(R.string.connector_reroute), XnotesIcons.magicWand) { overflowOpen = false; host.rerouteSelection() }
                        }
                        val mirrors = host.canMirrorSelection()
                        MenuItem(stringResource(R.string.mirror_left_right), XnotesIcons.flipHorizontal, enabled = mirrors) {
                            overflowOpen = false; host.mirrorSelection(upsideDown = false)
                        }
                        MenuItem(stringResource(R.string.mirror_upside_down), XnotesIcons.flipVertical, enabled = mirrors) {
                            overflowOpen = false; host.mirrorSelection(upsideDown = true)
                        }
                        if (host.canGroupSelection()) {
                            MenuItem(stringResource(R.string.group), XnotesIcons.group) { overflowOpen = false; host.groupSelection() }
                        }
                        if (host.canUngroupSelection()) {
                            MenuItem(stringResource(R.string.ungroup), XnotesIcons.ungroup) { overflowOpen = false; host.ungroupSelection() }
                        }
                        // [FORK:anchor] Pin or unpin selected strokes/images relative to flowing text
                        if (host.canToggleAnchorSelection()) {
                            val pinned = host.isSelectionAnchored()
                            MenuItem(
                                stringResource(if (pinned) R.string.unpin_from_text else R.string.pin_to_text),
                                if (pinned) XnotesIcons.unlink else XnotesIcons.link,
                            ) {
                                overflowOpen = false
                                host.toggleAnchorSelection()
                            }
                        }
                        MenuItem(stringResource(R.string.lock), XnotesIcons.lock) { overflowOpen = false; host.lockSelection() }
                        MenuDivider()
                        MenuItem(stringResource(R.string.copy_as_image), XnotesIcons.image) { overflowOpen = false; host.copySelectionAsImage() }
                        onShareImage?.let { share ->
                            MenuItem(stringResource(R.string.share_as_image), XnotesIcons.share) { overflowOpen = false; host.selectionImageForShare()?.let(share) }
                        }
                    }
                    renamingAudio?.let { item ->
                        AudioNameDialog(item.name, onConfirm = { renamingAudio = null; host.renameSelectedAudio(it) }) { renamingAudio = null }
                    }
                }
            }
            // [FORK:ui] Change style anchored beside selection inside same-window GPU Liquid Glass overlay (Screen 10)
            if (styleOpen) {
                SelectionStylePopup(
                    host = host,
                    selectionRect = rect,
                    anchorBarInRoot = barRectInRoot,
                    barOffsetX = xPx,
                    barOffsetY = yPx,
                    onDismiss = { styleOpen = false },
                )
            }
            // [FORK:ui] Placed above the selection bar (away from the drawing) inside same-window GPU Liquid Glass overlay
            if (rotateOpen && rotates) {
                SelectionRotatePopup(
                    host = host,
                    anchorBarInRoot = barRectInRoot,
                    preferAbove = barAbove,
                    onDismiss = {
                        host.finishRotateSelection()
                        rotateOpen = false
                    },
                )
            }
        }
        }
    }
}

/** The Arrange menu's rows, top of the stack first. */
private val ARRANGE_ROWS = listOf(
    com.xnotes.core.model.Arrange.FRONT to R.string.bring_to_front,
    com.xnotes.core.model.Arrange.FORWARD to R.string.bring_forward,
    com.xnotes.core.model.Arrange.BACKWARD to R.string.send_backward,
    com.xnotes.core.model.Arrange.BACK to R.string.send_to_back,
)

/** Rename a recording: its name, ready to type over. */
@Composable
private fun AudioNameDialog(initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(initial, androidx.compose.ui.text.TextRange(0, initial.length))) }
    val rename = { if (text.text.isBlank()) onDismiss() else onConfirm(text.text) }
    SheetDialog(
        title = stringResource(R.string.rename_recording),
        onDismiss = onDismiss,
        foot = { ConfirmButtons(stringResource(R.string.rename), onDismiss, onConfirm = rename) },
    ) {
        DialogField(text, { text = it }, label = stringResource(R.string.audio_name), autoFocus = true, onDone = rename, onEscape = onDismiss)
    }
}

/**
 * "Change style" on a settled selection: the toolbar's swatches plus the full colour picker, and a
 * thickness slider. Both apply live, so the result can be judged on the page rather than guessed
 * at. The controls open on the styles the selection had when the popup did — a shared colour when
 * every item agrees, the first item's otherwise.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectionStylePopup(
    host: SelectionMenuHost,
    selectionRect: com.xnotes.core.geometry.Rect,
    anchorBarInRoot: ComposeRect,
    barOffsetX: Float,
    barOffsetY: Float,
    onDismiss: () -> Unit,
) {
    val palette = LocalPalette.current
    val tokens = LocalAppleTokens.current
    val density = LocalDensity.current
    val opened = remember { host.selectionStyles() }
    val first = opened.firstOrNull()
    val shared = opened.firstOrNull()?.color?.takeIf { c -> opened.all { it.color == c } }
    var color by remember { mutableStateOf(shared ?: first?.color ?: Rgba(0, 0, 0)) }
    var width by remember { mutableStateOf((first?.width ?: 1.0).toFloat()) }
    val fills = remember { host.selectionFills() }
    val openedShape = remember { host.selectionShapeStyle() }
    var shapeFill by remember { mutableStateOf(openedShape?.fill ?: false) }
    var shapeFillColor by remember { mutableStateOf(openedShape?.fillColor) }
    var shapeFillAlpha by remember { mutableStateOf((openedShape?.fillAlpha ?: com.xnotes.core.tools.ShapeConfig.FILL_ALPHA).toFloat()) }
    var shapeDashed by remember { mutableStateOf(openedShape?.dashed ?: false) }
    var shapeDashLen by remember { mutableStateOf((openedShape?.dashLength ?: 10.0).toFloat()) }
    var shapeDashGap by remember { mutableStateOf((openedShape?.dashGap ?: 8.0).toFloat()) }
    var shapeNeon by remember { mutableStateOf(openedShape?.neon ?: false) }
    var shapeNeonStrength by remember { mutableStateOf((openedShape?.neonStrength ?: 0.6).toFloat()) }
    var matchingPen by remember { mutableStateOf(false) }
    var savedDefaultIsCustom by remember { mutableStateOf(host.holdShapeDefaultActive && !host.holdShapeFollowsPenStyle) }
    // Track whether the user explicitly pressed Apply; cancel/outside-dismiss cleanly reverts live previews!
    var committed by remember { mutableStateOf(false) }

    fun currentShapeSnapshot(): com.xnotes.custom.shapes.ShapeStyleSnapshot? {
        val base = openedShape ?: return null
        return com.xnotes.custom.shapes.ShapeStyleSnapshot(
            strokeColor = color,
            strokeWidth = width.toDouble(),
            hasClosedShape = base.hasClosedShape,
            fill = shapeFill,
            fillColor = shapeFillColor,
            fillAlpha = shapeFillAlpha.toDouble(),
            dashed = shapeDashed,
            dashLength = shapeDashLen.toDouble(),
            dashGap = shapeDashGap.toDouble(),
            neon = shapeNeon,
            neonStrength = shapeNeonStrength.toDouble(),
        )
    }

    fun commitAndClose() {
        committed = true
        host.restyleSelection(null, null, preview = false)
        if (openedShape != null) host.restyleSelectionShapes(null, preview = false)
        onDismiss()
    }

    fun cancelAndClose() {
        if (!committed) host.cancelRestylePreview()
        onDismiss()
    }

    fun applyShapeExtras() {
        matchingPen = false
        val snap = currentShapeSnapshot() ?: return
        host.restyleSelectionShapes(snap, preview = true)
    }

    fun previewCurrentPen() {
        val pen = host.activePenShapeStyle() ?: return
        color = pen.color
        width = pen.shapeWidth.toFloat()
        shapeFill = false
        shapeFillColor = null
        shapeNeon = pen.neon
        shapeNeonStrength = pen.neonStrength.toFloat()
        shapeDashed = pen.dashed
        shapeDashLen = pen.dashLength.toFloat()
        shapeDashGap = pen.dashGap.toFloat()
        matchingPen = true
        host.restyleSelection(pen.color, pen.shapeWidth, preview = true)
        currentShapeSnapshot()?.let { host.restyleSelectionShapes(it, preview = true) }
    }

    // Revert uncommitted preview cleanly if dismissed via back press, outside tap, or disposal.
    DisposableEffect(Unit) {
        onDispose {
            if (!committed) host.cancelRestylePreview()
        }
    }

    // Only dropped colours selected: they have a fill and nothing else to restyle.
    val fillsOnly = first == null
    if (fillsOnly && fills.isEmpty()) return

    val gapPx = with(density) { 14.dp.roundToPx() }
    val marginPx = with(density) { 10.dp.roundToPx() }
    val avoidance = remember(selectionRect, barOffsetX, barOffsetY, gapPx, marginPx) {
        SelectionAvoidancePositionProvider(
            selectionRect = selectionRect,
            barOffsetX = barOffsetX,
            barOffsetY = barOffsetY,
            gapPx = gapPx,
            marginPx = marginPx,
        )
    }
    val overlayHost = LocalLiquidGlassOverlay.current

    val cardContent: @Composable (animateOwn: Boolean) -> Unit = { animateOwn ->
        ProvideTextStyle(LocalTextStyle.current.copy(lineHeight = 1.3.em)) {
            LiquidGlassPopoverCard(
                modifier = Modifier
                    .width(TOOL_MENU_WIDTH)
                    .heightIn(max = 520.dp),
                animateEntrance = animateOwn,
            ) {
                // Pinned header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 12.dp, end = 12.dp, bottom = 6.dp)
                        .height(32.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.title_change_style),
                        color = tokens.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.25).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(if (tokens.isDark) Color(0x28FFFFFF) else Color(0x96FFFFFF))
                            .border(0.8.dp, tokens.glassSpecularTop, CircleShape)
                            .stylusHoverGlass(CircleShape)
                            .applePressClickable(haptic = true, onClick = { cancelAndClose() }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            XnotesIcons.close,
                            contentDescription = stringResource(R.string.close),
                            tint = tokens.textSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }

                // Scrollable live controls (changes preview in real time at 60/120fps on the visible drawing!)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MenuCard(buildList<MenuGroup> {
                        if (!fillsOnly) add {
                            Column(Modifier.padding(12.dp)) {
                                PanelCaption(stringResource(R.string.caption_colour))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    host.hostToolbarColors.forEach { c ->
                                        ColorDot(c.toComposeColor(), selected = color == c) {
                                            color = c
                                            matchingPen = false
                                            host.restyleSelection(c, null, preview = true)
                                        }
                                    }
                                    ColorPickerDot(
                                        color,
                                        custom = color !in host.hostToolbarColors,
                                        onPick = {
                                            color = it
                                            matchingPen = false
                                            host.restyleSelection(it, null, preview = true)
                                        },
                                        dismissOnPick = false,
                                    ) { dismiss, pick ->
                                        ColorPickerPopup(
                                            initial = color,
                                            recents = host.hostRecentColors,
                                            onDismiss = dismiss,
                                            onPick = pick,
                                        )
                                    }
                                }
                            }
                        }
            host.selectionTapePattern()?.let { opened ->
                add {
                    var pattern by remember { mutableStateOf(opened) }
                    val patterns = com.xnotes.core.model.TapePattern.entries
                    Column(Modifier.padding(10.dp)) {
                        PanelCaption(stringResource(R.string.caption_pattern))
                        PanelSegmented(patterns.map { stringResource(it.labelRes) }, patterns.indexOf(pattern), { pattern = patterns[it]; host.setSelectionTapePattern(patterns[it]) })
                    }
                }
            }
            // Legacy fill-colour-only row for non-shape fills (e.g. dropped colour areas)
            if (fills.isNotEmpty() && openedShape == null) add {
                var fill by remember { mutableStateOf<Rgba?>(fills.first().copy(a = 255)) }
                var editingFill by remember { mutableStateOf<Int?>(null) }
                val outline = color
                Column(Modifier.padding(10.dp)) {
                    PanelCaption(stringResource(R.string.caption_fill_colour))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!fillsOnly) {
                            MatchDot(outline, selected = fill == null || fill == outline) {
                                fill = null
                                host.refillSelection(null)
                            }
                        }
                        host.shownSwatches.forEachIndexed { i, c ->
                            val on = fill == c
                            Box {
                                ColorDot(c.toComposeColor(), selected = on) {
                                    if (on) {
                                        editingFill = i
                                    } else {
                                        fill = c
                                        host.refillSelection(c)
                                    }
                                }
                                if (editingFill == i) {
                                    val latest by rememberUpdatedState(fill)
                                    DisposableEffect(Unit) { onDispose { host.refillSelection(latest) } }
                                    ColorPickerPopup(
                                        initial = c,
                                        recents = host.hostRecentColors,
                                        onDismiss = {
                                            host.rememberSwatchColor(i)
                                            editingFill = null
                                        },
                                        onPick = { picked ->
                                            host.recolorSwatch(i, picked)
                                            fill = picked
                                            host.refillSelection(picked, preview = true)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            host.selectionCount()?.let { sc ->
                add {
                    MenuRow(stringResource(countLabel(sc.kind))) {
                        MenuStepper(
                            "${sc.n}", stringResource(R.string.count_fewer), stringResource(R.string.count_more), Modifier.width(116.dp),
                            canLess = sc.n > sc.range.first, canMore = sc.n < sc.range.last,
                            onLess = { host.setSelectionCount(sc.n - 1) }, onMore = { host.setSelectionCount(sc.n + 1) },
                        )
                    }
                }
            }
            // Live 60/120fps glass Thickness slider (stays in live preview until Apply; cleanly reverts on Cancel!)
            if (!fillsOnly) add {
                MenuSlider(
                    stringResource(R.string.caption_thickness),
                    width,
                    DrawStyle.MIN_WIDTH.toFloat()..DrawStyle.MAX_WIDTH.toFloat(),
                    step = ToolConversions.WIDTH_STEP.toFloat(),
                ) { w ->
                    width = w
                    matchingPen = false
                    host.restyleSelection(null, w.toDouble(), preview = true)
                }
            }
            // [FORK:shapes] Full shape controls: Fill (with colour + opacity), Dashed (with dash/gap), Neon (with intensity)
            if (openedShape != null) {
                if (openedShape.hasClosedShape) add {
                    var editingFill by remember { mutableStateOf<Int?>(null) }
                    MenuSwitch(stringResource(R.string.caption_fill), shapeFill) { on ->
                        shapeFill = on
                        applyShapeExtras()
                    }
                    if (shapeFill) {
                        Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp)) {
                            PanelCaption(stringResource(R.string.caption_fill_colour))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                MatchDot(color, selected = shapeFillColor == null) {
                                    shapeFillColor = null
                                    applyShapeExtras()
                                }
                                host.shownSwatches.forEachIndexed { i, c ->
                                    val opaque = c.copy(a = 255)
                                    val on = shapeFillColor == opaque
                                    Box {
                                        ColorDot(opaque.toComposeColor(), selected = on) {
                                            if (on) {
                                                editingFill = i
                                            } else {
                                                shapeFillColor = opaque
                                                applyShapeExtras()
                                            }
                                        }
                                        if (editingFill == i) {
                                            ColorPickerPopup(
                                                initial = opaque,
                                                recents = host.hostRecentColors,
                                                onDismiss = {
                                                    host.rememberSwatchColor(i)
                                                    applyShapeExtras()
                                                    editingFill = null
                                                },
                                                onPick = { picked ->
                                                    val p = picked.copy(a = 255)
                                                    host.recolorSwatch(i, p)
                                                    shapeFillColor = p
                                                    applyShapeExtras()
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        val minPct = (com.xnotes.core.tools.ShapeConfig.FILL_ALPHA_MIN * 100).toFloat()
                        MenuSlider(
                            stringResource(R.string.caption_opacity),
                            (shapeFillAlpha * 100f).coerceIn(minPct, 100f),
                            minPct..100f,
                            child = true,
                        ) { pct ->
                            shapeFillAlpha = (pct / 100.0).coerceIn(
                                com.xnotes.core.tools.ShapeConfig.FILL_ALPHA_MIN,
                                com.xnotes.core.tools.ShapeConfig.FILL_ALPHA_MAX,
                            ).toFloat()
                            applyShapeExtras()
                        }
                    }
                }
                add {
                    MenuSwitch(stringResource(R.string.caption_dashed), shapeDashed) { on ->
                        shapeDashed = on
                        applyShapeExtras()
                    }
                    if (shapeDashed) {
                        MenuSlider(
                            stringResource(R.string.caption_dash),
                            shapeDashLen,
                            2f..40f,
                            child = true,
                        ) { v ->
                            shapeDashLen = v
                            applyShapeExtras()
                        }
                        MenuSlider(
                            stringResource(R.string.caption_gap),
                            shapeDashGap,
                            2f..40f,
                            child = true,
                        ) { v ->
                            shapeDashGap = v
                            applyShapeExtras()
                        }
                    }
                }
                add {
                    MenuSwitch(stringResource(R.string.caption_neon), shapeNeon) { on ->
                        shapeNeon = on
                        applyShapeExtras()
                    }
                    if (shapeNeon) {
                        val intensity = ToolConversions.neonStrengthToIntensity(shapeNeonStrength.toDouble()).toFloat()
                        MenuSlider(
                            stringResource(R.string.caption_glow_intensity),
                            intensity,
                            0f..100f,
                            child = true,
                        ) { v ->
                            shapeNeonStrength = ToolConversions.intensityToNeonStrength(v.toDouble()).toFloat()
                            applyShapeExtras()
                        }
                    }
                }
            }
        })
                    // [FORK:shapes] 1-tap "Match current pen" live preview + truthful Hold-to-Draw default readout
                    if (openedShape != null) {
                        val activePen = host.activePenShapeStyle()
                        MenuCard(buildList<MenuGroup> {
                            if (activePen != null) {
                                add {
                                    val widthLabel = "%.1f".format(activePen.shapeWidth).trimEnd('0').trimEnd('.', ',')
                                    val tag = buildString {
                                        append(widthLabel)
                                        if (activePen.neon) append(" · ").append(stringResource(R.string.caption_neon))
                                        else if (activePen.dashed) append(" · ").append(stringResource(R.string.caption_dashed))
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(
                                                if (matchingPen) tokens.accentSoft else Color.Transparent,
                                            )
                                            .stylusHoverGlass(RoundedCornerShape(12.dp))
                                            .clickable { previewCurrentPen() }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(18.dp)
                                                .clip(CircleShape)
                                                .background(activePen.color.toComposeColor())
                                                .border(
                                                    width = if (activePen.neon) 2.dp else 1.dp,
                                                    color = if (activePen.neon) Color.White else palette.border.toComposeColor(),
                                                    shape = CircleShape,
                                                ),
                                        )
                                        Text(
                                            text = stringResource(R.string.shape_style_match_pen),
                                            color = tokens.textPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = tag,
                                            color = tokens.textSecondary,
                                            fontSize = 11.5.sp,
                                            maxLines = 1,
                                        )
                                        if (matchingPen) {
                                            Icon(
                                                XnotesIcons.check,
                                                contentDescription = null,
                                                tint = tokens.accent,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            add {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (savedDefaultIsCustom) R.string.shape_style_default_hint
                                            else R.string.shape_style_default_pen_hint,
                                        ),
                                        color = tokens.textSecondary,
                                        fontSize = 11.5.sp,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    )
                                    if (savedDefaultIsCustom) {
                                        PanelChip(stringResource(R.string.shape_style_reset_to_pen)) {
                                            host.resetHoldShapeDefault()
                                            savedDefaultIsCustom = false
                                        }
                                    }
                                }
                            }
                        })
                    } else if (!fillsOnly) {
                        Text(
                            stringResource(R.string.change_style_hint),
                            color = tokens.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 2.dp),
                        )
                    }
                }

                // Pinned bottom glowing cobalt Liquid Glass Apply pill (Screen 10)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(0.75.dp)
                        .background(tokens.separator),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (openedShape != null) {
                        StyleActionButton(
                            label = stringResource(R.string.shape_style_apply_this),
                            primary = false,
                            modifier = Modifier.weight(1f),
                            onClick = { commitAndClose() },
                        )
                        StyleActionButton(
                            label = stringResource(R.string.shape_style_apply_default),
                            primary = true,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                committed = true
                                host.restyleSelection(null, null, preview = false)
                                host.restyleSelectionShapes(null, preview = false)
                                if (matchingPen) {
                                    host.resetHoldShapeDefault()
                                    savedDefaultIsCustom = false
                                } else {
                                    currentShapeSnapshot()?.let {
                                        host.saveHoldShapeDefault(
                                            style = it,
                                            followPenColor = false,
                                            followPenStyle = false,
                                        )
                                        savedDefaultIsCustom = true
                                    }
                                }
                                onDismiss()
                            },
                        )
                    } else {
                        StyleActionButton(
                            label = stringResource(R.string.apply),
                            primary = true,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { commitAndClose() },
                        )
                    }
                }
            }
        }
    }

    if (overlayHost != null) {
        AnchoredLiquidGlassOverlay(
            anchorInRoot = anchorBarInRoot,
            onDismiss = { cancelAndClose() },
            positioner = { anchorInContainer, overlaySize, containerSize, _ ->
                val anchorInt = IntRect(
                    left = anchorInContainer.left.roundToInt(),
                    top = anchorInContainer.top.roundToInt(),
                    right = anchorInContainer.right.roundToInt(),
                    bottom = anchorInContainer.bottom.roundToInt(),
                )
                avoidance.calculatePosition(anchorInt, containerSize, LayoutDirection.Ltr, overlaySize)
            },
        ) {
            cardContent(false)
        }
    } else {
        Popup(
            popupPositionProvider = avoidance,
            onDismissRequest = { cancelAndClose() },
            properties = PopupProperties(
                focusable = false,
                dismissOnBackPress = true,
                dismissOnClickOutside = true,
                clippingEnabled = false,
            ),
        ) {
            cardContent(true)
        }
    }
}

// Glowing translucent Cobalt Liquid Glass capsule Apply pill (Screen 10)
@Composable
private fun StyleActionButton(
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    if (primary) {
        LiquidGlassCobaltPill(
            text = label,
            onClick = onClick,
            modifier = modifier,
            height = 42.dp,
        )
    } else {
        AppleTintedButton(
            text = label,
            onClick = onClick,
            modifier = modifier,
        )
    }
}

/**
 * [FORK:ui] Places [SelectionStylePopup] beside (right or left) or above the selected drawing so
 * live style changes remain unobstructed in real time. Computes the drawing's exact window-space
 * bounds from [anchorBounds] minus the bar's pane-local offset ([barOffsetX], [barOffsetY]).
 */
private class SelectionAvoidancePositionProvider(
    private val selectionRect: com.xnotes.core.geometry.Rect,
    private val barOffsetX: Float,
    private val barOffsetY: Float,
    private val gapPx: Int,
    private val marginPx: Int,
) : PopupPositionProvider {

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val pw = popupContentSize.width
        val ph = popupContentSize.height
        val maxX = (windowSize.width - pw - marginPx).coerceAtLeast(marginPx)
        val maxY = (windowSize.height - ph - marginPx).coerceAtLeast(marginPx)

        val paneOriginX = anchorBounds.left - barOffsetX.roundToInt()
        val paneOriginY = anchorBounds.top - barOffsetY.roundToInt()
        val selL = paneOriginX + selectionRect.left.roundToInt()
        val selT = paneOriginY + selectionRect.top.roundToInt()
        val selR = paneOriginX + selectionRect.right.roundToInt()
        val selB = paneOriginY + selectionRect.bottom.roundToInt()

        val sideY = anchorBounds.top.coerceIn(marginPx, maxY)
        val centerX = (anchorBounds.left + (anchorBounds.width - pw) / 2).coerceIn(marginPx, maxX)

        // 1) Right of selection (best for landscape/portrait tablets: zero overlap with drawing)
        if (selR + gapPx + pw <= windowSize.width - marginPx) {
            return IntOffset((selR + gapPx).coerceIn(marginPx, maxX), sideY)
        }
        // 2) Left of selection
        if (selL - gapPx - pw >= marginPx) {
            return IntOffset((selL - gapPx - pw).coerceIn(marginPx, maxX), sideY)
        }
        // 3) Above the selection bar
        if (anchorBounds.top - gapPx - ph >= marginPx) {
            return IntOffset(centerX, (anchorBounds.top - gapPx - ph).coerceIn(marginPx, maxY))
        }
        // 4) Below the selection (away from the drawing)
        if (selB + gapPx + ph <= windowSize.height - marginPx) {
            return IntOffset(centerX, (selB + gapPx).coerceIn(marginPx, maxY))
        }

        // 5) Fallback for huge full-screen selections: pick the screen edge with minimum overlap area
        val candidates = listOf(
            IntOffset(maxX, sideY),
            IntOffset(marginPx, sideY),
            IntOffset(centerX, marginPx),
            IntOffset(centerX, maxY),
        )
        return candidates.minBy { pos -> overlapArea(pos.x, pos.y, pw, ph, selL, selT, selR, selB) }
    }

    private fun overlapArea(x: Int, y: Int, w: Int, h: Int, l: Int, t: Int, r: Int, b: Int): Long {
        val ow = (minOf(x + w, r) - maxOf(x, l)).coerceAtLeast(0).toLong()
        val oh = (minOf(y + h, b) - maxOf(y, t)).coerceAtLeast(0).toLong()
        return ow * oh
    }
}

// [FORK:ui] Compact 0°–360° Rotate slider popup anchored ABOVE the selection bar (never covering the drawing)
@Composable
private fun SelectionRotatePopup(
    host: SelectionMenuHost,
    anchorBarInRoot: ComposeRect,
    preferAbove: Boolean,
    onDismiss: () -> Unit,
) {
    val palette = LocalPalette.current
    val tokens = LocalAppleTokens.current
    val density = LocalDensity.current
    val initialDeg = remember { host.selectionRotationDegrees().roundToInt().toFloat().coerceIn(0f, 360f) }
    var committedDeg by remember { mutableStateOf(initialDeg) }
    var angle by remember { mutableStateOf(initialDeg) }

    DisposableEffect(Unit) {
        onDispose { host.finishRotateSelection() }
    }

    val gapPx = with(density) { 8.dp.roundToPx() }
    val marginPx = with(density) { 8.dp.roundToPx() }
    val overlayHost = LocalLiquidGlassOverlay.current

    val rotateCard: @Composable (Boolean) -> Unit = { animateOwn ->
        LiquidGlassPopoverCard(
            modifier = Modifier.width(276.dp),
            animateEntrance = animateOwn,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.rotate),
                        color = tokens.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${angle.roundToInt()}°",
                        color = tokens.accentText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .stylusHoverGlass(CircleShape)
                            .applePressClickable(haptic = true, onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            XnotesIcons.close,
                            contentDescription = stringResource(R.string.close),
                            tint = tokens.textSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                LiquidGlassSlider(
                    value = angle,
                    onValueChange = { raw ->
                        val snapped = raw.roundToInt().toFloat().coerceIn(0f, 360f)
                        angle = snapped
                        host.rotateSelectionBy((snapped - committedDeg).toDouble(), preview = true)
                    },
                    onValueChangeFinished = {
                        val delta = (angle - committedDeg).toDouble()
                        host.rotateSelectionBy(delta, preview = false)
                        committedDeg = angle
                    },
                    valueRange = 0f..360f,
                    steps = 359,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val chipShape = CircleShape
                    val currentMod = angle.roundToInt() % 360
                    for (preset in intArrayOf(0, 90, 180, 270)) {
                        val selected = currentMod == preset
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(30.dp)
                                .clip(chipShape)
                                .background(if (selected) tokens.accentSoft else tokens.glassInnerTile)
                                .border(1.dp, if (selected) tokens.accent else tokens.glassInnerRim, chipShape)
                                .stylusHoverGlass(chipShape)
                                .applePressClickable {
                                    val target = preset.toFloat()
                                    val delta = (target - committedDeg).toDouble()
                                    angle = target
                                    host.rotateSelectionBy(delta, preview = false)
                                    committedDeg = target
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "$preset°",
                                color = if (selected) tokens.accentText else tokens.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }

    if (overlayHost != null) {
        AnchoredLiquidGlassOverlay(
            anchorInRoot = anchorBarInRoot,
            onDismiss = onDismiss,
            positioner = { anchorInContainer, overlaySize, containerSize, _ ->
                val maxX = (containerSize.width - overlaySize.width - marginPx).coerceAtLeast(marginPx)
                val x = (anchorInContainer.center.x.roundToInt() - overlaySize.width / 2).coerceIn(marginPx, maxX)
                val maxY = (containerSize.height - overlaySize.height - marginPx).coerceAtLeast(marginPx)
                val y = if (preferAbove) {
                    (anchorInContainer.top.roundToInt() - overlaySize.height - gapPx).coerceIn(marginPx, maxY)
                } else {
                    (anchorInContainer.bottom.roundToInt() + gapPx).coerceIn(marginPx, maxY)
                }
                IntOffset(x, y)
            },
        ) {
            rotateCard(false)
        }
    } else {
        val positionProvider = remember(preferAbove, gapPx, marginPx) {
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize,
                ): IntOffset {
                    val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
                    val x = (anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2).coerceIn(marginPx, maxX)
                    val maxY = (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
                    val y = if (preferAbove) {
                        (anchorBounds.top - popupContentSize.height - gapPx).coerceIn(marginPx, maxY)
                    } else {
                        (anchorBounds.bottom + gapPx).coerceIn(marginPx, maxY)
                    }
                    return IntOffset(x, y)
                }
            }
        }
        Popup(
            popupPositionProvider = positionProvider,
            onDismissRequest = onDismiss,
            properties = PopupProperties(
                focusable = false,
                dismissOnBackPress = true,
                dismissOnClickOutside = true,
                clippingEnabled = false,
            ),
        ) {
            rotateCard(true)
        }
    }
}

/** A star's [n] points, a polygon's [n] sides and so on ([kind] says which), and the counts it can take. */
class ShapeCount(val n: Int, val range: IntRange, val kind: com.xnotes.core.shapes.CountKind) {
    companion object {
        fun of(shape: com.xnotes.core.model.ShapeItem?): ShapeCount? {
            val s = shape ?: return null
            val range = s.shape.nRange ?: return null
            return ShapeCount(s.n.coerceIn(range.first, range.last), range, s.shape.countKind)
        }
    }
}

/** "Match outline" for a fill: the outline's colour with a link over it. */
@Composable
private fun MatchDot(outline: Rgba, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Tooltip(stringResource(R.string.fill_match_outline)) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(outline.toComposeColor())
                .border(if (selected) 2.dp else 1.dp, (if (selected) palette.accent else palette.border).toComposeColor(), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            val tint = if (outline.luminance() > 0.55) Rgba(0, 0, 0) else Rgba(255, 255, 255)
            Icon(XnotesIcons.link, contentDescription = null, tint = tint.toComposeColor(), modifier = Modifier.size(14.dp))
        }
    }
}

/**
 * The screenshot tool's floating action, shown above the frozen capture rectangle: a single
 * "Copy as image" button that renders the region and puts it on the system clipboard.
 */
@Composable
fun ScreenshotMenu(editor: Editor, onShare: (java.io.File) -> Unit) {
    val rect = editor.screenshotMenu ?: return
    val palette = LocalPalette.current
    val density = LocalDensity.current

    val barHeightPx = with(density) { 44.dp.toPx() }
    val barWidthPx = with(density) { 224.dp.toPx() }
    val gap = with(density) { 10.dp.toPx() }
    val centerX = ((rect.left + rect.right) / 2.0).toFloat()
    val xPx = (centerX - barWidthPx / 2f).coerceAtLeast(with(density) { 8.dp.toPx() })
    val yPx = if (rect.top.toFloat() - barHeightPx - gap > 0f) {
        rect.top.toFloat() - barHeightPx - gap
    } else {
        rect.bottom.toFloat() + gap
    }
    Row(
        modifier = Modifier
            .offset(with(density) { xPx.toDp() }, with(density) { yPx.toDp() })
            .floatingBar()
            .padding(horizontal = BAR_END),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.clickable { editor.copyScreenshotAsImage() }.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                XnotesIcons.copy,
                contentDescription = stringResource(R.string.copy_as_image),
                tint = palette.text.toComposeColor(),
                modifier = Modifier.size(20.dp),
            )
            Text(
                stringResource(R.string.copy_as_image),
                color = palette.text.toComposeColor(),
                fontSize = 14.sp,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Box(Modifier.width(1.dp).height(24.dp).background(palette.border.toComposeColor()))
        ActionIcon(XnotesIcons.share, stringResource(R.string.share)) { editor.screenshotImageForShare()?.let(onShare) }
    }
}

@Composable
private fun ActionIcon(icon: ImageVector, desc: String, enabled: Boolean = true, shortcut: String? = null, onClick: () -> Unit) {
    val tokens = LocalAppleTokens.current
    val tint = tokens.textPrimary.let { if (enabled) it else it.copy(alpha = 0.35f) }
    Tooltip(desc, shortcut = shortcut) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .stylusHoverGlass(CircleShape, enabled = enabled)
                .applePressClickable(enabled = enabled, pressedScale = 0.90f, haptic = true, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(21.dp))
        }
    }
}

/** A bar placed beside what it acts on opens its tips away from it, on the same side as itself. */
private fun tipSideFor(barAbove: Boolean) = if (barAbove) TipSide.ABOVE else TipSide.BELOW

/**
 * What the long-press menu needs from whichever editor is open. Same reasoning as
 * [SelectionMenuHost]: one menu, taken through an interface, rather than two that resemble each
 * other and drift.
 */
interface LongPressMenuHost {
    /** Where the press landed, or null when no menu is open. */
    val contextMenu: ContextMenuTarget?

    val hasClipboardItems: Boolean
    val clipboardHasImage: Boolean

    fun pasteItemsAt(content: com.xnotes.core.geometry.Pt)
    fun pasteClipboardImageAt(content: com.xnotes.core.geometry.Pt)
    fun dismissContextMenu()

    /** Release [item], so it can be selected again. */
    fun unlockItem(item: com.xnotes.core.model.CanvasItem)

    // [FORK:markdown] Paste Markdown or jump into editing flowing text from any tool
    val canPasteMarkdown: Boolean get() = false
    val canEditFlowText: Boolean get() = false
    fun pasteMarkdownAt(content: com.xnotes.core.geometry.Pt) {}
    fun editFlowTextAt(content: com.xnotes.core.geometry.Pt) {}

    // [FORK:anchor] Dual image paste mode: push text (inline reflow) vs overlay (floating), plus writing spaces
    val supportsInlineImage: Boolean get() = false
    fun pasteClipboardImageInlineAt(content: com.xnotes.core.geometry.Pt) {}
    fun insertWritingSpaceAt(content: com.xnotes.core.geometry.Pt) {}
}

/**
 * Long-press menu: paste copied items or an image from the system clipboard at the press point, or
 * insert an image there. A press that landed on a locked item offers only to release it, since
 * nothing else can be done with one and there is no other way back.
 */
@Composable
fun LongPressMenu(
    host: LongPressMenuHost,
    onInsertImageAt: (com.xnotes.core.geometry.Pt) -> Unit,
    onInsertImageInlineAt: ((com.xnotes.core.geometry.Pt) -> Unit)? = null,
) {
    val target = host.contextMenu ?: return
    val density = LocalDensity.current
    val xDp = with(density) { target.viewportX.toFloat().toDp() }
    val yDp = with(density) { target.viewportY.toFloat().toDp() }

    Box(modifier = Modifier.offset(xDp, yDp).size(1.dp)) {
        DropdownMenu(expanded = true, onDismissRequest = { host.dismissContextMenu() }) {
            val locked = target.locked
            if (locked != null) {
                MenuItem(stringResource(R.string.unlock), XnotesIcons.unlock) { host.unlockItem(locked); host.dismissContextMenu() }
                return@DropdownMenu
            }
            if (host.hasClipboardItems) {
                MenuItem(stringResource(R.string.paste_here), XnotesIcons.paste) { host.pasteItemsAt(target.content); host.dismissContextMenu() }
            }
            if (host.clipboardHasImage) {
                if (host.supportsInlineImage) {
                    // [FORK:anchor] Offer both Push-text (inline reflow) and Overlay image pasting
                    MenuItem(stringResource(R.string.paste_image_push), XnotesIcons.image) {
                        host.pasteClipboardImageInlineAt(target.content); host.dismissContextMenu()
                    }
                    MenuItem(stringResource(R.string.paste_image_overlay), XnotesIcons.image) {
                        host.pasteClipboardImageAt(target.content); host.dismissContextMenu()
                    }
                } else {
                    MenuItem(stringResource(R.string.paste_image), XnotesIcons.image) { host.pasteClipboardImageAt(target.content); host.dismissContextMenu() }
                }
            }
            // [FORK:markdown] Allow pasting Markdown and editing text from any active tool
            if (host.canPasteMarkdown) {
                MenuItem(stringResource(R.string.paste_markdown), XnotesIcons.paste) { host.pasteMarkdownAt(target.content); host.dismissContextMenu() }
            }
            if (host.canEditFlowText) {
                MenuItem(stringResource(R.string.edit_text_here), XnotesIcons.edit) { host.editFlowTextAt(target.content); host.dismissContextMenu() }
            }
            if (host.supportsInlineImage && onInsertImageInlineAt != null) {
                MenuItem(stringResource(R.string.insert_image_push), XnotesIcons.plus) { onInsertImageInlineAt(target.content); host.dismissContextMenu() }
                MenuItem(stringResource(R.string.insert_image_overlay), XnotesIcons.plus) { onInsertImageAt(target.content); host.dismissContextMenu() }
            } else {
                MenuItem(stringResource(R.string.insert_image_ellipsis), XnotesIcons.plus) { onInsertImageAt(target.content); host.dismissContextMenu() }
            }
            if (host.supportsInlineImage) {
                MenuDivider()
                MenuItem(stringResource(R.string.insert_writing_space), XnotesIcons.insertSpace) {
                    host.insertWritingSpaceAt(target.content); host.dismissContextMenu()
                }
            }
        }
    }
}

/**
 * The flow-editing action bar (long press with the text tool, after the word
 * selection lands): a thin icon row like [SelectionMenu], anchored above the
 * selection so the drag handles stay visible. Not a popup: it never steals
 * focus (the keyboard stays up) and any canvas touch quietly retires it. The
 * paste icon expands the explicit paste modes (no auto-detection anywhere).
 */
@Composable
fun FlowEditMenu(
    editor: Editor,
    onInsertImageInlineAtCaret: (() -> Unit)? = null,
    onInsertImageOverlayAtCaret: (() -> Unit)? = null,
) {
    val rect = editor.flowContextMenu ?: return
    val palette = LocalPalette.current
    val density = LocalDensity.current
    val hasClip = editor.clipboardHasText()
    val hasImgClip = editor.clipboardHasImage()
    val canImage = !editor.boxBar && (hasImgClip || onInsertImageInlineAtCaret != null)
    val hasSelection = editor.flowHasSelection
    var pasteOpen by remember { mutableStateOf(false) }

    val barHeightPx = with(density) { 48.dp.toPx() }
    val barWidthPx = with(density) { (6 * 46 + 8).dp.toPx() }
    val gap = with(density) { 10.dp.toPx() }
    // When pushed below the selection, also clear the teardrop handles hanging there.
    val handleClearance = with(density) { (2 * com.xnotes.canvas.TextHandles.RADIUS_DP).dp.toPx() }
    val centerX = ((rect.left + rect.right) / 2.0).toFloat()
    val xPx = (centerX - barWidthPx / 2f).coerceAtLeast(with(density) { 8.dp.toPx() })
    val barAbove = rect.top.toFloat() - barHeightPx - gap > 0f
    val yPx = if (barAbove) {
        rect.top.toFloat() - barHeightPx - gap
    } else {
        rect.bottom.toFloat() + handleClearance + gap
    }

    CompositionLocalProvider(LocalTipSide provides tipSideFor(barAbove)) {
        Row(
            modifier = Modifier
                .offset(with(density) { xPx.toDp() }, with(density) { yPx.toDp() })
                .floatingBar()
                .padding(horizontal = BAR_END),
        ) {
            ActionIcon(XnotesIcons.cut, stringResource(R.string.cut), enabled = hasSelection, shortcut = Keys.CUT) {
                editor.flowCut(); editor.dismissFlowContextMenu()
            }
            ActionIcon(XnotesIcons.copy, stringResource(R.string.copy), enabled = hasSelection, shortcut = Keys.COPY) {
                editor.flowCopy(); editor.dismissFlowContextMenu()
            }
            // [FORK:markdown] Copy selection as Markdown (preserving $LaTeX$, bold, code, links)
            ActionIcon(XnotesIcons.file, stringResource(R.string.copy_as_markdown), enabled = hasSelection) {
                editor.flowCopyAsMarkdown(); editor.dismissFlowContextMenu()
            }
            Box {
                ActionIcon(XnotesIcons.paste, stringResource(R.string.paste), enabled = hasClip || canImage || !editor.boxBar) { pasteOpen = true }
                DropdownMenu(
                    expanded = pasteOpen,
                    onDismissRequest = { pasteOpen = false },
                    properties = PopupProperties(focusable = false),
                ) {
                    if (hasClip) {
                        MenuItem(stringResource(R.string.paste), onClick = {
                            pasteOpen = false; editor.pastePlainAtCaret(); editor.dismissFlowContextMenu()
                        })
                        MenuItem(stringResource(R.string.paste_markdown), onClick = {
                            pasteOpen = false; editor.pasteMarkdownAtCaret(); editor.dismissFlowContextMenu()
                        })
                        MenuItem(stringResource(R.string.paste_code), onClick = {
                            pasteOpen = false; editor.pasteAsCodeAtCaret(); editor.dismissFlowContextMenu()
                        })
                    }
                    // [FORK:anchor] Dual image paste & insert modes (push text vs overlay) directly in Text & Lasso flow menus
                    if (hasImgClip && !editor.boxBar) {
                        if (hasClip) MenuDivider()
                        MenuItem(stringResource(R.string.paste_image_push), XnotesIcons.image) {
                            pasteOpen = false; editor.pasteClipboardImageInlineAtCaret(); editor.dismissFlowContextMenu()
                        }
                        MenuItem(stringResource(R.string.paste_image_overlay), XnotesIcons.image) {
                            pasteOpen = false; editor.pasteClipboardImageOverlayAtCaret(); editor.dismissFlowContextMenu()
                        }
                    }
                    if (!editor.boxBar && onInsertImageInlineAtCaret != null) {
                        if (hasClip || hasImgClip) MenuDivider()
                        MenuItem(stringResource(R.string.insert_image_push), XnotesIcons.plus) {
                            pasteOpen = false; onInsertImageInlineAtCaret(); editor.dismissFlowContextMenu()
                        }
                        if (onInsertImageOverlayAtCaret != null) {
                            MenuItem(stringResource(R.string.insert_image_overlay), XnotesIcons.plus) {
                                pasteOpen = false; onInsertImageOverlayAtCaret(); editor.dismissFlowContextMenu()
                            }
                        }
                    }
                    // [FORK:anchor] 1-tap anchored writing space between Markdown paragraphs
                    if (!editor.boxBar) {
                        if (hasClip || hasImgClip || onInsertImageInlineAtCaret != null) MenuDivider()
                        MenuItem(stringResource(R.string.insert_writing_space), XnotesIcons.insertSpace) {
                            pasteOpen = false; editor.insertWritingSpaceAtCaret(); editor.dismissFlowContextMenu()
                        }
                    }
                }
            }
            ActionIcon(XnotesIcons.trash, stringResource(R.string.delete), enabled = hasSelection, shortcut = Keys.DELETE) {
                editor.flowDeleteSelection(); editor.dismissFlowContextMenu()
            }
            // [FORK:markdown] Select all flowing text / Markdown in one tap
            ActionIcon(Icons.Filled.SelectAll, stringResource(R.string.select_all), enabled = !editor.flowIsEmpty) {
                editor.flowSelectAll()
            }
        }
    }
}

/**
 * The PDF text selection's bar: Copy, the four marks (made in the active ink colour), and behind
 * the overflow the apps that act on selected text ("Translate", "Search" and the like). Never takes
 * focus; a canvas touch hides it until the selection, or the view under it, settles again.
 */
@Composable
fun PdfSelectionMenu(editor: Editor) {
    val rect = editor.pdfTextMenu ?: return
    val palette = LocalPalette.current
    val density = LocalDensity.current
    val actions = remember { editor.pdfTextActions() }
    var overflowOpen by remember { mutableStateOf(false) }
    // A read-only note's text is copied or handed on, never marked.
    val marks = if (editor.readOnly) emptyList() else PDF_MARKS

    val barHeightPx = with(density) { 48.dp.toPx() }
    val barWidthPx = with(density) { ((1 + marks.size + if (actions.isEmpty()) 0 else 1) * 46 + 8).dp.toPx() }
    val gap = with(density) { 10.dp.toPx() }
    val margin = with(density) { 8.dp.toPx() }
    // When pushed below the selection, also clear the teardrop handles hanging there.
    val handleClearance = with(density) { (2 * com.xnotes.canvas.TextHandles.RADIUS_DP).dp.toPx() }
    val centerX = ((rect.left + rect.right) / 2.0).toFloat()
    val xPx = (centerX - barWidthPx / 2f).coerceAtLeast(margin)
    val above = rect.top.toFloat() - barHeightPx - gap
    val below = rect.bottom.toFloat() + handleClearance + gap
    // A selection taller than the view leaves no room either side: keep the bar on screen.
    val maxY = (editor.state.viewportH - barHeightPx - margin).coerceAtLeast(margin)
    val yPx = (if (above > 0f) above else below).coerceIn(margin, maxY)
    val barAbove = above > 0f

    CompositionLocalProvider(LocalTipSide provides tipSideFor(barAbove)) {
        Row(
            modifier = Modifier
                .offset(with(density) { xPx.toDp() }, with(density) { yPx.toDp() })
                .floatingBar()
                .padding(horizontal = BAR_END),
        ) {
            ActionIcon(XnotesIcons.copy, stringResource(R.string.copy), shortcut = Keys.COPY) { editor.copyPdfText() }
            for ((type, icon, label) in marks) {
                ActionIcon(icon, stringResource(label)) { editor.markPdfSelection(type) }
            }
            if (actions.isNotEmpty()) {
                Box {
                    ActionIcon(XnotesIcons.more, stringResource(R.string.more)) { overflowOpen = true }
                    DropdownMenu(
                        expanded = overflowOpen,
                        onDismissRequest = { overflowOpen = false },
                        properties = PopupProperties(focusable = false),
                    ) {
                        for ((label, app) in actions) {
                            MenuItem(label, onClick = {
                                overflowOpen = false
                                editor.processPdfText(app)
                            })
                        }
                    }
                }
            }
        }
    }
}

/**
 * A markup's tap menu: its colour and kind (each a small list), its note, Copy (the text it marks),
 * Delete, and Open link when the tap was on a link. Placed like the selection bar, by the markup.
 * On a read-only note it keeps only Copy and Open link.
 */
@Composable
fun MarkupMenu(editor: Editor) {
    val menu = editor.markupMenu ?: return
    val palette = LocalPalette.current
    val density = LocalDensity.current
    var colorsOpen by remember { mutableStateOf(false) }
    var kindsOpen by remember { mutableStateOf(false) }
    val reading = editor.readOnly
    val icons = (if (reading) 1 else 5) + if (menu.openLink != null) 1 else 0
    val barHeightPx = with(density) { 48.dp.toPx() }
    val barWidthPx = with(density) { (icons * 46 + 8).dp.toPx() }
    val gap = with(density) { 10.dp.toPx() }
    val margin = with(density) { 8.dp.toPx() }
    val rect = menu.anchor
    val xPx = (((rect.left + rect.right) / 2.0).toFloat() - barWidthPx / 2f).coerceAtLeast(margin)
    val above = rect.top.toFloat() - barHeightPx - gap
    val maxY = (editor.state.viewportH - barHeightPx - margin).coerceAtLeast(margin)
    val yPx = (if (above > 0f) above else rect.bottom.toFloat() + gap).coerceIn(margin, maxY)
    val barAbove = above > 0f
    val m = menu.markup

    CompositionLocalProvider(LocalTipSide provides tipSideFor(barAbove)) {
        Row(
            modifier = Modifier
                .offset(with(density) { xPx.toDp() }, with(density) { yPx.toDp() })
                .floatingBar()
                .padding(horizontal = BAR_END),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!reading) Box {
                val colourLabel = stringResource(R.string.markup_colour)
                Tooltip(colourLabel) {
                    IconButton(onClick = { colorsOpen = true }, modifier = Modifier.size(46.dp).semantics { contentDescription = colourLabel }) {
                        Box(Modifier.size(20.dp).clip(CircleShape).background(m.color.toComposeColor()))
                    }
                }
                DropdownMenu(expanded = colorsOpen, onDismissRequest = { colorsOpen = false }, properties = PopupProperties(focusable = false)) {
                    Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        editor.toolbarColors.take(editor.toolbarColorCount).forEach { c ->
                            MarkupDot(c.toComposeColor(), active = c.r == m.color.r && c.g == m.color.g && c.b == m.color.b) {
                                colorsOpen = false
                                editor.recolorMarkup(c)
                            }
                        }
                    }
                }
            }
            if (!reading) Box {
                ActionIcon(markIcon(m.type), stringResource(R.string.markup_kind)) { kindsOpen = true }
                DropdownMenu(expanded = kindsOpen, onDismissRequest = { kindsOpen = false }, properties = PopupProperties(focusable = false)) {
                    for ((type, icon, label) in PDF_MARKS) {
                        DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            selected = type == m.type,
                            onClick = {
                                kindsOpen = false
                                if (type != m.type) editor.retypeMarkup(type)
                            },
                        )
                    }
                }
            }
            if (!reading) ActionIcon(XnotesIcons.note, stringResource(R.string.markup_note)) { editor.editMarkupNote() }
            ActionIcon(XnotesIcons.copy, stringResource(R.string.copy)) { editor.copyMarkupText() }
            if (!reading) ActionIcon(XnotesIcons.trash, stringResource(R.string.delete)) { editor.deleteMarkup() }
            if (menu.openLink != null) ActionIcon(XnotesIcons.link, stringResource(R.string.open_link)) { editor.openMarkupLink() }
        }
    }
}

/**
 * A markup's note, shown by a first tap on it: placed as its menu would be, then moving with the
 * page, one size at any zoom. It takes no focus and leaves the page working around it; on itself it
 * takes touches, so a long note scrolls. It goes once scrolled out of view.
 */
@Composable
fun MarkupNotePeek(editor: Editor) {
    val peek = editor.notePeek ?: return
    val note = peek.markup.note ?: return
    val palette = LocalPalette.current
    val density = LocalDensity.current
    val scroll = remember(peek) { ScrollState(0) }
    val maxHeight = with(density) { (editor.state.viewportH * NOTE_PEEK_MAX_HEIGHT).toDp() }.coerceAtMost(240.dp)
    Box(
        Modifier
            .layout { measurable, constraints ->
                val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                editor.notePeekTick
                editor.notePeekLaidOut(p.width, p.height)
                val at = editor.notePeekRect(p.width, p.height)
                layout(p.width, p.height) {
                    if (at != null) p.place(at.left.roundToInt(), at.top.roundToInt())
                }
            }
            .widthIn(max = 300.dp)
            .heightIn(max = maxHeight)
            .floatingBar()
            .verticalScroll(scroll)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(note, style = MaterialTheme.typography.bodyMedium, color = palette.text.toComposeColor())
    }
}

/** The most of the view's height a markup's note window takes before it scrolls. */
private const val NOTE_PEEK_MAX_HEIGHT = 0.4f

/** A markup's note to read or write: plain text, kept on Save, dropped when emptied or deleted. */
@Composable
fun MarkupNoteDialog(editor: Editor) {
    val target = editor.markupNote ?: return
    var text by remember(target) { mutableStateOf(target.markup.note.orEmpty()) }
    SheetDialog(
        title = stringResource(R.string.markup_note),
        onDismiss = { editor.dismissMarkupNote() },
        foot = {
            DialogButtons {
                if (target.markup.note != null) DialogButton(stringResource(R.string.delete), ButtonKind.DISCARD) { editor.saveMarkupNote("") }
                DialogButton(stringResource(R.string.cancel)) { editor.dismissMarkupNote() }
                DialogButton(stringResource(R.string.save), ButtonKind.CONFIRM) { editor.saveMarkupNote(text) }
            }
        },
    ) {
        DialogField(text, { text = it }, placeholder = stringResource(R.string.markup_note_hint), lines = 3)
    }
}

@Composable
private fun MarkupDot(color: Color, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(36.dp)
            .then(if (active) Modifier.border(2.dp, color, CircleShape) else Modifier)
            .padding(5.dp)
            .clip(CircleShape)
            .background(color)
            .clickable(onClick = onClick),
    )
}

private fun markIcon(type: com.xnotes.core.model.MarkupType): ImageVector = PDF_MARKS.first { it.first == type }.second

/** The selection bar's marks, in the order the markup tool's popup lists them. */
private val PDF_MARKS = listOf(
    Triple(com.xnotes.core.model.MarkupType.HIGHLIGHT, XnotesIcons.highlight, R.string.markup_highlight),
    Triple(com.xnotes.core.model.MarkupType.UNDERLINE, XnotesIcons.underline, R.string.underline),
    Triple(com.xnotes.core.model.MarkupType.STRIKEOUT, XnotesIcons.strikethrough, R.string.strikethrough),
    Triple(com.xnotes.core.model.MarkupType.SQUIGGLY, XnotesIcons.squiggly, R.string.markup_squiggly),
)

private const val TABLE_BAR_ICONS = 4

/**
 * Where the table bar sits in viewport px: centred over the top of the table's
 * first slice and kept on screen (it overlaps the table rather than leave the
 * top of the view). Null when the table is not laid out.
 */
private fun tableBarRect(editor: Editor, table: com.xnotes.core.text.FlowTable, density: androidx.compose.ui.unit.Density): androidx.compose.ui.geometry.Rect? {
    editor.tableChromeTick
    val (pi, frag) = editor.tableFrags(table).firstOrNull() ?: return null
    val t = editor.pageRectToViewport(pi, frag.rect) ?: return null
    val w = with(density) { (TABLE_BAR_ICONS * 46 + 8).dp.toPx() }
    val h = with(density) { 48.dp.toPx() }
    val margin = with(density) { 8.dp.toPx() }
    val gap = with(density) { 10.dp.toPx() }
    val x = (((t.left + t.right) / 2.0).toFloat() - w / 2f).coerceAtLeast(margin)
    val y = (t.top.toFloat() - h - gap).coerceAtLeast(margin)
    return androidx.compose.ui.geometry.Rect(x, y, x + w, y + h)
}

/**
 * The table's action bar: edit its structure, fit its columns (the magic wand),
 * restyle it, delete it. Opens the moment a long press holds the table itself
 * (a rule, padding, empty cell space), above the table whatever part was
 * pressed. Like the text bar it never takes focus; the next canvas touch
 * retires it.
 */
@Composable
fun FlowTableMenu(editor: Editor) {
    val table = editor.tableMenu ?: return
    if (editor.editingTable != null) return
    val palette = LocalPalette.current
    val density = LocalDensity.current
    val bar = tableBarRect(editor, table, density) ?: return
    // The bar sits over the table's top edge, so its tips open upward, off the table.
    CompositionLocalProvider(LocalTipSide provides TipSide.ABOVE) {
        Row(
            modifier = Modifier
                .offset(with(density) { bar.left.toDp() }, with(density) { bar.top.toDp() })
                .floatingBar()
                .padding(horizontal = BAR_END),
        ) {
            ActionIcon(XnotesIcons.tableEdit, stringResource(R.string.edit_table)) { editor.startTableEdit(table) }
            ActionIcon(XnotesIcons.magicWand, stringResource(R.string.fit_columns)) { editor.tableAutoFit(table) }
            ActionIcon(Icons.Outlined.TableChart, stringResource(R.string.table_style)) { editor.openTableStyle(table) }
            ActionIcon(Icons.Outlined.GridOff, stringResource(R.string.delete_table)) { editor.tableDelete(table) }
        }
    }
}
