package com.ipdial.ui.theme

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isUnspecified
import com.ipdial.data.model.ThemeMode

enum class GlassMode { None, Obsidian, Quartz }
val LocalGlassMode = staticCompositionLocalOf { GlassMode.None }
val LocalGlassAlpha = staticCompositionLocalOf { 0.65f }

fun resolveGlassMode(themeMode: ThemeMode, systemDark: Boolean): GlassMode = when (themeMode) {
    ThemeMode.Quartz -> GlassMode.Quartz
    ThemeMode.Obsidian -> GlassMode.Obsidian
    ThemeMode.GlassAuto -> if (systemDark) GlassMode.Obsidian else GlassMode.Quartz
    else -> GlassMode.None
}

// ── Palette ─────────────────────────────────────────────────────────────────
val SageBackground   = Color(0xFFEAEFE9)
val ForestGreen      = Color(0xFF1E6B3C)
val MintSurface      = Color(0xFFF2F7F1)
val DarkForest       = Color(0xFF0D3D20)
val EndRed           = Color(0xFFD32F2F)
val GrayText         = Color(0xFF5A6B5A)
val OutlineGreen     = Color(0xFFB0C9B0)
val OnSageText       = Color(0xFF1A2E1A)

private val LightColors = lightColorScheme(
    primary            = ForestGreen,
    onPrimary          = Color.White,
    primaryContainer   = Color(0xFFB7DFB9),
    onPrimaryContainer = DarkForest,
    background         = SageBackground,
    onBackground       = OnSageText,
    surface            = MintSurface,
    onSurface          = OnSageText,
    surfaceVariant     = Color(0xFFDCE8DC),
    onSurfaceVariant   = GrayText,
    outline            = OutlineGreen,
    outlineVariant     = Color(0xFFC5D5C5),
    error              = EndRed,
    onError            = Color.White,
)

val DarkColors = darkColorScheme(
    primary            = Color(0xFF8BCF8F),
    onPrimary          = Color(0xFF003912),
    primaryContainer   = Color(0xFF1E5228),
    onPrimaryContainer = Color(0xFFA7F0A8),
    background         = Color(0xFF121212),
    onBackground       = Color(0xFFE0E0E0),
    surface            = Color(0xFF1A1A1A),
    onSurface          = Color(0xFFE0E0E0),
    surfaceVariant     = Color(0xFF10241A),
    onSurfaceVariant   = Color(0xFFB0C9B0),
    outline            = Color(0xFF3E4B40),
    outlineVariant     = Color(0xFF2E3830),
    error              = Color(0xFFCF6679),
    onError            = Color(0xFF680022),
)

// Quartz: Luminous Light Liquid Glass.
private val QuartzColors = lightColorScheme(
    primary                 = Color(0xFF007AFF),
    onPrimary               = Color.White,
    primaryContainer        = Color(0xFFDCEBFF),
    onPrimaryContainer      = Color(0xFF062E5C),
    secondary               = Color(0xFF0EA5E9),
    onSecondary             = Color.White,
    secondaryContainer      = Color(0xFFE0F2FE),
    onSecondaryContainer    = Color(0xFF0C4A6E),
    tertiary                = Color(0xFF6366F1),
    onTertiary              = Color.White,
    tertiaryContainer       = Color(0xFFE0E7FF),
    onTertiaryContainer     = Color(0xFF312E81),
    background              = Color.Transparent,
    onBackground            = Color(0xFF0F172A),
    surface                 = Color(0xD6FFFFFF),
    onSurface               = Color(0xFF0F172A),
    surfaceVariant          = Color(0xCCEAF0F7),
    onSurfaceVariant        = Color(0xFF475569),
    surfaceContainerLowest  = Color(0xE6FFFFFF),
    surfaceContainerLow     = Color(0xCCF8FAFC),
    surfaceContainer        = Color(0xCCF1F5F9),
    surfaceContainerHigh    = Color(0xDDE8EEF5),
    surfaceContainerHighest = Color(0xE6E2E8F0),
    outline                 = Color(0x330F172A),
    outlineVariant          = Color(0x1F0F172A),
    error                   = Color(0xFFDC2626),
    onError                 = Color.White,
    errorContainer          = Color(0xFFFEE2E2),
    onErrorContainer        = Color(0xFF7F1D1D),
)

