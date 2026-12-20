package com.xnotes.ui.theme

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Lightweight 120fps hardware-accelerated GPU backdrop blur engine for BrokenNote's Apple iPadOS
 * Liquid Glass UI.
 *
 * Design principles:
 * - Zero CPU bitmap readbacks or UI-thread bitmap blurs.
 * - Uses Android 12+ (API 31+) hardware [AndroidRenderEffect.createBlurEffect] chained with a
 *   subtle color saturation boost (1.18x-1.22x) so PDF text, graphs, and pastel gradients refract
 *   luminously behind floating glass without turning muddy.
 * - Supports two zero-allocation sources:
 *   1. Compose [GraphicsLayer] for Backstage / Explorer / Preferences / Sync / About.
 *   2. Android hardware [RenderNode] from `CanvasView` for the PDF & Note Editor (keeping
 *      `GlWetPad` single-buffered `SurfaceView` completely untouched and pausing capture updates
 *      during active 120Hz S-Pen strokes or fast pinch-zoom).
 * - Pads each clipped blur sampling surface by `ceil(blurRadiusPx)` before cropping back to the
 *   surface's shape, eliminating dark border clamping artifacts.
 */
@Stable
class LiquidGlassBackdropState {
    /** Compose GPU GraphicsLayer recorded by [liquidGlassBackdropSource]. */
    internal var composeLayer: GraphicsLayer? = null

    /** Optional Android hardware RenderNode recorded by `CanvasView.onDraw` (API 31+). */
    internal var canvasRenderNode: RenderNode? = null

    /** Top-left coordinate of the backdrop source in window/root pixels. */
    internal var sourcePosInRoot: Offset = Offset.Zero

    /** True once at least one valid frame has been recorded into [composeLayer] or [canvasRenderNode]. */
    internal var hasRecordedFrame: Boolean = false

    /** Re-entrancy guard preventing any nested glass surface from sampling itself during recording. */
    internal var isRecording: Boolean = false

    /**
     * When true (during active 120Hz wet-ink strokes or rapid pinch-to-zoom), source re-recording
     * pauses and glass consumers seamlessly reuse the last captured GPU layer at zero cost.
     */
    @Volatile
    var interactionFrozen: Boolean = false

    /** Number of active mounted glass surfaces subscribed to this backdrop. */
    internal var activeConsumerCount: Int = 0

    /**
     * Draw-phase invalidation counter bumped when `CanvasView` commits a new backdrop frame.
     * Read ONLY inside `drawWithContent` / `drawBehind` so scrolling the canvas never triggers
     * Compose recomposition or relayout on floating bars/popovers.
     */
    internal var canvasFrameVersion by mutableLongStateOf(0L)

    /** Last timestamp (ms) when `canvasFrameVersion` was bumped, to throttle during rapid scroll. */
    private var lastCanvasBumpMs: Long = 0L

    val hasActiveConsumers: Boolean get() = activeConsumerCount > 0

    fun registerCanvasNode(node: RenderNode?) {
        canvasRenderNode = node
        if (node != null) {
            hasRecordedFrame = true
        }
    }

    fun updateSourcePosition(posInRoot: Offset) {
        sourcePosInRoot = posInRoot
    }

    /**
     * Called by `CanvasView` after recording a hardware RenderNode frame.
     * Throttles backdrop refresh notifications to ~60Hz during rapid scrolling/zooming while
     * letting the canvas itself render at full 120Hz, and stays silent while [interactionFrozen].
     */
    fun notifyCanvasFrame(nowMs: Long = android.os.SystemClock.uptimeMillis(), force: Boolean = false) {
        if (activeConsumerCount <= 0 || interactionFrozen) return
        if (!force && nowMs - lastCanvasBumpMs < 16L) return
        lastCanvasBumpMs = nowMs
        hasRecordedFrame = true
        canvasFrameVersion++
    }
}

@Composable
fun rememberLiquidGlassBackdropState(): LiquidGlassBackdropState = remember { LiquidGlassBackdropState() }

/** Ambient or live content backdrop available to floating Liquid Glass surfaces in this subtree. */
val LocalLiquidGlassBackdrop = compositionLocalOf<LiquidGlassBackdropState?> { null }

/** Cached RenderEffect instances keyed by rounded (radiusPx, saturation*100) to avoid per-frame allocations. */
private object LiquidGlassEffectCache {
    private val cache = LinkedHashMap<Long, RenderEffect>(24, 0.75f, true)

