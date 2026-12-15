package com.ipdial.data.repository

import android.content.ContentResolver
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.reflect.TypeToken
import com.ipdial.R
import java.lang.reflect.Type
import com.ipdial.data.model.InCallStyle
import com.ipdial.data.model.IncomingCallMode
import com.ipdial.data.model.KeypadDesign
import com.ipdial.data.model.PreferredCodec
import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.SipAccount
import com.ipdial.data.model.ThemeMode
import com.ipdial.data.model.TurnTransport
import com.ipdial.data.model.withSanitizedCodecs
import com.ipdial.data.cirkle.CirkleLineAccount
import com.ipdial.data.gp.GpLineAccount
import com.ipdial.data.mybl.MyBlSession
import com.ipdial.data.robi.RobiLineAccount
import com.ipdial.data.teletalk.TeletalkLineAccount
import com.ipdial.data.backup.BackupFrequency
import com.ipdial.data.backup.BackupOptions
import com.ipdial.data.backup.BackupSettings
import com.ipdial.util.CryptoHelper
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "ipdial_accounts")

class AccountRepository(private val context: Context) {

    private val gson: Gson = GsonBuilder()
        .registerTypeAdapter(PreferredCodec::class.java, object : JsonDeserializer<PreferredCodec> {
            override fun deserialize(json: JsonElement, typeOfT: Type, context: JsonDeserializationContext): PreferredCodec? {
                return try {
                    PreferredCodec.valueOf(json.asString)
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
        })
        .create()
    private val syncPrefs by lazy {
        context.applicationContext.getSharedPreferences("ipdial_sync_prefs", Context.MODE_PRIVATE)
    }

    private val accountsKey = stringPreferencesKey("accounts")
    private val ringtoneKey = stringPreferencesKey("global_ringtone")
    private val dndKey = booleanPreferencesKey("dnd_enabled")
    private val vibrateKey = booleanPreferencesKey("global_vibrate")
    private val themeKey = stringPreferencesKey("theme_mode")
    private val fontSizeKey = stringPreferencesKey("font_size_multiplier")
    private val appIconKey = stringPreferencesKey("app_icon_alias")
    private val keypadDesignKey = stringPreferencesKey("keypad_design")
    private val incomingCallModeKey = stringPreferencesKey("incoming_call_mode")
    private val inCallStyleKey = stringPreferencesKey("in_call_style")
    private val defaultDomainKey = stringPreferencesKey("default_domain")
    private val lastDialedKey = stringPreferencesKey("last_dialed")
    private val lastDialLineKey = stringPreferencesKey("last_dial_line")
    private val deviceIdKey = stringPreferencesKey("device_id")
    private val recordingCounterKey = androidx.datastore.preferences.core.intPreferencesKey("recording_counter")
    private val batteryNoticeShownKey = booleanPreferencesKey("battery_notice_shown")
    private val defaultDialerPromptShownKey = booleanPreferencesKey("default_dialer_prompt_shown")
    private val autoRecordKey = booleanPreferencesKey("auto_record_enabled")
    private val recordingAnnouncementKey = booleanPreferencesKey("recording_announcement_enabled")
    private val globalNoiseCancellationKey = booleanPreferencesKey("global_noise_cancellation")
    private val globalEcEnabledKey = booleanPreferencesKey("global_ec_enabled")
    private val globalNsEnabledKey = booleanPreferencesKey("global_ns_enabled")
    private val globalAgcEnabledKey = booleanPreferencesKey("global_agc_enabled")
    private val sipEcEnabledKey = booleanPreferencesKey("sip_ec_enabled")
    private val sipNsEnabledKey = booleanPreferencesKey("sip_ns_enabled")
    private val fullScreenContactPhotoKey = booleanPreferencesKey("full_screen_contact_photo")
    private val alwaysAskDialLineKey = booleanPreferencesKey("always_ask_dial_line")
    private val dialpadVibrateKey = booleanPreferencesKey("dialpad_vibrate")
    private val dialpadBeepKey = booleanPreferencesKey("dialpad_beep")
    private val hideDialpadDigitsKey = booleanPreferencesKey("hide_dialpad_digits")
    private val openDialpadAtLaunchKey = booleanPreferencesKey("open_dialpad_at_launch")
    private val dialpadSheetTransparencyKey = floatPreferencesKey("dialpad_sheet_transparency")
    private val groupSubsequentCallsKey = booleanPreferencesKey("group_subsequent_calls")
    private val disableProximityKey = booleanPreferencesKey("disable_proximity_sensor")
    private val savedLabelsKey = stringPreferencesKey("saved_labels")
    private val savedHostsKey = stringPreferencesKey("saved_hosts")

    private val turnServerKey = stringPreferencesKey("turn_server")
    private val turnUsernameKey = stringPreferencesKey("turn_username")
    private val turnPasswordKey = stringPreferencesKey("turn_password")
    private val turnTransportKey = androidx.datastore.preferences.core.stringPreferencesKey("turn_transport")

    private val backupIncludeSettingsKey = booleanPreferencesKey("backup_include_settings")
    private val backupIncludeSipAccountsKey = booleanPreferencesKey("backup_include_sip_accounts")
    private val backupIncludeCallHistoryKey = booleanPreferencesKey("backup_include_call_history")
    private val backupIncludeRecordingsKey = booleanPreferencesKey("backup_include_recordings")
    private val backupAutoEnabledKey = booleanPreferencesKey("backup_auto_enabled")
    private val backupFrequencyKey = stringPreferencesKey("backup_frequency")
    private val backupTreeUriKey = stringPreferencesKey("backup_tree_uri")
    private val backupFolderLabelKey = stringPreferencesKey("backup_folder_label")
    private val backupLastAtMsKey = androidx.datastore.preferences.core.longPreferencesKey("backup_last_at_ms")
    private val backupLastStatusKey = stringPreferencesKey("backup_last_status")
    private val backupLastDestinationKey = stringPreferencesKey("backup_last_destination")
    private val notifyBackOnlineKey = booleanPreferencesKey("notify_back_online_enabled")
    private val pushCallEnabledKey = booleanPreferencesKey("push_call_enabled")
    private val fcmPushTokenKey = stringPreferencesKey("fcm_push_token")

    private val myBlMsisdnKey = stringPreferencesKey("mybl_msisdn")
    private val myBlAccessTokenKey = stringPreferencesKey("mybl_access_token")
    private val myBlRefreshTokenKey = stringPreferencesKey("mybl_refresh_token")
    private val myBlLastBalanceJsonKey = stringPreferencesKey("mybl_last_balance_json")
    private val myBlLastFetchedAtMsKey = androidx.datastore.preferences.core.longPreferencesKey("mybl_last_fetched_at_ms")
    private val myBlRequiresReauthKey = booleanPreferencesKey("mybl_requires_reauth")
    private val balanceSupportBannerDismissedKey = booleanPreferencesKey("balance_support_banner_dismissed")
    private val homeDefaultDialerBannerDismissedKey = booleanPreferencesKey("home_default_dialer_banner_dismissed")

    private val cirkleLinesKey = stringPreferencesKey("cirkle_lines_json")
    private val gpLinesKey = stringPreferencesKey("gp_lines_json")
    private val robiLinesKey = stringPreferencesKey("robi_lines_json")
    private val teletalkLinesKey = stringPreferencesKey("teletalk_lines_json")
    private val balanceCardOrderKey = stringPreferencesKey("balance_card_order_json")
    private val headerBalanceSelectionsKey = stringPreferencesKey("header_balance_selections_json")
    private val headerBalanceCustomizedKey = booleanPreferencesKey("header_balance_customized")
    private val sipBalanceCacheKey = stringPreferencesKey("sip_balance_cache_json")

    val savedLabels: Flow<List<String>> = context.dataStore.data.map { prefs ->
        val json = prefs[savedLabelsKey] ?: "[]"
        val type = object : TypeToken<List<String>>() {}.type
        gson.fromJson(json, type) ?: emptyList()
    }

    val savedHosts: Flow<List<String>> = context.dataStore.data.map { prefs ->
        val json = prefs[savedHostsKey] ?: "[]"
        val type = object : TypeToken<List<String>>() {}.type
        gson.fromJson(json, type) ?: emptyList()
    }

    suspend fun addSavedLabel(label: String) {
        if (label.isBlank()) return
        val current = savedLabels.first().toMutableSet()
        current.add(label)
        context.dataStore.edit { prefs ->
            prefs[savedLabelsKey] = gson.toJson(current.toList())
        }
    }

    suspend fun addSavedHost(host: String) {
        if (host.isBlank()) return
        val current = savedHosts.first().toMutableSet()
        current.add(host)
        context.dataStore.edit { prefs ->
            prefs[savedHostsKey] = gson.toJson(current.toList())
        }
    }

    companion object {
        private val _liveRegStatus = MutableStateFlow<Map<String, Pair<RegStatus, String>>>(emptyMap())
    }

    val accounts: Flow<List<SipAccount>> = combine(
        context.dataStore.data.map { prefs ->
            val json = prefs[accountsKey] ?: return@map emptyList()
            val type = object : TypeToken<List<SipAccount>>() {}.type
            val list: List<SipAccount> = gson.fromJson(json, type) ?: emptyList()
            list.map { unsecureAccount(it) }
        },
        _liveRegStatus
    ) { accountList, statusMap ->
        accountList.map { acc ->
            if (!acc.isEnabled) {
                acc.copy(regStatus = RegStatus.UNREGISTERED, regStatusText = "Disabled")
            } else {
                val live = statusMap[acc.id]
                if (live != null) {
                    acc.copy(regStatus = live.first, regStatusText = live.second)
                } else {
                    acc.copy(regStatus = RegStatus.UNREGISTERED, regStatusText = "")
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    val globalRingtone: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[ringtoneKey] ?: builtInRingtoneUri()
    }

    fun builtInRingtoneUri(): String =
        ContentResolver.SCHEME_ANDROID_RESOURCE + "://" +
            context.packageName + "/" + R.raw.ipdial_ringtone

    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        val mode = try { ThemeMode.valueOf(prefs[themeKey] ?: ThemeMode.GlassAuto.name) } catch (_: Exception) { ThemeMode.GlassAuto }
        mirrorStringSync("theme_mode", mode.name)
        mode
    }
    val dndEnabled: Flow<Boolean> = context.dataStore.data.map { prefs -> prefs[dndKey] ?: false }
    val globalVibrate: Flow<Boolean> = context.dataStore.data.map { prefs -> prefs[vibrateKey] ?: true }

    val fontSizeMultiplier: Flow<Float> = context.dataStore.data.map { prefs ->
        val mult = prefs[fontSizeKey]?.toFloatOrNull() ?: 1.0f
        mirrorStringSync("font_size_multiplier", mult.toString())
        mult
    }

    val appIconAlias: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[appIconKey] ?: "Default"
    }

    val keypadDesign: Flow<KeypadDesign> = context.dataStore.data.map { prefs ->
        val design = try { KeypadDesign.valueOf(prefs[keypadDesignKey] ?: "Rounded") } catch (_: Exception) { KeypadDesign.Rounded }
        mirrorStringSync("keypad_design", design.name)
        design
    }

    val incomingCallMode: Flow<IncomingCallMode> = context.dataStore.data.map { prefs ->
        val mode = try { IncomingCallMode.valueOf(prefs[incomingCallModeKey] ?: "Slider") } catch (_: Exception) { IncomingCallMode.Slider }
        mirrorStringSync("incoming_call_mode", mode.name)
        mode
    }

    val inCallStyle: Flow<InCallStyle> = context.dataStore.data.map { prefs ->
        val style = try { InCallStyle.valueOf(prefs[inCallStyleKey] ?: "Classic") } catch (_: Exception) { InCallStyle.Classic }
        mirrorStringSync("in_call_style", style.name)
        style
    }

    fun getThemeModeSync(): ThemeMode = try {
        ThemeMode.valueOf(syncPrefs.getString("theme_mode", ThemeMode.GlassAuto.name) ?: ThemeMode.GlassAuto.name)
    } catch (_: Exception) {
        ThemeMode.GlassAuto
    }

    fun getFontSizeMultiplierSync(): Float =
        syncPrefs.getString("font_size_multiplier", "1.0")?.toFloatOrNull() ?: 1.0f

    fun getKeypadDesignSync(): KeypadDesign = try {
        KeypadDesign.valueOf(syncPrefs.getString("keypad_design", KeypadDesign.Rounded.name) ?: KeypadDesign.Rounded.name)
    } catch (_: Exception) {
        KeypadDesign.Rounded
    }

    fun getIncomingCallModeSync(): IncomingCallMode = try {
        IncomingCallMode.valueOf(syncPrefs.getString("incoming_call_mode", IncomingCallMode.Slider.name) ?: IncomingCallMode.Slider.name)
    } catch (_: Exception) {
        IncomingCallMode.Slider
    }

    fun getInCallStyleSync(): InCallStyle = try {
        InCallStyle.valueOf(syncPrefs.getString("in_call_style", InCallStyle.Classic.name) ?: InCallStyle.Classic.name)
    } catch (_: Exception) {
        InCallStyle.Classic
    }

    fun getFullScreenContactPhotoSync(): Boolean =
        syncPrefs.getBoolean("full_screen_contact_photo", false)

    fun getBalanceSupportBannerDismissedSync(): Boolean =
        syncPrefs.getBoolean("balance_support_banner_dismissed", false)

    fun getHomeDefaultDialerBannerDismissedSync(): Boolean =
        syncPrefs.getBoolean("home_default_dialer_banner_dismissed", false)

    private fun mirrorStringSync(key: String, value: String) {
        if (syncPrefs.getString(key, null) != value) {
            syncPrefs.edit().putString(key, value).apply()
        }
    }

    private fun mirrorBooleanSync(key: String, value: Boolean) {
        if (!syncPrefs.contains(key) || syncPrefs.getBoolean(key, !value) != value) {
            syncPrefs.edit().putBoolean(key, value).apply()
        }
    }

    val defaultDomain: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[defaultDomainKey] ?: "103.129.202.202"
    }

    val lastDialedNumber: Flow<String?> = context.dataStore.data.map { it[lastDialedKey] }
    val lastDialLineId: Flow<String?> = context.dataStore.data.map { it[lastDialLineKey] }

    val deviceId: Flow<String?> = context.dataStore.data.map { it[deviceIdKey] }
    val autoRecordEnabled: Flow<Boolean> = context.dataStore.data.map { it[autoRecordKey] ?: false }
    val recordingAnnouncementEnabled: Flow<Boolean> = context.dataStore.data.map { it[recordingAnnouncementKey] ?: true }

    val recordingCounter: Flow<Int> = context.dataStore.data.map { it[recordingCounterKey] ?: 0 }
    val batteryNoticeShown: Flow<Boolean> = context.dataStore.data.map { it[batteryNoticeShownKey] ?: false }
    val defaultDialerPromptShown: Flow<Boolean> = context.dataStore.data.map { it[defaultDialerPromptShownKey] ?: false }
    val globalNoiseCancellation: Flow<Boolean> = context.dataStore.data.map { prefs -> prefs[globalNoiseCancellationKey] ?: true }
    val globalEcEnabled: Flow<Boolean> = context.dataStore.data.map { prefs -> prefs[globalEcEnabledKey] ?: true }
    val globalNsEnabled: Flow<Boolean> = context.dataStore.data.map { prefs -> prefs[globalNsEnabledKey] ?: true }
    val globalAgcEnabled: Flow<Boolean> = context.dataStore.data.map { prefs -> prefs[globalAgcEnabledKey] ?: true }

    val turnServer: Flow<String> = context.dataStore.data.map { it[turnServerKey] ?: "" }
    val turnUsername: Flow<String> = context.dataStore.data.map { it[turnUsernameKey] ?: "" }
    val turnPassword: Flow<String> = context.dataStore.data.map { decryptPassword(it[turnPasswordKey] ?: "") }.flowOn(Dispatchers.IO)
    val turnTransport: Flow<TurnTransport> = context.dataStore.data.map { prefs ->
        try { TurnTransport.valueOf(prefs[turnTransportKey] ?: "UDP") } catch (_: Exception) { TurnTransport.UDP }
    }

    val sipEcEnabled: Flow<Boolean> = context.dataStore.data.map { it[sipEcEnabledKey] ?: false }
    val sipNsEnabled: Flow<Boolean> = context.dataStore.data.map { it[sipNsEnabledKey] ?: false }
    val fullScreenContactPhoto: Flow<Boolean> = context.dataStore.data.map {
        val enabled = it[fullScreenContactPhotoKey] ?: false
        mirrorBooleanSync("full_screen_contact_photo", enabled)
        enabled
    }
    val alwaysAskDialLine: Flow<Boolean> = context.dataStore.data.map { it[alwaysAskDialLineKey] ?: true }
    val dialpadVibrate: Flow<Boolean> = context.dataStore.data.map { it[dialpadVibrateKey] ?: true }
    val dialpadBeep: Flow<Boolean> = context.dataStore.data.map { it[dialpadBeepKey] ?: false }
    val hideDialpadDigits: Flow<Boolean> = context.dataStore.data.map { it[hideDialpadDigitsKey] ?: false }
    val openDialpadAtLaunch: Flow<Boolean> = context.dataStore.data.map { it[openDialpadAtLaunchKey] ?: false }
    val dialpadSheetTransparency: Flow<Float?> = context.dataStore.data.map {
        it[dialpadSheetTransparencyKey]?.coerceIn(0f, 1f)
    }
    val groupSubsequentCalls: Flow<Boolean> = context.dataStore.data.map { it[groupSubsequentCallsKey] ?: true }
    val disableProximitySensor: Flow<Boolean> = context.dataStore.data.map { it[disableProximityKey] ?: false }
    val notifyBackOnlineEnabled: Flow<Boolean> = context.dataStore.data.map { it[notifyBackOnlineKey] ?: true }
    val pushCallEnabled: Flow<Boolean> = context.dataStore.data.map {
        val enabled = it[pushCallEnabledKey] ?: true
        mirrorBooleanSync("push_call_enabled", enabled)
        enabled
    }
    val fcmPushToken: Flow<String> = context.dataStore.data.map { it[fcmPushTokenKey] ?: "" }

    fun isPushCallEnabledSync(): Boolean = syncPrefs.getBoolean("push_call_enabled", true)
    fun getFcmPushTokenSync(): String = syncPrefs.getString("fcm_push_token", "") ?: ""

    fun getCleanContactFallbackAccountIds(accounts: List<SipAccount>): Set<String> {
        val saved = syncPrefs.getStringSet("clean_contact_fallback_keys", null).orEmpty()
        if (saved.isEmpty()) return emptySet()
        return accounts
            .filter { acc ->
                com.ipdial.service.SipPushContactPolicy.cleanContactAccountKey(acc) in saved
            }
            .mapTo(mutableSetOf()) { it.id }
    }

    fun markCleanContactFallback(account: SipAccount) {
        val key = com.ipdial.service.SipPushContactPolicy.cleanContactAccountKey(account)
        val updated = (syncPrefs.getStringSet("clean_contact_fallback_keys", null)?.toMutableSet() ?: mutableSetOf())
        if (updated.add(key)) {
            syncPrefs.edit().putStringSet("clean_contact_fallback_keys", updated).apply()
        }
    }

    fun clearCleanContactFallback(accountId: String? = null) {
        if (accountId == null) {
            if (syncPrefs.contains("clean_contact_fallback_keys")) {
                syncPrefs.edit().remove("clean_contact_fallback_keys").apply()
            }
            return
        }
        val existing = syncPrefs.getStringSet("clean_contact_fallback_keys", null).orEmpty()
        if (existing.isEmpty()) return
        val prefix = "$accountId|"
        val updated = existing.filterTo(mutableSetOf()) { !it.startsWith(prefix) }
        if (updated.size != existing.size) {
            syncPrefs.edit().putStringSet("clean_contact_fallback_keys", updated).apply()
        }
    }

    val backupSettings: Flow<BackupSettings> = context.dataStore.data.map { prefs ->
        BackupSettings(
            options = BackupOptions(
                includeSettings = prefs[backupIncludeSettingsKey] ?: true,
                includeSipAccounts = prefs[backupIncludeSipAccountsKey] ?: true,
                includeCallHistory = prefs[backupIncludeCallHistoryKey] ?: true,
                includeRecordings = prefs[backupIncludeRecordingsKey] ?: true
            ),
            autoBackupEnabled = prefs[backupAutoEnabledKey] ?: false,
            frequency = BackupFrequency.fromNameOrDefault(prefs[backupFrequencyKey]),
            autoBackupTreeUri = prefs[backupTreeUriKey] ?: "",
            autoBackupFolderLabel = prefs[backupFolderLabelKey] ?: "",
            lastBackupAtMs = prefs[backupLastAtMsKey] ?: 0L,
            lastBackupStatus = prefs[backupLastStatusKey] ?: "",
            lastBackupDestination = prefs[backupLastDestinationKey] ?: ""
        )
    }

    val balanceSupportBannerDismissed: Flow<Boolean> = context.dataStore.data.map { prefs ->
        val dismissed = prefs[balanceSupportBannerDismissedKey] ?: false
        mirrorBooleanSync("balance_support_banner_dismissed", dismissed)
        dismissed
    }

    val homeDefaultDialerBannerDismissed: Flow<Boolean> = context.dataStore.data.map { prefs ->
        val dismissed = prefs[homeDefaultDialerBannerDismissedKey] ?: false
        mirrorBooleanSync("home_default_dialer_banner_dismissed", dismissed)
        dismissed
    }

    val myBlSession: Flow<MyBlSession> = context.dataStore.data.map { prefs ->
        MyBlSession(
            msisdn = prefs[myBlMsisdnKey] ?: "",
            accessToken = decryptPassword(prefs[myBlAccessTokenKey] ?: ""),
            refreshToken = decryptPassword(prefs[myBlRefreshTokenKey] ?: ""),
            lastBalanceJson = prefs[myBlLastBalanceJsonKey] ?: "",
            lastFetchedAtMs = prefs[myBlLastFetchedAtMsKey] ?: 0L,
            requiresReauth = prefs[myBlRequiresReauthKey] ?: false
        )
    }.flowOn(Dispatchers.IO)

    suspend fun saveMyBlSession(msisdn: String, accessToken: String, refreshToken: String = "") {
        context.dataStore.edit { prefs ->
            prefs[myBlMsisdnKey] = msisdn.trim()
            prefs[myBlAccessTokenKey] = if (accessToken.isBlank()) "" else encryptPassword(accessToken.trim())
            prefs[myBlRefreshTokenKey] = if (refreshToken.isBlank()) "" else encryptPassword(refreshToken.trim())
            prefs[myBlRequiresReauthKey] = false
        }
    }

    suspend fun saveMyBlBalanceSnapshot(rawJson: String, fetchedAtMs: Long) {
        context.dataStore.edit { prefs ->
            prefs[myBlLastBalanceJsonKey] = rawJson
            prefs[myBlLastFetchedAtMsKey] = fetchedAtMs
            prefs[myBlRequiresReauthKey] = false
        }
    }

    suspend fun updateMyBlRequiresReauth(requiresReauth: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[myBlRequiresReauthKey] = requiresReauth
        }
    }

    suspend fun clearMyBlSession() {
        context.dataStore.edit { prefs ->
            prefs.remove(myBlMsisdnKey)
            prefs.remove(myBlAccessTokenKey)
            prefs.remove(myBlRefreshTokenKey)
            prefs.remove(myBlLastBalanceJsonKey)
            prefs.remove(myBlLastFetchedAtMsKey)
            prefs.remove(myBlRequiresReauthKey)
        }
    }

    val cirkleLines: Flow<List<CirkleLineAccount>> = context.dataStore.data.map { prefs ->
        val json = prefs[cirkleLinesKey] ?: return@map emptyList()
        val type = object : TypeToken<List<CirkleLineAccount>>() {}.type
        val list: List<CirkleLineAccount> = runCatching { gson.fromJson<List<CirkleLineAccount>>(json, type) }.getOrNull() ?: emptyList()
        list.map { unsecureCirkleLine(it) }
    }.flowOn(Dispatchers.IO)

    suspend fun upsertCirkleLine(line: CirkleLineAccount) {
        val current = cirkleLines.first().toMutableList()
        val idx = current.indexOfFirst { it.id == line.id || (line.msisdn.isNotBlank() && it.msisdn == line.msisdn) }
        val targetId = if (idx >= 0) current[idx].id else line.id.ifBlank { line.msisdn.ifBlank { UUID.randomUUID().toString() } }
        val updated = line.copy(id = targetId)
        if (idx >= 0) {
            current[idx] = updated
        } else {
            current.add(updated)
        }
        saveCirkleLines(current)
        syncKeepAliveScheduleIfNeeded()
    }

    suspend fun updateCirkleBalanceSnapshot(
        lineId: String,
        rawJson: String,
        fetchedAtMs: Long,
        updatedSessionCookie: String = "",
        sessionExpiresAtMs: Long = 0L
    ) {
        val current = cirkleLines.first().toMutableList()
        val idx = current.indexOfFirst { it.id == lineId }
        if (idx >= 0) {
            current[idx] = current[idx].copy(
                lastDashboardJson = rawJson,
                lastFetchedAtMs = fetchedAtMs,
                sessionCookie = updatedSessionCookie.ifBlank { current[idx].sessionCookie },
                sessionExpiresAtMs = if (sessionExpiresAtMs > 0L) sessionExpiresAtMs else current[idx].sessionExpiresAtMs,
                requiresReauth = false
            )
            saveCirkleLines(current)
        }
    }

    suspend fun updateCirkleSessionStatus(
        lineId: String,
        updatedSessionCookie: String = "",
        sessionExpiresAtMs: Long = 0L,
        requiresReauth: Boolean? = null
    ) {
        val current = cirkleLines.first().toMutableList()
        val idx = current.indexOfFirst { it.id == lineId }
        if (idx >= 0) {
            val prev = current[idx]
            val next = prev.copy(
                sessionCookie = updatedSessionCookie.ifBlank { prev.sessionCookie },
                sessionExpiresAtMs = if (sessionExpiresAtMs > 0L) sessionExpiresAtMs else prev.sessionExpiresAtMs,
                requiresReauth = requiresReauth ?: prev.requiresReauth
            )
            if (next != prev) {
                current[idx] = next
                saveCirkleLines(current)
                if (requiresReauth != null && requiresReauth != prev.requiresReauth) {
                    syncKeepAliveScheduleIfNeeded()
                }
            }
        }
    }

    suspend fun removeCirkleLine(lineId: String) {
        val current = cirkleLines.first().filterNot { it.id == lineId }
        saveCirkleLines(current)
        syncKeepAliveScheduleIfNeeded()
    }

    private suspend fun saveCirkleLines(list: List<CirkleLineAccount>) {
        val secured = list.map { secureCirkleLine(it) }
        val json = gson.toJson(secured)
        context.dataStore.edit { prefs ->
            prefs[cirkleLinesKey] = json
        }
    }

    private fun secureCirkleLine(line: CirkleLineAccount): CirkleLineAccount = line.copy(
        accessToken = if (line.accessToken.isBlank()) "" else encryptPassword(line.accessToken),
        sessionCookie = if (line.sessionCookie.isBlank()) "" else encryptPassword(line.sessionCookie)
    )

    private fun unsecureCirkleLine(line: CirkleLineAccount): CirkleLineAccount = line.copy(
        accessToken = if (line.accessToken.isBlank()) "" else decryptPassword(line.accessToken),
        sessionCookie = if (line.sessionCookie.isBlank()) "" else decryptPassword(line.sessionCookie)
    )

    val teletalkLines: Flow<List<TeletalkLineAccount>> = context.dataStore.data.map { prefs ->
        val json = prefs[teletalkLinesKey] ?: return@map emptyList()
        val type = object : TypeToken<List<TeletalkLineAccount>>() {}.type
        val list: List<TeletalkLineAccount> = runCatching { gson.fromJson<List<TeletalkLineAccount>>(json, type) }.getOrNull() ?: emptyList()
        list.map { unsecureTeletalkLine(it) }
    }.flowOn(Dispatchers.IO)

    suspend fun upsertTeletalkLine(line: TeletalkLineAccount) {
        val current = teletalkLines.first().toMutableList()
        val idx = current.indexOfFirst { it.id == line.id || (line.msisdn.isNotBlank() && it.msisdn == line.msisdn) }
        val targetId = if (idx >= 0) current[idx].id else line.id.ifBlank { line.msisdn.ifBlank { UUID.randomUUID().toString() } }
        val updated = line.copy(id = targetId)
        if (idx >= 0) {
            current[idx] = updated
        } else {
            current.add(updated)
        }
        saveTeletalkLines(current)
    }

    suspend fun updateTeletalkBalanceSnapshot(
        lineId: String,
        summaryJson: String,
        sessionCookie: String,
        fetchedAtMs: Long
    ) {
        val current = teletalkLines.first().toMutableList()
        val idx = current.indexOfFirst { it.id == lineId }
        if (idx >= 0) {
            current[idx] = current[idx].copy(
                lastSummaryJson = summaryJson,
                sessionCookie = sessionCookie.ifBlank { current[idx].sessionCookie },
                lastFetchedAtMs = fetchedAtMs
            )
            saveTeletalkLines(current)
        }
    }

    suspend fun removeTeletalkLine(lineId: String) {
        val current = teletalkLines.first().filterNot { it.id == lineId }
        saveTeletalkLines(current)
    }

    private suspend fun saveTeletalkLines(list: List<TeletalkLineAccount>) {
        val secured = list.map { secureTeletalkLine(it) }
        val json = gson.toJson(secured)
        context.dataStore.edit { prefs ->
            prefs[teletalkLinesKey] = json
        }
    }

    private fun secureTeletalkLine(line: TeletalkLineAccount): TeletalkLineAccount = line.copy(
        password = if (line.password.isBlank()) "" else encryptPassword(line.password),
        sessionCookie = if (line.sessionCookie.isBlank()) "" else encryptPassword(line.sessionCookie)
    )

    private fun unsecureTeletalkLine(line: TeletalkLineAccount): TeletalkLineAccount = line.copy(
        password = if (line.password.isBlank()) "" else decryptPassword(line.password),
        sessionCookie = if (line.sessionCookie.isBlank()) "" else decryptPassword(line.sessionCookie)
    )

    val gpLines: Flow<List<GpLineAccount>> = context.dataStore.data.map { prefs ->
        val json = prefs[gpLinesKey] ?: return@map emptyList()
        val type = object : TypeToken<List<GpLineAccount>>() {}.type
        val list: List<GpLineAccount> = runCatching { gson.fromJson<List<GpLineAccount>>(json, type) }.getOrNull() ?: emptyList()
        list.map { unsecureGpLine(it) }
    }.flowOn(Dispatchers.IO)

    suspend fun upsertGpLine(line: GpLineAccount) {
        val current = gpLines.first().toMutableList()
        val idx = current.indexOfFirst { it.id == line.id || (line.msisdn.isNotBlank() && it.msisdn == line.msisdn) }
        val targetId = if (idx >= 0) current[idx].id else line.id.ifBlank { line.msisdn.ifBlank { UUID.randomUUID().toString() } }
        val updated = line.copy(id = targetId)
        if (idx >= 0) {
            current[idx] = updated
        } else {
            current.add(updated)
        }
        saveGpLines(current)
        syncKeepAliveScheduleIfNeeded()
    }

    suspend fun updateGpBalanceSnapshot(
        lineId: String,
        summaryJson: String,
        sessionCookie: String,
        fetchedAtMs: Long,
        sessionExpiresAtMs: Long = 0L,
        cachedAccountTitle: String = "",
        cachedConnectionType: String = ""
    ) {
        val current = gpLines.first().toMutableList()
        val idx = current.indexOfFirst { it.id == lineId }
        if (idx >= 0) {
            val prev = current[idx]
            current[idx] = prev.copy(
                lastSummaryJson = summaryJson,
                sessionCookie = sessionCookie.ifBlank { prev.sessionCookie },
                sessionExpiresAtMs = if (sessionExpiresAtMs > 0L) sessionExpiresAtMs else prev.sessionExpiresAtMs,
                cachedAccountTitle = cachedAccountTitle.ifBlank { prev.cachedAccountTitle },
                cachedConnectionType = cachedConnectionType.ifBlank { prev.cachedConnectionType },
                requiresReauth = false,
                lastFetchedAtMs = fetchedAtMs
            )
            saveGpLines(current)
        }
    }

    suspend fun updateGpSessionStatus(
        lineId: String,
        updatedSessionCookie: String = "",
        sessionExpiresAtMs: Long = 0L,
        requiresReauth: Boolean? = null
    ) {
        val current = gpLines.first().toMutableList()
        val idx = current.indexOfFirst { it.id == lineId }
        if (idx >= 0) {
            val prev = current[idx]
            val next = prev.copy(
                sessionCookie = updatedSessionCookie.ifBlank { prev.sessionCookie },
                sessionExpiresAtMs = if (sessionExpiresAtMs > 0L) sessionExpiresAtMs else prev.sessionExpiresAtMs,
                requiresReauth = requiresReauth ?: prev.requiresReauth
            )
            if (next != prev) {
                current[idx] = next
                saveGpLines(current)
                if (requiresReauth != null && requiresReauth != prev.requiresReauth) {
                    syncKeepAliveScheduleIfNeeded()
                }
            }
        }
    }

    suspend fun removeGpLine(lineId: String) {
        val current = gpLines.first().filterNot { it.id == lineId }
        saveGpLines(current)
        syncKeepAliveScheduleIfNeeded()
    }

    private suspend fun saveGpLines(list: List<GpLineAccount>) {
        val secured = list.map { secureGpLine(it) }
        val json = gson.toJson(secured)
        context.dataStore.edit { prefs ->
            prefs[gpLinesKey] = json
        }
    }

    private fun secureGpLine(line: GpLineAccount): GpLineAccount = line.copy(
        accessToken = if (line.accessToken.isBlank()) "" else encryptPassword(line.accessToken),
        refreshToken = if (line.refreshToken.isBlank()) "" else encryptPassword(line.refreshToken),
        sessionCookie = if (line.sessionCookie.isBlank()) "" else encryptPassword(line.sessionCookie)
    )

    private fun unsecureGpLine(line: GpLineAccount): GpLineAccount = line.copy(
        accessToken = if (line.accessToken.isBlank()) "" else decryptPassword(line.accessToken),
        refreshToken = if (line.refreshToken.isBlank()) "" else decryptPassword(line.refreshToken),
        sessionCookie = if (line.sessionCookie.isBlank()) "" else decryptPassword(line.sessionCookie)
    )

    val robiLines: Flow<List<RobiLineAccount>> = context.dataStore.data.map { prefs ->
        val json = prefs[robiLinesKey] ?: return@map emptyList()
        val type = object : TypeToken<List<RobiLineAccount>>() {}.type
        val list: List<RobiLineAccount> = runCatching { gson.fromJson<List<RobiLineAccount>>(json, type) }.getOrNull() ?: emptyList()
        list.map { unsecureRobiLine(it) }
    }.flowOn(Dispatchers.IO)

    suspend fun upsertRobiLine(line: RobiLineAccount) {
        val current = robiLines.first().toMutableList()
        val idx = current.indexOfFirst { it.id == line.id || (line.msisdn.isNotBlank() && it.msisdn == line.msisdn) }
        val targetId = if (idx >= 0) current[idx].id else line.id.ifBlank { line.msisdn.ifBlank { UUID.randomUUID().toString() } }
        val updated = line.copy(id = targetId)
        if (idx >= 0) {
            current[idx] = updated
        } else {
            current.add(updated)
        }
        saveRobiLines(current)
        syncKeepAliveScheduleIfNeeded()
    }

    suspend fun updateRobiBalanceSnapshot(
        lineId: String,
        rawJson: String,
        fetchedAtMs: Long,
        updatedSessionCookie: String = "",
        sessionExpiresAtMs: Long = 0L
    ) {
        val current = robiLines.first().toMutableList()
        val idx = current.indexOfFirst { it.id == lineId }
        if (idx >= 0) {
            val prev = current[idx]
            current[idx] = prev.copy(
                lastDashboardJson = rawJson,
                lastFetchedAtMs = fetchedAtMs,
                sessionCookie = updatedSessionCookie.ifBlank { prev.sessionCookie },
                sessionExpiresAtMs = if (sessionExpiresAtMs > 0L) sessionExpiresAtMs else prev.sessionExpiresAtMs,
                requiresReauth = false
            )
            saveRobiLines(current)
        }
    }

    suspend fun updateRobiSessionStatus(
        lineId: String,
        updatedSessionCookie: String = "",
        sessionExpiresAtMs: Long = 0L,
        requiresReauth: Boolean? = null
    ) {
        val current = robiLines.first().toMutableList()
        val idx = current.indexOfFirst { it.id == lineId }
        if (idx >= 0) {
            val prev = current[idx]
            val next = prev.copy(
                sessionCookie = updatedSessionCookie.ifBlank { prev.sessionCookie },
                sessionExpiresAtMs = if (sessionExpiresAtMs > 0L) sessionExpiresAtMs else prev.sessionExpiresAtMs,
                requiresReauth = requiresReauth ?: prev.requiresReauth
            )
            if (next != prev) {
                current[idx] = next
                saveRobiLines(current)
                if (requiresReauth != null && requiresReauth != prev.requiresReauth) {
                    syncKeepAliveScheduleIfNeeded()
                }
            }
        }
    }

    suspend fun removeRobiLine(lineId: String) {
        val current = robiLines.first().filterNot { it.id == lineId }
        saveRobiLines(current)
        syncKeepAliveScheduleIfNeeded()
    }

    private suspend fun syncKeepAliveScheduleIfNeeded() {
        val gp = gpLines.first()
        val robi = robiLines.first()
        val cirkle = cirkleLines.first()
        com.ipdial.data.session.SessionKeepAliveScheduler.syncSchedule(
            context = context,
            hasEligibleSessions = com.ipdial.data.session.SessionKeepAliveScheduler.hasEligibleLines(gp, robi, cirkle)
        )
    }

    private suspend fun saveRobiLines(list: List<RobiLineAccount>) {
        val secured = list.map { secureRobiLine(it) }
        val json = gson.toJson(secured)
        context.dataStore.edit { prefs ->
            prefs[robiLinesKey] = json
        }
    }

    private fun secureRobiLine(line: RobiLineAccount): RobiLineAccount = line.copy(
        accessToken = if (line.accessToken.isBlank()) "" else encryptPassword(line.accessToken),
        sessionCookie = if (line.sessionCookie.isBlank()) "" else encryptPassword(line.sessionCookie)
    )

    private fun unsecureRobiLine(line: RobiLineAccount): RobiLineAccount = line.copy(
        accessToken = if (line.accessToken.isBlank()) "" else decryptPassword(line.accessToken),
        sessionCookie = if (line.sessionCookie.isBlank()) "" else decryptPassword(line.sessionCookie)
    )

    val balanceCardOrder: Flow<List<String>> = context.dataStore.data.map { prefs ->
        val json = prefs[balanceCardOrderKey] ?: return@map emptyList()
        val type = object : TypeToken<List<String>>() {}.type
        runCatching { gson.fromJson<List<String>>(json, type) }.getOrNull() ?: emptyList()
    }.flowOn(Dispatchers.IO)

    suspend fun saveBalanceCardOrder(order: List<String>) {
        val cleaned = order.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val json = gson.toJson(cleaned)
        context.dataStore.edit { prefs ->
            prefs[balanceCardOrderKey] = json
        }
    }

    val headerBalanceSelections: Flow<Set<String>> = context.dataStore.data.map { prefs ->
        val json = prefs[headerBalanceSelectionsKey] ?: return@map emptySet()
        val type = object : TypeToken<List<String>>() {}.type
        val list = runCatching { gson.fromJson<List<String>>(json, type) }.getOrNull() ?: emptyList()
        list.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }.flowOn(Dispatchers.IO)

    val headerBalanceCustomized: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[headerBalanceCustomizedKey] ?: false
    }

