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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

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

// Quartz: Luminous Light Frosted Glass with serene sapphire & rose-tinted atmospheric depth.
private val QuartzColors = lightColorScheme(
    primary                 = Color(0xFF1D6FE8),
    onPrimary               = Color.White,
    primaryContainer        = Color(0xFFDCEBFF),
    onPrimaryContainer      = Color(0xFF062E5C),
    secondary               = Color(0xFF2563EB),
    onSecondary             = Color.White,
    secondaryContainer      = Color(0xFFE0ECFF),
    onSecondaryContainer    = Color(0xFF0B3B8C),
    tertiary                = Color(0xFFE11D48),
    onTertiary              = Color.White,
    tertiaryContainer       = Color(0xFFFFE4E6),
    onTertiaryContainer     = Color(0xFF881337),
    background              = Color.Transparent,
    onBackground            = Color(0xFF0F172A),
    surface                 = Color(0xADFFFFFF),
    onSurface               = Color(0xFF0F172A),
    surfaceVariant          = Color(0xA8EAF0F7),
    onSurfaceVariant        = Color(0xFF334155),
    surfaceContainerLowest  = Color(0xC8FFFFFF),
    surfaceContainerLow     = Color(0xB3F8FAFC),
    surfaceContainer        = Color(0xADF1F5F9),
    surfaceContainerHigh    = Color(0xBFE8EEF5),
    surfaceContainerHighest = Color(0xCCE2E8F0),
    outline                 = Color(0x3D0F172A),
    outlineVariant          = Color(0x240F172A),
    error                   = Color(0xFFDC2626),
    onError                 = Color.White,
    errorContainer          = Color(0xFFFEE2E2),
    onErrorContainer        = Color(0xFF7F1D1D),
)

// Obsidian: Deep Dark Frosted Glass over serene cobalt-blue & crimson-red layered night depth.
private val ObsidianColors = darkColorScheme(
    primary                 = Color(0xFF4F9CF9),
    onPrimary               = Color(0xFF041D3D),
    primaryContainer        = Color(0xFF132D4E),
    onPrimaryContainer      = Color(0xFFBFDBFE),
    secondary               = Color(0xFF38BDF8),
    onSecondary             = Color(0xFF082F49),
    secondaryContainer      = Color(0xFF132C47),
    onSecondaryContainer    = Color(0xFFBAE6FD),
    tertiary                = Color(0xFFFB7185),
    onTertiary              = Color(0xFF4C0519),
    tertiaryContainer       = Color(0xFF4A1525),
    onTertiaryContainer     = Color(0xFFFFE4E6),
    background              = Color.Transparent,
    onBackground            = Color(0xFFF8FAFC),
    surface                 = Color(0x88141E2E),
    onSurface               = Color(0xFFF8FAFC),
    surfaceVariant          = Color(0x881F2B3D),
    onSurfaceVariant        = Color(0xFFE2E8F0),
    surfaceContainerLowest  = Color(0x800B111B),
    surfaceContainerLow     = Color(0x8C121B28),
    surfaceContainer        = Color(0x99182232),
    surfaceContainerHigh    = Color(0xA6202C3F),
    surfaceContainerHighest = Color(0xB828364C),
    outline                 = Color(0x4DFFFFFF),
    outlineVariant          = Color(0x2BFFFFFF),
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
            background = Color(0xFF08101E),
            surface = Color(0xA6152236),
            primary = ObsidianColors.primary,
            onSurface = Color(0xFFF8FAFC),
            onPrimary = Color.White,
            secondary = Color(0xFF1D4ED8),
            accent = Color(0xFFBE123C)
        )
    } else {
        ThemeSchemePreview(
            mode = mode,
            label = "Auto Glass",
            background = Color(0xFFEAF1FB),
            surface = Color(0xB8FFFFFF),
            primary = QuartzColors.primary,
            onSurface = Color(0xFF0F172A),
            onPrimary = Color.White,
            secondary = Color(0xFFBFDBFE),
            accent = Color(0xFFFECDD3)
        )
    }
    ThemeMode.Obsidian -> ThemeSchemePreview(
        mode = mode,
        label = "Obsidian",
        background = Color(0xFF08101E),
        surface = Color(0xA6152236),
        primary = ObsidianColors.primary,
        onSurface = Color(0xFFF8FAFC),
        onPrimary = Color.White,
        secondary = Color(0xFF1D4ED8),
        accent = Color(0xFFBE123C)
    )
    ThemeMode.Quartz -> ThemeSchemePreview(
        mode = mode,
        label = "Quartz",
        background = Color(0xFFEAF1FB),
        surface = Color(0xB8FFFFFF),
        primary = QuartzColors.primary,
        onSurface = Color(0xFF0F172A),
        onPrimary = Color.White,
        secondary = Color(0xFFBFDBFE),
        accent = Color(0xFFFECDD3)
    )
}

internal const val LIQUID_GLASS_ANGLE_1_DEG = -75f
internal const val LIQUID_GLASS_ANGLE_2_DEG = -45f

