package com.xnotes.ui.theme

import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.xnotes.ui.icons.XnotesIcons
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Unified Apple iPadOS spring motion specs (settling in 220-320ms, strictly GPU-composited).
 */
object AppleMotion {
    fun <T> snappy(): SpringSpec<T> = spring(dampingRatio = 0.84f, stiffness = 430f)
    fun <T> fluid(): SpringSpec<T> = spring(dampingRatio = 0.86f, stiffness = 390f)
    fun <T> pillMorph(): SpringSpec<T> = spring(dampingRatio = 0.84f, stiffness = 415f)
    fun <T> press(): SpringSpec<T> = spring(dampingRatio = 0.78f, stiffness = 500f)
    fun <T> modal(): SpringSpec<T> = spring(dampingRatio = 0.84f, stiffness = 400f)
}

/**
 * BrokenNote Authentic Apple iPadOS Liquid Glass Design System.
 *
 * - True translucent glass washes (rgba(255,255,255, 0.62-0.74) Light / rgba(28,30,36, 0.58-0.70) Dark)
 *   layered over real hardware GPU Gaussian backdrop blur + 1.20x color saturation refraction.
 * - Crisp 1px top-left-to-bottom-right diagonal specular rim and diffused multi-layer ambient shadow.
 * - WCAG AA >= 4.5:1 foreground contrast across Light, Dark, and OLED modes.
 */
@Stable
data class AppleGlassTokens(
    val isDark: Boolean,
    val isOled: Boolean,
    // Layer 1 — Ambient & Content Surfaces
    val canvasBg: Color,
    val cardBg: Color,
    val cardRaised: Color,
    val wellBg: Color,
    val sidebarBg: Color,
    val separator: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    // WCAG-verified Accents (>= 4.5:1)
    val accent: Color,
    val accentFill: Color,
    val accentFillTop: Color,
    val accentFillBot: Color,
    val accentFillInk: Color,
    val accentText: Color,
    val accentSoft: Color,
    // Controls
    val switchOn: Color,
    val switchOff: Color,
    val segTrack: Color,
    val segThumb: Color,
    // Semantic
    val green: Color,
    val greenText: Color,
    val red: Color,
    val amber: Color,
    val teal: Color,
    val indigo: Color,
    val coral: Color,
    // Layer 2 — Authentic Translucent Liquid Glass Surfaces
    val glassWashTop: Color,
    val glassWashMid: Color,
    val glassWashBot: Color,
    val glassStrongTop: Color,
    val glassStrongBot: Color,
    val glassSheenTop: Color,
    val glassSpecularTop: Color,
    val glassSpecularBot: Color,
    val glassOuterRing: Color,
    val glassInnerTile: Color,
    val glassInnerRim: Color,
    val glassHoverFill: Color,
    val glassHoverRim: Color,
    val ambientFallback: Color,
    val sheetScrimDim: Float,
    val grabberColor: Color,
    // Accessibility & Liquid Glass controls
    val reduceMotion: Boolean = false,
    val liquidGlassEnabled: Boolean = true,
    val liquidGlassRefraction: Float = com.xnotes.settings.Preferences.DEFAULT_GLASS_REFRACTION,
    val liquidGlassFrost: Float = com.xnotes.settings.Preferences.DEFAULT_GLASS_FROST,
) {
    val isLight: Boolean get() = !isDark

    companion object {
        fun from(
            palette: Palette,
            reduceMotion: Boolean = false,
            liquidGlassEnabled: Boolean = true,
            liquidGlassRefraction: Float = com.xnotes.settings.Preferences.DEFAULT_GLASS_REFRACTION,
            liquidGlassFrost: Float = com.xnotes.settings.Preferences.DEFAULT_GLASS_FROST,
        ): AppleGlassTokens {
            val refraction = liquidGlassRefraction.coerceIn(0f, 1f)
            val frost = liquidGlassFrost.coerceIn(0f, 1f)
            // Wide, clearly visible glass wash range: crystal-clear lens at 0% frost,
            // balanced luminous optical glass at 35% default, creamy Apple frosted glass at 100%.
            val lightWashAlpha = lerp(0.18f, 0.72f, frost)
            val lightStrongAlpha = lerp(0.46f, 0.86f, frost)
            val darkWashAlpha = lerp(0.24f, 0.76f, frost)
            val darkStrongAlpha = lerp(0.52f, 0.88f, frost)
            val dark = palette.isDark
            val oled = dark && palette.bg.r <= 6 && palette.bg.g <= 6 && palette.bg.b <= 6
            val rawAccent = palette.accent.toComposeColor()
            val isDefaultCobalt = (!dark && rawAccent.blue > 0.70f && rawAccent.red < 0.28f) ||
                (dark && rawAccent.blue > 0.70f && rawAccent.red < 0.45f)
            val accentFill = when {
                isDefaultCobalt -> if (dark) Color(0xFF0A84FF) else Color(0xFF2563EB)
                else -> rawAccent
            }
            val accentFillTop = when {
                isDefaultCobalt -> if (dark) Color(0xFF3B9CFF) else Color(0xFF3B8BFF)
                else -> Color(
                    red = (rawAccent.red * 1.14f).coerceAtMost(1f),
                    green = (rawAccent.green * 1.14f).coerceAtMost(1f),
                    blue = (rawAccent.blue * 1.14f).coerceAtMost(1f),
                    alpha = 1f,
                )
            }
            val accentFillBot = when {
                isDefaultCobalt -> if (dark) Color(0xFF006AE6) else Color(0xFF1D5CE0)
                else -> Color(
                    red = (rawAccent.red * 0.86f).coerceIn(0f, 1f),
                    green = (rawAccent.green * 0.86f).coerceIn(0f, 1f),
                    blue = (rawAccent.blue * 0.86f).coerceIn(0f, 1f),
                    alpha = 1f,
                )
            }
            val accentFillInk = if (accentFill.luminance() > 0.50f) Color(0xFF0A0F1A) else Color.White
            val accentText = when {
                isDefaultCobalt -> if (dark) Color(0xFF60B0FF) else Color(0xFF005EC4)
                else -> rawAccent
            }
            val accentSoft = rawAccent.copy(alpha = if (dark) 0.22f else 0.13f)

            return if (!dark) {
                AppleGlassTokens(
                    isDark = false,
                    isOled = false,
                    canvasBg = Color(0xFFF3F6FB),
                    cardBg = Color(0xB8FFFFFF), // 72% translucent frosted white card over pearl ambient mesh
                    cardRaised = Color(0x96FFFFFF),
                    wellBg = Color(0x78E8EEF7),
                    sidebarBg = Color(0xB5FFFFFF),
                    separator = Color(0x1E0F172A),
                    textPrimary = Color(0xFF0F172A),
                    textSecondary = Color(0xB3334155),
                    textMuted = Color(0xFF64748B),
                    accent = if (isDefaultCobalt) Color(0xFF007AFF) else rawAccent,
                    accentFill = accentFill,
                    accentFillTop = accentFillTop,
                    accentFillBot = accentFillBot,
                    accentFillInk = accentFillInk,
                    accentText = accentText,
                    accentSoft = accentSoft,
                    switchOn = Color(0xFF34C759),
                    switchOff = Color(0x30767680),
                    segTrack = Color(0x160F172A),
                    segThumb = Color(0xEBFFFFFF),
                    green = Color(0xFF22A847),
                    greenText = Color(0xFF1A7431),
                    red = Color(0xFFE53935),
                    amber = Color(0xFFD97706),
                    teal = Color(0xFF008E9B),
                    indigo = Color(0xFF5856D6),
                    coral = Color(0xFFF9572A),
                    // Authentic optical Liquid Glass fills (crystal-clear at low frost, creamy frosted at high frost;
                    // crisp 100% opaque solid surface with zero bleed-through when Liquid Glass is OFF).
                    glassWashTop = if (liquidGlassEnabled) Color.White.copy(alpha = (lightWashAlpha + 0.05f).coerceAtMost(0.78f)) else Color(0xFFFFFFFF),
                    glassWashMid = if (liquidGlassEnabled) Color(0xFFF7FAFF).copy(alpha = lightWashAlpha) else Color(0xFFF8FAFE),
                    glassWashBot = if (liquidGlassEnabled) Color(0xFFF2F6FF).copy(alpha = (lightWashAlpha + 0.03f).coerceAtMost(0.75f)) else Color(0xFFF3F6FC),
                    glassStrongTop = if (liquidGlassEnabled) Color.White.copy(alpha = (lightStrongAlpha + 0.04f).coerceAtMost(0.90f)) else Color(0xFFFFFFFF),
                    glassStrongBot = if (liquidGlassEnabled) Color(0xFFF6FAFF).copy(alpha = lightStrongAlpha) else Color(0xFFF6F8FC),
                    glassSheenTop = if (liquidGlassEnabled) Color.White.copy(alpha = lerp(0.20f, 0.42f, refraction)) else Color(0x00FFFFFF),
                    glassSpecularTop = if (liquidGlassEnabled) Color.White.copy(alpha = lerp(0.55f, 0.94f, refraction)) else Color(0x260F172A),
                    glassSpecularBot = if (liquidGlassEnabled) Color.White.copy(alpha = lerp(0.24f, 0.48f, refraction)) else Color(0x1C0F172A),
                    glassOuterRing = Color(0x1A0F172A),
                    glassInnerTile = Color(0x9CFFFFFF),
                    glassInnerRim = Color(0xC4FFFFFF),
                    glassHoverFill = Color(0x78FFFFFF),
                    glassHoverRim = Color(0xBDFFFFFF),
                    ambientFallback = Color(0xFFF3F6FB),
                    sheetScrimDim = 0.16f,
                    grabberColor = Color(0x40334155),
                    reduceMotion = reduceMotion,
                    liquidGlassEnabled = liquidGlassEnabled,
                    liquidGlassRefraction = refraction,
                    liquidGlassFrost = frost,
                )
            } else {
                AppleGlassTokens(
                    isDark = true,
                    isOled = oled,
                    canvasBg = if (oled) Color(0xFF000000) else Color(0xFF0C0E14),
                    cardBg = if (oled) Color(0xB5161820) else Color(0xB21C1E26),
                    cardRaised = Color(0xA6262934),
                    wellBg = Color(0x8814161D),
                    sidebarBg = Color(0xAD1A1C24),
                    separator = Color(0x22FFFFFF),
                    textPrimary = Color(0xFFF8FAFC),
                    textSecondary = Color(0xB5CBD5E1),
                    textMuted = Color(0xFF94A3B8),
                    accent = if (isDefaultCobalt) Color(0xFF0A84FF) else rawAccent,
                    accentFill = accentFill,
                    accentFillTop = accentFillTop,
                    accentFillBot = accentFillBot,
                    accentFillInk = accentFillInk,
                    accentText = accentText,
                    accentSoft = accentSoft,
                    switchOn = Color(0xFF30D158),
                    switchOff = Color(0x42767680),
                    segTrack = Color(0x34FFFFFF),
                    segThumb = Color(0xCC363A48),
                    green = Color(0xFF30D158),
                    greenText = Color(0xFF34D369),
                    red = Color(0xFFFF453A),
                    amber = Color(0xFFFF9F0A),
                    teal = Color(0xFF32ADE6),
                    indigo = Color(0xFF5E5CE6),
                    coral = Color(0xFFFF6B42),
                    // Smoked translucent optical Liquid Glass fills (translucent when ON; crisp 100% solid dark surface when OFF).
                    glassWashTop = if (liquidGlassEnabled) Color(0xFF202430).copy(alpha = (darkWashAlpha + 0.06f).coerceAtMost(0.82f)) else Color(0xFF1D202A),
                    glassWashMid = if (liquidGlassEnabled) Color(0xFF181B24).copy(alpha = darkWashAlpha) else Color(0xFF181B24),
                    glassWashBot = if (liquidGlassEnabled) Color(0xFF141720).copy(alpha = (darkWashAlpha + 0.04f).coerceAtMost(0.80f)) else Color(0xFF141720),
                    glassStrongTop = if (liquidGlassEnabled) Color(0xFF222633).copy(alpha = (darkStrongAlpha + 0.04f).coerceAtMost(0.92f)) else Color(0xFF202430),
                    glassStrongBot = if (liquidGlassEnabled) Color(0xFF191C26).copy(alpha = darkStrongAlpha) else Color(0xFF181B24),
                    glassSheenTop = if (liquidGlassEnabled) Color.White.copy(alpha = lerp(0.10f, 0.24f, refraction)) else Color(0x00FFFFFF),
                    glassSpecularTop = if (liquidGlassEnabled) Color.White.copy(alpha = lerp(0.28f, 0.56f, refraction)) else Color(0x22FFFFFF),
                    glassSpecularBot = if (liquidGlassEnabled) Color.White.copy(alpha = lerp(0.12f, 0.30f, refraction)) else Color(0x14FFFFFF),
                    glassOuterRing = Color(0x22FFFFFF),
                    glassInnerTile = Color(0x78282C38),
                    glassInnerRim = Color(0x32FFFFFF),
                    glassHoverFill = Color(0x28FFFFFF),
                    glassHoverRim = Color(0x48FFFFFF),
                    ambientFallback = if (oled) Color(0xFF000000) else Color(0xFF0E1118),
                    sheetScrimDim = 0.34f,
                    grabberColor = Color(0x54EBEBF5),
                    reduceMotion = reduceMotion,
                    liquidGlassEnabled = liquidGlassEnabled,
                    liquidGlassRefraction = refraction,
                    liquidGlassFrost = frost,
                )
            }
        }
    }
}

