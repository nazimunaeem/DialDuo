package com.ipdial.ui.theme

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import androidx.core.view.WindowInsetsControllerCompat
import com.ipdial.data.model.ThemeMode

enum class GlassMode { None, Obsidian, Quartz }
val LocalGlassMode = staticCompositionLocalOf { GlassMode.None }
val LocalGlassAlpha = staticCompositionLocalOf { 0.65f }
val LocalIsDarkTheme = staticCompositionLocalOf { false }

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

private data class PastelGlassButtonSpec(
    val gradientColors: List<Color>,
    val shadowColor: Color,
    val rimColors: List<Color>,
    val innerRimColors: List<Color>,
    val contentColor: Color
)

private fun resolvePastelGlassSpec(baseColor: Color, isQuartz: Boolean): PastelGlassButtonSpec {
    val r = baseColor.red
    val g = baseColor.green
    val b = baseColor.blue

    return when {
        // Green family (Call, Answer, Online) -> luminous saturated emerald glass + crisp sharp glass edge
        g > r * 1.15f && g >= b -> PastelGlassButtonSpec(
            gradientColors = if (isQuartz) {
                listOf(
                    Color(0xFF4BE08B).copy(alpha = 0.94f),
                    Color(0xFF27C86B).copy(alpha = 0.92f),
                    Color(0xFF16AE58).copy(alpha = 0.93f)
                )
            } else {
                listOf(
                    Color(0xFF5EEB9C).copy(alpha = 0.92f),
                    Color(0xFF2FD075).copy(alpha = 0.90f),
                    Color(0xFF1BB75E).copy(alpha = 0.90f)
                )
            },
            shadowColor = Color(0xFF059669).copy(alpha = if (isQuartz) 0.30f else 0.36f),
            rimColors = if (isQuartz) {
                listOf(
                    Color.White.copy(alpha = 0.98f),
                    Color(0xFF059669).copy(alpha = 0.84f),
                    Color(0xFF047857).copy(alpha = 0.90f)
                )
            } else {
                listOf(
                    Color.White.copy(alpha = 0.94f),
                    Color(0xFF6EE7B7).copy(alpha = 0.78f),
                    Color(0xFF10B981).copy(alpha = 0.85f)
                )
            },
            innerRimColors = listOf(
                Color.White.copy(alpha = if (isQuartz) 0.72f else 0.56f),
                Color.Transparent,
                Color(0xFFA7F3D0).copy(alpha = 0.42f)
            ),
            contentColor = Color(0xFF022C16)
        )
        // Red / Coral family (End Call, Decline) -> frosted blush-coral gradient + sharp rose glass edge
        r > g * 1.3f && r > b * 1.15f && g < 0.45f -> PastelGlassButtonSpec(
            gradientColors = if (isQuartz) {
                listOf(
                    Color(0xFFFFB3C1).copy(alpha = 0.95f),
                    Color(0xFFFFCBD6).copy(alpha = 0.92f),
                    Color(0xFFFFDCE4).copy(alpha = 0.90f)
                )
            } else {
                listOf(
                    Color(0xFFFFACC0).copy(alpha = 0.92f),
                    Color(0xFFFFC5D2).copy(alpha = 0.89f),
                    Color(0xFFFFDAE3).copy(alpha = 0.88f)
                )
            },
            shadowColor = Color(0xFFF43F5E).copy(alpha = if (isQuartz) 0.24f else 0.30f),
            rimColors = if (isQuartz) {
                listOf(
                    Color.White.copy(alpha = 0.98f),
                    Color(0xFFE11D48).copy(alpha = 0.48f),
                    Color(0xFFFB7185).copy(alpha = 0.62f)
                )
            } else {
                listOf(
                    Color.White.copy(alpha = 0.94f),
                    Color(0xFFFDA4AF).copy(alpha = 0.62f),
                    Color.White.copy(alpha = 0.68f)
                )
            },
            innerRimColors = listOf(
                Color.White.copy(alpha = 0.65f),
                Color.Transparent,
                Color(0xFFFFE4E6).copy(alpha = 0.40f)
            ),
            contentColor = Color(0xFF881337)
        )
        // Warm orange / peach family (Banglalink, Warm actions) -> pastel peach-apricot + crisp glass edge
        r > 0.7f && g in 0.25f..0.72f && b < 0.35f -> PastelGlassButtonSpec(
            gradientColors = listOf(
                Color(0xFFFFD8B0).copy(alpha = 0.95f),
                Color(0xFFFFE4C9).copy(alpha = 0.91f),
                Color(0xFFFFEFDC).copy(alpha = 0.89f)
            ),
            shadowColor = Color(0xFFF97316).copy(alpha = if (isQuartz) 0.20f else 0.28f),
            rimColors = listOf(
                Color.White.copy(alpha = 0.96f),
                Color(0xFFEA580C).copy(alpha = if (isQuartz) 0.45f else 0.55f),
                Color.White.copy(alpha = 0.72f)
            ),
            innerRimColors = listOf(
                Color.White.copy(alpha = 0.65f),
                Color.Transparent,
                Color(0xFFFFEDD5).copy(alpha = 0.40f)
            ),
            contentColor = Color(0xFF9A3412)
        )
        // Primary / Sky / Periwinkle family -> pastel sky-lavender frosted gradient + crisp glass edge
        else -> PastelGlassButtonSpec(
            gradientColors = listOf(
                Color(0xFFCDE4FF).copy(alpha = 0.95f),
                Color(0xFFDFEEFF).copy(alpha = 0.91f),
                Color(0xFFEAE5FF).copy(alpha = 0.89f)
            ),
            shadowColor = Color(0xFF3B82F6).copy(alpha = if (isQuartz) 0.24f else 0.30f),
            rimColors = listOf(
                Color.White.copy(alpha = 0.96f),
                Color(0xFF2563EB).copy(alpha = if (isQuartz) 0.42f else 0.52f),
                Color.White.copy(alpha = 0.74f)
            ),
            innerRimColors = listOf(
                Color.White.copy(alpha = 0.68f),
                Color.Transparent,
                Color(0xFFDBEAFE).copy(alpha = 0.42f)
            ),
            contentColor = Color(0xFF1E3A8A)
        )
    }
}