internal fun angledLinearGradientOffsets(
    width: Float,
    height: Float,
    angleDeg: Float
): Pair<Offset, Offset> {
    if (width <= 0f || height <= 0f) return Offset.Zero to Offset.Zero
    val rad = Math.toRadians(angleDeg.toDouble())
    val dx = sin(rad).toFloat()
    val dy = (-cos(rad)).toFloat()
    val halfSpan = 0.5f * (abs(width * dx) + abs(height * dy))
    val cx = width * 0.5f
    val cy = height * 0.5f
    return Offset(cx - dx * halfSpan, cy - dy * halfSpan) to
        Offset(cx + dx * halfSpan, cy + dy * halfSpan)
}

private fun insetOutline(outline: Outline, insetPx: Float): Outline = when (outline) {
    is Outline.Rounded -> {
        val rr = outline.roundRect
        val left = rr.left + insetPx
        val top = rr.top + insetPx
        val right = (rr.right - insetPx).coerceAtLeast(left)
        val bottom = (rr.bottom - insetPx).coerceAtLeast(top)
        Outline.Rounded(
            RoundRect(
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                topLeftCornerRadius = CornerRadius(
                    (rr.topLeftCornerRadius.x - insetPx).coerceAtLeast(0f),
                    (rr.topLeftCornerRadius.y - insetPx).coerceAtLeast(0f)
                ),
                topRightCornerRadius = CornerRadius(
                    (rr.topRightCornerRadius.x - insetPx).coerceAtLeast(0f),
                    (rr.topRightCornerRadius.y - insetPx).coerceAtLeast(0f)
                ),
                bottomRightCornerRadius = CornerRadius(
                    (rr.bottomRightCornerRadius.x - insetPx).coerceAtLeast(0f),
                    (rr.bottomRightCornerRadius.y - insetPx).coerceAtLeast(0f)
                ),
                bottomLeftCornerRadius = CornerRadius(
                    (rr.bottomLeftCornerRadius.x - insetPx).coerceAtLeast(0f),
                    (rr.bottomLeftCornerRadius.y - insetPx).coerceAtLeast(0f)
                )
            )
        )
    }
    is Outline.Rectangle -> {
        val r = outline.rect
        val left = r.left + insetPx
        val top = r.top + insetPx
        val right = (r.right - insetPx).coerceAtLeast(left)
        val bottom = (r.bottom - insetPx).coerceAtLeast(top)
        Outline.Rectangle(Rect(left, top, right, bottom))
    }
    is Outline.Generic -> outline
}

private fun DrawScope.drawDottedGlassGrid(
    dotColor: Color,
    spacingDp: Dp = 30.dp,
    originOffsetDp: Dp = 2.dp,
    dotRadiusDp: Dp = 1.dp
) {
    val step = spacingDp.toPx()
    if (step <= 0f) return
    val origin = originOffsetDp.toPx()
    val radius = dotRadiusDp.toPx()
    var y = origin
    while (y < size.height) {
        var x = origin
        while (x < size.width) {
            drawCircle(
                color = dotColor,
                radius = radius,
                center = Offset(x, y)
            )
            x += step
        }
        y += step
    }
}

@Composable
fun GlassBackground(mode: GlassMode) {
    if (mode == GlassMode.None) return

    val obsidian = mode == GlassMode.Obsidian
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Serene layered base gradient creating atmospheric depth
        drawRect(
            brush = Brush.linearGradient(
                colors = if (obsidian) {
                    listOf(Color(0xFF070D1A), Color(0xFF0A1324), Color(0xFF110D1C))
                } else {
                    listOf(Color(0xFFEBF3FC), Color(0xFFF1EFF7), Color(0xFFE7EFFA))
                },
                start = Offset.Zero,
                end = Offset(w, h)
            )
        )

        // Upper-left serene sapphire-blue glow (shines softly through frosted cards/buttons)
        drawRect(
            brush = Brush.radialGradient(
                colors = if (obsidian) {
                    listOf(Color(0xFF1D4ED8).copy(alpha = 0.34f), Color.Transparent)
                } else {
                    listOf(Color(0xFF3B82F6).copy(alpha = 0.24f), Color.Transparent)
                },
                center = Offset(w * 0.14f, h * 0.14f),
                radius = maxOf(w, h) * 0.64f
            )
        )

        // Center-right warm ruby/crimson atmospheric depth layer (never overly bright)
        drawRect(
            brush = Brush.radialGradient(
                colors = if (obsidian) {
                    listOf(Color(0xFFBE123C).copy(alpha = 0.26f), Color.Transparent)
                } else {
                    listOf(Color(0xFFE11D48).copy(alpha = 0.15f), Color.Transparent)
                },
                center = Offset(w * 0.86f, h * 0.42f),
                radius = maxOf(w, h) * 0.58f
            )
        )

        // Lower-left secondary cobalt & rose-blue chromatic bounce
        drawRect(
            brush = Brush.radialGradient(
                colors = if (obsidian) {
                    listOf(Color(0xFF2563EB).copy(alpha = 0.24f), Color.Transparent)
                } else {
                    listOf(Color(0xFF60A5FA).copy(alpha = 0.20f), Color.Transparent)
                },
                center = Offset(w * 0.22f, h * 0.84f),
                radius = maxOf(w, h) * 0.62f
            )
        )

        // Subtle lower-right soft crimson warmth for multi-layer depth
        drawRect(
            brush = Brush.radialGradient(
                colors = if (obsidian) {
                    listOf(Color(0xFF9F1239).copy(alpha = 0.20f), Color.Transparent)
                } else {
                    listOf(Color(0xFFFB7185).copy(alpha = 0.14f), Color.Transparent)
                },
                center = Offset(w * 0.78f, h * 0.88f),
                radius = maxOf(w, h) * 0.50f
            )
        )

        // Serene top-down soft diffusion veil keeping foreground contrast effortless
        drawRect(
            brush = Brush.verticalGradient(
                colors = if (obsidian) {
                    listOf(Color.White.copy(alpha = 0.03f), Color.Transparent, Color.Black.copy(alpha = 0.24f))
                } else {
                    listOf(Color.White.copy(alpha = 0.40f), Color.Transparent, Color(0xFFCBD5E1).copy(alpha = 0.14f))
                }
            )
        )

        // Architectural 30dp dotted grid pattern matching SVG #dottedGrid (adapted subtly for Quartz & Obsidian)
        drawDottedGlassGrid(
            dotColor = if (obsidian) {
                Color.White.copy(alpha = 0.075f)
            } else {
                Color.Black.copy(alpha = 0.11f)
            }
        )
    }
}