val LocalAppleTokens = staticCompositionLocalOf { AppleGlassTokens.from(Palette.DEFAULT) }

/** Respects Android system Remove Animations / Animator Duration Scale = 0 accessibility setting. */
@Composable
fun rememberReduceMotion(): Boolean {
    val ctx = LocalContext.current
    return remember(ctx) {
        runCatching {
            Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}

/** Canonical pastel tint palettes for Frosted Pastel Bento action tiles (verified >= 4.5:1). */
enum class PastelBentoTone { SKY, INDIGO, MINT, CORAL, TEAL, AMBER }

/** Vibrant vertical jewel gradients for Apple Settings & Bento squircle icon badges. */
object AppleSquircleGradients {
    val Blue = listOf(Color(0xFF2892FF), Color(0xFF006AE6))
    val Coral = listOf(Color(0xFFFF6D3F), Color(0xFFE8481C))
    val Indigo = listOf(Color(0xFF7065EE), Color(0xFF5148CF))
    val Green = listOf(Color(0xFF2FC356), Color(0xFF1E9B3F))
    val Teal = listOf(Color(0xFF12A7B5), Color(0xFF007F8C))
    val Amber = listOf(Color(0xFFF59E0B), Color(0xFFD97706))
    val Red = listOf(Color(0xFFF04842), Color(0xFFD32924))
    val Slate = listOf(Color(0xFF636366), Color(0xFF48484A))
}

// ============================================================================
// AIRY AMBIENT BACKGROUND MESH (Screens 01-04 cool pearl / midnight atmosphere)
// ============================================================================

/**
 * Airy cool pearl / pale ice-blue atmospheric background for Backstage Light mode (Screens 01-04)
 * and deep midnight obsidian (or pure black OLED) for Dark modes, giving floating Liquid Glass
 * surfaces subtle luminous tones to refract. All gradient Brushes are cached in `drawWithCache`
 * so zero allocations happen during 120fps scrolling or animations.
 */
fun Modifier.appleAmbientBackground(): Modifier = composed {
    val t = LocalAppleTokens.current
    this.drawWithCache {
        if (!t.isDark) {
            val baseBrush = Brush.linearGradient(
                colors = listOf(Color(0xFFF0F4FC), Color(0xFFF6F8FC), Color(0xFFEEF3FA)),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            )
            val c1 = Offset(size.width * 0.14f, size.height * 0.16f)
            val r1 = (size.maxDimension * 0.56f).coerceAtLeast(1f)
            val bloom1 = Brush.radialGradient(listOf(Color(0x389EC5FF), Color(0x009EC5FF)), center = c1, radius = r1)
            val c2 = Offset(size.width * 0.88f, size.height * 0.84f)
            val r2 = (size.maxDimension * 0.52f).coerceAtLeast(1f)
            val bloom2 = Brush.radialGradient(listOf(Color(0x2CC4B5FD), Color(0x00C4B5FD)), center = c2, radius = r2)
            val c3 = Offset(size.width * 0.82f, size.height * 0.12f)
            val r3 = (size.maxDimension * 0.42f).coerceAtLeast(1f)
            val bloom3 = Brush.radialGradient(listOf(Color(0x22BAE6FD), Color(0x00BAE6FD)), center = c3, radius = r3)
            onDrawBehind {
                drawRect(brush = baseBrush)
                drawCircle(brush = bloom1, radius = r1, center = c1)
                drawCircle(brush = bloom2, radius = r2, center = c2)
                drawCircle(brush = bloom3, radius = r3, center = c3)
            }
        } else if (t.isOled) {
            onDrawBehind { drawRect(Color.Black) }
        } else {
            val baseBrush = Brush.linearGradient(
                colors = listOf(Color(0xFF0A0D14), Color(0xFF0E121B), Color(0xFF0B0E16)),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            )
            val c1 = Offset(size.width * 0.16f, size.height * 0.18f)
            val r1 = (size.maxDimension * 0.50f).coerceAtLeast(1f)
            val bloom1 = Brush.radialGradient(listOf(Color(0x222563EB), Color(0x002563EB)), center = c1, radius = r1)
            val c2 = Offset(size.width * 0.86f, size.height * 0.82f)
            val r2 = (size.maxDimension * 0.46f).coerceAtLeast(1f)
            val bloom2 = Brush.radialGradient(listOf(Color(0x1A6366F1), Color(0x006366F1)), center = c2, radius = r2)
            onDrawBehind {
                drawRect(brush = baseBrush)
                drawCircle(brush = bloom1, radius = r1, center = c1)
                drawCircle(brush = bloom2, radius = r2, center = c2)
            }
        }
    }
}

// ============================================================================
// STYLUS / MOUSE PROXIMITY HOVER + SPRING PRESS MICRO-INTERACTIONS
// ============================================================================

/**
 * Zero-overhead S-Pen / stylus & pointer proximity hover feedback implemented as a direct
 * [ModifierNodeElement] (`PointerInputModifierNode` + `DrawModifierNode`):
 * - Spawns ZERO coroutines, ZERO `remember` slots, and ZERO `animateFloatAsState` nodes when idle.
 * - Immediately paints a luminous frosted hover halo under stylus/mouse proximity and invalidates
 *   only the hovered node on Enter/Exit.
 */
fun Modifier.stylusHoverGlass(
    shape: Shape = CircleShape,
    enabled: Boolean = true,
): Modifier = if (!enabled) this else composed {
    val t = LocalAppleTokens.current
    this.then(StylusHoverGlassElement(shape = shape, fill = t.glassHoverFill, rim = t.glassHoverRim))
}

private data class StylusHoverGlassElement(
    val shape: Shape,
    val fill: Color,
    val rim: Color,
) : ModifierNodeElement<StylusHoverGlassNode>() {
    override fun create() = StylusHoverGlassNode(shape, fill, rim)
    override fun update(node: StylusHoverGlassNode) {
        node.shape = shape
        node.fill = fill
        node.rim = rim
        if (node.hovered) node.invalidateDraw()
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "stylusHoverGlass"
    }
}

private class StylusHoverGlassNode(
    var shape: Shape,
    var fill: Color,
    var rim: Color,
) : Modifier.Node(), PointerInputModifierNode, DrawModifierNode {
    var hovered: Boolean = false

    override fun onPointerEvent(
        pointerEvent: androidx.compose.ui.input.pointer.PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (pass != PointerEventPass.Initial) return
        val next = when (pointerEvent.type) {
            PointerEventType.Enter, PointerEventType.Move -> {
                val isHoverPointer = pointerEvent.changes.any {
                    it.type == PointerType.Stylus || it.type == PointerType.Eraser || it.type == PointerType.Mouse
                }
                if (isHoverPointer) true else hovered
            }
            PointerEventType.Exit, PointerEventType.Press -> false
            else -> hovered
        }
        if (next != hovered) {
            hovered = next
            invalidateDraw()
        }
    }

    override fun onCancelPointerInput() {
        if (hovered) {
            hovered = false
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        if (hovered) {
            when (val outline = shape.createOutline(size, layoutDirection, this)) {
                is androidx.compose.ui.graphics.Outline.Rectangle -> {
                    drawRect(fill)
                    drawRect(rim, style = Stroke(1.dp.toPx()))
                }
                is androidx.compose.ui.graphics.Outline.Rounded -> {
                    val cr = outline.roundRect.topLeftCornerRadius
                    drawRoundRect(fill, cornerRadius = cr)
                    drawRoundRect(rim, cornerRadius = cr, style = Stroke(1.dp.toPx()))
                }
                is androidx.compose.ui.graphics.Outline.Generic -> {
                    drawPath(outline.path, fill)
                    drawPath(outline.path, rim, style = Stroke(1.dp.toPx()))
                }
            }
        }
        drawContent()
    }
}

/** Tactile Apple spring press bounce in the draw/graphics phase (0.96f scale, zero relayout jank). */
fun Modifier.applePressClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    haptic: Boolean = false,
    role: Role? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val tokens = LocalAppleTokens.current
    val haptics = LocalHapticFeedback.current
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (pressed && enabled && !tokens.reduceMotion) pressedScale else 1f,
        animationSpec = AppleMotion.press(),
        label = "ApplePressScale",
    )
    val pressTint = if (tokens.isDark) Color(0x16FFFFFF) else Color(0x22FFFFFF)
    this
        .graphicsLayer {
            val s = scale.value
            scaleX = s
            scaleY = s
        }
        .drawWithContent {
            drawContent()
            if (pressed && enabled) {
                drawRect(pressTint)
            }
        }
        .clickable(
            interactionSource = src,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = {
                if (haptic) runCatching { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                onClick()
            },
        )
}

// ============================================================================
// CORE LIQUID GLASS SURFACE & REUSABLE COMPONENTS
// ============================================================================

/**
 * Authentic optical Liquid Glass surface (Nectarlink AGSL lens + Apple iPadOS specular rim):
 * 1. Live hardware GPU optical convex lens refraction + crisp frost blur (API 33+ AGSL, API 31-32 blur).
 * 2. Luminous translucent glass wash calibrated for WCAG readability over dense PDFs & diagrams.
 * 3. Crisp 3-stop diagonal specular rim catching light from top-left and wrapping softly to bottom-right.
 * 4. Soft diffused ambient shadow, gracefully falling back to clean solid surfaces when Liquid Glass is OFF.
 */
fun Modifier.liquidGlassSurface(
    shape: Shape,
    elevation: Dp = 12.dp,
    strong: Boolean = false,
    blurRadius: Dp = if (strong) 20.dp else 16.dp,
    saturation: Float = 1.15f,
    explicitBackdrop: LiquidGlassBackdropState? = null,
    positionInRootProvider: (() -> Offset)? = null,
): Modifier = composed {
    val t = LocalAppleTokens.current
    val wash = remember(t, strong) {
        if (strong) {
            Brush.verticalGradient(listOf(t.glassStrongTop, t.glassStrongBot))
        } else {
            Brush.verticalGradient(listOf(t.glassWashTop, t.glassWashMid, t.glassWashBot))
        }
    }
    val sheenBrush = remember(t.glassSheenTop) {
        Brush.verticalGradient(0f to t.glassSheenTop, 0.36f to Color.Transparent)
    }
    // Nectarlink-inspired 3-stop directional specular rim: bright top-left highlight, subtle mid, catch-light bottom-right.
    val specRim = remember(t.glassSpecularTop, t.glassSpecularBot, t.isDark, t.liquidGlassEnabled) {
        if (t.liquidGlassEnabled) {
            val midAlpha = if (t.isDark) 0.12f else 0.22f
            Brush.linearGradient(
                0f to t.glassSpecularTop,
                0.45f to Color.White.copy(alpha = midAlpha),
                1f to t.glassSpecularBot,
                start = Offset.Zero,
                end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
            )
        } else {
            Brush.linearGradient(
                colors = listOf(t.glassSpecularTop, t.glassSpecularBot),
                start = Offset.Zero,
                end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
            )
        }
    }
    val shadowSpot = if (t.isDark) Color(0x66000000) else Color(0x1A0F172A)
    val shadowAmbient = if (t.isDark) Color(0x42000000) else Color(0x100F172A)
    this
        .shadow(elevation = elevation, shape = shape, ambientColor = shadowAmbient, spotColor = shadowSpot)
        .then(
            if (t.liquidGlassEnabled) {
                Modifier.liquidGlassBackdropLayer(
                    shape = shape,
                    blurRadius = blurRadius,
                    saturation = saturation,
                    strong = strong,
                    fallbackBackdropColor = t.ambientFallback,
                    explicitBackdrop = explicitBackdrop,
                    positionInRootProvider = positionInRootProvider,
                )
            } else {
                Modifier
            },
        )
        .clip(shape)
        .background(wash)
        .drawWithContent {
            drawContent()
            drawRect(brush = sheenBrush)
        }
        .border(1.dp, specRim, shape)
        .border(0.5.dp, t.glassOuterRing, shape)
}

@Composable
fun LiquidGlassBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    elevation: Dp = 12.dp,
    strong: Boolean = false,
    blurRadius: Dp = if (strong) 20.dp else 16.dp,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.liquidGlassSurface(
            shape = shape,
            elevation = elevation,
            strong = strong,
            blurRadius = blurRadius,
        ),
        contentAlignment = contentAlignment,
    ) {
        CompositionLocalProvider(LocalInsideLiquidGlassSurface provides true) {
            content()
        }
    }
}