/**
 * Returns the crisp, high-contrast foreground icon/label color paired with [GlassColoredButtonBackdrop]
 * so pastel frosted buttons in Glass themes always maintain >= 8:1 contrast.
 */
@Composable
fun glassColoredButtonContentColor(baseColor: Color): Color {
    val mode = LocalGlassMode.current
    if (mode == GlassMode.None) return Color.White
    return resolvePastelGlassSpec(baseColor, isQuartz = mode == GlassMode.Quartz).contentColor
}

/**
 * Minimalist pastel frosted glass button backdrop with soft multi-hue gradient,
 * subtle smooth BlurMaskFilter depth shadow, and delicate light rim (no harsh edges).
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
    val topAlpha = if (isQuartz) (alpha + 0.24f).coerceIn(0.82f, 0.96f) else (alpha * 0.72f).coerceIn(0.36f, 0.62f)
    val midAlpha = if (isQuartz) (alpha + 0.16f).coerceIn(0.76f, 0.92f) else (alpha * 0.62f).coerceIn(0.30f, 0.54f)
    val bottomAlpha = if (isQuartz) (alpha + 0.12f).coerceIn(0.72f, 0.90f) else (alpha * 0.56f).coerceIn(0.26f, 0.48f)

    val activeTint = if (isActive && tintColor != null) tintColor else null

    val frostBrush = if (isQuartz) {
        val c1 = Color(0xFFFFFFFF).copy(alpha = topAlpha)
        val c2 = Color(0xFFEDF4FF).copy(alpha = midAlpha) // whisper pastel sky
        val c3 = Color(0xFFF3EEFF).copy(alpha = bottomAlpha) // whisper pastel lavender
        if (activeTint != null) {
            val blend = (activeTintAlpha * 0.85f).coerceIn(0.18f, 0.42f)
            Brush.linearGradient(
                colors = listOf(
                    lerp(c1, activeTint.copy(alpha = 0.94f), blend * 0.75f),
                    lerp(c2, activeTint.copy(alpha = 0.92f), blend),
                    lerp(c3, Color(0xFFEAFBF5).copy(alpha = 0.90f), blend * 0.8f)
                )
            )
        } else {
            Brush.linearGradient(colors = listOf(c1, c2, c3))
        }
    } else {
        // Luminous airy pastel-frosted mist over Obsidian without heavy dark slabs
        val c1 = Color(0xFF64748B).copy(alpha = topAlpha)
        val c2 = Color(0xFF475569).copy(alpha = midAlpha)
        val c3 = Color(0xFF3B485E).copy(alpha = bottomAlpha)
        if (activeTint != null) {
            val blend = (activeTintAlpha * 0.95f).coerceIn(0.20f, 0.44f)
            Brush.linearGradient(
                colors = listOf(
                    lerp(c1, activeTint.copy(alpha = 0.55f), blend),
                    lerp(c2, activeTint.copy(alpha = 0.45f), blend),
                    lerp(c3, Color(0xFF93C5FD).copy(alpha = 0.28f), 0.35f)
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    lerp(c1, Color(0xFF93C5FD).copy(alpha = 0.42f), 0.26f),
                    lerp(c2, Color(0xFFC4B5FD).copy(alpha = 0.36f), 0.22f),
                    lerp(c3, Color(0xFF6EE7B7).copy(alpha = 0.30f), 0.16f)
                )
            )
        }
    }

    val sheenBrush = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = if (isQuartz) 0.52f else 0.16f),
            Color.Transparent
        )
    )

    val depthShadowColor = when {
        activeTint != null -> activeTint.copy(alpha = if (isQuartz) 0.22f else 0.28f)
        isQuartz -> Color(0xFF94A3B8).copy(alpha = 0.18f)
        else -> Color(0xFF0F172A).copy(alpha = 0.30f)
    }

    val auraGlowColor = when {
        activeTint != null -> activeTint.copy(alpha = if (isQuartz) 0.16f else 0.22f)
        isQuartz -> Color(0xFFBAE6FD).copy(alpha = 0.22f)
        else -> Color(0xFF93C5FD).copy(alpha = 0.12f)
    }

    val silkyRimBrush = when {
        activeTint != null -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.92f),
                activeTint.copy(alpha = if (isQuartz) 0.42f else 0.55f),
                Color.White.copy(alpha = 0.62f)
            )
        )
        isQuartz -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.95f),
                Color(0xFFDBEAFE).copy(alpha = 0.55f),
                Color.White.copy(alpha = 0.72f)
            )
        )
        else -> Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.44f),
                Color(0xFF93C5FD).copy(alpha = 0.22f),
                Color.White.copy(alpha = 0.28f)
            )
        )
    }

    val shadowBlur = edgeBlurRadius.coerceIn(8.dp, 16.dp)
    val rimStroke = (rimBlurRadius.value * 0.26f).coerceIn(0.65f, 0.85f).dp

    Box(modifier = modifier) {
        // Smooth subtle depth shadow + whisper-soft pastel aura behind the button
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0f)
                .drawWithCache {
                    val outline = shape.createOutline(size, layoutDirection, this)
                    val path = Path().apply { addOutline(outline) }.asAndroidPath()
                    val offsetY = 2.5.dp.toPx()
                    val shadowPaint = android.graphics.Paint().apply {
                        isAntiAlias = true
                        style = android.graphics.Paint.Style.FILL
                        color = depthShadowColor.toArgb()
                        maskFilter = android.graphics.BlurMaskFilter(
                            shadowBlur.toPx(),
                            android.graphics.BlurMaskFilter.Blur.NORMAL
                        )
                    }
                    val auraPaint = android.graphics.Paint().apply {
                        isAntiAlias = true
                        style = android.graphics.Paint.Style.STROKE
                        strokeWidth = 2.5.dp.toPx()
                        color = auraGlowColor.toArgb()
                        maskFilter = android.graphics.BlurMaskFilter(
                            (shadowBlur * 0.75f).toPx(),
                            android.graphics.BlurMaskFilter.Blur.NORMAL
                        )
                    }
                    onDrawBehind {
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.save()
                            canvas.nativeCanvas.translate(0f, offsetY)
                            canvas.nativeCanvas.drawPath(path, shadowPaint)
                            canvas.nativeCanvas.restore()
                            canvas.nativeCanvas.drawPath(path, auraPaint)
                        }
                    }
                }
        )
        // Frosted pastel body + delicate top sheen + smooth light rim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0.5f)
                .clip(shape)
                .background(frostBrush, shape)
                .background(sheenBrush, shape)
                .border(rimStroke, silkyRimBrush, shape)
        )
    }
}

/**
 * Pastel frosted glass action button backdrop (e.g. Call, Answer, End Call, Decline)
 * featuring soft pastel gradients, subtle smooth shadow for depth, and light silky edges.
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

    val isQuartz = mode == GlassMode.Quartz
    val spec = resolvePastelGlassSpec(color, isQuartz = isQuartz)
    val bodyBrush = Brush.linearGradient(colors = spec.gradientColors)
    val sheenBrush = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = if (isQuartz) 0.42f else 0.34f),
            Color.White.copy(alpha = 0.06f),
            Color.Transparent
        )
    )
    val sharpOuterRimBrush = Brush.linearGradient(colors = spec.rimColors)
    val innerCatchlightBrush = Brush.linearGradient(colors = spec.innerRimColors)
    val outerRimWidth = if (isQuartz) 1.4.dp else 1.15.dp
    val shadowBlur = edgeBlurRadius.coerceIn(10.dp, 18.dp)

    Box(modifier = modifier) {
        // Subtle smooth ambient depth shadow behind button (zero jagged edges)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0f)
                .drawWithCache {
                    val outline = shape.createOutline(size, layoutDirection, this)
                    val path = Path().apply { addOutline(outline) }.asAndroidPath()
                    val offsetY = 3.dp.toPx()
                    val shadowPaint = android.graphics.Paint().apply {
                        isAntiAlias = true
                        style = android.graphics.Paint.Style.FILL
                        setColor(spec.shadowColor.toArgb())
                        maskFilter = android.graphics.BlurMaskFilter(
                            shadowBlur.toPx(),
                            android.graphics.BlurMaskFilter.Blur.NORMAL
                        )
                    }
                    onDrawBehind {
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.save()
                            canvas.nativeCanvas.translate(0f, offsetY)
                            canvas.nativeCanvas.drawPath(path, shadowPaint)
                            canvas.nativeCanvas.restore()
                        }
                    }
                }
        )
        // Rounded frosted gradient body + dual-layer sharp glass bevel edge
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0.5f)
                .clip(shape)
                .background(bodyBrush, shape)
                .background(sheenBrush, shape)
                .border(outerRimWidth, sharpOuterRimBrush, shape)
                .padding(outerRimWidth)
                .border(0.75.dp, innerCatchlightBrush, shape)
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
 * Rounded pastel frosted glass action button for Glass themes, falling back cleanly to Material 3
 * Button / FilledTonalButton / OutlinedButton in non-glass themes.
 */