fun glassFallbackSurfaceColor(mode: GlassMode): Color = when (mode) {
    GlassMode.Obsidian -> Color(0xFF070D1A)
    GlassMode.Quartz -> Color(0xFFEBF3FC)
    GlassMode.None -> Color.Transparent
}

/**
 * Heavily frosted, layered red-and-blue blurred atmospheric backdrop for full-screen call overlays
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    if (obsidian) Color(0xEE070C17) else Color(0xECEBF2FB)
                )
        )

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
                        listOf(Color(0xFF1D4ED8).copy(alpha = 0.36f), Color.Transparent)
                    } else {
                        listOf(Color(0xFF3B82F6).copy(alpha = 0.28f), Color.Transparent)
                    },
                    center = Offset(w * 0.18f, h * 0.16f),
                    radius = maxOf(w, h) * 0.64f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = if (obsidian) {
                        listOf(Color(0xFFBE123C).copy(alpha = 0.30f), Color.Transparent)
                    } else {
                        listOf(Color(0xFFE11D48).copy(alpha = 0.18f), Color.Transparent)
                    },
                    center = Offset(w * 0.84f, h * 0.44f),
                    radius = maxOf(w, h) * 0.58f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = if (obsidian) {
                        listOf(Color(0xFF2563EB).copy(alpha = 0.26f), Color.Transparent)
                    } else {
                        listOf(Color(0xFF60A5FA).copy(alpha = 0.22f), Color.Transparent)
                    },
                    center = Offset(w * 0.22f, h * 0.84f),
                    radius = maxOf(w, h) * 0.64f
                )
            )
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = if (obsidian) {
                        listOf(
                            Color.White.copy(alpha = 0.04f),
                            Color(0xFF070D1A).copy(alpha = 0.18f),
                            Color.Black.copy(alpha = 0.36f)
                        )
                    } else {
                        listOf(
                            Color.White.copy(alpha = 0.44f),
                            Color(0xFFF1F6FD).copy(alpha = 0.26f),
                            Color(0xFFDCE6F4).copy(alpha = 0.40f)
                        )
                    }
                )
            )
            drawDottedGlassGrid(
                dotColor = if (obsidian) {
                    Color.White.copy(alpha = 0.04f)
                } else {
                    Color.Black.copy(alpha = 0.055f)
                }
            )
        }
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
        // Green family (Call, Answer, Online) -> rich emerald glass + crisp Fresnel rim + white ink
        g > r * 1.15f && g >= b -> PastelGlassButtonSpec(
            gradientColors = if (isQuartz) {
                listOf(
                    Color(0xFF16A34A).copy(alpha = 0.97f),
                    Color(0xFF15803D).copy(alpha = 0.95f),
                    Color(0xFF047857).copy(alpha = 0.97f)
                )
            } else {
                listOf(
                    Color(0xFF22C55E).copy(alpha = 0.95f),
                    Color(0xFF16A34A).copy(alpha = 0.93f),
                    Color(0xFF065F46).copy(alpha = 0.95f)
                )
            },
            shadowColor = Color(0xFF047857).copy(alpha = if (isQuartz) 0.28f else 0.34f),
            rimColors = listOf(
                Color.White.copy(alpha = 0.98f),
                Color(0xFF86EFAC).copy(alpha = 0.54f),
                Color(0xFF34D399).copy(alpha = 0.42f),
                Color.White.copy(alpha = 0.88f)
            ),
            innerRimColors = listOf(
                Color.White.copy(alpha = 0.56f),
                Color.Transparent,
                Color(0xFFA7F3D0).copy(alpha = 0.40f)
            ),
            contentColor = Color.White
        )
        // Red / Crimson family (End Call, Decline) -> rich crimson glass + crisp Fresnel rim + white ink
        r > g * 1.3f && r > b * 1.15f && g < 0.45f -> PastelGlassButtonSpec(
            gradientColors = if (isQuartz) {
                listOf(
                    Color(0xFFEF4444).copy(alpha = 0.97f),
                    Color(0xFFDC2626).copy(alpha = 0.95f),
                    Color(0xFFB91C1C).copy(alpha = 0.97f)
                )
            } else {
                listOf(
                    Color(0xFFEF4444).copy(alpha = 0.95f),
                    Color(0xFFDC2626).copy(alpha = 0.93f),
                    Color(0xFF991B1B).copy(alpha = 0.95f)
                )
            },
            shadowColor = Color(0xFFB91C1C).copy(alpha = if (isQuartz) 0.28f else 0.36f),
            rimColors = listOf(
                Color.White.copy(alpha = 0.98f),
                Color(0xFFFCA5A5).copy(alpha = 0.52f),
                Color(0xFFFDA4AF).copy(alpha = 0.40f),
                Color.White.copy(alpha = 0.88f)
            ),
            innerRimColors = listOf(
                Color.White.copy(alpha = 0.54f),
                Color.Transparent,
                Color(0xFFFFE4E6).copy(alpha = 0.40f)
            ),
            contentColor = Color.White
        )
        // Warm orange / amber family -> frosted amber-coral glass + crisp Fresnel rim + white ink
        r > 0.7f && g in 0.25f..0.72f && b < 0.35f -> PastelGlassButtonSpec(
            gradientColors = listOf(
                Color(0xFFF97316).copy(alpha = 0.88f),
                Color(0xFFEA580C).copy(alpha = 0.84f),
                Color(0xFFC2410C).copy(alpha = 0.88f)
            ),
            shadowColor = Color(0xFFEA580C).copy(alpha = if (isQuartz) 0.18f else 0.24f),
            rimColors = listOf(
                Color.White.copy(alpha = 0.94f),
                Color(0xFFFDBA74).copy(alpha = 0.30f),
                Color(0xFFFED7AA).copy(alpha = 0.24f),
                Color.White.copy(alpha = 0.74f)
            ),
            innerRimColors = listOf(
                Color.White.copy(alpha = 0.44f),
                Color.Transparent,
                Color(0xFFFFEDD5).copy(alpha = 0.30f)
            ),
            contentColor = Color.White
        )
        // Primary / Sapphire Blue family -> rich frosted cobalt-sapphire glass + crisp Fresnel rim + white ink
        else -> PastelGlassButtonSpec(
            gradientColors = if (isQuartz) {
                listOf(
                    Color(0xFF3B82F6).copy(alpha = 0.88f),
                    Color(0xFF2563EB).copy(alpha = 0.84f),
                    Color(0xFF1D4ED8).copy(alpha = 0.88f)
                )
            } else {
                listOf(
                    Color(0xFF2563EB).copy(alpha = 0.84f),
                    Color(0xFF1D4ED8).copy(alpha = 0.78f),
                    Color(0xFF1E3A8A).copy(alpha = 0.84f)
                )
            },
            shadowColor = Color(0xFF1D4ED8).copy(alpha = if (isQuartz) 0.20f else 0.26f),
            rimColors = listOf(
                Color.White.copy(alpha = 0.96f),
                Color(0xFF93C5FD).copy(alpha = 0.32f),
                Color(0xFFBFDBFE).copy(alpha = 0.26f),
                Color.White.copy(alpha = 0.78f)
            ),
            innerRimColors = listOf(
                Color.White.copy(alpha = 0.48f),
                Color.Transparent,
                Color(0xFFDBEAFE).copy(alpha = 0.32f)
            ),
            contentColor = Color.White
        )
    }
}

/**
 * Returns the crisp, high-contrast foreground icon/label color paired with [GlassColoredButtonBackdrop].
 */