/** Floating secondary Liquid Glass pill (`Reset to defaults`, `Import settings...`, filter pills). */
@Composable
fun LiquidGlassPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    height: Dp = 38.dp,
) {
    val t = LocalAppleTokens.current
    val shape = CircleShape
    val fg = when {
        !enabled -> t.textMuted
        selected -> t.accentText
        else -> t.textPrimary
    }
    Row(
        modifier = modifier
            .heightIn(min = height)
            .liquidGlassSurface(shape = shape, elevation = 8.dp, strong = false, blurRadius = 15.dp)
            .then(if (selected) Modifier.background(t.accentSoft) else Modifier)
            .then(if (selected) Modifier.border(1.dp, t.accent.copy(alpha = 0.45f), shape) else Modifier)
            .stylusHoverGlass(shape = shape, enabled = enabled)
            .applePressClickable(enabled = enabled, haptic = true, role = Role.Button, onClick = onClick)
            .padding(
                start = if (leadingIcon != null) 12.dp else 16.dp,
                end = if (trailingIcon != null) 11.dp else 16.dp,
                top = 6.dp,
                bottom = 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        if (leadingIcon != null) Icon(leadingIcon, null, tint = fg, modifier = Modifier.size(16.dp))
        Text(
            text = text,
            color = fg,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailingIcon != null) Icon(trailingIcon, null, tint = t.textSecondary, modifier = Modifier.size(14.dp))
    }
}

/** Circular Liquid Glass icon button (Back `<`, Search, Grid, More, Close `×`). */
@Composable
fun LiquidGlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 19.dp,
    tint: Color? = null,
    enabled: Boolean = true,
    elevation: Dp = 8.dp,
) {
    val t = LocalAppleTokens.current
    Box(
        modifier = modifier
            .size(size)
            .liquidGlassSurface(shape = CircleShape, elevation = elevation, strong = false, blurRadius = 14.dp)
            .stylusHoverGlass(shape = CircleShape, enabled = enabled)
            .applePressClickable(enabled = enabled, pressedScale = 0.93f, haptic = true, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = (tint ?: t.textPrimary).copy(alpha = if (enabled) 1f else 0.38f),
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Primary translucent Cobalt Liquid Glass capsule CTA (`+ Create`, `Apply`, `Export settings...`)
 * with glossy cobalt glass gradient, top specular sheen, bright top-left specular rim, and soft
 * cobalt ambient bloom.
 */
@Composable
fun LiquidGlassCobaltPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
    height: Dp = 46.dp,
) {
    val t = LocalAppleTokens.current
    val shape = CircleShape
    val gradTop = if (destructive) Color(0xFFFF5E57) else t.accentFillTop
    val gradBot = if (destructive) Color(0xFFD92B24) else t.accentFillBot
    val bloom = if (destructive) t.red else t.accentFill
    val fg = if (destructive) Color.White else t.accentFillInk
    val alphaMul = if (enabled) 0.92f else 0.42f
    val fillBrush = remember(gradTop, gradBot, alphaMul) {
        Brush.verticalGradient(listOf(gradTop.copy(alpha = alphaMul), gradBot.copy(alpha = alphaMul)))
    }
    val sheenBrush = remember(enabled) {
        Brush.verticalGradient(0f to Color.White.copy(alpha = if (enabled) 0.32f else 0.08f), 0.48f to Color.Transparent)
    }
    val rimBrush = remember {
        Brush.linearGradient(
            listOf(Color.White.copy(alpha = 0.68f), Color.White.copy(alpha = 0.16f)),
            start = Offset.Zero,
            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
        )
    }

    Row(
        modifier = modifier
            .heightIn(min = height)
            .shadow(
                elevation = if (enabled) 14.dp else 2.dp,
                shape = shape,
                ambientColor = bloom.copy(alpha = 0.34f),
                spotColor = bloom.copy(alpha = 0.44f),
            )
            .then(
                if (t.liquidGlassEnabled) {
                    Modifier.liquidGlassBackdropLayer(
                        shape = shape,
                        blurRadius = 14.dp,
                        saturation = 1.18f,
                        strong = false,
                        fallbackBackdropColor = gradBot,
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(fillBrush)
            .drawWithContent {
                drawContent()
                drawRect(brush = sheenBrush)
            }
            .border(width = 1.dp, brush = rimBrush, shape = shape)
            .stylusHoverGlass(shape = shape, enabled = enabled)
            .applePressClickable(enabled = enabled, pressedScale = 0.96f, haptic = true, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(18.dp))
        Text(
            text = text,
            color = fg,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.15).sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Glossy 3D spherical gel color orb with radial specular dome highlight, stylus hover halo,
 * and active glowing cobalt selection ring (`#2563EB` / `#007AFF`).
 */
@Composable
fun LiquidGlassColorOrb(
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    enabled: Boolean = true,
    ringColor: Color? = null,
    label: String? = null,
) {
    val t = LocalAppleTokens.current
    val activeRing = ringColor ?: t.accent
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            pressed && enabled && !t.reduceMotion -> 0.88f
            selected && !t.reduceMotion -> 1.08f
            else -> 1f
        },
        animationSpec = AppleMotion.press(),
        label = "ColorOrbScale",
    )
    val ringAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(160),
        label = "ColorOrbRing",
    )
    val isVeryLight = color.luminance() > 0.78f
    val isVeryDark = color.luminance() < 0.08f
    val centerDotColor = if (color.luminance() > 0.52f) Color(0xFF0F172A) else Color.White

    Box(
        modifier = modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.38f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .semantics {
                this.selected = selected
                if (label != null) contentDescription = label
            }
            .stylusHoverGlass(shape = CircleShape, enabled = enabled)
            .drawWithCache {
                val haloRadius = (this.size.minDimension * 0.68f).coerceAtLeast(1f)
                val ringRadius = (this.size.minDimension / 2f - 1.dp.toPx()).coerceAtLeast(1f)
                val stroke = Stroke(width = 2.dp.toPx())
                val haloBrush = Brush.radialGradient(
                    colors = listOf(activeRing.copy(alpha = 0.38f), activeRing.copy(alpha = 0.0f)),
                    center = Offset(this.size.width / 2f, this.size.height / 2f),
                    radius = haloRadius,
                )
                onDrawBehind {
                    if (ringAlpha > 0.01f) {
                        drawCircle(brush = haloBrush, radius = haloRadius, alpha = ringAlpha)
                        drawCircle(color = activeRing.copy(alpha = ringAlpha), radius = ringRadius, style = stroke)
                    }
                }
            }
            .clickable(interactionSource = src, indication = null, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(3.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        val rimColor = when {
            isVeryLight -> Color(0x300F172A)
            isVeryDark && t.isDark -> Color(0x48FFFFFF)
            else -> Color.White.copy(alpha = 0.35f)
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val r = (this.size.minDimension / 2f).coerceAtLeast(1f)
                    val cx = this.size.width / 2f
                    val cy = this.size.height / 2f
                    val dropCenter = Offset(cx, cy + 1.2.dp.toPx())
                    val dropColor = color.copy(alpha = 0.24f)
                    val gelBrush = Brush.radialGradient(
                        colors = listOf(
                            Color((color.red + 0.14f).coerceAtMost(1f), (color.green + 0.14f).coerceAtMost(1f), (color.blue + 0.14f).coerceAtMost(1f), color.alpha),
                            color,
                            Color((color.red * 0.78f).coerceIn(0f, 1f), (color.green * 0.78f).coerceIn(0f, 1f), (color.blue * 0.78f).coerceIn(0f, 1f), color.alpha),
                        ),
                        center = Offset(cx - r * 0.28f, cy - r * 0.28f),
                        radius = (r * 1.38f).coerceAtLeast(1f),
                    )
                    val specCenter = Offset(cx - r * 0.22f, cy - r * 0.24f)
                    val specRadius = (r * 0.62f).coerceAtLeast(1f)
                    val specBrush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = if (isVeryLight) 0.75f else 0.56f), Color.White.copy(alpha = 0.0f)),
                        center = Offset(cx - r * 0.32f, cy - r * 0.34f),
                        radius = specRadius,
                    )
                    val rimStroke = Stroke(width = 1.dp.toPx())
                    val rimRadius = (r - 0.5.dp.toPx()).coerceAtLeast(0.5f)
                    val dotRadius = 2.4.dp.toPx()
                    onDrawBehind {
                        drawCircle(color = dropColor, radius = r, center = dropCenter)
                        drawCircle(brush = gelBrush, radius = r)
                        drawCircle(brush = specBrush, radius = specRadius, center = specCenter)
                        drawCircle(color = rimColor, radius = rimRadius, style = rimStroke)
                        if (selected) {
                            drawCircle(color = centerDotColor, radius = dotRadius, center = center)
                        }
                    }
                },
        )
    }
}

/**
 * Authentic Apple iPadOS Liquid Glass Slider replacing blocky Material 3 sliders across the app:
 * - Frosted recessed pill track with glossy cobalt gradient fill.
 * - Elongated translucent glass pill thumb (stretches softly on press/drag at 120fps).
 * - Full tap-to-seek, continuous drag, optional discrete [steps], and [onValueChangeFinished].
 */
@Composable
fun LiquidGlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val t = LocalAppleTokens.current
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    var dragging by remember { mutableStateOf(false) }
    var hovered by remember { mutableStateOf(false) }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinish by rememberUpdatedState(onValueChangeFinished)
    val latestRange by rememberUpdatedState(valueRange)
    val latestSteps by rememberUpdatedState(steps)

    fun emitFraction(rawFrac: Float) {
        val f = rawFrac.coerceIn(0f, 1f)
        val stepped = if (latestSteps > 0) {
            val segments = latestSteps + 1
            (f * segments).roundToInt().toFloat() / segments
        } else {
            f
        }
        val mapped = latestRange.start + stepped * (latestRange.endInclusive - latestRange.start)
        latestOnChange(mapped.coerceIn(latestRange.start, latestRange.endInclusive))
    }

    val thumbW by animateDpAsState(
        targetValue = if (dragging && !t.reduceMotion) 32.dp else if (hovered) 29.dp else 27.dp,
        animationSpec = AppleMotion.press(),
        label = "GlassSliderThumbW",
    )
    val thumbH by animateDpAsState(
        targetValue = if (dragging && !t.reduceMotion) 20.dp else 18.dp,
        animationSpec = AppleMotion.press(),
        label = "GlassSliderThumbH",
    )

    val density = LocalDensity.current
    val thumbMaxPx = with(density) { 28.dp.toPx() }

    Box(
        modifier = modifier
            .height(34.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        when (ev.type) {
                            PointerEventType.Enter, PointerEventType.Move -> {
                                if (ev.changes.any { it.type != PointerType.Touch }) hovered = true
                            }
                            PointerEventType.Exit -> hovered = false
                            else -> Unit
                        }
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { pos ->
                    val usable = (trackWidthPx - thumbMaxPx).coerceAtLeast(1f)
                    emitFraction((pos.x - thumbMaxPx / 2f) / usable)
                    latestOnFinish?.invoke()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { pos ->
                        dragging = true
                        val usable = (trackWidthPx - thumbMaxPx).coerceAtLeast(1f)
                        emitFraction((pos.x - thumbMaxPx / 2f) / usable)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val usable = (trackWidthPx - thumbMaxPx).coerceAtLeast(1f)
                        emitFraction((change.position.x - thumbMaxPx / 2f) / usable)
                    },
                    onDragEnd = {
                        dragging = false
                        latestOnFinish?.invoke()
                    },
                    onDragCancel = {
                        dragging = false
                        latestOnFinish?.invoke()
                    },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val usablePx = (trackWidthPx - with(density) { thumbW.toPx() }).coerceAtLeast(1f)
        val thumbLeftPx = usablePx * fraction
        val trackPad = 6.dp

        // Recessed frosted track + vibrant cobalt active fill
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .padding(horizontal = trackPad),
        ) {
            val h = size.height
            val cr = CornerRadius(h / 2f, h / 2f)
            val inactiveColor = if (t.isDark) Color(0x38FFFFFF) else Color(0x1E0F172A)
            drawRoundRect(color = inactiveColor, cornerRadius = cr)
            val activeW = (size.width * fraction).coerceIn(0f, size.width)
            if (activeW > 1f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(listOf(t.accentFillBot, t.accentFillTop)),
                    size = Size(activeW, h),
                    cornerRadius = cr,
                )
            }
        }

        // Elongated glossy Liquid Glass pill thumb
        Box(
            modifier = Modifier
                .offset { IntOffset(thumbLeftPx.roundToInt(), 0) }
                .size(width = thumbW, height = thumbH)
                .shadow(
                    elevation = if (dragging) 9.dp else 5.dp,
                    shape = CircleShape,
                    ambientColor = Color(0x280F172A),
                    spotColor = Color(0x340F172A),
                )
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        if (t.isDark) {
                            listOf(Color(0xF5F8FAFC), Color(0xDCE2E8F0))
                        } else {
                            listOf(Color(0xFFFFFFFF), Color(0xEDF4F8FF))
                        },
                    ),
                )
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(Color.White, if (dragging) t.accent.copy(alpha = 0.55f) else Color(0x300F172A)),
                    ),
                    shape = CircleShape,
                ),
        )
    }
}

