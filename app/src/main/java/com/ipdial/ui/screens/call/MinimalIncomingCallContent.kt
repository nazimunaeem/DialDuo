package com.ipdial.ui.screens.call

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.ipdial.ui.components.ContactAvatar

internal val MinimalDeclineRed = Color(0xFFEE5B5B)
internal val MinimalAnswerGreen = Color(0xFF42844B)
private val MinimalPrimaryText = Color(0xFF1F2229)
private val MinimalSecondaryText = Color(0xFF8A8F99)
private val MinimalAvatarBg = Color(0xFFF1F3F5)

internal val MinimalDeclineBlobShape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    moveTo(w * 0.04f, h * 0.26f)
    cubicTo(w * 0.04f, h * 0.11f, w * 0.14f, h * 0.05f, w * 0.28f, h * 0.06f)
    cubicTo(w * 0.48f, h * 0.08f, w * 0.64f, h * 0.16f, w * 0.76f, h * 0.30f)
    cubicTo(w * 0.90f, h * 0.44f, w * 0.98f, h * 0.55f, w * 0.97f, h * 0.68f)
    cubicTo(w * 0.96f, h * 0.84f, w * 0.84f, h * 0.98f, w * 0.66f, h * 0.98f)
    cubicTo(w * 0.48f, h * 0.98f, w * 0.28f, h * 0.99f, w * 0.16f, h * 0.96f)
    cubicTo(w * 0.03f, h * 0.90f, w * 0.02f, h * 0.52f, w * 0.04f, h * 0.26f)
    close()
}

internal val MinimalAnswerPebbleShape = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    moveTo(w * 0.50f, h * 0.04f)
    cubicTo(w * 0.78f, h * 0.04f, w * 0.96f, h * 0.16f, w * 0.96f, h * 0.36f)
    cubicTo(w * 0.96f, h * 0.60f, w * 0.84f, h * 0.84f, w * 0.68f, h * 0.92f)
    cubicTo(w * 0.52f, h * 1.00f, w * 0.36f, h * 0.96f, w * 0.24f, h * 0.86f)
    cubicTo(w * 0.10f, h * 0.74f, w * 0.03f, h * 0.58f, w * 0.04f, h * 0.42f)
    cubicTo(w * 0.05f, h * 0.20f, w * 0.22f, h * 0.04f, w * 0.50f, h * 0.04f)
    close()
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
internal fun MinimalIncomingCallContent(
    primaryLabel: String,
    lineDetails: String,
    photoUri: Uri?,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onDismiss: (() -> Unit)? = null
) {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevLightStatus = controller?.isAppearanceLightStatusBars
        val prevLightNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = true
        controller?.isAppearanceLightNavigationBars = true
        onDispose {
            if (prevLightStatus != null) controller.isAppearanceLightStatusBars = prevLightStatus
            if (prevLightNav != null) controller.isAppearanceLightNavigationBars = prevLightNav
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Main).changes.forEach { it.consume() }
                    }
                }
            }
    ) {
        if (onDismiss != null) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 8.dp, end = 8.dp)
                    .size(48.dp)
                    .testTag("incoming_minimize_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Minimize incoming call",
                    tint = MinimalPrimaryText,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            val isCompactHeight = maxHeight < 580.dp
            val avatarSize = if (isCompactHeight) 104.dp else 138.dp
            val topSpacer = if (isCompactHeight) 32.dp else 104.dp
            val declineSize = if (isCompactHeight) 146.dp else 178.dp
            val answerSize = if (isCompactHeight) 106.dp else 132.dp
            val answerBottomOffset = if (isCompactHeight) 112.dp else 152.dp

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Top
            ) {
                Spacer(Modifier.height(topSpacer))

                Box(
                    modifier = Modifier
                        .size(avatarSize)
                        .then(
                            if (photoUri != null) {
                                Modifier.shadow(
                                    elevation = 18.dp,
                                    shape = CircleShape,
                                    ambientColor = Color.Black.copy(alpha = 0.16f),
                                    spotColor = Color.Black.copy(alpha = 0.22f)
                                )
                            } else {
                                Modifier.border(
                                    width = 1.5.dp,
                                    color = Color(0xFFD2D6DE),
                                    shape = CircleShape
                                )
                            }
                        )
                        .clip(CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    ContactAvatar(
                        name = primaryLabel,
                        photoUri = photoUri,
                        size = avatarSize,
                        backgroundColor = if (photoUri != null) MinimalAvatarBg else Color.White,
                        contentColor = MinimalPrimaryText
                    )
                }

                Spacer(Modifier.height(if (isCompactHeight) 16.dp else 28.dp))

                Text(
                    text = primaryLabel,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = if (primaryLabel.length > 16) 24.sp else 28.sp
                    ),
                    color = MinimalPrimaryText,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (lineDetails.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = lineDetails,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Normal
                        ),
                        color = MinimalSecondaryText,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, bottom = 28.dp)
                    .size(declineSize)
                    .clip(MinimalDeclineBlobShape)
                    .background(MinimalDeclineRed)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = Color.White),
                        role = Role.Button,
                        onClick = onDecline
                    )
                    .testTag("incoming_decline_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.CallEnd,
                    contentDescription = "Decline",
                    tint = Color.White,
                    modifier = Modifier
                        .padding(start = 8.dp, top = 10.dp)
                        .size(if (isCompactHeight) 30.dp else 34.dp)
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 34.dp, bottom = answerBottomOffset)
                    .size(answerSize)
                    .clip(MinimalAnswerPebbleShape)
                    .background(MinimalAnswerGreen)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = Color.White),
                        role = Role.Button,
                        onClick = onAnswer
                    )
                    .testTag("incoming_answer_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Call,
                    contentDescription = "Answer",
                    tint = Color.White,
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .size(if (isCompactHeight) 26.dp else 30.dp)
                )
            }
        }
    }
}