@Composable
fun glassColoredButtonContentColor(baseColor: Color): Color {
    val mode = LocalGlassMode.current
    if (mode == GlassMode.None) return Color.White
    return resolvePastelGlassSpec(baseColor, isQuartz = mode == GlassMode.Quartz).contentColor
}

/**
 * Translucent frosted glass button & capsule backdrop inspired by layered red-and-blue Liquid Glass:
 * fixed -75deg diagonal frosted glaze (--angle-1), soft button-shadow wrap underneath,
 * and fixed -45deg Fresnel specular edge rim (--angle-2) with inset catchlight.
 */
@Composable
fun GlassBlurredButtonBackdrop(
    shape: Shape = CircleShape,
    modifier: Modifier = Modifier,
    alpha: Float = LocalGlassAlpha.current,
    tintColor: Color? = null,
    isActive: Boolean = false,
    activeTintAlpha: Float = 0.34f,
    fillBlurRadius: Dp = 10.dp,
    edgeBlurRadius: Dp = 16.dp,
    rimBlurRadius: Dp = 3.dp
) {
    val mode = LocalGlassMode.current
    if (mode == GlassMode.None) return

    val isQuartz = mode == GlassMode.Quartz
    val topAlpha = if (isQuartz) (alpha + 0.08f).coerceIn(0.62f, 0.78f) else (alpha * 0.78f).coerceIn(0.40f, 0.56f)
    val midAlpha = if (isQuartz) (alpha - 0.06f).coerceIn(0.48f, 0.66f) else (alpha * 0.60f).coerceIn(0.30f, 0.44f)
    val bottomAlpha = if (isQuartz) (alpha + 0.02f).coerceIn(0.56f, 0.72f) else (alpha * 0.72f).coerceIn(0.36f, 0.52f)

    val activeTint = if (isActive && tintColor != null) tintColor else null

    val frostColors = if (isQuartz) {
        val c1 = Color(0xFFFFFFFF).copy(alpha = topAlpha)
        val c2 = Color(0xFFEAF2FF).copy(alpha = midAlpha)
        val c3 = Color(0xFFF6EEF6).copy(alpha = bottomAlpha)
        if (activeTint != null) {
            val blend = (activeTintAlpha * 1.35f).coerceIn(0.45f, 0.82f)
            listOf(
                lerp(c1, activeTint.copy(alpha = 0.96f), blend * 0.92f),
                lerp(c2, activeTint.copy(alpha = 0.92f), blend),
                lerp(c3, activeTint.copy(alpha = 0.95f), blend * 0.88f)
            )
        } else {
            listOf(c1, c2, c3)
        }
    } else {
        val c1 = Color(0xFF283952).copy(alpha = topAlpha)
        val c2 = Color(0xFF182438).copy(alpha = midAlpha)
        val c3 = Color(0xFF24233C).copy(alpha = bottomAlpha)
        if (activeTint != null) {
            val blend = (activeTintAlpha * 1.35f).coerceIn(0.48f, 0.84f)
            listOf(
                lerp(c1, activeTint.copy(alpha = 0.90f), blend),
                lerp(c2, activeTint.copy(alpha = 0.84f), blend * 0.94f),
                lerp(c3, activeTint.copy(alpha = 0.88f), blend * 0.90f)
            )
        } else {
            listOf(
                lerp(c1, Color(0xFF3B82F6).copy(alpha = 0.42f), 0.22f),
                lerp(c2, Color(0xFF1E293B).copy(alpha = 0.46f), 0.20f),
                lerp(c3, Color(0xFFE11D48).copy(alpha = 0.30f), 0.16f)
            )
        }
    }

    val depthShadowColor = when {
        activeTint != null -> activeTint.copy(alpha = if (isQuartz) 0.18f else 0.24f)
        isQuartz -> Color(0xFF334155).copy(alpha = 0.13f)
        else -> Color(0xFF020617).copy(alpha = 0.26f)
    }

    val auraGlowColor = when {
        activeTint != null -> activeTint.copy(alpha = if (isQuartz) 0.16f else 0.22f)
        isQuartz -> Color(0xFF93C5FD).copy(alpha = 0.22f)
        else -> Color(0xFF60A5FA).copy(alpha = 0.14f)
    }

    val fresnelRimColors = when {
        activeTint != null -> listOf(
            Color.White.copy(alpha = if (isQuartz) 0.96f else 0.84f),
            activeTint.copy(alpha = if (isQuartz) 0.36f else 0.42f),
            Color.White.copy(alpha = if (isQuartz) 0.28f else 0.18f),
            Color.White.copy(alpha = if (isQuartz) 0.82f else 0.62f)
        )
        isQuartz -> listOf(
            Color.White.copy(alpha = 0.96f),
            Color(0xFFBFDBFE).copy(alpha = 0.42f),
            Color(0xFFFECDD3).copy(alpha = 0.34f),
            Color.White.copy(alpha = 0.82f)
        )
        else -> listOf(
            Color.White.copy(alpha = 0.80f),
            Color(0xFF93C5FD).copy(alpha = 0.24f),
            Color(0xFFFDA4AF).copy(alpha = 0.16f),
            Color.White.copy(alpha = 0.54f)
        )
    }

    val innerEdgeColors = listOf(
        Color.White.copy(alpha = if (isQuartz) 0.46f else 0.24f),
        Color.Transparent,
        Color.White.copy(alpha = if (isQuartz) 0.30f else 0.14f)
    )

    val shadowBlur = edgeBlurRadius.coerceIn(7.dp, 13.dp)
    val rimStroke = (rimBlurRadius.value * 0.44f).coerceIn(1.1f, 1.55f).dp

    Box(modifier = modifier) {
        // CSS button-shadow layer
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
                        strokeWidth = 2.2.dp.toPx()
                        color = auraGlowColor.toArgb()
                        maskFilter = android.graphics.BlurMaskFilter(
                            (shadowBlur * 0.7f).toPx(),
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
        // Frosted glass surface with fixed -75deg (--angle-1) sheen & -45deg (--angle-2) Fresnel rim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0.5f)
                .drawWithCache {
                    val outline = shape.createOutline(size, layoutDirection, this)
                    val (a1Start, a1End) = angledLinearGradientOffsets(
                        size.width,
                        size.height,
                        LIQUID_GLASS_ANGLE_1_DEG
                    )
                    val (a2Start, a2End) = angledLinearGradientOffsets(
                        size.width,
                        size.height,
                        LIQUID_GLASS_ANGLE_2_DEG
                    )
                    val frostBrush = Brush.linearGradient(
                        colors = frostColors,
                        start = a1Start,
                        end = a1End
                    )
                    val sheenBrush = Brush.linearGradient(
                        0.0f to Color.White.copy(alpha = if (isQuartz) 0.44f else 0.20f),
                        0.38f to Color.White.copy(alpha = if (isQuartz) 0.08f else 0.04f),
                        0.72f to Color.Transparent,
                        1.0f to Color.White.copy(alpha = if (isQuartz) 0.22f else 0.09f),
                        start = a1Start,
                        end = a1End
                    )
                    val fresnelRimBrush = Brush.linearGradient(
                        colors = fresnelRimColors,
                        start = a2Start,
                        end = a2End
                    )
                    val innerEdgeBrush = Brush.linearGradient(
                        colors = innerEdgeColors,
                        start = a1Start,
                        end = a1End
                    )
                    val rimPx = rimStroke.toPx()
                    val innerPx = 0.65.dp.toPx()
                    val outerOutline = insetOutline(outline, rimPx * 0.5f)
                    val innerOutline = insetOutline(outline, rimPx + innerPx * 0.5f)

                    onDrawBehind {
                        drawOutline(outline = outline, brush = frostBrush)
                        drawOutline(outline = outline, brush = sheenBrush)
                        drawOutline(
                            outline = innerOutline,
                            brush = innerEdgeBrush,
                            style = Stroke(width = innerPx)
                        )
                        drawOutline(
                            outline = outerOutline,
                            brush = fresnelRimBrush,
                            style = Stroke(width = rimPx)
                        )
                    }
                }
        )
    }
}

