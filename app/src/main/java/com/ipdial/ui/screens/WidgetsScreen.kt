package com.ipdial.ui.screens

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ipdial.data.scheduler.ScheduledCallStatus
import com.ipdial.ui.SipViewModel
import com.ipdial.ui.components.ContactAvatar
import com.ipdial.ui.components.IPDialTopBar
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glass
import com.ipdial.widget.BalanceAppWidgetProvider
import com.ipdial.widget.CustomContactAppWidgetProvider
import com.ipdial.widget.FavoritesAppWidgetProvider
import com.ipdial.widget.QuickActionsAppWidgetProvider
import com.ipdial.widget.WidgetContract
import com.ipdial.widget.WidgetPinResultReceiver

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WidgetsScreen(
    vm: SipViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val isGlass = LocalGlassMode.current != GlassMode.None

    val accounts by vm.accounts.collectAsState()
    val contacts by vm.contacts.collectAsState()
    val scheduledCalls by vm.scheduledCalls.collectAsState()
    val simLines by vm.simLines.collectAsState()
    val lastDialedNumber by vm.lastDialedNumber.collectAsState()
    var headerBalanceGroups by remember {
        mutableStateOf<List<com.ipdial.data.model.HeaderBalanceSourceGroup>>(emptyList())
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        headerBalanceGroups = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.ipdial.widget.WidgetDataLoader.loadBalanceSnapshot(context).groups
        }
    }

    val favoriteContacts = remember(contacts) {
        contacts.filter { it.isFavorite && it.numbers.isNotEmpty() }
    }
    val upcomingScheduledCount = remember(scheduledCalls) {
        scheduledCalls.count {
            it.status == ScheduledCallStatus.PENDING || it.status == ScheduledCallStatus.TRIGGERED
        }
    }
    val enabledSipAccounts = remember(accounts) { accounts.filter { it.isEnabled } }

    val appWidgetManager = remember(context) { AppWidgetManager.getInstance(context) }
    val isPinSupported = remember(appWidgetManager) {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            appWidgetManager?.isRequestPinAppWidgetSupported == true
    }

    var pinRequestNonce by remember { mutableIntStateOf(500) }
    var showCustomContactPicker by remember { mutableStateOf(false) }

    fun pinProvider(
        providerClass: Class<*>,
        label: String,
        configureCallbackIntent: (Intent.() -> Unit)? = null
    ) {
        val mgr = appWidgetManager
        if (mgr == null || !isPinSupported) {
            Toast.makeText(
                context,
                "Long-press your home screen → Widgets → DialDuo to add $label",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val component = ComponentName(context, providerClass)
        val callbackIntent = Intent(context, WidgetPinResultReceiver::class.java).apply {
            action = WidgetContract.ACTION_WIDGET_PIN_RESULT
            configureCallbackIntent?.invoke(this)
        }
        val successCallback = if (configureCallbackIntent != null) {
            pinRequestNonce += 1
            PendingIntent.getBroadcast(
                context,
                pinRequestNonce,
                callbackIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
        } else {
            null
        }
        val requested = runCatching {
            mgr.requestPinAppWidget(component, null, successCallback)
        }.getOrDefault(false)
        if (!requested) {
            Toast.makeText(
                context,
                "Launcher declined request. Long-press home screen → Widgets → DialDuo",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    Scaffold(
        containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background,
        topBar = {
            IPDialTopBar(
                accounts = accounts,
                vm = vm,
                title = "Home Screen Widgets",
                onBack = onBack
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (isGlass) Modifier.glass(RoundedCornerShape(18.dp)) else Modifier)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPinSupported) Icons.Default.Widgets else Icons.Default.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = if (isPinSupported) {
                                    "Tap \"Add to Home Screen\" on any widget below to place it right onto your launcher, or resize widgets freely after pinning."
                                } else {
                                    "Your launcher doesn't support in-app pinning. Long-press your home screen → Widgets → DialDuo to add any widget below."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // 1. Balances Widget Card
                item {
                    WidgetOfferCard(
                        title = "Balances Widget",
                        subtitle = if (headerBalanceGroups.isEmpty()) {
                            "Shows SIM & SIP account balances with 1-tap refresh"
                        } else {
                            "${headerBalanceGroups.size} balance source${if (headerBalanceGroups.size == 1) "" else "s"} ready to display"
                        },
                        sizeBadge = "4 × 2 · Resizable",
                        accentColor = Color(0xFF0E9F6E),
                        icon = Icons.Default.AccountBalanceWallet,
                        isPinSupported = isPinSupported,
                        pinButtonTag = "widget_pin_balance_button",
                        onPinClick = {
                            pinProvider(
                                providerClass = BalanceAppWidgetProvider::class.java,
                                label = "Balances widget"
                            ) {
                                putExtra(WidgetContract.EXTRA_PENDING_WIDGET_KIND, WidgetContract.KIND_BALANCE)
                                putExtra(WidgetContract.EXTRA_PENDING_BALANCE_USE_ALL, true)
                            }
                        }
                    ) {
                        BalanceWidgetPreview(groups = headerBalanceGroups)
                    }
                }

                // 2. Favorite Contacts Widget Card
                item {
                    WidgetOfferCard(
                        title = "Favorite Contacts Widget",
                        subtitle = if (favoriteContacts.isEmpty()) {
                            "Star any contact in DialDuo for one-tap speed dial from home screen"
                        } else {
                            "${favoriteContacts.size} starred contact${if (favoriteContacts.size == 1) "" else "s"} synced"
                        },
                        sizeBadge = "4 × 2 · Resizable",
                        accentColor = Color(0xFFD97706),
                        icon = Icons.Default.Star,
                        isPinSupported = isPinSupported,
                        pinButtonTag = "widget_pin_favorites_button",
                        onPinClick = {
                            pinProvider(
                                providerClass = FavoritesAppWidgetProvider::class.java,
                                label = "Favorite Contacts widget"
                            )
                        }
                    ) {
                        FavoritesWidgetPreview(favorites = favoriteContacts)
                    }
                }

                // 3. Quick Call Contact Widget Card
                item {
                    WidgetOfferCard(
                        title = "Quick Call Contact",
                        subtitle = "Pin a dedicated 1-tap call tile for any person or custom number with your preferred SIM or SIP line",
                        sizeBadge = "2 × 1 · Custom",
                        accentColor = Color(0xFF1D6FE8),
                        icon = Icons.Default.Person,
                        isPinSupported = isPinSupported,
                        pinButtonTag = "widget_pin_custom_contact_button",
                        pinButtonLabel = if (isPinSupported) "Pick Contact & Pin" else "How to Add",
                        onPinClick = {
                            if (isPinSupported) {
                                showCustomContactPicker = true
                            } else {
                                Toast.makeText(
                                    context,
                                    "Long-press home screen → Widgets → DialDuo → Quick Call Contact",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    ) {
                        CustomContactWidgetPreview()
                    }
                }

                // 4. Quick Dial & Schedule Widget Card
                item {
                    WidgetOfferCard(
                        title = "Quick Dial & Schedule",
                        subtitle = "Instant home-screen shortcuts for Keypad, Redial, Call Scheduler & Balances",
                        sizeBadge = "4 × 1",
                        accentColor = Color(0xFF0F766E),
                        icon = Icons.Default.Schedule,
                        isPinSupported = isPinSupported,
                        pinButtonTag = "widget_pin_quick_actions_button",
                        onPinClick = {
                            pinProvider(
                                providerClass = QuickActionsAppWidgetProvider::class.java,
                                label = "Quick Dial & Schedule widget"
                            )
                        }
                    ) {
                        QuickActionsWidgetPreview(
                            lastDialedNumber = lastDialedNumber,
                            upcomingScheduledCount = upcomingScheduledCount
                        )
                    }
                }
            }
        }
    }

    if (showCustomContactPicker) {
        QuickContactWidgetPickerDialog(
            contacts = contacts.filter { it.numbers.isNotEmpty() },
            simLines = simLines,
            sipAccounts = enabledSipAccounts,
            onDismiss = { showCustomContactPicker = false },
            onConfirmPin = { name, number, photoUri, lineId, lineLabel ->
                showCustomContactPicker = false
                pinProvider(
                    providerClass = CustomContactAppWidgetProvider::class.java,
                    label = "Quick Call Contact"
                ) {
                    putExtra(WidgetContract.EXTRA_PENDING_WIDGET_KIND, WidgetContract.KIND_CUSTOM_CONTACT)
                    putExtra(WidgetContract.EXTRA_PENDING_CUSTOM_NAME, name)
                    putExtra(WidgetContract.EXTRA_PENDING_CUSTOM_NUMBER, number)
                    putExtra(WidgetContract.EXTRA_PENDING_CUSTOM_PHOTO_URI, photoUri)
                    putExtra(WidgetContract.EXTRA_PENDING_CUSTOM_LINE_ID, lineId)
                    putExtra(WidgetContract.EXTRA_PENDING_CUSTOM_LINE_LABEL, lineLabel)
                }
            }
        )
    }
}

@Composable
private fun WidgetOfferCard(
    title: String,
    subtitle: String,
    sizeBadge: String,
    accentColor: Color,
    icon: ImageVector,
    isPinSupported: Boolean,
    pinButtonTag: String,
    pinButtonLabel: String = if (isPinSupported) "Add to Home Screen" else "Long-press Home Screen → Widgets",
    onPinClick: () -> Unit,
    previewContent: @Composable () -> Unit
) {
    val isGlass = LocalGlassMode.current != GlassMode.None
    val cardShape = RoundedCornerShape(22.dp)

    Surface(
        shape = cardShape,
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isGlass) Modifier.glass(cardShape) else Modifier)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = accentColor.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = sizeBadge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Miniature visual preview resembling Android home screen card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.08f),
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            )
                        )
                    )
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        RoundedCornerShape(18.dp)
                    )
                    .padding(12.dp)
            ) {
                previewContent()
            }

            Button(
                onClick = onPinClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag(pinButtonTag)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.AddToHomeScreen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(pinButtonLabel)
            }
        }
    }
}