    @RequiresApi(Build.VERSION_CODES.S)
    @Synchronized
    fun get(radiusPx: Float, saturation: Float): RenderEffect {
        val rKey = radiusPx.coerceIn(2f, 96f).roundToInt().toLong()
        val sKey = (saturation.coerceIn(1.0f, 1.5f) * 100f).roundToInt().toLong()
        val key = (rKey shl 16) or sKey
        cache[key]?.let { return it }
        val blur = AndroidRenderEffect.createBlurEffect(
            rKey.toFloat(),
            rKey.toFloat(),
            Shader.TileMode.CLAMP,
        )
        val effect = if (sKey > 100L) {
            val cm = ColorMatrix().apply { setSaturation(sKey / 100f) }
            val sat = AndroidRenderEffect.createColorFilterEffect(ColorMatrixColorFilter(cm))
            AndroidRenderEffect.createChainEffect(blur, sat).asComposeRenderEffect()
        } else {
            blur.asComposeRenderEffect()
        }
        if (cache.size >= 24) {
            val eldest = cache.entries.iterator().next().key
            cache.remove(eldest)
        }
        cache[key] = effect
        return effect
    }
}

/**
 * Marks a Compose Layer 1 content container as a GPU backdrop source for floating Layer 2 Liquid
 * Glass surfaces above it. Single-pass: records content once into a GPU [GraphicsLayer] and draws
 * that layer directly to screen—zero double-rendering and zero overhead on API < 31 or when no
 * glass consumers are mounted.
 */
fun Modifier.liquidGlassBackdropSource(state: LiquidGlassBackdropState): Modifier = composed {
    val layer = rememberGraphicsLayer()
    DisposableEffect(state, layer) {
        state.composeLayer = layer
        onDispose {
            if (state.composeLayer === layer) {
                state.composeLayer = null
                state.hasRecordedFrame = state.canvasRenderNode != null
            }
        }
    }
    this
        .onGloballyPositioned { coords ->
            state.updateSourcePosition(coords.positionInRoot())
        }
        .drawWithContent {
            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                state.activeConsumerCount > 0 &&
                !state.interactionFrozen &&
                !state.isRecording &&
                size.width >= 1f &&
                size.height >= 1f
            ) {
                state.isRecording = true
                try {
                    layer.record {
                        this@drawWithContent.drawContent()
                    }
                    state.hasRecordedFrame = true
                } finally {
                    state.isRecording = false
                }
                drawLayer(layer)
            } else {
                drawContent()
            }
        }
}

/**
 * Draws the hardware-blurred, saturation-boosted backdrop behind a floating Liquid Glass surface
 * clipped strictly to [shape], with edge-bleed padding so blur never darkens along rounded rims.
 */
internal fun Modifier.liquidGlassBackdropLayer(
    shape: Shape,
    blurRadius: Dp,
    saturation: Float = 1.20f,
    fallbackBackdropColor: Color,
    explicitBackdrop: LiquidGlassBackdropState? = null,
): Modifier = composed {
    val state = explicitBackdrop ?: LocalLiquidGlassBackdrop.current
    if (state == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        return@composed this
    }
    val glassLayer = rememberGraphicsLayer()
    val clipPath = remember { Path() }
    var myPosInRoot by remember { mutableStateOf(Offset.Zero) }

    DisposableEffect(state) {
        state.activeConsumerCount++
        onDispose {
            state.activeConsumerCount = (state.activeConsumerCount - 1).coerceAtLeast(0)
        }
    }

    this
        .onGloballyPositioned { coords ->
            myPosInRoot = coords.positionInRoot()
        }
        .drawWithContent {
            // Read frame version strictly in draw phase so canvas scrolling never triggers recomposition.
            val _frame = state.canvasFrameVersion
            val srcCompose = state.composeLayer
            val srcCanvas = state.canvasRenderNode
            val canSample = !state.isRecording &&
                state.hasRecordedFrame &&
                (srcCompose != null || (srcCanvas != null && srcCanvas.hasDisplayList())) &&
                size.width >= 2f &&
                size.height >= 2f

            if (canSample) {
                val radiusPx = blurRadius.toPx().coerceIn(2f, 72f)
                val pad = ceil(radiusPx).toInt().coerceIn(8, 72)
                val w = size.width.roundToInt().coerceAtLeast(1)
                val h = size.height.roundToInt().coerceAtLeast(1)
                val recW = w + pad * 2
                val recH = h + pad * 2
                if (recW <= 4096 && recH <= 4096) {
                    val dx = myPosInRoot.x - state.sourcePosInRoot.x
                    val dy = myPosInRoot.y - state.sourcePosInRoot.y

                    glassLayer.renderEffect = LiquidGlassEffectCache.get(radiusPx, saturation)
                    glassLayer.record(size = IntSize(recW, recH)) {
                        // Fill padded backdrop area with ambient fallback so off-bounds pixels stay luminous.
                        drawRect(fallbackBackdropColor)
                        translate(left = pad - dx, top = pad - dy) {
                            if (srcCompose != null) {
                                drawLayer(srcCompose)
                            } else if (srcCanvas != null) {
                                drawIntoCanvas { canvas ->
                                    val native = canvas.nativeCanvas
                                    if (native.isHardwareAccelerated && srcCanvas.hasDisplayList()) {
                                        native.drawRenderNode(srcCanvas)
                                    }
                                }
                            }
                        }
                    }

                    clipPath.reset()
                    when (val outline = shape.createOutline(size, layoutDirection, this)) {
                        is Outline.Rectangle -> clipPath.addRect(outline.rect)
                        is Outline.Rounded -> clipPath.addRoundRect(outline.roundRect)
                        is Outline.Generic -> clipPath.addPath(outline.path)
                    }
                    clipPath(clipPath) {
                        translate(left = -pad.toFloat(), top = -pad.toFloat()) {
                            drawLayer(glassLayer)
                        }
                    }
                }
            }
            // Keep reference used so compiler does not elide the snapshot read.
            if (_frame >= 0L) {
                drawContent()
            }
        }
}