    suspend fun saveHeaderBalanceSelections(keys: Set<String>) {
        val cleaned = keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val json = gson.toJson(cleaned)
        context.dataStore.edit { prefs ->
            prefs[headerBalanceSelectionsKey] = json
            prefs[headerBalanceCustomizedKey] = true
        }
    }

    val sipBalanceCache: Flow<Map<String, String>> = context.dataStore.data.map { prefs ->
        val json = prefs[sipBalanceCacheKey] ?: return@map emptyMap()
        val type = object : TypeToken<Map<String, String>>() {}.type
        runCatching { gson.fromJson<Map<String, String>>(json, type) }.getOrNull() ?: emptyMap()
    }.flowOn(Dispatchers.IO)

    suspend fun saveSipBalanceCache(accountId: String, displayText: String) {
        val id = accountId.trim()
        val text = displayText.trim()
        if (id.isEmpty() || text.isEmpty()) return
        context.dataStore.edit { prefs ->
            val currentJson = prefs[sipBalanceCacheKey]
            val type = object : TypeToken<Map<String, String>>() {}.type
            val existing = if (currentJson.isNullOrBlank()) {
                emptyMap()
            } else {
                runCatching { gson.fromJson<Map<String, String>>(currentJson, type) }.getOrNull() ?: emptyMap()
            }
            if (existing[id] == text) return@edit
            val updated = existing.toMutableMap()
            updated[id] = text
            prefs[sipBalanceCacheKey] = gson.toJson(updated)
        }
    }

