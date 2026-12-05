package com.ipdial.ui.screens.balance

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.ipdial.data.teletalk.TeletalkHtmlParser
import com.ipdial.data.teletalk.TeletalkLineAccount
import com.ipdial.data.teletalk.TeletalkLineUiState
import com.ipdial.ui.theme.glass

val TeletalkAccent = Color(0xFF15803D)

@Composable
fun TeletalkLineBalanceCard(
    line: TeletalkLineAccount,
    uiState: TeletalkLineUiState?,
    isGlass: Boolean,
    modifier: Modifier = Modifier,
    isDragging: Boolean = false,
    onReload: () -> Unit,
    onRelogin: () -> Unit,
    onOpenDetails: () -> Unit = {}
) {
    val summary = uiState?.summary
    val isLoading = uiState?.isLoading == true
    val cardShape = RoundedCornerShape(16.dp)
    val displayNumber = TeletalkHtmlParser.formatMsisdnDisplay(line.msisdn)
    val borderColor = if (isDragging) TeletalkAccent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    val borderWidth = if (isDragging) 2.dp else 0.75.dp

    Surface(
        shape = cardShape,
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isGlass) 0.dp else if (isDragging) 6.dp else 1.5.dp,
        shadowElevation = if (isDragging) 8.dp else 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isGlass) Modifier.glass(cardShape).border(if (isDragging) 2.dp else 0.dp, if (isDragging) TeletalkAccent else Color.Transparent, cardShape)
                else Modifier.border(borderWidth, borderColor, cardShape)
            )
            .clip(cardShape)
            .clickable(onClick = onOpenDetails)
            .testTag("teletalk_line_card_${line.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            TeletalkAccent.copy(alpha = if (isDragging) 0.18f else 0.12f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        TeletalkBadge(
                            text = "Teletalk",
                            containerColor = TeletalkAccent.copy(alpha = 0.16f),
                            contentColor = TeletalkAccent
                        )
                        Icon(
                            imageVector = Icons.Default.Verified,
                            contentDescription = "Connected Teletalk account",
                            tint = TeletalkAccent,
                            modifier = Modifier.size(12.dp)
                        )
                    }

                    if (isLoading) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("teletalk_loading_${line.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = TeletalkAccent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    } else {
                        IconButton(
                            onClick = onReload,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("teletalk_reload_${line.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Reload Teletalk line $displayNumber",
                                tint = TeletalkAccent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                if (isLoading) {
                    LinearProgressIndicator(
                        color = TeletalkAccent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }

                val subLabel = summary?.subscriberName
                    ?.takeIf { it.isNotBlank() && it != "Subscriber" }
                    ?: displayNumber

                Text(
                    text = subLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = summary?.mainBalance ?: "—",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 21.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Spacer(Modifier.height(2.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Data",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Text(
                            text = summary?.remainingData ?: "—",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            ),
                            color = Color(0xFF0284C7),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Valid",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Text(
                            text = summary?.mainValidTill?.substringBefore(",") ?: "—",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            ),
                            color = TeletalkAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!uiState?.errorMessage.isNullOrBlank()) {
                    Text(
                        text = if (uiState?.requiresReauth == true) "Session expired • Tap to re-login" else uiState?.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clickable(enabled = uiState?.requiresReauth == true) { onRelogin() }
                            .testTag("teletalk_relogin_${line.id}")
                    )
                } else {
                    val pkg = summary?.dataPackage?.takeIf { it.isNotBlank() && it != "N/A" }
                    Text(
                        text = pkg ?: "Tap for details",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun TeletalkLoginCard(
    initialMsisdn: String = "",
    isLoading: Boolean,
    statusMessage: String?,
    errorMessage: String?,
    isGlass: Boolean,
    onLogin: (msisdn: String, password: String) -> Unit
) {
    var msisdn by rememberSaveable(initialMsisdn) { mutableStateOf(initialMsisdn) }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }

    val cardShape = RoundedCornerShape(20.dp)
    val focusManager = LocalFocusManager.current
    val coroutineScope = rememberCoroutineScope()
    val passwordAndSubmitBringIntoView = remember { BringIntoViewRequester() }

    Surface(
        shape = cardShape,
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isGlass) 0.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isGlass) Modifier.glass(cardShape)
                else Modifier.border(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), cardShape)
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column {
                Text(
                    text = "Teletalk e-Selfcare Login",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Sign in with your Teletalk mobile number and self-care password to sync balance and data.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            OutlinedTextField(
                value = msisdn,
                onValueChange = { msisdn = it },
                label = { Text("Teletalk Mobile Number") },
                placeholder = { Text("015XXXXXXXX or +88015XXXXXXXX") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.PhoneAndroid,
                        contentDescription = null,
                        tint = TeletalkAccent
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Phone,
                    imeAction = ImeAction.Next
                ),
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("teletalk_msisdn_input")
            )

            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.bringIntoViewRequester(passwordAndSubmitBringIntoView)
            ) {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Self-care Password") },
                    leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                    trailingIcon = {
                        IconButton(
                            onClick = { passwordVisible = !passwordVisible },
                            modifier = Modifier.testTag("teletalk_password_visibility_toggle")
                        ) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (passwordVisible) "Hide password" else "Show password"
                            )
                        }
                    },
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            focusManager.clearFocus()
                            if (!isLoading && msisdn.isNotBlank() && password.isNotBlank()) {
                                onLogin(msisdn, password)
                            }
                        }
                    ),
                    enabled = !isLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusEvent { state ->
                            if (state.isFocused) {
                                coroutineScope.launch { passwordAndSubmitBringIntoView.bringIntoView() }
                            }
                        }
                        .testTag("teletalk_password_input")
                )

                Button(
                    onClick = { onLogin(msisdn, password) },
                    enabled = !isLoading && msisdn.isNotBlank() && password.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = TeletalkAccent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("teletalk_login_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Connecting to Teletalk...")
                    } else {
                        Text("Sign In to Teletalk")
                    }
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TeletalkMetricTile(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = accent,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TeletalkBadge(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp
            ),
            color = contentColor,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            maxLines = 1
        )
    }
}