// ============================================================================
// MODAL BACKDROP BLUR HOST (Smooth 0 -> 20dp GPU Root Blur for Modal Sheets)
// ============================================================================

/**
 * Coordinates smooth animated GPU Gaussian blur (`0 -> 20dp`) on the Activity's root content
 * whenever a modal sheet (`App Icon`, `Create`, `Dialogs`) opens or is swiped down.
 * Guarantees genuine hardware blur on Samsung One UI / Android 12+ even when cross-window
 * `FLAG_BLUR_BEHIND` is disabled or suppressed by the system compositor.
 */
@Stable
class ModalBackdropBlurController {
    private val fractions = mutableStateMapOf<Any, Float>()

    val maxFraction: Float
        get() {
            var m = 0f
            for (v in fractions.values) {
                if (v > m) m = v
            }
            return m.coerceIn(0f, 1f)
        }

    fun setFraction(token: Any, fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        if (clamped <= 0.001f) {
            fractions.remove(token)
        } else {
            fractions[token] = clamped
        }
    }

    fun clear(token: Any) {
        fractions.remove(token)
    }
}

val LocalModalBackdropBlur = staticCompositionLocalOf<ModalBackdropBlurController?> { null }

/**
 * Wraps the Activity's primary content so any presented modal (`FrostedModalSheet`, `IconPicker`)
 * smoothly blurs the underlying screen from `0dp -> maxBlurRadius` on the GPU at 120fps.
 */
@Composable
fun ModalBackdropBlurHost(
    modifier: Modifier = Modifier,
    maxBlurRadius: Dp = 20.dp,
    content: @Composable () -> Unit,
) {
    val controller = remember { ModalBackdropBlurController() }
    val blurFrac = controller.maxFraction
    val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurFrac > 0.005f) {
        Modifier.blur(radius = maxBlurRadius * blurFrac)
    } else {
        Modifier
    }
    CompositionLocalProvider(LocalModalBackdropBlur provides controller) {
        Box(modifier = modifier.fillMaxSize().then(blurMod)) {
            content()
        }
    }
}

// ============================================================================
// SAME-WINDOW ANCHORED LIQUID GLASS OVERLAY HOST (Popovers & Context Menus)
// ============================================================================

/**
 * Custom positioning callback for anchored popovers (e.g., placing `Change style` neatly beside
 * a lassoed drawing without covering it).
 */
typealias LiquidGlassPositioner = (
    anchorInContainer: Rect,
    overlaySize: IntSize,
    containerSize: IntSize,
    density: Density,
) -> IntOffset