/**
 * Animated entrance wrapper for floating Liquid Glass popovers & tool panels (`Change style`,
 * `Dashed`, custom inspectors) with genuine GPU backdrop blur and anchored spring scale-in.
 */
@Composable
fun LiquidGlassPopoverCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    elevation: Dp = 18.dp,
    blurRadius: Dp = 22.dp,
    animateEntrance: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = LocalAppleTokens.current
    val enterAnim = remember { Animatable(if (!animateEntrance || t.reduceMotion) 1f else 0f) }
    LaunchedEffect(animateEntrance) {
        if (animateEntrance && !t.reduceMotion) {
            enterAnim.animateTo(1f, AppleMotion.snappy())
        }
    }
    Column(
        modifier = modifier
            .graphicsLayer {
                if (animateEntrance && !t.reduceMotion) {
                    val p = enterAnim.value
                    val s = lerp(0.90f, 1f, p)
                    scaleX = s
                    scaleY = s
                    alpha = (p * 1.35f).coerceIn(0f, 1f)
                }
            }
            .liquidGlassSurface(
                shape = shape,
                elevation = elevation,
                strong = true,
                blurRadius = blurRadius,
            ),
    ) {
        CompositionLocalProvider(LocalInsideLiquidGlassSurface provides true) {
            content()
        }
    }
}