    suspend fun getOrCreateDeviceId(): String {
        val current = context.dataStore.data.map { it[deviceIdKey] }.first()
        if (!current.isNullOrBlank()) return current
        val newId = UUID.randomUUID().toString()
        context.dataStore.edit { it[deviceIdKey] = newId }
        return newId
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        mirrorStringSync("theme_mode", mode.name)
        context.dataStore.edit { it[themeKey] = mode.name }
    }
    suspend fun setDnd(enabled: Boolean) = context.dataStore.edit { it[dndKey] = enabled }
    suspend fun setGlobalVibrate(enabled: Boolean) = context.dataStore.edit { it[vibrateKey] = enabled }
    suspend fun setFontSizeMultiplier(multiplier: Float) {
        mirrorStringSync("font_size_multiplier", multiplier.toString())
        context.dataStore.edit { it[fontSizeKey] = multiplier.toString() }
    }
    suspend fun setAppIconAlias(alias: String) = context.dataStore.edit { it[appIconKey] = alias }
    suspend fun setKeypadDesign(design: KeypadDesign) {
        mirrorStringSync("keypad_design", design.name)
        context.dataStore.edit { it[keypadDesignKey] = design.name }
    }
    suspend fun setIncomingCallMode(mode: IncomingCallMode) {
        mirrorStringSync("incoming_call_mode", mode.name)
        context.dataStore.edit { it[incomingCallModeKey] = mode.name }
    }
    suspend fun setInCallStyle(style: InCallStyle) {
        mirrorStringSync("in_call_style", style.name)
        context.dataStore.edit { it[inCallStyleKey] = style.name }
    }
    suspend fun setDefaultDomain(domain: String) = context.dataStore.edit { it[defaultDomainKey] = domain }
    suspend fun setLastDialedNumber(number: String) = context.dataStore.edit { it[lastDialedKey] = number }
    suspend fun setLastDialLineId(id: String?) = context.dataStore.edit { prefs ->
        if (id.isNullOrBlank()) prefs.remove(lastDialLineKey) else prefs[lastDialLineKey] = id
    }
    suspend fun setDeviceId(id: String) = context.dataStore.edit { it[deviceIdKey] = id }
    suspend fun setRecordingCounter(counter: Int) = context.dataStore.edit { it[recordingCounterKey] = counter }
    suspend fun setBatteryNoticeShown(shown: Boolean) = context.dataStore.edit { it[batteryNoticeShownKey] = shown }
    suspend fun setDefaultDialerPromptShown(shown: Boolean) = context.dataStore.edit { it[defaultDialerPromptShownKey] = shown }
    suspend fun setAutoRecordEnabled(enabled: Boolean) = context.dataStore.edit { it[autoRecordKey] = enabled }
    suspend fun setRecordingAnnouncementEnabled(enabled: Boolean) = context.dataStore.edit { it[recordingAnnouncementKey] = enabled }
    suspend fun setGlobalNoiseCancellation(enabled: Boolean) = context.dataStore.edit { it[globalNoiseCancellationKey] = enabled }
    suspend fun setGlobalEcEnabled(enabled: Boolean) = context.dataStore.edit { it[globalEcEnabledKey] = enabled }
    suspend fun setGlobalNsEnabled(enabled: Boolean) = context.dataStore.edit { it[globalNsEnabledKey] = enabled }
    suspend fun setGlobalAgcEnabled(enabled: Boolean) = context.dataStore.edit { it[globalAgcEnabledKey] = enabled }