@Stable
internal class LiquidGlassOverlayEntry(
    val id: Any,
    backdrop: LiquidGlassBackdropState?,
    anchorInRoot: Rect,
    offset: DpOffset,
    dismissOnClickOutside: Boolean,
    dismissOnBackPress: Boolean,
    onDismiss: () -> Unit,
    positioner: LiquidGlassPositioner?,
    content: @Composable (TransformOrigin) -> Unit,
) {
    var backdrop by mutableStateOf(backdrop)
    var anchorInRoot by mutableStateOf(anchorInRoot)
    var offset by mutableStateOf(offset)
    var dismissOnClickOutside by mutableStateOf(dismissOnClickOutside)
    var dismissOnBackPress by mutableStateOf(dismissOnBackPress)
    var onDismiss by mutableStateOf(onDismiss)
    var positioner by mutableStateOf(positioner)
    var content by mutableStateOf(content)
}

@Stable
class LiquidGlassOverlayController {
    internal val entries = mutableStateListOf<LiquidGlassOverlayEntry>()

    internal fun upsert(
        id: Any,
        backdrop: LiquidGlassBackdropState?,
        anchorInRoot: Rect,
        offset: DpOffset,
        dismissOnClickOutside: Boolean,
        dismissOnBackPress: Boolean,
        onDismiss: () -> Unit,
        positioner: LiquidGlassPositioner?,
        content: @Composable (TransformOrigin) -> Unit,
    ) {
        val existing = entries.firstOrNull { it.id == id }
        if (existing != null) {
            existing.backdrop = backdrop
            existing.anchorInRoot = anchorInRoot
            existing.offset = offset
            existing.dismissOnClickOutside = dismissOnClickOutside
            existing.dismissOnBackPress = dismissOnBackPress
            existing.onDismiss = onDismiss
            existing.positioner = positioner
            existing.content = content
        } else {
            entries.add(
                LiquidGlassOverlayEntry(
                    id = id,
                    backdrop = backdrop,
                    anchorInRoot = anchorInRoot,
                    offset = offset,
                    dismissOnClickOutside = dismissOnClickOutside,
                    dismissOnBackPress = dismissOnBackPress,
                    onDismiss = onDismiss,
                    positioner = positioner,
                    content = content,
                ),
            )
        }
    }

    internal fun remove(id: Any) {
        entries.removeAll { it.id == id }
    }
}

val LocalLiquidGlassOverlay = compositionLocalOf<LiquidGlassOverlayController?> { null }

/**
 * Root in-window overlay layer hosted inside the Activity (and nested inside `FrostedModalSheet`
 * dialogs) so anchored Liquid Glass popovers (`Dashed`, `Change style`, `NoteSettings`,
 * `DropdownMenu`, `Overflow`) share the exact same hardware `ThreadedRenderer` as the backdrop,
 * enabling real-time 120fps Gaussian blur over PDFs and UI plus anchored spring scale-in physics.
 */