// ============================================================================
// INTERACTIVE FROSTED LIQUID GLASS MODAL SHEET (Real 0->20dp GPU Root Blur!)
// ============================================================================

/**
 * Full-window edge-to-edge frosted Liquid Glass modal sheet (`App Icon`, `Create`, `Dialogs`) with:
 * - Real 120fps GPU root backdrop blur (`0 -> 20dp`) via [LocalModalBackdropBlur], synced 1:1 to
 *   entrance spring AND interactive swipe-down drag—guaranteed on Samsung One UI / Android 12+!
 * - Plus Android 12+ `FLAG_BLUR_BEHIND` defense-in-depth.
 * - Supports both bottom-anchored sheets and centered Liquid Glass modals (`centered = true`,
 *   matching Screen 05 `App Icon` with `0.92 -> 1.0` spring scale-in).
 * - 1:1 vertical drag tracking across grabber, header, and scroll-top body (`NestedScrollConnection`).
 */
@Composable
fun FrostedModalSheet(
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    maxWidth: Dp = 540.dp,
    scrollable: Boolean = true,
    dismissable: Boolean = true,
    centered: Boolean = false,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.(dismissAnimated: () -> Unit) -> Unit,
) {
    val t = LocalAppleTokens.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val modalBlur = LocalModalBackdropBlur.current
    val blurToken = remember { Any() }
    val dragOffsetY = remember { Animatable(0f) }
    val entranceProgress = remember { Animatable(if (t.reduceMotion) 1f else 0f) }
    var sheetHeightPx by remember { mutableFloatStateOf(with(density) { 420.dp.toPx() }) }
    var dismissing by remember { mutableStateOf(false) }

    DisposableEffect(modalBlur, blurToken) {
        onDispose { modalBlur?.clear(blurToken) }
    }

    LaunchedEffect(Unit) {
        if (!t.reduceMotion) {
            entranceProgress.animateTo(
                targetValue = 1f,
                animationSpec = AppleMotion.modal(),
            )
        }
    }

    fun dismissAnimated() {
        if (dismissing) return
        dismissing = true
        if (t.reduceMotion) {
            modalBlur?.clear(blurToken)
            onDismiss()
            return
        }
        scope.launch {
            if (centered) {
                entranceProgress.animateTo(0f, tween(durationMillis = 190, easing = FastOutSlowInEasing))
            } else {
                val targetOff = (sheetHeightPx + with(density) { 80.dp.toPx() }).coerceAtLeast(480f)
                dragOffsetY.animateTo(
                    targetValue = targetOff,
                    animationSpec = tween(durationMillis = 210, easing = FastOutSlowInEasing),
                )
            }
            modalBlur?.clear(blurToken)
            onDismiss()
        }
    }

    fun settleDrag(velocityY: Float) {
        val thresholdPx = minOf(sheetHeightPx * 0.25f, with(density) { 104.dp.toPx() })
        val flickPxPerSec = with(density) { 680.dp.toPx() }
        val minFlickDist = with(density) { 24.dp.toPx() }
        if (dragOffsetY.value >= thresholdPx || (velocityY >= flickPxPerSec && dragOffsetY.value > minFlickDist)) {
            dismissAnimated()
        } else {
            scope.launch {
                dragOffsetY.animateTo(0f, AppleMotion.snappy())
            }
        }
    }

    val scrollState = rememberScrollState()
    val maxUpRubberPx = with(density) { 26.dp.toPx() }

    val nestedConnection = remember(scrollState, maxUpRubberPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                if (dy < 0f && dragOffsetY.value > 0f) {
                    val next = (dragOffsetY.value + dy).coerceAtLeast(0f)
                    val consumed = next - dragOffsetY.value
                    scope.launch { dragOffsetY.snapTo(next) }
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                if (dy > 0f && scrollState.value == 0) {
                    scope.launch { dragOffsetY.snapTo((dragOffsetY.value + dy).coerceAtLeast(0f)) }
                    return Offset(0f, dy)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (dragOffsetY.value > 0f) {
                    settleDrag(available.y)
                    return available
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (dragOffsetY.value > 0f) {
                    settleDrag(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    // Sync smooth 0 -> 18dp GPU root blur without recomposing the sheet tree every animation frame!
    LaunchedEffect(modalBlur, blurToken) {
        snapshotFlow {
            val dismissFade = (1f - (dragOffsetY.value / (sheetHeightPx * 1.10f).coerceAtLeast(1f))).coerceIn(0f, 1f)
            (entranceProgress.value * dismissFade).coerceIn(0f, 1f)
        }.collect { p ->
            modalBlur?.setFraction(blurToken, p)
        }
    }

    Dialog(
        onDismissRequest = { if (dismissable) dismissAnimated() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = dismissable,
            dismissOnClickOutside = false,
        ),
    ) {
        val view = LocalView.current
        DisposableEffect(view, centered, t.sheetScrimDim) {
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            if (dialogWindow != null) {
                WindowCompat.setDecorFitsSystemWindows(dialogWindow, false)
                dialogWindow.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                dialogWindow.setGravity(if (centered) Gravity.CENTER else Gravity.BOTTOM)
                dialogWindow.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
                @Suppress("DEPRECATION")
                dialogWindow.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                dialogWindow.navigationBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                dialogWindow.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                dialogWindow.setDimAmount(t.sheetScrimDim)
            }
            onDispose { }
        }

        val composeNavBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val composeImeBottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
        val rootInsets = remember(view) { ViewCompat.getRootWindowInsets(view) }
        val fallbackNavBottom = remember(rootInsets, density) {
            with(density) { (rootInsets?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0).toDp() }
        }
        val safeNavBottom = maxOf(composeNavBottom, fallbackNavBottom, 24.dp)
        val effectiveBottomPad = maxOf(safeNavBottom, composeImeBottom) + 12.dp
        val maxEnterSlidePx = remember(density, centered) { if (centered) 0f else with(density) { 88.dp.toPx() } }

        LiquidGlassOverlayHost {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = dismissable,
                        onClick = { if (dismissable) dismissAnimated() },
                    )
                    .padding(horizontal = 16.dp)
                    .padding(
                        bottom = if (centered) 24.dp else effectiveBottomPad,
                        top = if (centered) 24.dp else 48.dp,
                    ),
                contentAlignment = if (centered) Alignment.Center else Alignment.BottomCenter,
            ) {
                val sheetShape = RoundedCornerShape(30.dp)
                Column(
                    modifier = Modifier
                        .widthIn(max = maxWidth)
                        .fillMaxWidth()
                        .onSizeChanged { if (it.height > 0) sheetHeightPx = it.height.toFloat() }
                        .graphicsLayer {
                            val ep = entranceProgress.value
                            val dragY = dragOffsetY.value
                            val dismissFade = (1f - (dragY / (sheetHeightPx * 1.10f).coerceAtLeast(1f))).coerceIn(0f, 1f)
                            translationY = maxEnterSlidePx * (1f - ep) + dragY
                            val s = if (centered && !t.reduceMotion) lerp(0.92f, 1f, ep) else 1f
                            scaleX = s
                            scaleY = s
                            alpha = (ep * dismissFade).coerceIn(0f, 1f)
                        }
                        .let { if (dismissable) it.nestedScroll(nestedConnection) else it }
                        .liquidGlassSurface(shape = sheetShape, elevation = 24.dp, strong = true, blurRadius = 24.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                ) {
                    CompositionLocalProvider(LocalInsideLiquidGlassSurface provides true) {
                    // Interactive Grabber + Full Header Drag Zone (1:1 screen-space velocity tracking)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .let { mod ->
                                if (!dismissable) mod
                                else mod.pointerInput(maxUpRubberPx) {
                                    val tracker = VelocityTracker()
                                    var cumulativeY = 0f
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            tracker.resetTracking()
                                            cumulativeY = dragOffsetY.value
                                        },
                                        onVerticalDrag = { change, dragAmount ->
                                            change.consume()
                                            cumulativeY += dragAmount
                                            tracker.addPosition(change.uptimeMillis, Offset(0f, cumulativeY))
                                            val next = if (dragAmount < 0f && dragOffsetY.value <= 0f) {
                                                (dragOffsetY.value + dragAmount * 0.16f).coerceAtLeast(-maxUpRubberPx)
                                            } else {
                                                (dragOffsetY.value + dragAmount).coerceAtLeast(-maxUpRubberPx)
                                            }
                                            scope.launch { dragOffsetY.snapTo(next) }
                                        },
                                        onDragEnd = {
                                            val vy = tracker.calculateVelocity().y
                                            settleDrag(vy)
                                        },
                                        onDragCancel = { settleDrag(0f) },
                                    )
                                }
                            }
                            .padding(top = 10.dp, start = 20.dp, end = 16.dp, bottom = 10.dp),
                    ) {
                        if (dismissable) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .width(40.dp)
                                    .height(4.5.dp)
                                    .clip(CircleShape)
                                    .background(t.grabberColor),
                            )
                            Spacer(Modifier.height(12.dp))
                        } else {
                            Spacer(Modifier.height(6.dp))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = title,
                                    color = t.textPrimary,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.4).sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!subtitle.isNullOrBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = subtitle,
                                        color = t.textSecondary,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (headerAction != null) {
                                headerAction()
                                Spacer(Modifier.width(6.dp))
                            }
                            if (dismissable) {
                                // Circular frosted glass Close button (Screen 05)
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(if (t.isDark) Color(0x30FFFFFF) else Color(0xB8FFFFFF))
                                        .border(1.dp, t.glassSpecularTop, CircleShape)
                                        .stylusHoverGlass(CircleShape)
                                        .applePressClickable(haptic = true, role = Role.Button) { dismissAnimated() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = XnotesIcons.close,
                                        contentDescription = "Close",
                                        tint = t.textSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }

                    // Sheet Body
                    val bodyMod = if (scrollable) {
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(scrollState)
                            .padding(start = 18.dp, end = 18.dp, bottom = 18.dp)
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 18.dp, bottom = 18.dp)
                    }
                    Column(modifier = bodyMod) {
                        content { dismissAnimated() }
                    }
                    }
                }
            }
        }
    }
}