    suspend fun setTurnServer(server: String) = context.dataStore.edit { it[turnServerKey] = server.trim() }
    suspend fun setTurnUsername(username: String) = context.dataStore.edit { it[turnUsernameKey] = username.trim() }
    suspend fun setTurnPassword(password: String) = context.dataStore.edit {
        it[turnPasswordKey] = encryptPassword(password.trim())
    }
    suspend fun setTurnTransport(tp: TurnTransport) = context.dataStore.edit { it[turnTransportKey] = tp.name }

    suspend fun setSipEcEnabled(enabled: Boolean) = context.dataStore.edit { it[sipEcEnabledKey] = enabled }
    suspend fun setSipNsEnabled(enabled: Boolean) = context.dataStore.edit { it[sipNsEnabledKey] = enabled }
    suspend fun setFullScreenContactPhoto(enabled: Boolean) {
        mirrorBooleanSync("full_screen_contact_photo", enabled)
        context.dataStore.edit { it[fullScreenContactPhotoKey] = enabled }
    }
    suspend fun setAlwaysAskDialLine(ask: Boolean) = context.dataStore.edit { it[alwaysAskDialLineKey] = ask }
    suspend fun setDialpadVibrate(enabled: Boolean) = context.dataStore.edit { it[dialpadVibrateKey] = enabled }
    suspend fun setDialpadBeep(enabled: Boolean) = context.dataStore.edit { it[dialpadBeepKey] = enabled }
    suspend fun setHideDialpadDigits(hidden: Boolean) = context.dataStore.edit { it[hideDialpadDigitsKey] = hidden }
    suspend fun setOpenDialpadAtLaunch(enabled: Boolean) = context.dataStore.edit { it[openDialpadAtLaunchKey] = enabled }
    suspend fun setDialpadSheetTransparency(transparency: Float?) {
        context.dataStore.edit { prefs ->
            if (transparency == null) prefs.remove(dialpadSheetTransparencyKey)
            else prefs[dialpadSheetTransparencyKey] = transparency.coerceIn(0f, 1f)
        }
    }
    suspend fun setGroupSubsequentCalls(enabled: Boolean) = context.dataStore.edit { it[groupSubsequentCallsKey] = enabled }
    suspend fun setDisableProximitySensor(disabled: Boolean) = context.dataStore.edit { it[disableProximityKey] = disabled }
    suspend fun setNotifyBackOnlineEnabled(enabled: Boolean) = context.dataStore.edit { it[notifyBackOnlineKey] = enabled }
    suspend fun setPushCallEnabled(enabled: Boolean) {
        val wasEnabled = isPushCallEnabledSync()
        if (!wasEnabled && enabled) {
            clearCleanContactFallback(null)
        }
        mirrorBooleanSync("push_call_enabled", enabled)
        context.dataStore.edit { it[pushCallEnabledKey] = enabled }
    }
    suspend fun saveFcmPushToken(token: String) {
        val clean = token.trim()
        mirrorStringSync("fcm_push_token", clean)
        context.dataStore.edit { it[fcmPushTokenKey] = clean }
    }
    suspend fun setBalanceSupportBannerDismissed(dismissed: Boolean) {
        mirrorBooleanSync("balance_support_banner_dismissed", dismissed)
        context.dataStore.edit { it[balanceSupportBannerDismissedKey] = dismissed }
    }
    suspend fun setHomeDefaultDialerBannerDismissed(dismissed: Boolean) {
        mirrorBooleanSync("home_default_dialer_banner_dismissed", dismissed)
        context.dataStore.edit { it[homeDefaultDialerBannerDismissedKey] = dismissed }
    }

