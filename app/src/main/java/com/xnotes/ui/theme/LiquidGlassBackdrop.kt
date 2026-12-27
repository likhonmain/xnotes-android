package com.xnotes.ui.theme

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import java.util.concurrent.atomic.AtomicBoolean
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.ui.draw.drawWithCache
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Live 120fps optical Liquid Glass backdrop engine (Nectarlink AGSL convex lens refraction +
 * BrokenNote's acyclic RenderNode architecture).
 *
 * Architecture:
 * 1. **Structurally acyclic RenderNode graph (0 HWUI stack overflows):**
 *    - `LiquidGlassBackdropSourceBox` ALWAYS sets `LocalLiquidGlassBackdrop provides null` inside
 *      its children so no descendant can ever sample its own ancestor layer.
 *    - Every glass surface sets `LocalInsideLiquidGlassSurface provides true` so nested buttons
 *      and pills never double-sample.
 * 2. **Zero-lag live scroll tracking (no frozen ghosting!):**
 *    - `CanvasView.requestRender()` marks [frameVersion] BEFORE draw so `CanvasView.onDraw` records
 *      its hardware `RenderNode` first and all floating glass pills (`TabBar`, `Toolbar`,
 *      `FloatingPageIndicator`, `SidePanel`, popovers) refract the brand-new frame on the **exact
 *      same vsync**.
 *    - `interactionFrozen` pauses updates ONLY during active S-Pen wet ink (`DRAW`/`ERASE`), never
 *      during `PAN`, `PINCH`, or inertial fling.
 * 3. **Surface-sized AGSL optical lens (`RuntimeShader`, API 33+):**
 *    - Each visible glass pill caches ONE `GraphicsLayer` sized strictly to that pill's bounds in
 *      `drawWithCache` (zero per-frame allocations) running a C¹-continuous rounded-rect SDF
 *      convex lens refraction + subtle chromatic dispersion + directional specular bevel chained
 *      over crisp hardware frost blur.
 */
@Stable
class LiquidGlassBackdropState {
    /** Full-sharpness Compose backdrop source recorded by [LiquidGlassBackdropSourceBox]. */
    internal var composeSourceLayer: GraphicsLayer? = null

    /** True once [composeSourceLayer] holds a valid recorded frame. */
    internal var hasComposeSource: Boolean = false

    /** Optional Android hardware RenderNode recorded by `CanvasView.onDraw` (API 31+). */
    internal var canvasRenderNode: RenderNode? = null

    /** Optional sibling pane backdrop (split-screen secondary pane) so TabBar refracts both panes seamlessly. */
    internal var pairedBackdrop: LiquidGlassBackdropState? = null

    /** Top-left coordinate of the backdrop source in window/root pixels (read in draw phase only). */
    internal var sourcePosInRoot by mutableStateOf(Offset.Zero)

    /** Re-entrancy guard preventing any self-sampling during Compose source capture. */
    internal var isRecording: Boolean = false

    /** Re-entrancy guard preventing sampling while `CanvasView` is actively recording [canvasRenderNode]. */
    @Volatile
    internal var isRecordingCanvas: Boolean = false

    /**
     * When true (ONLY during active S-Pen wet-ink drawing/erasing), backdrop updates pause to keep
     * front-buffer stylus latency at 0ms. Stays false during pan, pinch, and fling for live 120Hz glass!
     */
    @Volatile
    var interactionFrozen: Boolean = false

    /**
     * When true (e.g., compact drawer slide), captures ONE crisp source snapshot on open and reuses
     * it across the entire 120fps slide animation while the drawer refracts every `translationX` pixel.
     */
    @Volatile
    var snapshotOnly: Boolean = false

    /** Number of active mounted glass surfaces subscribed to this backdrop. */
    internal var activeConsumerCount: Int = 0

    /**
     * Draw-phase invalidation counter bumped whenever the underlying backdrop advances.
     * Read ONLY inside `onDrawBehind` so scrolling never triggers Compose recomposition or relayout.
     */
    internal var frameVersion by mutableLongStateOf(0L)

    /**
     * Draw-phase invalidation counter bumped by [invalidateSnapshot] so
     * [LiquidGlassBackdropSourceBox] immediately refreshes on the next draw pass.
     */
    internal var snapshotRequestVersion by mutableLongStateOf(0L)

    @Volatile
    private var pendingFrameMarked: Boolean = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private val notifyPending = AtomicBoolean(false)
    private val notifyRunnable = Runnable {
        notifyPending.set(false)
        frameVersion++
    }

    val hasActiveConsumers: Boolean get() = activeConsumerCount > 0

    internal fun scheduleFrameNotify() {
        if (notifyPending.compareAndSet(false, true)) {
            mainHandler.post(notifyRunnable)
        }
    }

    /**
     * Called by `CanvasView.requestRender()` BEFORE the frame's draw pass starts so floating glass
     * pills invalidate on the exact same vsync as the scrolled canvas (0-frame lag).
     */
    fun markCanvasPendingFrame() {
        if (activeConsumerCount <= 0 || interactionFrozen) return
        pendingFrameMarked = true
        if (Looper.myLooper() === Looper.getMainLooper()) {
            frameVersion++
        } else {
            scheduleFrameNotify()
        }
    }

    /** Returns true if `CanvasView.onDraw` ran without a prior [markCanvasPendingFrame] call. */
    internal fun consumeNeedsPostNotify(): Boolean {
        if (pendingFrameMarked) {
            pendingFrameMarked = false
            return false
        }
        return true
    }

    fun registerCanvasNode(node: RenderNode?) {
        canvasRenderNode = node
        if (node != null) {
            scheduleFrameNotify()
        }
    }

    fun updateSourcePosition(posInRoot: Offset) {
        if (abs(sourcePosInRoot.x - posInRoot.x) > 0.5f || abs(sourcePosInRoot.y - posInRoot.y) > 0.5f) {
            sourcePosInRoot = posInRoot
        }
    }

    /** Clears snapshot flag so the next frame captures a fresh backdrop (e.g., drawer re-open). */
    fun invalidateSnapshot() {
        hasComposeSource = false
        snapshotRequestVersion++
        scheduleFrameNotify()
    }

    /** Fallback notification called via `postOnAnimation` when `CanvasView.onDraw` wasn't preceded by `requestRender()`. */
    fun notifyCanvasFrame(nowMs: Long = android.os.SystemClock.uptimeMillis(), force: Boolean = false) {
        if (!force && (activeConsumerCount <= 0 || interactionFrozen)) return
        frameVersion++
    }

    internal fun hasLiveSource(): Boolean {
        val node = canvasRenderNode
        if (node != null && !isRecordingCanvas && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && node.hasDisplayList()) {
            return true
        }
        return hasComposeSource && composeSourceLayer != null && !isRecording
    }
}

@Composable
fun rememberLiquidGlassBackdropState(): LiquidGlassBackdropState = remember { LiquidGlassBackdropState() }

/** Ambient or live content backdrop available to sibling floating Liquid Glass surfaces. */
val LocalLiquidGlassBackdrop = compositionLocalOf<LiquidGlassBackdropState?> { null }

/** True inside any already-refracted Liquid Glass surface so nested pills/buttons skip redundant shaders. */
val LocalInsideLiquidGlassSurface = staticCompositionLocalOf { false }

/**
 * Optional live root-coordinate provider supplied by animated overlay hosts (`LiquidGlassOverlayHost`)
 * so anchored popovers align pixel-for-pixel with the live backdrop even while scaling in.
 */
internal val LocalLiquidGlassPositionProvider = compositionLocalOf<(() -> Offset)?> { null }

/**
 * Optical Liquid Glass RenderEffect builder:
 * - API 33+: Nectarlink-inspired AGSL rounded-rect SDF convex lens refraction (C¹-continuous on both
 *   capsules and rounded rects) + subtle chromatic edge dispersion + directional top-left specular
 *   bevel highlight, chained over crisp hardware frost blur.
 * - API 31-32: Hardware Gaussian frost blur + subtle vibrancy saturation.
 */
private object LiquidGlassLens {
    // Signed distance to a rounded rectangle gives each pixel its distance from the rim and a
    // C¹-continuous outward normal on both curved corners and straight sides. Inside `band` along
    // the perimeter, the backdrop is sampled inward along `n * edge³ * bend` (never outside the
    // bounds!) so text & figures scrolling beneath visibly bend and magnify along the glass edge.
    // Flat interior pixels (`edge <= 0.001`) fast-exit with 1 texture fetch instead of 3.
    private const val AGSL = """
        uniform shader content;
        uniform float2 size;
        uniform float radius;
        uniform float band;
        uniform float bend;
        uniform float chromatic;
        uniform float specular;

        half4 main(float2 p) {
            float2 c = size * 0.5;
            float2 halfBox = max(c - radius, float2(0.0));
            float2 q = abs(p - c) - halfBox;
            float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
            float edge = clamp(1.0 + d / max(band, 1.0), 0.0, 1.0);
            if (edge <= 0.001) {
                return content.eval(p);
            }

            float2 outward;
            if (q.x > 0.0 && q.y > 0.0) {
                outward = sign(p - c) * q;
            } else if (q.x > q.y) {
                outward = float2(p.x >= c.x ? 1.0 : -1.0, 0.0);
            } else {
                outward = float2(0.0, p.y >= c.y ? 1.0 : -1.0);
            }
            float len = length(outward);
            float2 n = len > 0.0001 ? outward / len : float2(0.0, 0.0);

            float shape = edge * edge * (0.35 + 0.65 * edge);
            float2 disp = n * shape * bend;
            half4 col;
            if (chromatic > 0.001 && shape > 0.02) {
                half r = content.eval(p - disp * (1.0 - chromatic)).r;
                half4 gSample = content.eval(p - disp);
                half b = content.eval(p - disp * (1.0 + chromatic)).b;
                col = half4(r, gSample.g, b, gSample.a);
            } else {
                col = content.eval(p - disp);
            }
            float light = clamp(dot(n, normalize(float2(-0.55, -0.84))), 0.0, 1.0);
            float backLight = clamp(dot(n, normalize(float2(0.55, 0.84))), 0.0, 1.0);
            col.rgb += half3(pow(edge, 6.0) * (light * specular + backLight * specular * 0.30));
            return col;
        }
    """

    @RequiresApi(Build.VERSION_CODES.S)
    fun buildEffect(
        width: Float,
        height: Float,
        radiusPx: Float,
        bandPx: Float,
        bendPx: Float,
        frostPx: Float,
        chromatic: Float,
        specular: Float,
        saturation: Float,
    ): RenderEffect? {
        val blur = if (frostPx >= 0.5f) {
            AndroidRenderEffect.createBlurEffect(frostPx, frostPx, Shader.TileMode.CLAMP)
        } else {
            null
        }
        val base = if (blur != null && saturation > 1.01f && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val cm = ColorMatrix().apply { setSaturation(saturation.coerceIn(1.0f, 1.35f)) }
            val sat = AndroidRenderEffect.createColorFilterEffect(ColorMatrixColorFilter(cm))
            AndroidRenderEffect.createChainEffect(blur, sat)
        } else {
            blur
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && bendPx >= 0.4f && radiusPx >= 1f) {
            val shader = RuntimeShader(AGSL).apply {
                setFloatUniform("size", width, height)
                setFloatUniform("radius", radiusPx)
                setFloatUniform("band", bandPx.coerceAtLeast(1f))
                setFloatUniform("bend", bendPx)
                setFloatUniform("chromatic", chromatic.coerceIn(0f, 0.14f))
                setFloatUniform("specular", specular.coerceIn(0f, 0.45f))
            }
            val lens = AndroidRenderEffect.createRuntimeShaderEffect(shader, "content")
            val combined = if (base != null) AndroidRenderEffect.createChainEffect(lens, base) else lens
            return combined.asComposeRenderEffect()
        }
        return base?.asComposeRenderEffect()
    }
}

/**
 * Cycle-proof container for a Compose backdrop source (`BackstageMain` for compact drawer,
 * `ExplorerSection` file list for floating header & `+ Create` pill).
 *
 * ALWAYS sets `LocalLiquidGlassBackdrop provides null` inside [content] so no descendant can ever
 * sample its own ancestor layer. Records full-sharpness display lists directly into a hardware
 * `GraphicsLayer` with zero downsampling smear.
 */
@Composable
fun LiquidGlassBackdropSourceBox(
    state: LiquidGlassBackdropState,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    @Suppress("UNUSED_PARAMETER") blurRadius: Dp = 18.dp,
    @Suppress("UNUSED_PARAMETER") saturation: Float = 1.20f,
    content: @Composable BoxScope.() -> Unit,
) {
    val tokens = LocalAppleTokens.current
    val srcLayer = rememberGraphicsLayer()
    DisposableEffect(state, srcLayer) {
        state.composeSourceLayer = srcLayer
        onDispose {
            if (state.composeSourceLayer === srcLayer) {
                state.composeSourceLayer = null
                state.hasComposeSource = false
            }
        }
    }
    CompositionLocalProvider(LocalLiquidGlassBackdrop provides null) {
        Box(
            modifier = modifier
                .onGloballyPositioned { coords ->
                    state.updateSourcePosition(coords.positionInRoot())
                }
                .drawWithContent {
                    val snapReq = state.snapshotRequestVersion
                    val canRecord = snapReq >= 0L &&
                        enabled &&
                        tokens.liquidGlassEnabled &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        state.activeConsumerCount > 0 &&
                        !state.interactionFrozen &&
                        !state.isRecording &&
                        size.width >= 4f &&
                        size.height >= 4f

                    if (canRecord) {
                        val needRecord = !state.snapshotOnly || !state.hasComposeSource
                        if (needRecord) {
                            state.isRecording = true
                            try {
                                srcLayer.record {
                                    this@drawWithContent.drawContent()
                                }
                                state.hasComposeSource = true
                            } finally {
                                state.isRecording = false
                            }
                            drawLayer(srcLayer)
                            state.scheduleFrameNotify()
                        } else {
                            drawContent()
                        }
                    } else {
                        drawContent()
                    }
                },
            content = content,
        )
    }
}

/**
 * Attached to the `Box` hosting `AndroidView(editor.surfaces)` in `EditorPane` to track the live
 * root coordinates of `CanvasView`'s hardware `RenderNode` backdrop with zero full-screen blur FBO.
 */
fun Modifier.liquidGlassCanvasBackdropBaker(
    state: LiquidGlassBackdropState,
    @Suppress("UNUSED_PARAMETER") blurRadius: Dp = 18.dp,
    @Suppress("UNUSED_PARAMETER") saturation: Float = 1.20f,
): Modifier = composed {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@composed this
    this.onGloballyPositioned { coords ->
        state.updateSourcePosition(coords.positionInRoot())
    }
}

/** Draws [source]'s live RenderNode or Compose GraphicsLayer into the current pill-sized layer. */
private fun DrawScope.drawBackdropSourceIntoPill(source: LiquidGlassBackdropState, pillPosInRoot: Offset) {
    val srcPos = source.sourcePosInRoot
    val dx = srcPos.x - pillPosInRoot.x
    val dy = srcPos.y - pillPosInRoot.y
    val canvasNode = source.canvasRenderNode
    if (
        canvasNode != null &&
        !source.isRecordingCanvas &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
        canvasNode.hasDisplayList()
    ) {
        translate(left = dx, top = dy) {
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                if (native.isHardwareAccelerated && canvasNode.hasDisplayList()) {
                    native.drawRenderNode(canvasNode)
                }
            }
        }
        return
    }
    val composeLayer = source.composeSourceLayer
    if (composeLayer != null && source.hasComposeSource && !source.isRecording) {
        translate(left = dx, top = dy) {
            drawLayer(composeLayer)
        }
    }
}