// ============================================================================
// FROSTED PASTEL BENTO TILES
// ============================================================================

@Composable
fun AppleSquircleBadge(
    icon: ImageVector,
    gradient: List<Color>,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    iconSize: Dp = 17.dp,
    contentDescription: String? = null,
) {
    val radius = (size.value * 0.28f).dp
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(radius))
            .background(Brush.verticalGradient(gradient)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
fun FrostedHeroActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    badgeLabel: String? = null,
    gradient: List<Color> = AppleSquircleGradients.Blue,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalAppleTokens.current
    val fillTop = if (t.isDark) Color(0xC215263A) else Color(0xCBE6F1FF)
    val fillBot = if (t.isDark) Color(0xDC112032) else Color(0xE0EDF5FF)
    val rim = if (t.isDark) Color(0x420A84FF) else Color(0xE8FFFFFF)
    val subColor = if (t.isDark) Color(0xFFA7C4E5) else Color(0xFF354A63)
    val shape = RoundedCornerShape(20.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(fillTop, fillBot)))
            .border(1.dp, rim, shape)
            .stylusHoverGlass(shape)
            .applePressClickable(haptic = true, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppleSquircleBadge(icon = icon, gradient = gradient, size = 38.dp, iconSize = 20.dp)
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = t.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = subColor,
                fontSize = 12.5.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (badgeLabel != null) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (t.isDark) Color(0x360A84FF) else Color(0xE8FFFFFF))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = badgeLabel,
                    color = t.accentText,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
