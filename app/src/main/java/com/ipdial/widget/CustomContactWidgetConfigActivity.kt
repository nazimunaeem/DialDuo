package com.ipdial.widget

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.ipdial.data.model.Contact
import com.ipdial.data.model.SipAccount
import com.ipdial.data.repository.AccountRepository
import com.ipdial.data.repository.ContactsRepository
import com.ipdial.service.sim.SimLine
import com.ipdial.service.sim.SimPhoneAccountHelper
import com.ipdial.ui.components.ContactAvatar
import com.ipdial.ui.theme.GlassMode
import com.ipdial.ui.theme.IPDialTheme
import com.ipdial.ui.theme.LocalGlassMode
import com.ipdial.ui.theme.glass
import com.ipdial.ui.theme.glassTopBar
import com.ipdial.ui.theme.glassTopBarColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CustomContactWidgetConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val appWidgetId = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setResult(RESULT_CANCELED)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val repo = AccountRepository(this)
        val themeMode = repo.getThemeModeSync()
        val fontMultiplier = repo.getFontSizeMultiplierSync()

        setContent {
            IPDialTheme(themeMode = themeMode, fontMultiplier = fontMultiplier) {
                CustomContactWidgetConfigContent(
                    appWidgetId = appWidgetId,
                    onCancel = { finish() },
                    onSave = { config ->
                        WidgetConfigStore.saveCustomContactConfig(this, config)
                        AppWidgetUpdater.refreshCustomContactWidget(this, appWidgetId)
                        setResult(
                            RESULT_OK,
                            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                        )
                        finish()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CustomContactWidgetConfigContent(
    appWidgetId: Int,
    onCancel: () -> Unit,
    onSave: (CustomContactWidgetConfig) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isGlass = LocalGlassMode.current != GlassMode.None

    var nameInput by remember { mutableStateOf("") }
    var numberInput by remember { mutableStateOf("") }
    var photoUriInput by remember { mutableStateOf("") }
    var selectedLineId by remember { mutableStateOf("") }
    var selectedLineLabel by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }

    var isLoading by remember { mutableStateOf(true) }
    var contacts by remember { mutableStateOf<List<Contact>>(emptyList()) }
    var simLines by remember { mutableStateOf<List<SimLine>>(emptyList()) }
    var sipAccounts by remember { mutableStateOf<List<SipAccount>>(emptyList()) }
    var hasContactsPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    suspend fun loadData(syncIfPermitted: Boolean) {
        val loaded = withContext(Dispatchers.IO) {
            if (syncIfPermitted) {
                runCatching { ContactsRepository(context).syncContacts() }
            }
            val existing = WidgetConfigStore.getCustomContactConfig(context, appWidgetId)
            val allContacts = WidgetDataLoader.loadAllContactsForPicker(context)
            val sims = runCatching { SimPhoneAccountHelper.getAvailableSimLines(context) }
                .getOrDefault(emptyList())
            val sips = AccountRepository(context).accounts.first().filter { it.isEnabled }
            Quad(existing, allContacts, sims, sips)
        }
        val (existing, allContacts, sims, sips) = loaded
        contacts = allContacts
        simLines = sims
        sipAccounts = sips
        if (existing != null && numberInput.isBlank() && nameInput.isBlank()) {
            nameInput = existing.name
            numberInput = existing.phoneNumber
            photoUriInput = existing.photoUri
            selectedLineId = existing.lineId
            selectedLineLabel = existing.lineLabel
        }
        isLoading = false
    }

    val contactsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasContactsPerm = granted
        if (granted) {
            scope.launch { loadData(syncIfPermitted = true) }
        }
    }

    LaunchedEffect(appWidgetId) {
        loadData(syncIfPermitted = false)
        if (contacts.isEmpty() && hasContactsPerm) {
            loadData(syncIfPermitted = true)
        }
    }

    val filteredContacts = remember(contacts, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) contacts
        else contacts.filter { c ->
            c.name.contains(q, ignoreCase = true) ||
                c.numbers.any { it.contains(q, ignoreCase = true) }
        }
    }

    val canSave = numberInput.trim().isNotBlank()

    Scaffold(
        containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = glassTopBarColors(),
                modifier = if (isGlass) Modifier.glassTopBar() else Modifier,
                title = {
                    Text(
                        text = "Configure Quick Call Widget",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("custom_widget_cfg_cancel")
                    ) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Cancel")
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface,
                tonalElevation = if (isGlass) 0.dp else 3.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .widthIn(max = 600.dp)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            enabled = canSave,
                            onClick = {
                                onSave(
                                    CustomContactWidgetConfig(
                                        appWidgetId = appWidgetId,
                                        name = nameInput.trim(),
                                        phoneNumber = numberInput.trim(),
                                        photoUri = photoUriInput.trim(),
                                        lineId = selectedLineId,
                                        lineLabel = selectedLineLabel
                                    )
                                )
                            },
                            modifier = Modifier
                                .weight(1.4f)
                                .heightIn(min = 48.dp)
                                .testTag("custom_widget_cfg_save")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Save Widget")
                        }
                    }
                }
            }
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
                    .widthIn(max = 600.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (isGlass) Modifier.glass(RoundedCornerShape(18.dp)) else Modifier)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Contact or Number",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            OutlinedTextField(
                                value = nameInput,
                                onValueChange = {
                                    nameInput = it
                                    if (it.isBlank()) photoUriInput = ""
                                },
                                label = { Text("Display Name (optional)") },
                                leadingIcon = {
                                    Icon(Icons.Default.Person, contentDescription = null)
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("custom_widget_cfg_name")
                            )
                            OutlinedTextField(
                                value = numberInput,
                                onValueChange = { numberInput = it },
                                label = { Text("Phone Number or SIP URI") },
                                leadingIcon = {
                                    Icon(Icons.Default.Phone, contentDescription = null)
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("custom_widget_cfg_number")
                            )

                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "Preferred Line",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = selectedLineId.isBlank(),
                                    onClick = {
                                        selectedLineId = ""
                                        selectedLineLabel = ""
                                    },
                                    label = { Text("Ask every time") }
                                )
                                simLines.forEach { line ->
                                    FilterChip(
                                        selected = selectedLineId == line.id,
                                        onClick = {
                                            selectedLineId = line.id
                                            selectedLineLabel = line.label
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.SimCard,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        label = { Text(line.label) }
                                    )
                                }
                                sipAccounts.forEach { acc ->
                                    FilterChip(
                                        selected = selectedLineId == acc.id,
                                        onClick = {
                                            selectedLineId = acc.id
                                            selectedLineLabel = acc.label
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.WifiCalling3,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        label = { Text(acc.label) }
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Pick from Contacts",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (!hasContactsPerm) {
                            TextButton(
                                onClick = { contactsPermLauncher.launch(Manifest.permission.READ_CONTACTS) }
                            ) {
                                Icon(
                                    Icons.Default.Contacts,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Grant Access")
                            }
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search saved contacts...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_widget_cfg_search")
                    )
                }

                if (isLoading) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                } else if (filteredContacts.isEmpty()) {
                    item {
                        Text(
                            text = if (hasContactsPerm) "No matching contacts found. Enter a number above." else "Contacts permission not granted. You can enter any custom number above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                        )
                    }
                } else {
                    items(filteredContacts.take(80), key = { it.id }) { contact ->
                        val isSelected = numberInput.trim() in contact.numbers &&
                            nameInput.trim().equals(contact.name.trim(), ignoreCase = true)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            } else if (isGlass) {
                                Color.Transparent
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = if (isSelected) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                            } else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (isGlass && !isSelected) Modifier.glass(RoundedCornerShape(14.dp)) else Modifier)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 56.dp)
                                        .clickable {
                                            nameInput = contact.name
                                            numberInput = contact.numbers.firstOrNull().orEmpty()
                                            photoUriInput = contact.photoUri?.toString().orEmpty()
                                        }
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ContactAvatar(
                                        name = contact.name,
                                        photoUri = contact.photoUri?.let { Uri.parse(it.toString()) },
                                        size = 40.dp
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = contact.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = contact.numbers.firstOrNull().orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Default.Call,
                                        contentDescription = "Select contact",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                if (contact.numbers.size > 1) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 14.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                    )
                                    FlowRow(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        contact.numbers.forEach { num ->
                                            FilterChip(
                                                selected = numberInput.trim() == num &&
                                                    nameInput.trim().equals(contact.name.trim(), ignoreCase = true),
                                                onClick = {
                                                    nameInput = contact.name
                                                    numberInput = num
                                                    photoUriInput = contact.photoUri?.toString().orEmpty()
                                                },
                                                label = { Text(num) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