// Obsidian: Deep Dark Liquid Glass.
private val ObsidianColors = darkColorScheme(
    primary                 = Color(0xFF34C759),
    onPrimary               = Color(0xFF03230E),
    primaryContainer        = Color(0xFF143D24),
    onPrimaryContainer      = Color(0xFFA7F3D0),
    secondary               = Color(0xFF38BDF8),
    onSecondary             = Color(0xFF082F49),
    secondaryContainer      = Color(0xFF12344D),
    onSecondaryContainer    = Color(0xFFBAE6FD),
    tertiary                = Color(0xFFA78BFA),
    onTertiary              = Color(0xFF2E1065),
    tertiaryContainer       = Color(0xFF2B224A),
    onTertiaryContainer     = Color(0xFFDDD6FE),
    background              = Color.Transparent,
    onBackground            = Color(0xFFF8FAFC),
    surface                 = Color(0xCC161B22),
    onSurface               = Color(0xFFF8FAFC),
    surfaceVariant          = Color(0xCC222933),
    onSurfaceVariant        = Color(0xFFCBD5E1),
    surfaceContainerLowest  = Color(0xB30F141B),
    surfaceContainerLow     = Color(0xCC161B23),
    surfaceContainer        = Color(0xD91C222B),
    surfaceContainerHigh    = Color(0xE6232A35),
    surfaceContainerHighest = Color(0xF02B3340),
    outline                 = Color(0x3DFFFFFF),
    outlineVariant          = Color(0x24FFFFFF),
    error                   = Color(0xFFF87171),
    onError                 = Color(0xFF450A0A),
    errorContainer          = Color(0xFF5C1D24),
    onErrorContainer        = Color(0xFFFECACA),
)

data class ThemeSchemePreview(
    val mode: ThemeMode,
    val label: String,
    val background: Color,
    val surface: Color,
    val primary: Color,
    val onSurface: Color,
    val onPrimary: Color,
    val secondary: Color,
    val accent: Color
)

/** Each theme gets a unique, visually distinct preview that represents its real appearance */
fun themePreviewForMode(mode: ThemeMode, systemDark: Boolean = false): ThemeSchemePreview = when (mode) {
    ThemeMode.System -> ThemeSchemePreview(
        mode = mode,
        label = "System",
        background = LightColors.background,
        surface = LightColors.surface,
        primary = LightColors.primary,
        onSurface = LightColors.onSurface,
        onPrimary = LightColors.onPrimary,
        secondary = LightColors.primaryContainer,
        accent = LightColors.surfaceVariant
    )
    ThemeMode.Light -> ThemeSchemePreview(
        mode = mode,
        label = "Light",
        background = Color(0xFFFAFDF9),
        surface = Color(0xFFFFFFFF),
        primary = Color(0xFF1E6B3C),
        onSurface = Color(0xFF1A2E1A),
        onPrimary = Color.White,
        secondary = Color(0xFFD4EDDA),
        accent = Color(0xFFE8F5E9)
    )
    ThemeMode.Dark -> ThemeSchemePreview(
        mode = mode,
        label = "Dark",
        background = DarkColors.background,
        surface = DarkColors.surface,
        primary = DarkColors.primary,
        onSurface = DarkColors.onSurface,
        onPrimary = DarkColors.onPrimary,
        secondary = DarkColors.primaryContainer,
        accent = DarkColors.surfaceVariant
    )
    ThemeMode.Dynamic -> ThemeSchemePreview(
        mode = mode,
        label = "Dynamic",
        background = Color(0xFFDCE8F8),
        surface = Color(0xFFEEF4FF),
        primary = Color(0xFF3366CC),
        onSurface = Color(0xFF1A2240),
        onPrimary = Color.White,
        secondary = Color(0xFFB8D4F0),
        accent = Color(0xFFC8D8F0)
    )
    ThemeMode.GlassAuto -> if (systemDark) {
        ThemeSchemePreview(
            mode = mode,
            label = "Auto Glass",
            background = Color(0xFF0A0F17),
            surface = Color(0xD91A212B),
            primary = ObsidianColors.primary,
            onSurface = Color(0xFFF8FAFC),
            onPrimary = Color(0xFF03230E),
            secondary = Color(0xFF12344D),
            accent = Color(0xFF283240)
        )
    } else {
        ThemeSchemePreview(
            mode = mode,
            label = "Auto Glass",
            background = Color(0xFFEDF3FA),
            surface = Color(0xE6FFFFFF),
            primary = QuartzColors.primary,
            onSurface = Color(0xFF0F172A),
            onPrimary = Color.White,
            secondary = Color(0xFFDCEBFF),
            accent = Color(0xFFE2E8F0)
        )
    }
    ThemeMode.Obsidian -> ThemeSchemePreview(
        mode = mode,
        label = "Obsidian",
        background = Color(0xFF0A0F17),
        surface = Color(0xD91A212B),
        primary = ObsidianColors.primary,
        onSurface = Color(0xFFF8FAFC),
        onPrimary = Color(0xFF03230E),
        secondary = Color(0xFF12344D),
        accent = Color(0xFF283240)
    )
    ThemeMode.Quartz -> ThemeSchemePreview(
        mode = mode,
        label = "Quartz",
        background = Color(0xFFEDF3FA),
        surface = Color(0xE6FFFFFF),
        primary = QuartzColors.primary,
        onSurface = Color(0xFF0F172A),
        onPrimary = Color.White,
        secondary = Color(0xFFDCEBFF),
        accent = Color(0xFFE2E8F0)
    )
}