    suspend fun setGlobalRingtone(uri: String?) {
        context.dataStore.edit { prefs ->
            if (uri == null) prefs.remove(ringtoneKey)
            else prefs[ringtoneKey] = uri
        }
    }

    suspend fun resetSettings() {
        syncPrefs.edit().clear().apply()
        context.dataStore.edit { prefs ->
            prefs.remove(themeKey)
            prefs.remove(fontSizeKey)
            prefs.remove(appIconKey)
            prefs.remove(keypadDesignKey)
            prefs.remove(incomingCallModeKey)
            prefs.remove(inCallStyleKey)
            prefs.remove(defaultDomainKey)
            prefs.remove(dialpadSheetTransparencyKey)
            prefs.remove(notifyBackOnlineKey)
            prefs.remove(pushCallEnabledKey)
        }
    }

    suspend fun saveAccounts(list: List<SipAccount>) {
        val secured = list.map { secureAccount(it) }
        val json = gson.toJson(secured)
        context.dataStore.edit { prefs ->
            prefs[accountsKey] = json
        }
    }

    suspend fun saveAccount(account: SipAccount) {
        val current = accounts.first().toMutableList()
        val index = current.indexOfFirst { it.id == account.id }
        if (index >= 0) {
            current[index] = account
        } else {
            current.add(account)
        }
        saveAccounts(current)
    }