@Composable
fun GlassAdaptiveButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    tonal: Boolean = false,
    outlined: Boolean = false,
    shape: Shape = RoundedCornerShape(50),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val glassMode = LocalGlassMode.current
    if (glassMode == GlassMode.None) {
        when {
            outlined -> OutlinedButton(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                shape = shape,
                contentPadding = contentPadding,
                content = content
            )
            tonal -> FilledTonalButton(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                shape = shape,
                contentPadding = contentPadding,
                content = content
            )
            else -> Button(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                shape = shape,
                colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                contentPadding = contentPadding,
                content = content
            )
        }
        return
    }

    val isQuartz = glassMode == GlassMode.Quartz
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.965f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "glass_btn_scale"
    )

    val glassShape = RoundedCornerShape(50)
    val contentInk = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.42f)
        tonal || outlined -> if (isQuartz) Color(0xFF0F172A) else Color(0xFFF8FAFC)
        else -> glassColoredButtonContentColor(accentColor)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .defaultMinSize(minWidth = 64.dp, minHeight = 48.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
                alpha = if (enabled) 1f else 0.58f
            }
    ) {
        if (tonal || outlined) {
            GlassBlurredButtonBackdrop(
                shape = glassShape,
                modifier = Modifier.matchParentSize().zIndex(0f),
                alpha = if (outlined) 0.68f else 0.82f,
                tintColor = accentColor,
                isActive = !outlined,
                activeTintAlpha = 0.16f
            )
        } else {
            GlassColoredButtonBackdrop(
                color = accentColor,
                shape = glassShape,
                modifier = Modifier.matchParentSize().zIndex(0f)
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .zIndex(1f)
                .clip(glassShape)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true)
                ) { onClick() }
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .zIndex(2f)
                .padding(contentPadding)
        ) {
            CompositionLocalProvider(LocalContentColor provides contentInk) {
                ProvideTextStyle(
                    MaterialTheme.typography.labelLarge.copy(
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                        letterSpacing = 0.25.sp
                    )
                ) {
                    content()
                }
            }
        }
    }
}

