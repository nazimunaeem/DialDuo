package com.ipdial.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun TrueNameFlagBadge(
    photoMode: Boolean = false,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val containerColor = when {
        photoMode -> Color(0xFF0057E7)
        isDark -> Color(0xFF38BDF8)
        else -> Color(0xFF0052CC)
    }
    val contentColor = when {
        photoMode -> Color.White
        isDark -> Color(0xFF041524)
        else -> Color.White
    }
    val border = when {
        photoMode -> BorderStroke(1.2.dp, Color.White.copy(alpha = 0.90f))
        isDark -> BorderStroke(1.dp, Color(0xFFE0F2FE).copy(alpha = 0.85f))
        else -> BorderStroke(1.dp, Color(0xFF003D99))
    }

    Surface(
        modifier = modifier
            .testTag("truename_flag_badge")
            .semantics { contentDescription = "Identified by TrueName" },
        shape = RoundedCornerShape(if (compact) 5.dp else 7.dp),
        color = containerColor,
        border = border
    ) {
        Text(
            text = "T",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (compact) 10.sp else 12.sp,
                lineHeight = if (compact) 12.sp else 14.sp,
                fontWeight = FontWeight.Black
            ),
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(
                horizontal = if (compact) 5.dp else 7.dp,
                vertical = if (compact) 1.dp else 2.dp
            )
        )
    }
}

@Composable
fun TrueNameAvatarCornerBadge(
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val badgeColor = if (isDark) Color(0xFF38BDF8) else Color(0xFF0052CC)
    val badgeInk = if (isDark) Color(0xFF041524) else Color.White

    Surface(
        modifier = modifier
            .size(19.dp)
            .testTag("truename_flag_badge")
            .semantics { contentDescription = "Identified by TrueName" },
        shape = CircleShape,
        color = badgeColor,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.surface)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = "T",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 11.sp,
                    fontWeight = FontWeight.Black
                ),
                color = badgeInk,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun TrueNameSpamBadge(
    spamScore: Int = 0,
    photoMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val container = if (photoMode) {
        Color(0xFFDC2626).copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val ink = if (photoMode) Color.White else MaterialTheme.colorScheme.onErrorContainer
    Surface(
        modifier = modifier.testTag("truename_spam_badge"),
        shape = RoundedCornerShape(6.dp),
        color = container
    ) {
        Text(
            text = if (spamScore > 0) "Spam • $spamScore" else "Likely Spam",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = ink,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun CallerNameWithTrueNameFlag(
    name: String,
    isTrueName: Boolean,
    style: TextStyle,
    color: Color,
    fontWeight: FontWeight? = style.fontWeight,
    maxLines: Int = 1,
    photoMode: Boolean = false,
    compactBadge: Boolean = true,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compactBadge) 6.dp else 8.dp)
    ) {
        if (isTrueName) {
            TrueNameFlagBadge(
                photoMode = photoMode,
                compact = compactBadge
            )
        }
        Text(
            text = name,
            style = if (fontWeight != null) style.copy(fontWeight = fontWeight) else style,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
    }
}