    suspend fun deleteAccount(id: String) {
        val current = accounts.first().filter { it.id != id }
        _liveRegStatus.update { it - id }
        clearCleanContactFallback(id)
        saveAccounts(current)
    }

    suspend fun setDefault(id: String) {
        val current = accounts.first().map { it.copy(isDefault = (it.id == id)) }
        saveAccounts(current)
    }

    suspend fun updateRegStatus(accountId: String, status: RegStatus, text: String = "") {
        _liveRegStatus.update { it + (accountId to Pair(status, text)) }
    }

    private fun secureAccount(acc: SipAccount): SipAccount {
        val sanitized = acc.copy(regStatus = RegStatus.UNREGISTERED, regStatusText = "")
        if (sanitized.password.isBlank()) return sanitized
        return sanitized.copy(password = encryptPassword(sanitized.password))
    }

    private fun unsecureAccount(acc: SipAccount): SipAccount {
        val clean = acc.withSanitizedCodecs()
        if (clean.password.isBlank()) return clean
        return clean.copy(password = decryptPassword(clean.password))
    }

    private fun encryptPassword(plain: String): String = CryptoHelper.encrypt(plain)

    private fun decryptPassword(cipher: String): String = CryptoHelper.decrypt(cipher)

    suspend fun setBackupOptions(options: BackupOptions) = context.dataStore.edit { prefs ->
        prefs[backupIncludeSettingsKey] = options.includeSettings
        prefs[backupIncludeSipAccountsKey] = options.includeSipAccounts
        prefs[backupIncludeCallHistoryKey] = options.includeCallHistory
        prefs[backupIncludeRecordingsKey] = options.includeRecordings
    }