@Composable
private fun BalanceWidgetPreview(groups: List<com.ipdial.data.model.HeaderBalanceSourceGroup>) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Balances",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Updated just now",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }

            val previewItems = groups.flatMap { it.items }.take(2)
            if (previewItems.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "GP · Main",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "৳145.50",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF0078D4)
                    )
                }
            } else {
                previewItems.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(item.accentHex)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = item.shortTag.take(2),
                                color = Color.White,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${item.sourceTitle} · ${item.metric.label}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = item.fullValue,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(item.accentHex)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoritesWidgetPreview(favorites: List<com.ipdial.data.model.Contact>) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = null,
                    tint = Color(0xFFD97706),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Favorites",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Default.Dialpad,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }
            val display = favorites.take(2)
            if (display.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ContactAvatar(name = "Alex Morgan", size = 32.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Alex Morgan",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "+880 1711-000000",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF1E6B3C)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Call,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            } else {
                display.forEach { contact ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ContactAvatar(
                            name = contact.name,
                            photoUri = contact.photoUri,
                            size = 30.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = contact.name,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = contact.numbers.firstOrNull().orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF1E6B3C)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Call,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomContactWidgetPreview() {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ContactAvatar(name = "Home", size = 36.dp)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Home · 1-Tap Call",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Calls directly with your chosen SIM or SIP line",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1E6B3C)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Call,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun QuickActionsWidgetPreview(
    lastDialedNumber: String?,
    upcomingScheduledCount: Int
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickActionPreviewTile(
                icon = Icons.Default.Dialpad,
                label = "Keypad",
                accent = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            QuickActionPreviewTile(
                icon = Icons.Default.History,
                label = lastDialedNumber?.takeIf { it.isNotBlank() }?.take(8) ?: "Redial",
                accent = Color(0xFF15803D),
                modifier = Modifier.weight(1f)
            )
            QuickActionPreviewTile(
                icon = Icons.Default.Schedule,
                label = if (upcomingScheduledCount > 0) "Plan ($upcomingScheduledCount)" else "Schedule",
                accent = Color(0xFF0F766E),
                modifier = Modifier.weight(1f)
            )
            QuickActionPreviewTile(
                icon = Icons.Default.AccountBalanceWallet,
                label = "Balances",
                accent = Color(0xFF0078D4),
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun QuickActionPreviewTile(
    icon: ImageVector,
    label: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickContactWidgetPickerDialog(
    contacts: List<com.ipdial.data.model.Contact>,
    simLines: List<com.ipdial.service.sim.SimLine>,
    sipAccounts: List<com.ipdial.data.model.SipAccount>,
    onDismiss: () -> Unit,
    onConfirmPin: (
        name: String,
        number: String,
        photoUri: String,
        lineId: String,
        lineLabel: String
    ) -> Unit
) {
    var nameInput by remember { mutableStateOf("") }
    var numberInput by remember { mutableStateOf("") }
    var photoUriInput by remember { mutableStateOf("") }
    var lineIdInput by remember { mutableStateOf("") }
    var lineLabelInput by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }

    val filtered = remember(contacts, search) {
        val q = search.trim()
        if (q.isEmpty()) contacts else contacts.filter { c ->
            c.name.contains(q, ignoreCase = true) || c.numbers.any { it.contains(q, ignoreCase = true) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick Call Contact Widget") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = {
                        nameInput = it
                        if (it.isBlank()) photoUriInput = ""
                    },
                    label = { Text("Display Name (optional)") },
                    leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = numberInput,
                    onValueChange = { numberInput = it },
                    label = { Text("Phone Number or SIP URI") },
                    leadingIcon = { Icon(Icons.Default.Phone, contentDescription = null) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("widget_picker_number_input")
                )

                Text(
                    text = "Preferred Line",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = lineIdInput.isBlank(),
                        onClick = {
                            lineIdInput = ""
                            lineLabelInput = ""
                        },
                        label = { Text("Ask") }
                    )
                    simLines.forEach { sim ->
                        FilterChip(
                            selected = lineIdInput == sim.id,
                            onClick = {
                                lineIdInput = sim.id
                                lineLabelInput = sim.label
                            },
                            leadingIcon = {
                                Icon(Icons.Default.SimCard, contentDescription = null, modifier = Modifier.size(14.dp))
                            },
                            label = { Text(sim.label) }
                        )
                    }
                    sipAccounts.forEach { acc ->
                        FilterChip(
                            selected = lineIdInput == acc.id,
                            onClick = {
                                lineIdInput = acc.id
                                lineLabelInput = acc.label
                            },
                            leadingIcon = {
                                Icon(Icons.Default.WifiCalling3, contentDescription = null, modifier = Modifier.size(14.dp))
                            },
                            label = { Text(acc.label) }
                        )
                    }
                }

                if (contacts.isNotEmpty()) {
                    HorizontalDivider()
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Filter contacts...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(filtered.take(25), key = { it.id }) { contact ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        nameInput = contact.name
                                        numberInput = contact.numbers.firstOrNull().orEmpty()
                                        photoUriInput = contact.photoUri?.toString().orEmpty()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ContactAvatar(
                                    name = contact.name,
                                    photoUri = contact.photoUri,
                                    size = 32.dp
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = contact.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = contact.numbers.firstOrNull().orEmpty(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = numberInput.trim().isNotBlank(),
                onClick = {
                    onConfirmPin(
                        nameInput.trim(),
                        numberInput.trim(),
                        photoUriInput.trim(),
                        lineIdInput,
                        lineLabelInput
                    )
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("widget_picker_confirm_pin")
            ) {
                Text("Add Widget")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