/**
 * Live optical Liquid Glass backdrop consumer: caches ONE pill-sized `GraphicsLayer` inside
 * `drawWithCache` running the AGSL convex lens refraction + crisp optical frost `RenderEffect`.
 * Only `onDrawBehind` executes during 120fps scrolling (zero recomposition, zero shader rebuilds).
 */
internal fun Modifier.liquidGlassBackdropLayer(
    shape: Shape,
    @Suppress("UNUSED_PARAMETER") blurRadius: Dp,
    saturation: Float = 1.15f,
    strong: Boolean = false,
    fallbackBackdropColor: Color,
    explicitBackdrop: LiquidGlassBackdropState? = null,
    positionInRootProvider: (() -> Offset)? = null,
): Modifier = composed {
    val tokens = LocalAppleTokens.current
    if (!tokens.liquidGlassEnabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S || LocalInsideLiquidGlassSurface.current) {
        return@composed this
    }
    val state = explicitBackdrop ?: LocalLiquidGlassBackdrop.current ?: return@composed this
    val hostPosProvider = LocalLiquidGlassPositionProvider.current
    val resolvedProvider = positionInRootProvider ?: hostPosProvider
    val measuredPos = remember { mutableStateOf(Offset.Zero) }

    DisposableEffect(state) {
        val wasEmpty = state.activeConsumerCount == 0
        state.activeConsumerCount++
        if (wasEmpty || !state.hasLiveSource()) {
            state.invalidateSnapshot()
        }
        onDispose {
            state.activeConsumerCount = (state.activeConsumerCount - 1).coerceAtLeast(0)
        }
    }

    val refractionPref = tokens.liquidGlassRefraction
    val frostPref = tokens.liquidGlassFrost
    val isDark = tokens.isDark

    // Ensure static previews and already-open surfaces redraw immediately when sliders move.
    LaunchedEffect(state, refractionPref, frostPref, isDark, strong) {
        state.scheduleFrameNotify()
    }

    this
        .then(
            if (resolvedProvider == null) {
                Modifier.onGloballyPositioned { coords ->
                    val p = coords.positionInRoot()
                    val prev = measuredPos.value
                    if (abs(p.x - prev.x) > 0.5f || abs(p.y - prev.y) > 0.5f) {
                        measuredPos.value = p
                    }
                }
            } else {
                Modifier
            },
        )
        .drawWithCache {
            val w = size.width
            val h = size.height
            val path = Path()
            val radiusPx: Float = when (val outline = shape.createOutline(size, layoutDirection, this)) {
                is Outline.Rectangle -> {
                    path.addRect(outline.rect)
                    0f
                }
                is Outline.Rounded -> {
                    path.addRoundRect(outline.roundRect)
                    val rr = outline.roundRect
                    maxOf(
                        rr.topLeftCornerRadius.x,
                        rr.topRightCornerRadius.x,
                        rr.bottomLeftCornerRadius.x,
                        rr.bottomRightCornerRadius.x,
                    ).coerceAtMost(size.minDimension / 2f)
                }
                is Outline.Generic -> {
                    path.addPath(outline.path)
                    0f
                }
            }
            val glassLayer = if (w >= 4f && h >= 4f && w <= 4096f && h <= 4096f) {
                // Wide, unmistakably responsive optical lens & frost calibration driven live by Settings:
                // - refraction 0% = pure flat frosted glass (0dp bend, 0 chromatic, 0 bevel)
                // - refraction 65% (default) = Nectarlink convex lens (~13dp bend, subtle dispersion)
                // - refraction 100% = bold thick-crystal optical lens (~20dp bend, vivid edge lensing)
                // - frost 0% = pure crystal-clear water-like glass (0dp blur)
                // - frost 35% (default) = crisp frosted optical glass (~5.7dp blur)
                // - frost 100% = lush heavy Apple frosted glass (~20dp blur)
                val bendDp = lerp(0f, 20.0f, refractionPref) * (if (strong) 0.78f else 1.0f)
                val frostCurve = frostPref * frostPref * 0.45f + frostPref * 0.55f
                val frostDp = if (frostPref <= 0.005f) {
                    0f
                } else {
                    lerp(1.0f, 20.0f, frostCurve) * (if (strong) 1.25f else 1.0f)
                }
                val bandFactor = lerp(0.75f, 1.05f, refractionPref)
                val bandPx = (radiusPx * bandFactor)
                    .coerceAtLeast(14.dp.toPx())
                    .coerceAtMost(size.minDimension * 0.49f)
                val effect = LiquidGlassLens.buildEffect(
                    width = w,
                    height = h,
                    radiusPx = radiusPx,
                    bandPx = bandPx,
                    bendPx = bendDp.dp.toPx(),
                    frostPx = frostDp.dp.toPx(),
                    chromatic = 0.12f * refractionPref,
                    specular = (if (isDark) 0.28f else 0.34f) * refractionPref,
                    saturation = saturation,
                )
                obtainGraphicsLayer().also { it.renderEffect = effect }
            } else {
                null
            }

            onDrawBehind {
                // Draw-phase-only snapshot reads so 120fps scrolling never triggers recomposition.
                val ver = state.frameVersion
                val activePaired = state.pairedBackdrop?.takeIf { it !== state && it.hasLiveSource() }
                val pairedVer = activePaired?.frameVersion ?: 0L
                val canDrawPrimary = state.hasLiveSource()
                if (glassLayer != null && (canDrawPrimary || activePaired != null) && ver >= 0L && pairedVer >= 0L) {
                    val myPos = resolvedProvider?.invoke() ?: measuredPos.value
                    glassLayer.record {
                        drawRect(fallbackBackdropColor)
                        if (canDrawPrimary) drawBackdropSourceIntoPill(state, myPos)
                        if (activePaired != null) drawBackdropSourceIntoPill(activePaired, myPos)
                    }
                    clipPath(path) {
                        drawLayer(glassLayer)
                    }
                }
            }
        }
}