@Composable
fun GlassBackground(mode: GlassMode) {
    if (mode == GlassMode.None) return

    val obsidian = mode == GlassMode.Obsidian
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Luminous atmospheric canvas backdrop
        drawRect(
            brush = Brush.linearGradient(
                colors = if (obsidian) {
                    listOf(Color(0xFF0D1420), Color(0xFF070A0F), Color(0xFF101926))
                } else {
                    listOf(Color(0xFFF4F8FC), Color(0xFFEAF1FA), Color(0xFFF6F9FE))
                },
                start = Offset.Zero,
                end = Offset(w, h)
            )
        )

        // Top-left cool aura
        drawRect(
            brush = Brush.radialGradient(
                colors = if (obsidian) {
                    listOf(Color(0xFF10B981).copy(alpha = 0.22f), Color.Transparent)
                } else {
                    listOf(Color(0xFF38BDF8).copy(alpha = 0.22f), Color.Transparent)
                },
                center = Offset(w * 0.14f, h * 0.12f),
                radius = maxOf(w, h) * 0.62f
            )
        )

        // Mid-right atmospheric accent glow
        drawRect(
            brush = Brush.radialGradient(
                colors = if (obsidian) {
                    listOf(Color(0xFF3B82F6).copy(alpha = 0.20f), Color.Transparent)
                } else {
                    listOf(Color(0xFF818CF8).copy(alpha = 0.16f), Color.Transparent)
                },
                center = Offset(w * 0.88f, h * 0.44f),
                radius = maxOf(w, h) * 0.58f
            )
        )

        // Bottom-left deep chromatic reflection
        drawRect(
            brush = Brush.radialGradient(
                colors = if (obsidian) {
                    listOf(Color(0xFF8B5CF6).copy(alpha = 0.14f), Color.Transparent)
                } else {
                    listOf(Color(0xFF2DD4BF).copy(alpha = 0.15f), Color.Transparent)
                },
                center = Offset(w * 0.20f, h * 0.86f),
                radius = maxOf(w, h) * 0.65f
            )
        )

        // Soft top-down specular diffusion
        drawRect(
            brush = Brush.verticalGradient(
                colors = if (obsidian) {
                    listOf(Color.White.copy(alpha = 0.04f), Color.Transparent, Color.Black.copy(alpha = 0.20f))
                } else {
                    listOf(Color.White.copy(alpha = 0.45f), Color.Transparent, Color(0xFFCBD5E1).copy(alpha = 0.14f))
                }
            )
        )
    }
}