    suspend fun setAutoBackupEnabled(enabled: Boolean) = context.dataStore.edit {
        it[backupAutoEnabledKey] = enabled
    }

    suspend fun setBackupFrequency(frequency: BackupFrequency) = context.dataStore.edit {
        it[backupFrequencyKey] = frequency.name
    }

    suspend fun setAutoBackupFolder(treeUri: String, label: String) = context.dataStore.edit { prefs ->
        prefs[backupTreeUriKey] = treeUri
        prefs[backupFolderLabelKey] = label
    }

    suspend fun recordBackupStatus(timestampMs: Long, status: String, destination: String) =
        context.dataStore.edit { prefs ->
            prefs[backupLastAtMsKey] = timestampMs
            prefs[backupLastStatusKey] = status
            prefs[backupLastDestinationKey] = destination
        }

    suspend fun exportAllSettingsJson(): JsonObject {
        val prefs = context.dataStore.data.first()
        return JsonObject().apply {
            addProperty("themeMode", prefs[themeKey] ?: ThemeMode.GlassAuto.name)
            addProperty("fontSizeMultiplier", prefs[fontSizeKey]?.toFloatOrNull()?.toDouble() ?: 1.0)
            addProperty("appIconAlias", prefs[appIconKey] ?: "Default")
            addProperty("keypadDesign", prefs[keypadDesignKey] ?: KeypadDesign.Rounded.name)
            addProperty("incomingCallMode", prefs[incomingCallModeKey] ?: IncomingCallMode.Slider.name)
            addProperty("inCallStyle", prefs[inCallStyleKey] ?: InCallStyle.Classic.name)
            addProperty("defaultDomain", prefs[defaultDomainKey] ?: "103.129.202.202")
            addProperty("dndEnabled", prefs[dndKey] ?: false)
            addProperty("globalVibrate", prefs[vibrateKey] ?: true)
            addProperty("autoRecordEnabled", prefs[autoRecordKey] ?: false)
            addProperty("recordingAnnouncementEnabled", prefs[recordingAnnouncementKey] ?: true)
            addProperty("globalNoiseCancellation", prefs[globalNoiseCancellationKey] ?: true)
            addProperty("globalEcEnabled", prefs[globalEcEnabledKey] ?: true)
            addProperty("globalNsEnabled", prefs[globalNsEnabledKey] ?: true)
            addProperty("globalAgcEnabled", prefs[globalAgcEnabledKey] ?: true)
            addProperty("sipEcEnabled", prefs[sipEcEnabledKey] ?: false)
            addProperty("sipNsEnabled", prefs[sipNsEnabledKey] ?: false)
            addProperty("turnServer", prefs[turnServerKey] ?: "")
            addProperty("turnUsername", prefs[turnUsernameKey] ?: "")
            addProperty("turnPassword", decryptPassword(prefs[turnPasswordKey] ?: ""))
            addProperty("turnTransport", prefs[turnTransportKey] ?: TurnTransport.UDP.name)
            addProperty("fullScreenContactPhoto", prefs[fullScreenContactPhotoKey] ?: false)
            addProperty("alwaysAskDialLine", prefs[alwaysAskDialLineKey] ?: true)
            addProperty("dialpadVibrate", prefs[dialpadVibrateKey] ?: true)
            addProperty("dialpadBeep", prefs[dialpadBeepKey] ?: false)
            addProperty("hideDialpadDigits", prefs[hideDialpadDigitsKey] ?: false)
            addProperty("openDialpadAtLaunch", prefs[openDialpadAtLaunchKey] ?: false)
            prefs[dialpadSheetTransparencyKey]?.let { addProperty("dialpadSheetTransparency", it.coerceIn(0f, 1f)) }
            addProperty("groupSubsequentCalls", prefs[groupSubsequentCallsKey] ?: true)
            addProperty("disableProximitySensor", prefs[disableProximityKey] ?: false)
            addProperty("notifyBackOnlineEnabled", prefs[notifyBackOnlineKey] ?: true)
            addProperty("pushCallEnabled", prefs[pushCallEnabledKey] ?: true)
            prefs[headerBalanceSelectionsKey]?.let { addProperty("headerBalanceSelectionsJson", it) }
            addProperty("headerBalanceCustomized", prefs[headerBalanceCustomizedKey] ?: false)
            prefs[ringtoneKey]?.let { addProperty("globalRingtone", it) }
        }
    }