fun glassMenuContainerColor(mode: GlassMode, fallback: Color): Color = when (mode) {
    GlassMode.Quartz -> Color(0xDDF4F8FD)
    GlassMode.Obsidian -> Color(0xD6141C26)
    GlassMode.None -> fallback
}

fun glassMenuScrimColor(mode: GlassMode, fallback: Color): Color = when (mode) {
    GlassMode.Quartz -> Color(0x360F172A)
    GlassMode.Obsidian -> Color(0x70000000)
    GlassMode.None -> fallback
}

fun glassMenuBorderStroke(mode: GlassMode): BorderStroke? = when (mode) {
    GlassMode.Quartz -> BorderStroke(
        width = 1.dp,
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.96f),
                Color(0xFF64748B).copy(alpha = 0.24f),
                Color.White.copy(alpha = 0.72f)
            )
        )
    )
    GlassMode.Obsidian -> BorderStroke(
        width = 1.dp,
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.44f),
                Color.White.copy(alpha = 0.12f),
                Color.White.copy(alpha = 0.26f)
            )
        )
    )
    GlassMode.None -> null
}

/**
 * Configures transparent edge-to-edge nav bar styling plus API 31+ window background blur behind modal glass sheets.
 */
@Composable
fun ConfigureGlassSheetWindow(
    isLightBackground: Boolean,
    enableGlassBlur: Boolean
) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val sheetWindow = remember(view) {
        (view.parent as? DialogWindowProvider)?.window
            ?: (view.context as? android.app.Activity)?.window
    }
    LaunchedEffect(sheetWindow, isLightBackground, enableGlassBlur) {
        val window = sheetWindow ?: return@LaunchedEffect
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        if (enableGlassBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply {
                    blurBehindRadius = 48
                }
                window.setBackgroundBlurRadius(56)
            }
        }
        val insetsController = WindowInsetsControllerCompat(window, window.decorView)
        insetsController.isAppearanceLightNavigationBars = isLightBackground
    }
}

