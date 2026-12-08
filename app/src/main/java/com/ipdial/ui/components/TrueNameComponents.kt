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
    val containerColor = if (photoMode) {
        Color.White.copy(alpha = 0.24f)
    } else {
        Color(0xFF0A66C2).copy(alpha = 0.16f)
    }
    val contentColor = if (photoMode) {
        Color.White
    } else {
        MaterialTheme.colorScheme.primary
    }
    val border = if (photoMode) {
        BorderStroke(1.dp, Color.White.copy(alpha = 0.50f))
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.42f))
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
                fontWeight = FontWeight.ExtraBold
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
    Surface(
        modifier = modifier
            .size(18.dp)
            .testTag("truename_flag_badge")
            .semantics { contentDescription = "Identified by TrueName" },
        shape = CircleShape,
        color = Color(0xFF0A66C2),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.surface)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = "T",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = Color.White,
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