/**
 * Rich frosted glass action button backdrop (e.g. Call, Answer, End Call, Decline, Primary actions)
 * preserving distinct action colors with fixed -75deg (--angle-1) sheen, soft button-shadow depth,
 * and fixed -45deg (--angle-2) dual-rim Fresnel catchlight.
 */
@Composable
fun GlassColoredButtonBackdrop(
    color: Color,
    shape: Shape = CircleShape,
    modifier: Modifier = Modifier,
    fillBlurRadius: Dp = 6.dp,
    edgeBlurRadius: Dp = 15.dp,
    rimBlurRadius: Dp = 2.5.dp
) {
    val mode = LocalGlassMode.current
    if (mode == GlassMode.None) {
        Box(modifier = modifier.clip(shape).background(color))
        return
    }

    val isQuartz = mode == GlassMode.Quartz
    val spec = resolvePastelGlassSpec(color, isQuartz = isQuartz)
    val outerRimWidth = if (isQuartz) 1.65.dp else 1.55.dp
    val shadowBlur = edgeBlurRadius.coerceIn(7.dp, 12.dp)

    Box(modifier = modifier) {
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0.5f)
                .drawWithCache {
                    val outline = shape.createOutline(size, layoutDirection, this)
                    val (a1Start, a1End) = angledLinearGradientOffsets(
                        size.width,
                        size.height,
                        LIQUID_GLASS_ANGLE_1_DEG
                    )
                    val (a2Start, a2End) = angledLinearGradientOffsets(
                        size.width,
                        size.height,
                        LIQUID_GLASS_ANGLE_2_DEG
                    )
                    val bodyBrush = Brush.linearGradient(
                        colors = spec.gradientColors,
                        start = a1Start,
                        end = a1End
                    )
                    val sheenBrush = Brush.linearGradient(
                        0.0f to Color.White.copy(alpha = if (isQuartz) 0.40f else 0.30f),
                        0.40f to Color.White.copy(alpha = 0.06f),
                        0.78f to Color.Transparent,
                        1.0f to Color.White.copy(alpha = 0.16f),
                        start = a1Start,
                        end = a1End
                    )
                    val sharpOuterRimBrush = Brush.linearGradient(
                        colors = spec.rimColors,
                        start = a2Start,
                        end = a2End
                    )
                    val innerCatchlightBrush = Brush.linearGradient(
                        colors = spec.innerRimColors,
                        start = a1Start,
                        end = a1End
                    )
                    val rimPx = outerRimWidth.toPx()
                    val innerPx = 0.85.dp.toPx()
                    val hairlinePx = 0.55.dp.toPx()
                    val outerOutline = insetOutline(outline, rimPx * 0.5f)
                    val innerOutline = insetOutline(outline, rimPx + innerPx * 0.5f)
                    val hairlineColor = Color.Black.copy(alpha = if (isQuartz) 0.16f else 0.32f)

                    onDrawBehind {
                        drawOutline(outline = outline, brush = bodyBrush)
                        drawOutline(outline = outline, brush = sheenBrush)
                        drawOutline(
                            outline = innerOutline,
                            brush = innerCatchlightBrush,
                            style = Stroke(width = innerPx)
                        )
                        drawOutline(
                            outline = outerOutline,
                            brush = sharpOuterRimBrush,
                            style = Stroke(width = rimPx)
                        )
                        drawOutline(
                            outline = outline,
                            color = hairlineColor,
                            style = Stroke(width = hairlinePx)
                        )
                    }
                }
        )
    }
}