fun PastelBentoTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tone: PastelBentoTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalAppleTokens.current
    val (lightFill, darkFill, lightSub, darkSub, badgeGrad) = when (tone) {
        PastelBentoTone.SKY -> BentoSpec(Color(0xFFE6F1FF), Color(0xFF15263A), Color(0xFF354A63), Color(0xFFA7C4E5), AppleSquircleGradients.Blue)
        PastelBentoTone.INDIGO -> BentoSpec(Color(0xFFEFEFFF), Color(0xFF1F1E38), Color(0xFF413F6B), Color(0xFFBDBBE8), AppleSquircleGradients.Indigo)
        PastelBentoTone.MINT -> BentoSpec(Color(0xFFE6F7EC), Color(0xFF152B1E), Color(0xFF2E523A), Color(0xFFA3D4B3), AppleSquircleGradients.Green)
        PastelBentoTone.CORAL -> BentoSpec(Color(0xFFFFF0E9), Color(0xFF301D17), Color(0xFF633E31), Color(0xFFE5B5A6), AppleSquircleGradients.Coral)
        PastelBentoTone.TEAL -> BentoSpec(Color(0xFFE2F5F7), Color(0xFF132930), Color(0xFF2B5158), Color(0xFF9BD1DC), AppleSquircleGradients.Teal)
        PastelBentoTone.AMBER -> BentoSpec(Color(0xFFFFF5E5), Color(0xFF2E2210), Color(0xFF63481C), Color(0xFFE5C896), AppleSquircleGradients.Amber)
    }
    val baseFill = if (t.isDark) darkFill else lightFill
    val subColor = if (t.isDark) darkSub else lightSub
    val rim = if (t.isDark) Color(0x34FFFFFF) else Color(0xE6FFFFFF)
    val shape = RoundedCornerShape(20.dp)

    Column(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(baseFill.copy(alpha = 0.78f), baseFill.copy(alpha = 0.92f))))
            .border(1.dp, rim, shape)
            .stylusHoverGlass(shape)
            .applePressClickable(haptic = true, role = Role.Button, onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppleSquircleBadge(icon = icon, gradient = badgeGrad, size = 36.dp, iconSize = 18.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = t.textPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = subColor,
                fontSize = 12.sp,
                lineHeight = 15.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private data class BentoSpec(
    val lightFill: Color,
    val darkFill: Color,
    val lightSub: Color,
    val darkSub: Color,
    val grad: List<Color>,
)

@Composable
fun FrostedInnerRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    gradient: List<Color> = AppleSquircleGradients.Teal,
    trailingText: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalAppleTokens.current
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(t.glassInnerTile)
            .border(1.dp, t.glassInnerRim, shape)
            .stylusHoverGlass(shape)
            .applePressClickable(haptic = true, role = Role.Button, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppleSquircleBadge(icon = icon, gradient = gradient, size = 34.dp, iconSize = 17.dp)
        Column(Modifier.weight(1f)) {
            Text(title, color = t.textPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = t.textSecondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailingText != null) {
            Text(trailingText, color = t.accentText, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
    }
}

// ============================================================================
// APPLE LIQUID GLASS NATIVE CONTROLS (Toggle, Gliding Segmented, Cards, Buttons)
// ============================================================================

/** Authentic Apple iPadOS Liquid Glass Toggle Switch with elongated glass thumb & spring press stretch. */
@Composable
fun AppleSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val t = LocalAppleTokens.current
    val haptics = LocalHapticFeedback.current
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()

    val trackColor by animateColorAsState(
        targetValue = if (checked) t.switchOn else t.switchOff,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "SwitchTrack",
    )
    val thumbWidth by animateDpAsState(
        targetValue = if (pressed && enabled && !t.reduceMotion) 32.dp else 27.dp,
        animationSpec = AppleMotion.press(),
        label = "SwitchThumbW",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) (52.dp - 2.5.dp - thumbWidth) else 2.5.dp,
        animationSpec = AppleMotion.snappy(),
        label = "SwitchThumbX",
    )

    Box(
        modifier = modifier
            .size(width = 52.dp, height = 30.dp)
            .clip(CircleShape)
            .background(if (enabled) trackColor else trackColor.copy(alpha = 0.45f))
            .border(
                width = 0.8.dp,
                color = if (checked) Color.White.copy(alpha = 0.25f) else t.glassOuterRing,
                shape = CircleShape,
            )
            .stylusHoverGlass(CircleShape, enabled = enabled)
            .clickable(
                interactionSource = src,
                indication = null,
                enabled = enabled,
                role = Role.Switch,
                onClick = {
                    runCatching { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                    onCheckedChange(!checked)
                },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset(thumbOffset.roundToPx(), 0) }
                .size(width = thumbWidth, height = 24.dp)
                .shadow(4.dp, CircleShape, ambientColor = Color(0x280F172A), spotColor = Color(0x360F172A))
                .clip(CircleShape)
                .background(Brush.verticalGradient(listOf(Color.White, Color(0xF2F4F8FF))))
                .border(0.6.dp, Color.White, CircleShape),
        )
    }
}

/** Alias matching the Liquid Glass naming convention. */
@Composable
fun LiquidGlassToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) = AppleSwitch(checked = checked, onCheckedChange = onCheckedChange, modifier = modifier, enabled = enabled)

/**
 * Pill-rounded frosted Liquid Glass segmented control with a single spring-gliding luminous glass
 * capsule thumb (Screens 03 & 04) and stylus hover highlight.
 */
@Composable
fun <T> AppleSegmentedControl(
    options: List<T>,
    selectedIndex: Int,
    onSelect: (Int, T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    height: Dp = 38.dp,
) {
    val t = LocalAppleTokens.current
    val haptics = LocalHapticFeedback.current
    val safeIdx = selectedIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0))

    BoxWithConstraints(
        modifier = modifier
            .height(height)
            .clip(CircleShape)
            .background(t.segTrack)
            .border(0.75.dp, t.glassOuterRing, CircleShape)
            .padding(3.dp),
    ) {
        val count = options.size.coerceAtLeast(1)
        val segW = maxWidth / count
        val thumbX by animateDpAsState(
            targetValue = segW * safeIdx,
            animationSpec = if (t.reduceMotion) tween(90) else AppleMotion.pillMorph(),
            label = "AppleSegThumb",
        )
        Box(
            modifier = Modifier
                .offset { IntOffset(thumbX.roundToPx(), 0) }
                .width(segW)
                .fillMaxHeight()
                .shadow(
                    elevation = 4.dp,
                    shape = CircleShape,
                    ambientColor = Color(0x160F172A),
                    spotColor = Color(0x220F172A),
                )
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        if (t.isDark) {
                            listOf(Color(0xE03A3F50), Color(0xCC2C303D))
                        } else {
                            listOf(Color(0xFAFFFFFF), Color(0xE8F6FAFF))
                        },
                    ),
                )
                .border(0.9.dp, t.glassSpecularTop, CircleShape),
        )
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { idx, opt ->
                val active = idx == safeIdx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .stylusHoverGlass(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.RadioButton,
                            onClick = {
                                if (!active) {
                                    runCatching { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                    onSelect(idx, opt)
                                }
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label(opt),
                        color = if (active) t.textPrimary else t.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }
        }
    }
}