// ============================================================================
// MODAL BACKDROP BLUR HOST (Smooth 0 -> 18dp GPU Root Blur for Modal Sheets)
// ============================================================================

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
            val prev = fractions[token]
            val quantized = (clamped * 50f).roundToInt() / 50f
            if (prev == null || abs(prev - quantized) >= 0.015f) {
                fractions[token] = quantized
            }
        }
    }

    fun clear(token: Any) {
        fractions.remove(token)
    }
}

val LocalModalBackdropBlur = staticCompositionLocalOf<ModalBackdropBlurController?> { null }

@Composable
fun ModalBackdropBlurHost(
    modifier: Modifier = Modifier,
    maxBlurRadius: Dp = 18.dp,
    content: @Composable () -> Unit,
) {
    val tokens = LocalAppleTokens.current
    val controller = remember { ModalBackdropBlurController() }
    val blurFrac = controller.maxFraction
    val blurMod = if (tokens.liquidGlassEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurFrac > 0.01f) {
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
                .onGloballyPositioned { coords ->
                    val p = coords.positionInRoot()
                    if (abs(p.x - hostTopLeftInRoot.x) > 0.5f || abs(p.y - hostTopLeftInRoot.y) > 0.5f) {
                        hostTopLeftInRoot = p
                    }
                },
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
                                animationSpec = spring(dampingRatio = 0.84f, stiffness = 430f),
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
                        val settledOverlayPos = Offset(
                            hostTopLeftInRoot.x + placedOffset.x.toFloat(),
                            hostTopLeftInRoot.y + placedOffset.y.toFloat(),
                        )
                        val latestOverlayPos = androidx.compose.runtime.rememberUpdatedState(settledOverlayPos)
                        CompositionLocalProvider(
                            LocalLiquidGlassBackdrop provides entry.backdrop,
                            LocalInsideLiquidGlassSurface provides false,
                            LocalLiquidGlassPositionProvider provides { latestOverlayPos.value },
                        ) {
                            Box(
                                modifier = Modifier
                                    .offset { placedOffset }
                                    .onSizeChanged { overlaySize = it }
                                    .graphicsLayer {
                                        if (overlaySize.width <= 0 || overlaySize.height <= 0) {
                                            alpha = 0f
                                            return@graphicsLayer
                                        }
                                        val p = anim.value
                                        val s = if (tokens.reduceMotion) 1f else lerp(0.90f, 1f, p)
                                        this.transformOrigin = transformOrigin
                                        scaleX = s
                                        scaleY = s
                                        alpha = if (tokens.reduceMotion) 1f else (p * 1.4f).coerceIn(0f, 1f)
                                    }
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