/**
 * Material 3 DropdownMenu styled as a frosted blurred glass menu with sharp specular border in Glass themes.
 */
@Composable
fun GlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    scrollState: ScrollState = rememberScrollState(),
    properties: PopupProperties = PopupProperties(focusable = true),
    content: @Composable ColumnScope.() -> Unit
) {
    val mode = LocalGlassMode.current
    val isGlass = mode != GlassMode.None
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        offset = offset,
        scrollState = scrollState,
        properties = properties,
        shape = if (isGlass) RoundedCornerShape(18.dp) else MenuDefaults.shape,
        containerColor = glassMenuContainerColor(mode, MenuDefaults.containerColor),
        tonalElevation = if (isGlass) 0.dp else MenuDefaults.TonalElevation,
        shadowElevation = if (isGlass) 14.dp else MenuDefaults.ShadowElevation,
        border = glassMenuBorderStroke(mode),
        content = content
    )
}

/**
 * Applies smooth frosted glassmorphism (Soft pastel gradient sheen + Subtle depth shadow + Silky light rim).
 */
@Composable
fun Modifier.glass(
    shape: Shape = RoundedCornerShape(16.dp),
    borderWidth: Dp = 0.8.dp,
    alpha: Float = LocalGlassAlpha.current
): Modifier {
    val mode = LocalGlassMode.current
    if (mode == GlassMode.None) return this

    val isQuartz = mode == GlassMode.Quartz
    val topAlpha = if (isQuartz) (alpha + 0.22f).coerceAtMost(0.94f) else (alpha * 0.72f).coerceIn(0.32f, 0.62f)
    val bottomAlpha = if (isQuartz) (alpha + 0.08f).coerceAtMost(0.88f) else (alpha * 0.56f).coerceIn(0.24f, 0.52f)

    val frostBrush = if (isQuartz) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = topAlpha),
                Color(0xFFEDF5FF).copy(alpha = bottomAlpha),
                Color(0xFFF3EEFF).copy(alpha = bottomAlpha)
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color(0xFF475569).copy(alpha = topAlpha),
                Color(0xFF334155).copy(alpha = bottomAlpha),
                Color(0xFF283548).copy(alpha = bottomAlpha)
            )
        )
    }

    val blurryHaloColor = if (isQuartz) {
        Color(0xFF94A3B8).copy(alpha = 0.16f)
    } else {
        Color(0xFF0F172A).copy(alpha = 0.28f)
    }
    val blurryHighlightColor = if (isQuartz) {
        Color(0xFFBAE6FD).copy(alpha = 0.22f)
    } else {
        Color(0xFF93C5FD).copy(alpha = 0.12f)
    }

    val sharpBorderWidth = if (borderWidth > 0.dp) borderWidth.coerceIn(0.65.dp, 0.85.dp) else 0.dp
    val sharpSpecularBorder = if (isQuartz) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.94f),
                Color(0xFFDBEAFE).copy(alpha = 0.52f),
                Color.White.copy(alpha = 0.72f)
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.42f),
                Color(0xFF93C5FD).copy(alpha = 0.20f),
                Color.White.copy(alpha = 0.26f)
            )
        )
    }

    return this
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val outlinePath = Path().apply { addOutline(outline) }
            val androidPath = outlinePath.asAndroidPath()
            val offsetY = 2.dp.toPx()
            val outerBlurPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                style = android.graphics.Paint.Style.FILL
                color = blurryHaloColor.toArgb()
                maskFilter = android.graphics.BlurMaskFilter(
                    9.dp.toPx(),
                    android.graphics.BlurMaskFilter.Blur.NORMAL
                )
            }
            val innerBloomPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = 2.dp.toPx()
                color = blurryHighlightColor.toArgb()
                maskFilter = android.graphics.BlurMaskFilter(
                    5.dp.toPx(),
                    android.graphics.BlurMaskFilter.Blur.NORMAL
                )
            }
            onDrawBehind {
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.save()
                    canvas.nativeCanvas.translate(0f, offsetY)
                    canvas.nativeCanvas.drawPath(androidPath, outerBlurPaint)
                    canvas.nativeCanvas.restore()
                    canvas.nativeCanvas.drawPath(androidPath, innerBloomPaint)
                }
            }
        }
        .clip(shape)
        .background(frostBrush, shape)
        .then(
            if (sharpBorderWidth > 0.dp) {
                Modifier.border(sharpBorderWidth, sharpSpecularBorder, shape)
            } else Modifier
        )
}