/**
 * Frosted glass card/surface backdrop with serene specular top sheen and Fresnel border.
 */
@Composable
fun GlassBlurredSurfaceBackdrop(
    shape: Shape = RoundedCornerShape(26.dp),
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
        rimBlurRadius = 2.8.dp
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
    GlassMode.Quartz -> Color(0xCCF3F7FE)
    GlassMode.Obsidian -> Color(0xC9111B2B)
    GlassMode.None -> fallback
}

fun glassMenuScrimColor(mode: GlassMode, fallback: Color): Color = when (mode) {
    GlassMode.Quartz -> Color(0x300F172A)
    GlassMode.Obsidian -> Color(0x6E020617)
    GlassMode.None -> fallback
}

fun glassMenuBorderStroke(mode: GlassMode): BorderStroke? = when (mode) {
    GlassMode.Quartz -> BorderStroke(
        width = 1.05.dp,
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.96f),
                Color(0xFF93C5FD).copy(alpha = 0.34f),
                Color(0xFFFDA4AF).copy(alpha = 0.24f),
                Color.White.copy(alpha = 0.80f)
            )
        )
    )
    GlassMode.Obsidian -> BorderStroke(
        width = 1.05.dp,
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.72f),
                Color(0xFF60A5FA).copy(alpha = 0.20f),
                Color(0xFFFB7185).copy(alpha = 0.16f),
                Color.White.copy(alpha = 0.44f)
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                if (enableGlassBlur) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    window.attributes = window.attributes.apply {
                        blurBehindRadius = 48
                    }
                    window.setBackgroundBlurRadius(56)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    window.attributes = window.attributes.apply {
                        blurBehindRadius = 0
                    }
                    window.setBackgroundBlurRadius(0)
                }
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
 * Applies smooth frosted glassmorphism inspired by layered red-and-blue Liquid Glass cards:
 * fixed -75deg (--angle-1) frosted glaze + sheen, subtle button-shadow halo,
 * and fixed -45deg (--angle-2) Fresnel rim.
 */
