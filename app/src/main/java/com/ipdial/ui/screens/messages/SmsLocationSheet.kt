package com.ipdial.ui.screens.messages

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.ipdial.data.sms.SmsInsertFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

private data class ResolvedLocation(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val addressLabel: String
)

private fun hasAnyLocationPermission(context: Context): Boolean {
    val coarse = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    val fine = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    return coarse || fine
}

@SuppressLint("MissingPermission")
private suspend fun fetchCurrentLocation(context: Context): ResolvedLocation? = withContext(Dispatchers.IO) {
    if (!hasAnyLocationPermission(context)) return@withContext null
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return@withContext null

    val enabledProviders = buildList {
        if (runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)) {
            add(LocationManager.GPS_PROVIDER)
        }
        if (runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)) {
            add(LocationManager.NETWORK_PROVIDER)
        }
    }

    val lastKnown = listOf(
        LocationManager.GPS_PROVIDER,
        LocationManager.NETWORK_PROVIDER,
        LocationManager.PASSIVE_PROVIDER
    ).mapNotNull { provider ->
        runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
    }.maxByOrNull { it.time }

    // Use a recent last-known fix (< 2 min) immediately when available and reasonably accurate.
    val nowMs = System.currentTimeMillis()
    val freshLastKnown = lastKnown?.takeIf { (nowMs - it.time) < 120_000L && it.accuracy <= 100f }

    val pickedLocation: Location? = freshLastKnown ?: run {
        val primaryProvider = enabledProviders.firstOrNull()
        if (primaryProvider != null) {
            withTimeoutOrNull(8_000L) {
                requestSingleFix(context, lm, primaryProvider)
            } ?: lastKnown
        } else {
            lastKnown
        }
    }

    val loc = pickedLocation ?: return@withContext null
    val addressLabel = reverseGeocodeAddress(context, loc.latitude, loc.longitude)
    ResolvedLocation(
        latitude = loc.latitude,
        longitude = loc.longitude,
        accuracyMeters = loc.accuracy,
        addressLabel = addressLabel
    )
}

@SuppressLint("MissingPermission")
private suspend fun requestSingleFix(
    context: Context,
    lm: LocationManager,
    provider: String
): Location? = suspendCancellableCoroutine { cont ->
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val signal = CancellationSignal()
        cont.invokeOnCancellation { signal.cancel() }
        runCatching {
            lm.getCurrentLocation(provider, signal, ContextCompat.getMainExecutor(context)) { loc ->
                if (cont.isActive) cont.resume(loc)
            }
        }.onFailure {
            if (cont.isActive) cont.resume(null)
        }
    } else {
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                runCatching { lm.removeUpdates(this) }
                if (cont.isActive) cont.resume(location)
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }
        cont.invokeOnCancellation { runCatching { lm.removeUpdates(listener) } }
        runCatching {
            @Suppress("DEPRECATION")
            lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
        }.onFailure {
            if (cont.isActive) cont.resume(null)
        }
    }
}

private suspend fun reverseGeocodeAddress(
    context: Context,
    latitude: Double,
    longitude: Double
): String {
    if (!Geocoder.isPresent()) return ""
    val geocoder = Geocoder(context, Locale.getDefault())
    val address: Address? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        withTimeoutOrNull(3_000L) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    geocoder.getFromLocation(latitude, longitude, 1) { list ->
                        if (cont.isActive) cont.resume(list.firstOrNull())
                    }
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    } else {
        runCatching {
            @Suppress("DEPRECATION")
            geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull()
        }.getOrNull()
    }
    return address?.let { addr ->
        addr.getAddressLine(0)?.takeIf { it.isNotBlank() }
            ?: listOfNotNull(addr.subLocality, addr.locality, addr.countryName)
                .filter { it.isNotBlank() }
                .joinToString(", ")
    }.orEmpty()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationInsertSheet(
    onInsertText: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isLocating by remember { mutableStateOf(false) }
    var resolvedLocation by remember { mutableStateOf<ResolvedLocation?>(null) }
    var statusError by remember { mutableStateOf<String?>(null) }
    var placeQuery by remember { mutableStateOf("") }

    fun loadGpsLocation() {
        if (isLocating) return
        isLocating = true
        statusError = null
        scope.launch {
            val result = fetchCurrentLocation(context)
            isLocating = false
            if (result != null) {
                resolvedLocation = result
            } else {
                statusError = "Could not get your location. Turn on GPS or type a place below."
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            loadGpsLocation()
        } else {
            statusError = "Location permission denied. You can still type an address or place below."
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = smsSheetContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag("sms_location_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Share Map Location",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Inserts a Google Maps link as plain SMS text.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Current GPS location card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = smsSheetCardColor(),
                border = BorderStroke(1.dp, smsDividerColor()),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MyLocation,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Current Location",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            val loc = resolvedLocation
                            Text(
                                text = when {
                                    isLocating -> "Fetching GPS / network location…"
                                    loc != null -> loc.addressLabel.ifBlank {
                                        String.format(Locale.US, "%.5f, %.5f (±%.0fm)", loc.latitude, loc.longitude, loc.accuracyMeters)
                                    }
                                    statusError != null -> statusError!!
                                    else -> "Uses your phone's location to build a map link."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (statusError != null && loc == null && !isLocating) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isLocating) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    val loc = resolvedLocation
                    if (loc == null) {
                        Button(
                            onClick = {
                                if (hasAnyLocationPermission(context)) {
                                    loadGpsLocation()
                                } else {
                                    permissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_COARSE_LOCATION,
                                            Manifest.permission.ACCESS_FINE_LOCATION
                                        )
                                    )
                                }
                            },
                            enabled = !isLocating,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("sms_fetch_location_button")
                        ) {
                            Text(if (isLocating) "Locating…" else "Get Current Location")
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val url = SmsInsertFormatters.formatMapsCoordsUrl(loc.latitude, loc.longitude)
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    }.onFailure {
                                        Toast.makeText(context, "No map app found", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                border = smsOutlinedButtonBorder(),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("Preview")
                            }
                            Button(
                                onClick = {
                                    onInsertText(
                                        SmsInsertFormatters.formatLocationText(
                                            latitude = loc.latitude,
                                            longitude = loc.longitude,
                                            addressLabel = loc.addressLabel,
                                            accuracyMeters = loc.accuracyMeters
                                        )
                                    )
                                    onDismiss()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("sms_insert_current_location_button")
                            ) {
                                Text("Insert")
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = smsDividerColor())

            // Manual place / address link (zero permission required)
            Text(
                text = "Or send a place link",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            OutlinedTextField(
                value = placeQuery,
                onValueChange = { placeQuery = it },
                placeholder = { Text("Type an address or landmark") },
                leadingIcon = { Icon(Icons.Default.LocationOn, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = smsFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sms_location_place_input")
            )
            Button(
                onClick = {
                    val formatted = SmsInsertFormatters.formatPlaceLinkText(placeQuery)
                    if (formatted.isNotEmpty()) {
                        onInsertText(formatted)
                        onDismiss()
                    }
                },
                enabled = placeQuery.trim().length >= 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("sms_insert_place_button")
            ) {
                Text("Insert Place Link")
            }
        }
    }
}
