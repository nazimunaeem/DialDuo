package com.ipdial.ui.components

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ipdial.service.sim.DefaultDialerHelper

/**
 * Guides users on Android 13+ when a sideloaded / APK-updated install shows
 * "Restricted setting — For your security, this setting is currently unavailable"
 * when trying to assign DialDuo as the Default Phone App.
 */
@Composable
fun RestrictedDefaultDialerDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isSideloadRestricted = DefaultDialerHelper.isRestrictedSettingsLikely(context)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isSideloadRestricted) {
                        "Allow Restricted Setting"
                    } else {
                        "Set Default Phone App"
                    },
                    modifier = Modifier.weight(1f),
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("restricted_dialer_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close"
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (isSideloadRestricted) {
                        "Android blocks setting Default Phone App for apps installed outside Play Store (\"Restricted setting\")."
                    } else {
                        "If Android blocked or did not switch your Default Phone App, you can enable it manually:"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "1. Tap \"Open App Info\" below.\n" +
                        "2. Tap the top-right ⋮ menu -> \"Allow restricted settings\".\n" +
                        "3. Tap \"Default Apps\" -> \"Phone app\" -> choose DialDuo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    try {
                        context.startActivity(DefaultDialerHelper.createAppDetailsIntent(context))
                    } catch (_: Throwable) {
                        Toast.makeText(
                            context,
                            "Open Android Settings -> Apps -> DialDuo -> ⋮ -> Allow restricted settings",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                },
                modifier = Modifier.testTag("restricted_dialer_open_app_info_button")
            ) {
                Text("Open App Info")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val intent = DefaultDialerHelper.createDefaultAppsSettingsIntent(context)
                        if (intent != null) {
                            try {
                                context.startActivity(intent)
                            } catch (_: Throwable) {
                                Toast.makeText(
                                    context,
                                    "Open Settings -> Apps -> Default apps -> Phone app",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        } else {
                            Toast.makeText(
                                context,
                                "Open Settings -> Apps -> Default apps -> Phone app",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    },
                    modifier = Modifier.testTag("restricted_dialer_default_apps_button")
                ) {
                    Text("Default Apps")
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("restricted_dialer_done_button")
                ) {
                    Text("Close")
                }
            }
        }
    )
}