@Composable
fun Modifier.glass(
    shape: Shape = RoundedCornerShape(22.dp),
    borderWidth: Dp = 1.dp,
    alpha: Float = LocalGlassAlpha.current
): Modifier {
    val mode = LocalGlassMode.current
    if (mode == GlassMode.None) return this

    val isQuartz = mode == GlassMode.Quartz
    val topAlpha = if (isQuartz) (alpha + 0.08f).coerceIn(0.62f, 0.78f) else (alpha * 0.76f).coerceIn(0.38f, 0.56f)
    val midAlpha = if (isQuartz) (alpha - 0.05f).coerceIn(0.48f, 0.66f) else (alpha * 0.58f).coerceIn(0.28f, 0.44f)
    val bottomAlpha = if (isQuartz) (alpha + 0.02f).coerceIn(0.56f, 0.72f) else (alpha * 0.68f).coerceIn(0.34f, 0.50f)

    val frostColors = if (isQuartz) {
        listOf(
            Color.White.copy(alpha = topAlpha),
            Color(0xFFEDF4FF).copy(alpha = midAlpha),
            Color(0xFFF6EEF6).copy(alpha = bottomAlpha)
        )
    } else {
        listOf(
            Color(0xFF27374F).copy(alpha = topAlpha),
            Color(0xFF172235).copy(alpha = midAlpha),
            Color(0xFF222139).copy(alpha = bottomAlpha)
        )
    }

    val blurryHaloColor = if (isQuartz) {
        Color(0xFF475569).copy(alpha = 0.11f)
    } else {
        Color(0xFF020617).copy(alpha = 0.24f)
    }
    val blurryHighlightColor = if (isQuartz) {
        Color(0xFF93C5FD).copy(alpha = 0.18f)
    } else {
        Color(0xFF60A5FA).copy(alpha = 0.12f)
    }

    val sharpBorderWidth = if (borderWidth > 0.dp) borderWidth.coerceIn(0.85.dp, 1.25.dp) else 0.dp
    val specularRimColors = if (isQuartz) {
        listOf(
            Color.White.copy(alpha = 0.96f),
            Color(0xFFBFDBFE).copy(alpha = 0.36f),
            Color(0xFFFECDD3).copy(alpha = 0.30f),
            Color.White.copy(alpha = 0.80f)
        )
    } else {
        listOf(
            Color.White.copy(alpha = 0.74f),
            Color(0xFF60A5FA).copy(alpha = 0.22f),
            Color(0xFFFB7185).copy(alpha = 0.16f),
            Color.White.copy(alpha = 0.48f)
        )
    }
    val innerCatchlightColors = listOf(
        Color.White.copy(alpha = if (isQuartz) 0.42f else 0.20f),
        Color.Transparent,
        Color.White.copy(alpha = if (isQuartz) 0.22f else 0.10f)
    )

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
                    12.dp.toPx(),
                    android.graphics.BlurMaskFilter.Blur.NORMAL
                )
            }
            val innerBloomPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = 2.dp.toPx()
                color = blurryHighlightColor.toArgb()
                maskFilter = android.graphics.BlurMaskFilter(
                    6.dp.toPx(),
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
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val (a1Start, a1End) = angledLinearGradientOffsets(
                size.width,
                size.height,
                LIQUID_GLASS_ANGLE_1_DEG
            )
            val (a2Start, a2End) = angledLinearGradientOffsets(
                size.width,
                size.height,
                LIQUID_GLASS_ANGLE_2_DEG
            )
            val frostBrush = Brush.linearGradient(
                colors = frostColors,
                start = a1Start,
                end = a1End
            )
            val sheenBrush = Brush.linearGradient(
                0.0f to Color.White.copy(alpha = if (isQuartz) 0.40f else 0.16f),
                0.38f to Color.White.copy(alpha = if (isQuartz) 0.08f else 0.03f),
                0.74f to Color.Transparent,
                1.0f to Color.White.copy(alpha = if (isQuartz) 0.16f else 0.07f),
                start = a1Start,
                end = a1End
            )
            val borderPx = sharpBorderWidth.toPx()
            val innerPx = 0.6.dp.toPx()
            val outerOutline = insetOutline(outline, borderPx * 0.5f)
            val innerOutline = insetOutline(outline, borderPx + innerPx * 0.5f)
            val sharpSpecularBorder = Brush.linearGradient(
                colors = specularRimColors,
                start = a2Start,
                end = a2End
            )
            val innerCatchlight = Brush.linearGradient(
                colors = innerCatchlightColors,
                start = a1Start,
                end = a1End
            )

            onDrawBehind {
                drawOutline(outline = outline, brush = frostBrush)
                drawOutline(outline = outline, brush = sheenBrush)
                if (borderPx > 0f) {
                    drawOutline(
                        outline = innerOutline,
                        brush = innerCatchlight,
                        style = Stroke(width = innerPx)
                    )
                    drawOutline(
                        outline = outerOutline,
                        brush = sharpSpecularBorder,
                        style = Stroke(width = borderPx)
                    )
                }
            }
        }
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
fun Modifier.glassBottomPanel(
    borderWidth: Dp = 0.8.dp,
    panelAlpha: Float? = null
): Modifier {
    val mode = LocalGlassMode.current
    if (mode == GlassMode.None) return this

    val isQuartz = mode == GlassMode.Quartz
    val topAlpha: Float
    val midAlpha: Float
    val bottomAlpha: Float
    val rimScale: Float
    if (panelAlpha == null) {
        if (isQuartz) {
            topAlpha = 0.26f; midAlpha = 0.34f; bottomAlpha = 0.42f
        } else {
            topAlpha = 0.32f; midAlpha = 0.40f; bottomAlpha = 0.48f
        }
        rimScale = 1f
    } else {
        val base = panelAlpha.coerceIn(0f, 1f)
        topAlpha = (base * 0.86f).coerceIn(0f, 1f)
        midAlpha = base
        bottomAlpha = (base * 1.12f).coerceIn(0f, 1f)
        rimScale = (base / 0.35f).coerceIn(0f, 1f)
    }

    val fillBrush = if (isQuartz) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = topAlpha),
                Color(0xFFEAF2FC).copy(alpha = midAlpha),
                Color(0xFFE2ECF9).copy(alpha = bottomAlpha)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF162030).copy(alpha = topAlpha),
                Color(0xFF101827).copy(alpha = midAlpha),
                Color(0xFF0B121E).copy(alpha = bottomAlpha)
            )
        )
    }
    val blurryRimColor = if (isQuartz) {
        Color.White.copy(alpha = 0.58f * rimScale)
    } else {
        Color.White.copy(alpha = 0.24f * rimScale)
    }
    val topRim = if (isQuartz) {
        Color.White.copy(alpha = 0.88f * rimScale)
    } else {
        Color.White.copy(alpha = 0.36f * rimScale)
    }
    val sharpStroke = borderWidth.coerceAtLeast(0.75.dp)

    return this
        .background(fillBrush)
        .then(
            if (rimScale <= 0.01f) {
                Modifier
            } else {
                Modifier.drawWithCache {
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
        )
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
    themeMode: ThemeMode = ThemeMode.GlassAuto,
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