/**
 * Translucent frosted glass header bar with a soft blurry edge glow and crisp specular bottom hairline.
 */
@Composable
fun Modifier.glassTopBar(borderWidth: Dp = 0.8.dp): Modifier {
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
    val blurryLineColor = if (isQuartz) Color(0xFF64748B).copy(alpha = 0.16f) else Color.White.copy(alpha = 0.22f)
    val hairline = if (isQuartz) Color(0xFF0F172A).copy(alpha = 0.16f) else Color.White.copy(alpha = 0.28f)
    val sharpStroke = borderWidth.coerceAtLeast(0.75.dp)

    return this
        .background(fillBrush)
        .drawWithCache {
            val blurPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = 2.4.dp.toPx()
                color = blurryLineColor.toArgb()
                maskFilter = android.graphics.BlurMaskFilter(
                    4.dp.toPx(),
                    android.graphics.BlurMaskFilter.Blur.NORMAL
                )
            }
            onDrawBehind {
                val stroke = sharpStroke.toPx()
                val y = size.height - stroke / 2f
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawLine(0f, y, size.width, y, blurPaint)
                }
                drawLine(
                    color = hairline,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = stroke
                )
            }
        }
}

/**
 * Translucent frosted bottom panel (e.g. dialpad drawer) with soft blurry edge glow and crisp top specular rim.
 */
@Composable
fun Modifier.glassBottomPanel(borderWidth: Dp = 0.8.dp): Modifier {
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
    val blurryRimColor = if (isQuartz) Color.White.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.24f)
    val topRim = if (isQuartz) Color.White.copy(alpha = 0.96f) else Color.White.copy(alpha = 0.34f)
    val sharpStroke = borderWidth.coerceAtLeast(0.75.dp)

    return this
        .background(fillBrush)
        .drawWithCache {
            val blurPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = 2.4.dp.toPx()
                color = blurryRimColor.toArgb()
                maskFilter = android.graphics.BlurMaskFilter(
                    4.dp.toPx(),
                    android.graphics.BlurMaskFilter.Blur.NORMAL
                )
            }
            onDrawBehind {
                val stroke = sharpStroke.toPx()
                val y = stroke / 2f
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawLine(0f, y, size.width, y, blurPaint)
                }
                drawLine(
                    color = topRim,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = stroke
                )
            }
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
        LocalGlassAlpha provides (if (glassMode != GlassMode.None) 0.62f else 0f),
        LocalIsDarkTheme provides !isLight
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
