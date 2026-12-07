package com.ipdial.ui.screens

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ipdial.data.model.ThemeMode
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.ThemeSchemePreview
import com.ipdial.ui.theme.glass
import com.ipdial.ui.theme.glassTopBar
import com.ipdial.ui.theme.glassTopBarColors
import com.ipdial.ui.theme.themePreviewForMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeSettingsScreen(
    vm: SipViewModel,
    onBack: () -> Unit,
    onOpenDrawer: (() -> Unit)? = null
) {
    val themeMode by vm.themeMode.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val appIsGlass = LocalGlassMode.current != GlassMode.None

    val previews = remember(systemDark) {
        ThemeMode.entries.map { themePreviewForMode(it, systemDark) }
    }

    Scaffold(
        containerColor = if (appIsGlass) Color.Transparent else MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("App Theme") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("theme_settings_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = glassTopBarColors(),
                modifier = Modifier.then(if (appIsGlass) Modifier.glassTopBar() else Modifier)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(previews, key = { _, p -> p.mode.name }) { _, preview ->
                val enabled = if (preview.mode == ThemeMode.Dynamic) Build.VERSION.SDK_INT >= 31 else true
                val selected = themeMode == preview.mode
                val previewIsGlass = preview.mode == ThemeMode.Obsidian ||
                    preview.mode == ThemeMode.Quartz ||
                    preview.mode == ThemeMode.GlassAuto

                ThemePreviewCard(
                    preview = preview,
                    selected = selected,
                    enabled = enabled,
                    previewIsGlass = previewIsGlass,
                    appIsGlass = appIsGlass,
                    systemDark = systemDark,
                    onSelect = { vm.setThemeMode(context, preview.mode) }
                )
            }
            item {
                com.ipdial.ui.components.SupportKoriBanner(modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun ThemePreviewCard(
    preview: ThemeSchemePreview,
    selected: Boolean,
    enabled: Boolean,
    previewIsGlass: Boolean,
    appIsGlass: Boolean,
    systemDark: Boolean,
    onSelect: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    val subtitle = when (preview.mode) {
        ThemeMode.System -> "Follows device settings"
        ThemeMode.Light -> "Clean green, always light"
        ThemeMode.Dark -> "Dark green, easy on eyes"
        ThemeMode.Dynamic -> "Material You, wallpaper-based"
        ThemeMode.GlassAuto -> "Switches Quartz (light) & Obsidian (dark) • Active: ${if (systemDark) "Obsidian" else "Quartz"}"
        ThemeMode.Obsidian -> "Deep translucent dark glass"
        ThemeMode.Quartz -> "Luminous frosted light glass"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (appIsGlass) Modifier.glass(shape) else Modifier)
            .clip(shape)
            .border(
                width = if (selected) 2.dp else if (appIsGlass) 0.dp else 1.dp,
                color = when {
                    selected -> preview.primary
                    appIsGlass -> Color.Transparent
                    else -> preview.primary.copy(alpha = 0.25f)
                },
                shape = shape
            )
            .clickable(enabled) { if (enabled) onSelect() }
            .testTag("theme_option_${preview.mode.name}"),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = if (appIsGlass) Color.Transparent else MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // Mini phone-style preview
            val previewBgBrush = when {
                preview.mode == ThemeMode.GlassAuto -> Brush.linearGradient(
                    colors = listOf(Color(0xFFDBEAFE), Color(0xFF3B82F6), Color(0xFFBE123C), Color(0xFF070D1A))
                )
                preview.mode == ThemeMode.Obsidian -> Brush.linearGradient(
                    colors = listOf(Color(0xFF070D1A), Color(0xFF1D4ED8), Color(0xFF9F1239), Color(0xFF0A1324))
                )
                preview.mode == ThemeMode.Quartz -> Brush.linearGradient(
                    colors = listOf(Color(0xFFEBF3FC), Color(0xFFDBEAFE), Color(0xFFFFE4E6), Color(0xFFE7EFFA))
                )
                else -> Brush.linearGradient(colors = listOf(preview.background, preview.background))
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(previewBgBrush)
                    .then(
                        if (previewIsGlass) {
                            val dotColor = if (preview.mode == ThemeMode.Obsidian) {
                                Color.White.copy(alpha = 0.12f)
                            } else {
                                Color.Black.copy(alpha = 0.14f)
                            }
                            Modifier.drawBehind {
                                val step = 9.dp.toPx()
                                val r = 0.75.dp.toPx()
                                var y = 2.dp.toPx()
                                while (y < size.height) {
                                    var x = 2.dp.toPx()
                                    while (x < size.width) {
                                        drawCircle(dotColor, radius = r, center = Offset(x, y))
                                        x += step
                                    }
                                    y += step
                                }
                            }
                        } else Modifier
                    )
                    .border(
                        width = if (previewIsGlass) 0.75.dp else 1.dp,
                        color = preview.onSurface.copy(alpha = if (previewIsGlass) 0.14f else 0.08f),
                        shape = RoundedCornerShape(12.dp)
                    )
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    // Status bar mock
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(preview.primary)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Box(
                                modifier = Modifier
                                    .width(14.dp).height(5.dp)
                                    .clip(RoundedCornerShape(1.dp))
                                    .background(preview.onSurface.copy(alpha = 0.35f))
                            )
                            Box(
                                modifier = Modifier
                                    .width(14.dp).height(5.dp)
                                    .clip(RoundedCornerShape(1.dp))
                                    .background(preview.onSurface.copy(alpha = 0.35f))
                            )
                        }
                    }

                    // Title bar mock
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(preview.surface.copy(alpha = if (previewIsGlass) 0.80f else 1f))
                            .then(
                                if (previewIsGlass) {
                                    Modifier.border(0.5.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(8.dp))
                                } else Modifier
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Dialpad,
                            contentDescription = null,
                            tint = preview.primary,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(preview.onSurface.copy(alpha = 0.7f))
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    // Card row mock
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val mockCardBg = preview.surface.copy(alpha = if (previewIsGlass) 0.76f else 1f)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(mockCardBg)
                                .then(
                                    if (previewIsGlass) {
                                        Modifier.border(0.5.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(6.dp))
                                    } else Modifier
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(5.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.6f)
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(1.dp))
                                        .background(preview.onSurface.copy(alpha = 0.5f))
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.4f)
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(1.dp))
                                        .background(preview.onSurface.copy(alpha = 0.25f))
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(mockCardBg)
                                .then(
                                    if (previewIsGlass) {
                                        Modifier.border(0.5.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(6.dp))
                                    } else Modifier
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(5.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.5f)
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(1.dp))
                                        .background(preview.onSurface.copy(alpha = 0.5f))
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.35f)
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(1.dp))
                                        .background(preview.onSurface.copy(alpha = 0.25f))
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    // Bottom nav mock
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(preview.surface.copy(alpha = if (previewIsGlass) 0.85f else 1f))
                            .then(
                                if (previewIsGlass) {
                                    Modifier.border(0.5.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(8.dp))
                                } else Modifier
                            )
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(preview.primary)
                        )
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(preview.onSurface.copy(alpha = 0.2f))
                        )
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(preview.onSurface.copy(alpha = 0.2f))
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Label + description + radio
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                RadioButton(
                    selected = selected,
                    onClick = null,
                    enabled = enabled,
                    colors = RadioButtonDefaults.colors(
                        selectedColor = preview.primary
                    )
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        preview.label,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!enabled) {
                        Text(
                            "Requires Android 12+",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                // Color swatch strip
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(end = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(preview.background)
                            .border(0.5.dp, preview.onSurface.copy(alpha = 0.1f), RoundedCornerShape(3.dp))
                    )
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(preview.surface)
                            .border(0.5.dp, preview.onSurface.copy(alpha = 0.1f), RoundedCornerShape(3.dp))
                    )
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(preview.primary)
                    )
                }
            }
        }
    }
}
