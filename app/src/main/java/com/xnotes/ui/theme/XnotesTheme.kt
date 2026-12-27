package com.xnotes.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.model.Rgba
import com.xnotes.settings.CornerStyle

/** Convert a core [Rgba] to a Compose [Color]. */
fun Rgba.toComposeColor(): Color = Color(r, g, b, a)

val LocalPalette = staticCompositionLocalOf { Palette.DEFAULT }

/** Bundled Clean Sans (Inter static weights) — zero proprietary Apple font trademarks. */
val CleanSansFontFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

/** Apple Dynamic Type scale mapped onto Clean Sans (Inter) with crisp negative display tracking. */
val BrokenNoteTypography = Typography(
    displayLarge = TextStyle(fontFamily = CleanSansFontFamily, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 41.sp, letterSpacing = (-0.7).sp),
    displayMedium = TextStyle(fontFamily = CleanSansFontFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.5).sp),
    headlineLarge = TextStyle(fontFamily = CleanSansFontFamily, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.45).sp),
    headlineMedium = TextStyle(fontFamily = CleanSansFontFamily, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.35).sp),
    headlineSmall = TextStyle(fontFamily = CleanSansFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 25.sp, letterSpacing = (-0.25).sp),
    titleLarge = TextStyle(fontFamily = CleanSansFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 24.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontFamily = CleanSansFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = (-0.1).sp),
    titleSmall = TextStyle(fontFamily = CleanSansFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 19.sp),
    bodyLarge = TextStyle(fontFamily = CleanSansFontFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = CleanSansFontFamily, fontWeight = FontWeight.Normal, fontSize = 14.5.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = CleanSansFontFamily, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = CleanSansFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 19.sp),
    labelMedium = TextStyle(fontFamily = CleanSansFontFamily, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = CleanSansFontFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.2.sp),
)

@Composable
fun XnotesTheme(
    palette: Palette,
    corners: CornerStyle = CornerStyle.ROUNDED,
    liquidGlassEnabled: Boolean = true,
    liquidGlassRefraction: Float = com.xnotes.settings.Preferences.DEFAULT_GLASS_REFRACTION,
    liquidGlassFrost: Float = com.xnotes.settings.Preferences.DEFAULT_GLASS_FROST,
    content: @Composable () -> Unit,
) {
    val shapes = remember(corners) { uiShapes(corners) }
    val reduceMotion = rememberReduceMotion()
    val appleTokens = remember(palette, reduceMotion, liquidGlassEnabled, liquidGlassRefraction, liquidGlassFrost) {
        AppleGlassTokens.from(
            palette = palette,
            reduceMotion = reduceMotion,
            liquidGlassEnabled = liquidGlassEnabled,
            liquidGlassRefraction = liquidGlassRefraction,
            liquidGlassFrost = liquidGlassFrost,
        )
    }
    val colorScheme = remember(palette) { palette.composeColorScheme() }
    CompositionLocalProvider(
        LocalPalette provides palette,
        LocalAppleTokens provides appleTokens,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = shapes,
            typography = BrokenNoteTypography,
            content = content,
        )
    }
}

internal fun Palette.composeColorScheme(): ColorScheme {
    val palette = this
    val accent = palette.accent.toComposeColor()
    val scheme = if (palette.isDark) {
        darkColorScheme(
            primary = accent,
            background = palette.bg.toComposeColor(),
            onBackground = palette.text.toComposeColor(),
            surface = palette.menuBg.toComposeColor(),
            onSurface = palette.text.toComposeColor(),
            surfaceVariant = palette.surface.toComposeColor(),
            onSurfaceVariant = palette.textDim.toComposeColor(),
            outline = palette.border.toComposeColor(),
            surfaceDim = palette.bg.toComposeColor(),
            surfaceBright = palette.surfaceHi.toComposeColor(),
            surfaceContainerLowest = palette.bg.toComposeColor(),
            surfaceContainerLow = palette.panel.toComposeColor(),
            surfaceContainer = palette.menuBg.toComposeColor(),
            surfaceContainerHigh = palette.surface.toComposeColor(),
            surfaceContainerHighest = palette.surfaceHi.toComposeColor(),
        )
    } else {
        lightColorScheme(
            primary = accent,
            background = palette.bg.toComposeColor(),
            onBackground = palette.text.toComposeColor(),
            surface = palette.menuBg.toComposeColor(),
            onSurface = palette.text.toComposeColor(),
            surfaceVariant = palette.surface.toComposeColor(),
            onSurfaceVariant = palette.textDim.toComposeColor(),
            outline = palette.border.toComposeColor(),
            surfaceDim = palette.surface.toComposeColor(),
            surfaceBright = palette.paper.toComposeColor(),
            surfaceContainerLowest = palette.paper.toComposeColor(),
            surfaceContainerLow = palette.menuBg.toComposeColor(),
            surfaceContainer = palette.menuBg.toComposeColor(),
            surfaceContainerHigh = palette.panel.toComposeColor(),
            surfaceContainerHighest = palette.bg.toComposeColor(),
        )
    }
    val m = materialColors
    return scheme.copy(
        onPrimary = m.onPrimary.toComposeColor(),
        primaryContainer = m.primaryContainer.toComposeColor(),
        onPrimaryContainer = m.onPrimaryContainer.toComposeColor(),
        inversePrimary = m.inversePrimary.toComposeColor(),
        secondary = m.secondary.toComposeColor(),
        onSecondary = m.onSecondary.toComposeColor(),
        secondaryContainer = m.secondaryContainer.toComposeColor(),
        onSecondaryContainer = m.onSecondaryContainer.toComposeColor(),
        tertiary = m.tertiary.toComposeColor(),
        onTertiary = m.onTertiary.toComposeColor(),
        tertiaryContainer = m.tertiaryContainer.toComposeColor(),
        onTertiaryContainer = m.onTertiaryContainer.toComposeColor(),
        surfaceTint = m.surfaceTint.toComposeColor(),
        inverseSurface = m.inverseSurface.toComposeColor(),
        inverseOnSurface = m.inverseOnSurface.toComposeColor(),
        error = m.error.toComposeColor(),
        onError = m.onError.toComposeColor(),
        errorContainer = m.errorContainer.toComposeColor(),
        onErrorContainer = m.onErrorContainer.toComposeColor(),
        outline = m.outline.toComposeColor(),
        outlineVariant = m.outlineVariant.toComposeColor(),
        scrim = m.scrim.toComposeColor(),
        primaryFixed = m.primaryFixed.toComposeColor(),
        primaryFixedDim = m.primaryFixedDim.toComposeColor(),
        onPrimaryFixed = m.onPrimaryFixed.toComposeColor(),
        onPrimaryFixedVariant = m.onPrimaryFixedVariant.toComposeColor(),
        secondaryFixed = m.secondaryFixed.toComposeColor(),
        secondaryFixedDim = m.secondaryFixedDim.toComposeColor(),
        onSecondaryFixed = m.onSecondaryFixed.toComposeColor(),
        onSecondaryFixedVariant = m.onSecondaryFixedVariant.toComposeColor(),
        tertiaryFixed = m.tertiaryFixed.toComposeColor(),
        tertiaryFixedDim = m.tertiaryFixedDim.toComposeColor(),
        onTertiaryFixed = m.onTertiaryFixed.toComposeColor(),
        onTertiaryFixedVariant = m.onTertiaryFixedVariant.toComposeColor(),
    )
}