@Composable
fun LiquidGlassOverlayHost(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val controller = remember { LiquidGlassOverlayController() }
    var hostTopLeftInRoot by remember { mutableStateOf(Offset.Zero) }

    CompositionLocalProvider(LocalLiquidGlassOverlay provides controller) {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .onGloballyPositioned { hostTopLeftInRoot = it.positionInRoot() },
        ) {
            content()

            val containerSize = IntSize(constraints.maxWidth, constraints.maxHeight)
            val density = LocalDensity.current
            val tokens = LocalAppleTokens.current

            if (controller.entries.isNotEmpty()) {
                val top = controller.entries.last()
                if (top.dismissOnBackPress) {
                    BackHandler(enabled = true) { top.onDismiss() }
                }
            }

            controller.entries.forEachIndexed { idx, entry ->
                key(entry.id) {
                    var overlaySize by remember { mutableStateOf(IntSize.Zero) }
                    val anim = remember { Animatable(if (tokens.reduceMotion) 1f else 0f) }
                    LaunchedEffect(Unit) {
                        if (!tokens.reduceMotion) {
                            anim.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f),
                            )
                        }
                    }

                    val anchorInContainer = remember(entry.anchorInRoot, hostTopLeftInRoot) {
                        entry.anchorInRoot.translate(-hostTopLeftInRoot.x, -hostTopLeftInRoot.y)
                    }
                    val placedOffset = remember(
                        anchorInContainer,
                        entry.offset,
                        entry.positioner,
                        overlaySize,
                        containerSize,
                        density,
                    ) {
                        val posFn = entry.positioner
                        if (posFn != null) {
                            posFn(anchorInContainer, overlaySize, containerSize, density)
                        } else {
                            defaultAnchoredPosition(
                                anchor = anchorInContainer,
                                offset = entry.offset,
                                overlaySize = overlaySize,
                                containerSize = containerSize,
                                density = density,
                            )
                        }
                    }

                    val transformOrigin = remember(anchorInContainer, placedOffset, overlaySize) {
                        if (overlaySize.width <= 0 || overlaySize.height <= 0) {
                            TransformOrigin(0.5f, 0f)
                        } else {
                            val px = ((anchorInContainer.center.x - placedOffset.x) / overlaySize.width).coerceIn(0.08f, 0.92f)
                            val py = ((anchorInContainer.center.y - placedOffset.y) / overlaySize.height).coerceIn(0.0f, 1.0f)
                            TransformOrigin(px, py)
                        }
                    }

                    // Full-screen transparent tap catcher behind this overlay so tapping outside
                    // with finger or S-Pen immediately dismisses without losing pointer responsiveness.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(500f + idx * 2f)
                            .then(
                                if (entry.dismissOnClickOutside) {
                                    Modifier.pointerInput(entry.id) {
                                        detectTapGestures { entry.onDismiss() }
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        val p = anim.value
                        val scale = if (tokens.reduceMotion) 1f else lerp(0.88f, 1f, p)
                        val alpha = if (tokens.reduceMotion) 1f else (p * 1.35f).coerceIn(0f, 1f)
                        CompositionLocalProvider(LocalLiquidGlassBackdrop provides entry.backdrop) {
                            Box(
                                modifier = Modifier
                                    .offset { placedOffset }
                                    .onSizeChanged { overlaySize = it }
                                    .graphicsLayer {
                                        this.transformOrigin = transformOrigin
                                        scaleX = scale
                                        scaleY = scale
                                        this.alpha = alpha
                                    }
                                    // Absorb taps inside the popover so the backdrop scrim behind it doesn't dismiss it.
                                    .pointerInput(entry.id) {
                                        detectTapGestures { /* consumed inside popover */ }
                                    },
                            ) {
                                entry.content(transformOrigin)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun defaultAnchoredPosition(
    anchor: Rect,
    offset: DpOffset,
    overlaySize: IntSize,
    containerSize: IntSize,
    density: Density,
): IntOffset {
    val margin = with(density) { 10.dp.roundToPx() }
    val gap = with(density) { 6.dp.roundToPx() }
    val ox = with(density) { offset.x.roundToPx() }
    val oy = with(density) { offset.y.roundToPx() }

    val w = overlaySize.width
    val h = overlaySize.height
    val maxX = (containerSize.width - w - margin).coerceAtLeast(margin)
    val maxY = (containerSize.height - h - margin).coerceAtLeast(margin)

    // Prefer opening below anchor; flip cleanly above if insufficient space below.
    val belowY = anchor.bottom.roundToInt() + gap + oy
    val aboveY = anchor.top.roundToInt() - h - gap + oy
    val y = when {
        h <= 0 -> belowY.coerceIn(margin, maxY)
        belowY + h + margin <= containerSize.height -> belowY.coerceAtLeast(margin)
        aboveY >= margin -> aboveY
        else -> belowY.coerceIn(margin, maxY)
    }

    val rawX = anchor.left.roundToInt() + ox
    val x = rawX.coerceIn(margin, maxX)
    return IntOffset(x, y)
}

/**
 * Registers an anchored popover/menu into the enclosing [LiquidGlassOverlayHost] while mounted.
 * Automatically tracks anchor bounds in root coordinates and cleans up on disposal.
 */
@Composable
fun AnchoredLiquidGlassOverlay(
    anchorInRoot: Rect,
    onDismiss: () -> Unit,
    offset: DpOffset = DpOffset.Zero,
    dismissOnClickOutside: Boolean = true,
    dismissOnBackPress: Boolean = true,
    positioner: LiquidGlassPositioner? = null,
    content: @Composable (TransformOrigin) -> Unit,
) {
    val host = LocalLiquidGlassOverlay.current ?: return
    val backdrop = LocalLiquidGlassBackdrop.current
    val token = remember { Any() }

    host.upsert(
        id = token,
        backdrop = backdrop,
        anchorInRoot = anchorInRoot,
        offset = offset,
        dismissOnClickOutside = dismissOnClickOutside,
        dismissOnBackPress = dismissOnBackPress,
        onDismiss = onDismiss,
        positioner = positioner,
        content = content,
    )

    DisposableEffect(host, token) {
        onDispose { host.remove(token) }
    }
}