fun glassFallbackSurfaceColor(mode: GlassMode): Color = when (mode) {
    GlassMode.Obsidian -> Color(0xFF0A0F17)
    GlassMode.Quartz -> Color(0xFFEDF4FC)
    GlassMode.None -> Color.Transparent
}

/**
 * Heavily frosted, non-transparent blurred atmospheric backdrop for full-screen call overlays
 * in Glass themes so underlying UI layers cannot show through sharply or conflict visually.
 */
@Composable
fun GlassCallBackdrop(
    mode: GlassMode,
    modifier: Modifier = Modifier
) {
    if (mode == GlassMode.None) return

    val obsidian = mode == GlassMode.Obsidian
    Box(modifier = modifier.fillMaxSize()) {
        // High-opacity frosted scrim over any underlying screen blur
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    if (obsidian) Color(0xEC080D14) else Color(0xECEDF4FC)
                )
        )

        // Large heavily-blurred atmospheric chromatic orbs
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .blur(72.dp, BlurredEdgeTreatment.Rectangle)
        ) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            drawRect(
                brush = Brush.radialGradient(
                    colors = if (obsidian) {
                        listOf(Color(0xFF10B981).copy(alpha = 0.30f), Color.Transparent)
                    } else {
                        listOf(Color(0xFF38BDF8).copy(alpha = 0.30f), Color.Transparent)
                    },
                    center = Offset(w * 0.16f, h * 0.16f),
                    radius = maxOf(w, h) * 0.62f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = if (obsidian) {
                        listOf(Color(0xFF3B82F6).copy(alpha = 0.28f), Color.Transparent)
                    } else {
                        listOf(Color(0xFF818CF8).copy(alpha = 0.22f), Color.Transparent)
                    },
                    center = Offset(w * 0.86f, h * 0.45f),
                    radius = maxOf(w, h) * 0.58f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = if (obsidian) {
                        listOf(Color(0xFF8B5CF6).copy(alpha = 0.22f), Color.Transparent)
                    } else {
                        listOf(Color(0xFF2DD4BF).copy(alpha = 0.22f), Color.Transparent)
                    },
                    center = Offset(w * 0.24f, h * 0.84f),
                    radius = maxOf(w, h) * 0.65f
                )
            )
        }

        // Frosted top-down diffusion veil for crisp foreground contrast
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = if (obsidian) {
                            listOf(
                                Color.White.copy(alpha = 0.06f),
                                Color(0xFF0A0F17).copy(alpha = 0.18f),
                                Color.Black.copy(alpha = 0.34f)
                            )
                        } else {
                            listOf(
                                Color.White.copy(alpha = 0.48f),
                                Color(0xFFF3F8FE).copy(alpha = 0.26f),
                                Color(0xFFDCE7F5).copy(alpha = 0.42f)
                            )
                        }
                    )
                )
        )
    }
}

/**
 * Frosted glass button backdrop with soft blurred interior and feathered blurred edges.
 * Render behind crisp foreground Icon/Text so button content stays sharp.
 */