    suspend fun restoreSettingsFromJson(json: JsonObject) {
        fun str(key: String, default: String = ""): String =
            json.get(key)?.takeIf { !it.isJsonNull }?.asString ?: default

        fun bool(key: String, default: Boolean): Boolean =
            runCatching { json.get(key)?.takeIf { !it.isJsonNull }?.asBoolean }.getOrNull() ?: default

        context.dataStore.edit { prefs ->
            if (json.has("themeMode")) {
                val mode = runCatching { ThemeMode.valueOf(str("themeMode")) }.getOrNull()
                if (mode != null) {
                    prefs[themeKey] = mode.name
                    mirrorStringSync("theme_mode", mode.name)
                }
            }
            if (json.has("fontSizeMultiplier")) {
                val mult = runCatching { json.get("fontSizeMultiplier").asFloat }.getOrDefault(1.0f)
                    .coerceIn(0.75f, 1.5f)
                prefs[fontSizeKey] = mult.toString()
                mirrorStringSync("font_size_multiplier", mult.toString())
            }
            if (json.has("appIconAlias")) {
                prefs[appIconKey] = str("appIconAlias", "Default").ifBlank { "Default" }
            }
            if (json.has("keypadDesign")) {
                val design = runCatching { KeypadDesign.valueOf(str("keypadDesign")) }.getOrNull()
                if (design != null) {
                    prefs[keypadDesignKey] = design.name
                    mirrorStringSync("keypad_design", design.name)
                }
            }
            if (json.has("incomingCallMode")) {
                val mode = runCatching { IncomingCallMode.valueOf(str("incomingCallMode")) }.getOrNull()
                if (mode != null) {
                    prefs[incomingCallModeKey] = mode.name
                    mirrorStringSync("incoming_call_mode", mode.name)
                }
            }
            if (json.has("inCallStyle")) {
                val style = runCatching { InCallStyle.valueOf(str("inCallStyle")) }.getOrNull()
                if (style != null) {
                    prefs[inCallStyleKey] = style.name
                    mirrorStringSync("in_call_style", style.name)
                }
            }
            if (json.has("defaultDomain")) {
                prefs[defaultDomainKey] = str("defaultDomain", "103.129.202.202")
            }
            if (json.has("dndEnabled")) prefs[dndKey] = bool("dndEnabled", false)
            if (json.has("globalVibrate")) prefs[vibrateKey] = bool("globalVibrate", true)
            if (json.has("autoRecordEnabled")) prefs[autoRecordKey] = bool("autoRecordEnabled", false)
            if (json.has("recordingAnnouncementEnabled")) prefs[recordingAnnouncementKey] = bool("recordingAnnouncementEnabled", true)
            if (json.has("globalNoiseCancellation")) prefs[globalNoiseCancellationKey] = bool("globalNoiseCancellation", true)
            if (json.has("globalEcEnabled")) prefs[globalEcEnabledKey] = bool("globalEcEnabled", true)
            if (json.has("globalNsEnabled")) prefs[globalNsEnabledKey] = bool("globalNsEnabled", true)
            if (json.has("globalAgcEnabled")) prefs[globalAgcEnabledKey] = bool("globalAgcEnabled", true)
            if (json.has("sipEcEnabled")) prefs[sipEcEnabledKey] = bool("sipEcEnabled", false)
            if (json.has("sipNsEnabled")) prefs[sipNsEnabledKey] = bool("sipNsEnabled", false)
            if (json.has("turnServer")) prefs[turnServerKey] = str("turnServer").trim()
            if (json.has("turnUsername")) prefs[turnUsernameKey] = str("turnUsername").trim()
            if (json.has("turnPassword")) {
                val pass = str("turnPassword").trim()
                prefs[turnPasswordKey] = if (pass.isEmpty()) "" else encryptPassword(pass)
            }
            if (json.has("turnTransport")) {
                val tp = runCatching { TurnTransport.valueOf(str("turnTransport")) }.getOrNull()
                if (tp != null) prefs[turnTransportKey] = tp.name
            }
            if (json.has("fullScreenContactPhoto")) {
                val enabled = bool("fullScreenContactPhoto", false)
                prefs[fullScreenContactPhotoKey] = enabled
                mirrorBooleanSync("full_screen_contact_photo", enabled)
            }
            if (json.has("alwaysAskDialLine")) prefs[alwaysAskDialLineKey] = bool("alwaysAskDialLine", true)
            if (json.has("dialpadVibrate")) prefs[dialpadVibrateKey] = bool("dialpadVibrate", true)
            if (json.has("dialpadBeep")) prefs[dialpadBeepKey] = bool("dialpadBeep", false)
            if (json.has("hideDialpadDigits")) prefs[hideDialpadDigitsKey] = bool("hideDialpadDigits", false)
            if (json.has("openDialpadAtLaunch")) prefs[openDialpadAtLaunchKey] = bool("openDialpadAtLaunch", false)
            if (json.has("dialpadSheetTransparency")) {
                val t = runCatching { json.get("dialpadSheetTransparency").asFloat }.getOrNull()
                if (t != null && t.isFinite()) {
                    prefs[dialpadSheetTransparencyKey] = t.coerceIn(0f, 1f)
                }
            }
            if (json.has("groupSubsequentCalls")) prefs[groupSubsequentCallsKey] = bool("groupSubsequentCalls", true)
            if (json.has("disableProximitySensor")) prefs[disableProximityKey] = bool("disableProximitySensor", false)
            if (json.has("notifyBackOnlineEnabled")) prefs[notifyBackOnlineKey] = bool("notifyBackOnlineEnabled", true)
            if (json.has("pushCallEnabled")) {
                val enabled = bool("pushCallEnabled", true)
                prefs[pushCallEnabledKey] = enabled
                mirrorBooleanSync("push_call_enabled", enabled)
            }
            if (json.has("headerBalanceSelectionsJson")) {
                val rawJson = str("headerBalanceSelectionsJson")
                if (rawJson.isNotBlank()) prefs[headerBalanceSelectionsKey] = rawJson
            }
            if (json.has("headerBalanceCustomized")) {
                prefs[headerBalanceCustomizedKey] = bool("headerBalanceCustomized", false)
            }
            if (json.has("globalRingtone")) {
                val uri = str("globalRingtone")
                if (uri.isNotBlank()) {
                    prefs[ringtoneKey] = uri
                }
            }
        }
    }

    suspend fun mergeRestoredAccounts(restored: List<SipAccount>): Int {
        if (restored.isEmpty()) return 0
        val current = accounts.first().toMutableList()
        var mergedCount = 0
        for (rawIncoming in restored) {
            val incoming = rawIncoming.withSanitizedCodecs()
            if (incoming.username.isBlank() && incoming.domain.isBlank()) continue
            val sanitizedIncoming = incoming.copy(
                id = incoming.id.ifBlank { UUID.randomUUID().toString() },
                regStatus = RegStatus.UNREGISTERED,
                regStatusText = ""
            )
            val existingIndex = current.indexOfFirst {
                it.id == sanitizedIncoming.id ||
                    (it.username.equals(sanitizedIncoming.username, ignoreCase = true) &&
                        it.domain.equals(sanitizedIncoming.domain, ignoreCase = true) &&
                        it.port == sanitizedIncoming.port)
            }
            if (existingIndex >= 0) {
                current[existingIndex] = sanitizedIncoming.copy(id = current[existingIndex].id)
            } else {
                current.add(sanitizedIncoming)
            }
            mergedCount++
        }
        if (mergedCount > 0) {
            saveAccounts(current)
        }
        return mergedCount
    }
}