/** Frosted Liquid Glass grouped settings card (Screens 03 & 04: 22dp radius, specular rim, soft ambient shadow). */
@Composable
fun AppleInsetGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = LocalAppleTokens.current
    val shape = RoundedCornerShape(22.dp)
    val rim = remember(t.glassSpecularTop, t.glassSpecularBot) {
        Brush.linearGradient(
            listOf(t.glassSpecularTop, t.glassSpecularBot),
            start = Offset.Zero,
            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
        )
    }
    val cardFill = remember(t.cardBg) {
        Brush.verticalGradient(
            listOf(
                t.cardBg,
                t.cardBg.copy(alpha = (t.cardBg.alpha * 0.92f).coerceIn(0f, 1f)),
            ),
        )
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (t.isDark) 6.dp else 10.dp,
                shape = shape,
                ambientColor = if (t.isDark) Color(0x40000000) else Color(0x0E0F172A),
                spotColor = if (t.isDark) Color(0x52000000) else Color(0x140F172A),
            )
            .clip(shape)
            .background(cardFill)
            .border(1.dp, rim, shape)
            .border(0.5.dp, t.glassOuterRing, shape),
        content = content,
    )
}

@Composable
fun AppleSectionHeader(text: String, modifier: Modifier = Modifier) {
    val t = LocalAppleTokens.current
    Text(
        text = text.uppercase(),
        color = t.textSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.55.sp,
        modifier = modifier.padding(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 7.dp),
    )
}

@Composable
fun AppleInsetDivider(indented: Boolean = true) {
    val t = LocalAppleTokens.current
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = if (indented) 58.dp else 16.dp, end = 16.dp)
            .height(0.6.dp)
            .background(t.separator),
    )
}

@Composable
fun AppleInsetRow(
    title: String,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    iconGradient: List<Color> = AppleSquircleGradients.Blue,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val t = LocalAppleTokens.current
    val baseMod = modifier
        .fillMaxWidth()
        .heightIn(min = 54.dp)
        .let { if (onClick != null) it.stylusHoverGlass(RoundedCornerShape(14.dp)).applePressClickable(pressedScale = 0.985f, onClick = onClick) else it }
        .padding(horizontal = 16.dp, vertical = 10.dp)

    Row(
        modifier = baseMod,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (leadingIcon != null) {
            AppleSquircleBadge(icon = leadingIcon, gradient = iconGradient, size = 32.dp, iconSize = 17.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = t.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    color = t.textSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 16.5.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}

/** Primary prominent Cobalt Liquid Glass capsule button (`Apply`, `Export settings...`). */
@Composable
fun AppleProminentButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    LiquidGlassCobaltPill(
        text = text,
        onClick = onClick,
        modifier = modifier,
        icon = icon,
        enabled = enabled,
        destructive = destructive,
        height = 44.dp,
    )
}

/** Secondary frosted Liquid Glass capsule button (`Reset to defaults`, `Import settings...`, `Cancel`). */
@Composable
fun AppleTintedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    val t = LocalAppleTokens.current
    val shape = CircleShape
    val bg = when {
        destructive -> t.red.copy(alpha = 0.14f)
        else -> t.glassInnerTile
    }
    val fg = if (destructive) t.red else t.textPrimary
    val rim = if (destructive) t.red.copy(alpha = 0.28f) else t.glassSpecularTop
    Row(
        modifier = modifier
            .heightIn(min = 42.dp)
            .shadow(
                elevation = if (enabled) 6.dp else 0.dp,
                shape = shape,
                ambientColor = if (t.isDark) Color(0x36000000) else Color(0x0E0F172A),
                spotColor = if (t.isDark) Color(0x46000000) else Color(0x140F172A),
            )
            .clip(shape)
            .background(if (enabled) bg else bg.copy(alpha = 0.4f))
            .border(1.dp, rim, shape)
            .border(0.5.dp, t.glassOuterRing, shape)
            .stylusHoverGlass(shape, enabled = enabled)
            .applePressClickable(enabled = enabled, haptic = false, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp))
        Text(text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** Directional Apple GPU-composited parallax slide + fade transition (never hard-cuts or jitters). */
fun appleDirectionalTransition(
    forward: Boolean,
    reduceMotion: Boolean,
): ContentTransform {
    if (reduceMotion) {
        return fadeIn(tween(100)) togetherWith fadeOut(tween(80))
    }
    val spec = AppleMotion.fluid<IntOffset>()
    return if (forward) {
        (slideInHorizontally(spec) { it / 7 } + fadeIn(tween(210, easing = FastOutSlowInEasing))) togetherWith
            (slideOutHorizontally(spec) { -it / 12 } + fadeOut(tween(150, easing = FastOutSlowInEasing)))
    } else {
        (slideInHorizontally(spec) { -it / 7 } + fadeIn(tween(210, easing = FastOutSlowInEasing))) togetherWith
            (slideOutHorizontally(spec) { it / 10 } + fadeOut(tween(150, easing = FastOutSlowInEasing)))
    }
}