@Composable
fun GlassBlurredButtonBackdrop(
    shape: Shape = CircleShape,
    modifier: Modifier = Modifier,
    alpha: Float = LocalGlassAlpha.current,
    tintColor: Color? = null,
    isActive: Boolean = false,
    activeTintAlpha: Float = 0.28f,
    fillBlurRadius: Dp = 10.dp,
    edgeBlurRadius: Dp = 14.dp,
    rimBlurRadius: Dp = 3.dp
) {
    val mode = LocalGlassMode.current
    if (mode == GlassMode.None) return

    val isQuartz = mode == GlassMode.Quartz
    val topAlpha = if (isQuartz) (alpha + 0.14f).coerceAtMost(0.90f) else (alpha * 0.88f).coerceIn(0.32f, 0.82f)
    val bottomAlpha = if (isQuartz) (alpha - 0.08f).coerceAtLeast(0.28f) else (alpha * 0.64f).coerceIn(0.24f, 0.68f)

    val frostBrush = if (isQuartz) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = topAlpha),
                Color(0xFFEAF2FB).copy(alpha = bottomAlpha)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF2D3746).copy(alpha = topAlpha),
                Color(0xFF151B24).copy(alpha = bottomAlpha)
            )
        )
    }

    val haloColor = when {
        isActive && tintColor != null -> tintColor.copy(alpha = (activeTintAlpha * 1.15f).coerceIn(0.18f, 0.48f))
        isQuartz -> Color(0xFF94A3B8).copy(alpha = 0.24f)
        else -> Color.White.copy(alpha = 0.14f)
    }

    val softRimBrush = when {
        isActive && tintColor != null -> Brush.verticalGradient(
            colors = listOf(
                tintColor.copy(alpha = 0.65f),
                tintColor.copy(alpha = 0.22f)
            )
        )
        isQuartz -> Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.85f),
                Color(0xFF64748B).copy(alpha = 0.16f)
            )
        )
        else -> Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.34f),
                Color.White.copy(alpha = 0.06f)
            )
        )
    }

    Box(modifier = modifier) {
        // 1. Diffused outer edge blur halo
        Box(
            modifier = Modifier
                .fillMaxSize()
                .blur(edgeBlurRadius, BlurredEdgeTreatment.Unbounded)
                .background(haloColor, shape)
        )
        // 2. Blurred frosted button fill (feathered edges)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .blur(fillBlurRadius, BlurredEdgeTreatment.Unbounded)
                .background(frostBrush, shape)
                .then(
                    if (isActive && tintColor != null) {
                        Modifier.background(tintColor.copy(alpha = activeTintAlpha), shape)
                    } else Modifier
                )
        )
        // 3. Soft blurred specular glass rim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .blur(rimBlurRadius, BlurredEdgeTreatment.Unbounded)
                .border(1.25.dp, softRimBrush, shape)
        )
    }
}

/**
 * Colored glass action button backdrop (e.g. End Call, Answer, Call) with blurred body and blurred edges.
 */
@Composable
fun GlassColoredButtonBackdrop(
    color: Color,
    shape: Shape = CircleShape,
    modifier: Modifier = Modifier,
    fillBlurRadius: Dp = 6.dp,
    edgeBlurRadius: Dp = 14.dp,
    rimBlurRadius: Dp = 2.5.dp
) {
    val mode = LocalGlassMode.current
    if (mode == GlassMode.None) {
        Box(modifier = modifier.clip(shape).background(color))
        return
    }

    val bodyBrush = Brush.verticalGradient(
        colors = listOf(
            color.copy(alpha = 0.92f),
            color.copy(alpha = 0.78f)
        )
    )
    val specularRim = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.62f),
            Color.White.copy(alpha = 0.10f)
        )
    )

    Box(modifier = modifier) {
        // 1. Colored blurred edge glow
        Box(
            modifier = Modifier
                .fillMaxSize()
                .blur(edgeBlurRadius, BlurredEdgeTreatment.Unbounded)
                .background(color.copy(alpha = 0.44f), shape)
        )
        // 2. Softened blurred button body
        Box(
            modifier = Modifier
                .fillMaxSize()
                .blur(fillBlurRadius, BlurredEdgeTreatment.Unbounded)
                .background(bodyBrush, shape)
        )
        // 3. Soft blurred glass rim highlight
        Box(
            modifier = Modifier
                .fillMaxSize()
                .blur(rimBlurRadius, BlurredEdgeTreatment.Unbounded)
                .border(1.2.dp, specularRim, shape)
        )
    }
}

/**
 * Blurred frosted surface backdrop for cards/headers/floating bars without blurring child text.
 */
@Composable
fun GlassBlurredSurfaceBackdrop(
    shape: Shape = RoundedCornerShape(24.dp),
    modifier: Modifier = Modifier,
    alpha: Float = LocalGlassAlpha.current,
    fillBlurRadius: Dp = 10.dp,
    edgeBlurRadius: Dp = 16.dp
) {
    GlassBlurredButtonBackdrop(
        shape = shape,
        modifier = modifier,
        alpha = alpha,
        fillBlurRadius = fillBlurRadius,
        edgeBlurRadius = edgeBlurRadius,
        rimBlurRadius = 2.5.dp
    )
}

/**
 * Applies multi-layered Apple-style Liquid Glassmorphism (Frosted gradient sheen + Specular rim border).
 */
@Composable
fun Modifier.glass(
    shape: Shape = RoundedCornerShape(16.dp),
    borderWidth: Dp = 0.65.dp,
    alpha: Float = LocalGlassAlpha.current
): Modifier {
    val mode = LocalGlassMode.current
    if (mode == GlassMode.None) return this

    val isQuartz = mode == GlassMode.Quartz
    val topAlpha = if (isQuartz) (alpha + 0.16f).coerceAtMost(0.92f) else (alpha * 0.90f).coerceIn(0.32f, 0.85f)
    val bottomAlpha = if (isQuartz) (alpha - 0.06f).coerceAtLeast(0.30f) else (alpha * 0.68f).coerceIn(0.24f, 0.72f)

    val frostBrush = if (isQuartz) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = topAlpha),
                Color(0xFFF3F7FC).copy(alpha = bottomAlpha)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF27303D).copy(alpha = topAlpha),
                Color(0xFF141922).copy(alpha = bottomAlpha)
            )
        )
    }

    val specularBorder = if (isQuartz) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.78f),
                Color(0xFF0F172A).copy(alpha = 0.08f)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.24f),
                Color.White.copy(alpha = 0.05f)
            )
        )
    }

    return this
        .clip(shape)
        .background(frostBrush, shape)
        .border(borderWidth, specularBorder, shape)
}

/**
 * Translucent frosted glass header bar with only a crisp thin bottom specular hairline.
 */
@Composable
fun Modifier.glassTopBar(borderWidth: Dp = 0.5.dp): Modifier {
    val mode = LocalGlassMode.current
    if (mode == GlassMode.None) return this

    val isQuartz = mode == GlassMode.Quartz
    val fillBrush = if (isQuartz) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.78f),
                Color(0xFFF1F5FA).copy(alpha = 0.62f)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF1B222C).copy(alpha = 0.76f),
                Color(0xFF12171E).copy(alpha = 0.62f)
            )
        )
    }
    val hairline = if (isQuartz) Color(0xFF0F172A).copy(alpha = 0.10f) else Color.White.copy(alpha = 0.14f)

    return this
        .background(fillBrush)
        .drawBehind {
            val stroke = borderWidth.toPx()
            drawLine(
                color = hairline,
                start = Offset(0f, size.height - stroke / 2f),
                end = Offset(size.width, size.height - stroke / 2f),
                strokeWidth = stroke
            )
        }
}

/**
 * Translucent frosted bottom panel (e.g. dialpad drawer) with a crisp thin top specular rim.
 */
@Composable
fun Modifier.glassBottomPanel(borderWidth: Dp = 0.5.dp): Modifier {
    val mode = LocalGlassMode.current
    if (mode == GlassMode.None) return this

    val isQuartz = mode == GlassMode.Quartz
    val fillBrush = if (isQuartz) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.72f),
                Color(0xFFEEF3FA).copy(alpha = 0.84f)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF1A212B).copy(alpha = 0.72f),
                Color(0xFF10151C).copy(alpha = 0.84f)
            )
        )
    }
    val topRim = if (isQuartz) Color.White.copy(alpha = 0.90f) else Color.White.copy(alpha = 0.18f)

    return this
        .background(fillBrush)
        .drawBehind {
            val stroke = borderWidth.toPx()
            drawLine(
                color = topRim,
                start = Offset(0f, stroke / 2f),
                end = Offset(size.width, stroke / 2f),
                strokeWidth = stroke
            )
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun glassTopBarColors(): TopAppBarColors {
    val isGlass = LocalGlassMode.current != GlassMode.None
    return if (isGlass) {
        TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
            actionIconContentColor = MaterialTheme.colorScheme.onSurface
        )
    } else {
        TopAppBarDefaults.topAppBarColors()
    }
}

@Composable
fun IPDialTheme(
    themeMode: ThemeMode = ThemeMode.System,
    fontMultiplier: Float = 1.0f,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val context = androidx.compose.ui.platform.LocalContext.current
    val clampedFont = fontMultiplier.coerceAtMost(1.25f)

    val colors = when (themeMode) {
        ThemeMode.Light -> LightColors
        ThemeMode.Dark -> DarkColors
        ThemeMode.Quartz -> QuartzColors
        ThemeMode.Obsidian -> ObsidianColors
        ThemeMode.GlassAuto -> if (systemDark) ObsidianColors else QuartzColors
        ThemeMode.Dynamic -> if (Build.VERSION.SDK_INT >= 31)
            (if (systemDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context))
        else LightColors
        ThemeMode.System -> if (Build.VERSION.SDK_INT >= 31)
            (if (systemDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context))
        else if (systemDark) DarkColors else LightColors
    }

    val glassMode = resolveGlassMode(themeMode, systemDark)

    val isLight = when (themeMode) {
        ThemeMode.Light, ThemeMode.Quartz -> true
        ThemeMode.Dark, ThemeMode.Obsidian -> false
        ThemeMode.System, ThemeMode.Dynamic, ThemeMode.GlassAuto -> !systemDark
    }

    val multiplier = if (clampedFont.isFinite() && clampedFont > 0f) clampedFont else 1.0f

    val scaledTypography = if (multiplier != 1.0f) {
        Typography(
            displayLarge = scaleTextStyle(IPDialTypography.displayLarge, multiplier),
            displayMedium = scaleTextStyle(IPDialTypography.displayMedium, multiplier),
            displaySmall = scaleTextStyle(IPDialTypography.displaySmall, multiplier),
            headlineLarge = scaleTextStyle(IPDialTypography.headlineLarge, multiplier),
            headlineMedium = scaleTextStyle(IPDialTypography.headlineMedium, multiplier),
            headlineSmall = scaleTextStyle(IPDialTypography.headlineSmall, multiplier),
            titleLarge = scaleTextStyle(IPDialTypography.titleLarge, multiplier),
            titleMedium = scaleTextStyle(IPDialTypography.titleMedium, multiplier),
            titleSmall = scaleTextStyle(IPDialTypography.titleSmall, multiplier),
            bodyLarge = scaleTextStyle(IPDialTypography.bodyLarge, multiplier),
            bodyMedium = scaleTextStyle(IPDialTypography.bodyMedium, multiplier),
            bodySmall = scaleTextStyle(IPDialTypography.bodySmall, multiplier),
            labelLarge = scaleTextStyle(IPDialTypography.labelLarge, multiplier),
            labelMedium = scaleTextStyle(IPDialTypography.labelMedium, multiplier),
            labelSmall = scaleTextStyle(IPDialTypography.labelSmall, multiplier),
        )
    } else IPDialTypography

    // Status/nav bar icon tint
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        androidx.compose.runtime.SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
            val insetsController = androidx.core.view.WindowInsetsControllerCompat(window, window.decorView)
            insetsController.isAppearanceLightStatusBars = isLight
            insetsController.isAppearanceLightNavigationBars = isLight
        }
    }

    CompositionLocalProvider(
        LocalGlassMode provides glassMode,
        LocalGlassAlpha provides (if (glassMode != GlassMode.None) 0.62f else 0f)
    ) {
        MaterialTheme(
            colorScheme = colors,
            typography  = scaledTypography,
            shapes      = IPDialShapes
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                GlassBackground(mode = glassMode)
                content()
            }
        }
    }
}

private fun scaleTextStyle(style: TextStyle, multiplier: Float): TextStyle {
    val fontSize: TextUnit = style.fontSize
    return if (fontSize.isUnspecified) style
    else style.copy(fontSize = fontSize * multiplier)
}
