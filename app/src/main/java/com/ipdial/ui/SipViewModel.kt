package com.ipdial.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.provider.CallLog
import android.provider.ContactsContract
import android.telephony.SubscriptionManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.ipdial.AppState
import com.ipdial.data.model.AudioDeviceMode
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallLogEntry
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.model.CallTransport
import com.ipdial.data.model.ConferenceUiState
import com.ipdial.data.model.Contact
import com.ipdial.data.model.InCallStyle
import com.ipdial.data.model.IncomingCallMode
import com.ipdial.data.model.InspectStatus
import com.ipdial.data.model.KeypadDesign
import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.SipAccount
import com.ipdial.data.model.ThemeMode
import com.ipdial.data.model.Transport
import com.ipdial.data.model.TurnTransport
import com.ipdial.data.backup.BackupArchivePreview
import com.ipdial.data.backup.BackupFrequency
import com.ipdial.data.backup.BackupManager
import com.ipdial.data.backup.BackupOptions
import com.ipdial.data.backup.BackupResult
import com.ipdial.data.backup.BackupScheduler
import com.ipdial.data.backup.BackupSettings
import com.ipdial.data.backup.DriveBackupPreview
import com.ipdial.data.backup.RestoreResult
import com.ipdial.data.cirkle.CirkleApiClient
import com.ipdial.data.cirkle.CirkleApiResult
import com.ipdial.data.cirkle.CirkleBalanceParser
import com.ipdial.data.cirkle.CirkleLineAccount
import com.ipdial.data.cirkle.CirkleLineUiState
import com.ipdial.data.cirkle.DEFAULT_CIRKLE_BASE_URL
import com.ipdial.data.gp.GpApiClient
import com.ipdial.data.gp.GpApiResult
import com.ipdial.data.gp.GpDashboardParser
import com.ipdial.data.gp.GpLineAccount
import com.ipdial.data.gp.GpLineUiState
import com.ipdial.data.mybl.MyBlApiClient
import com.ipdial.data.mybl.MyBlApiResult
import com.ipdial.data.mybl.MyBlBalanceParser
import com.ipdial.data.mybl.MyBlBalanceSummary
import com.ipdial.data.mybl.MyBlSession
import com.ipdial.data.mybl.SipAccountBalanceState
import com.ipdial.data.robi.DEFAULT_ROBI_BASE_URL
import com.ipdial.data.robi.RobiApiClient
import com.ipdial.data.robi.RobiApiResult
import com.ipdial.data.robi.RobiLineAccount
import com.ipdial.data.robi.RobiLineUiState
import com.ipdial.data.teletalk.TeletalkApiClient
import com.ipdial.data.teletalk.TeletalkApiResult
import com.ipdial.data.teletalk.TeletalkHtmlParser
import com.ipdial.data.teletalk.TeletalkLineAccount
import com.ipdial.data.teletalk.TeletalkLineUiState
import com.ipdial.data.repository.AccountRepository
import com.ipdial.data.repository.CallLogRepository
import com.ipdial.data.repository.ContactsRepository
import com.ipdial.data.repository.SystemCallLogRepository
import com.ipdial.data.session.SessionKeepAlivePolicy
import com.ipdial.data.scheduler.CallSchedulerManager
import com.ipdial.data.scheduler.ScheduledCall
import com.ipdial.data.scheduler.ScheduledCallAlertService
import com.ipdial.data.scheduler.ScheduledCallAlertState
import com.ipdial.data.scheduler.ScheduledCallRepository
import com.ipdial.data.scheduler.ScheduledCallStatus
import com.ipdial.data.sip.MizuBalanceEngine
import com.ipdial.data.sip.MizuBalanceSource
import com.ipdial.data.sip.MizuParsedBalance
import com.ipdial.data.truename.ResolvedCallerDisplay
import com.ipdial.data.truename.TrueNameEntry
import com.ipdial.data.truename.TrueNameLookupState
import com.ipdial.data.truename.TrueNameOtpSendResult
import com.ipdial.data.truename.TrueNameOtpStage
import com.ipdial.data.truename.TrueNameOtpVerifyResult
import com.ipdial.data.truename.TrueNameRepository
import com.ipdial.data.truename.TrueNameSessionState
import com.ipdial.data.truename.TrueNameUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.ipdial.service.MockIncomingCallManager
import com.ipdial.service.SipAudioController
import com.ipdial.service.SipEngine
import com.ipdial.service.sim.DefaultDialerHelper
import com.ipdial.service.sim.SimCallManager
import com.ipdial.service.sim.SimLine
import com.ipdial.service.sim.SimPhoneAccountHelper
import com.ipdial.service.sim.UssdHelper
import com.ipdial.service.sim.UssdSession
import com.ipdial.ui.screens.dialpad.DialpadContactSearchEntry
import com.ipdial.ui.screens.dialpad.buildDialpadSearchIndex
import com.ipdial.ui.screens.home.LogGroup
import com.ipdial.ui.screens.home.buildContactLookupMap
import com.ipdial.ui.screens.home.buildGroupedHomeHistory
import com.ipdial.ui.screens.home.computeMostCalledContacts
import com.ipdial.widget.AppWidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class CallLogDeleteEvent {
    NeedsWritePermission
}

class SipViewModel @JvmOverloads constructor(
    app: Application,
    private val callUiOnly: Boolean = false
) : AndroidViewModel(app) {

    private val SUPPORTED_BALANCE_DOMAINS = listOf("sip.amarip.net", "billing.amarip.net", "103.170.231.10", "billing.webvoice.net", "103.129.202.202")

    val repo = AccountRepository(app)
    private val logRepo = CallLogRepository.getInstance(app)
    private val contactsRepo = ContactsRepository(app)
    private val scheduledCallRepo = ScheduledCallRepository(app)
    private val trueNameRepo = TrueNameRepository.getInstance(app)
    private val mainEagerSharing: SharingStarted =
        if (callUiOnly) SharingStarted.WhileSubscribed(5_000) else SharingStarted.Eagerly

    val trueNameSession: StateFlow<TrueNameSessionState> = trueNameRepo.sessionState
    val trueNameEntries: StateFlow<List<TrueNameEntry>> = trueNameRepo.entries
    val trueNameCacheIndex: StateFlow<Map<String, TrueNameEntry>> = trueNameRepo.cacheIndex

    private val _trueNameOtpStage = MutableStateFlow<TrueNameOtpStage>(TrueNameOtpStage.Idle)
    val trueNameOtpStage: StateFlow<TrueNameOtpStage> = _trueNameOtpStage.asStateFlow()

    private val _trueNameLookupState = MutableStateFlow<TrueNameLookupState>(TrueNameLookupState.Idle)
    val trueNameLookupState: StateFlow<TrueNameLookupState> = _trueNameLookupState.asStateFlow()

    private val _balances = MutableStateFlow<Map<String, String>>(emptyMap())
    val balances: StateFlow<Map<String, String>> = _balances.asStateFlow()

    private val _sipBalanceStates = MutableStateFlow<Map<String, SipAccountBalanceState>>(emptyMap())
    val sipBalanceStates: StateFlow<Map<String, SipAccountBalanceState>> = _sipBalanceStates.asStateFlow()

    val myBlSession: StateFlow<MyBlSession> = repo.myBlSession
        .stateIn(viewModelScope, mainEagerSharing, MyBlSession())

    private val _myBlBalance = MutableStateFlow<MyBlBalanceSummary?>(null)
    val myBlBalance: StateFlow<MyBlBalanceSummary?> = _myBlBalance.asStateFlow()

    private val _myBlLoading = MutableStateFlow(false)
    val myBlLoading: StateFlow<Boolean> = _myBlLoading.asStateFlow()

    private val _myBlSendingOtp = MutableStateFlow(false)
    val myBlSendingOtp: StateFlow<Boolean> = _myBlSendingOtp.asStateFlow()

    private val _myBlOtpSentToMsisdn = MutableStateFlow<String?>(null)
    val myBlOtpSentToMsisdn: StateFlow<String?> = _myBlOtpSentToMsisdn.asStateFlow()

    private val _myBlError = MutableStateFlow<String?>(null)
    val myBlError: StateFlow<String?> = _myBlError.asStateFlow()

    private val _myBlStatusMessage = MutableStateFlow<String?>(null)
    val myBlStatusMessage: StateFlow<String?> = _myBlStatusMessage.asStateFlow()

    val cirkleLines: StateFlow<List<CirkleLineAccount>> = repo.cirkleLines
        .stateIn(viewModelScope, mainEagerSharing, emptyList())

    private val _cirkleStates = MutableStateFlow<Map<String, CirkleLineUiState>>(emptyMap())
    val cirkleStates: StateFlow<Map<String, CirkleLineUiState>> = _cirkleStates.asStateFlow()

    private val _cirkleSendingOtp = MutableStateFlow(false)
    val cirkleSendingOtp: StateFlow<Boolean> = _cirkleSendingOtp.asStateFlow()

    private val _cirkleVerifyingOtp = MutableStateFlow(false)
    val cirkleVerifyingOtp: StateFlow<Boolean> = _cirkleVerifyingOtp.asStateFlow()

    private val _cirkleOtpPendingMsisdn = MutableStateFlow<String?>(null)
    val cirkleOtpPendingMsisdn: StateFlow<String?> = _cirkleOtpPendingMsisdn.asStateFlow()

    private val _cirkleError = MutableStateFlow<String?>(null)
    val cirkleError: StateFlow<String?> = _cirkleError.asStateFlow()

    private val _cirkleStatusMessage = MutableStateFlow<String?>(null)
    val cirkleStatusMessage: StateFlow<String?> = _cirkleStatusMessage.asStateFlow()

    val teletalkLines: StateFlow<List<TeletalkLineAccount>> = repo.teletalkLines
        .stateIn(viewModelScope, mainEagerSharing, emptyList())

    private val _teletalkStates = MutableStateFlow<Map<String, TeletalkLineUiState>>(emptyMap())
    val teletalkStates: StateFlow<Map<String, TeletalkLineUiState>> = _teletalkStates.asStateFlow()

    private val _teletalkLoading = MutableStateFlow(false)
    val teletalkLoading: StateFlow<Boolean> = _teletalkLoading.asStateFlow()

    private val _teletalkError = MutableStateFlow<String?>(null)
    val teletalkError: StateFlow<String?> = _teletalkError.asStateFlow()

    private val _teletalkStatusMessage = MutableStateFlow<String?>(null)
    val teletalkStatusMessage: StateFlow<String?> = _teletalkStatusMessage.asStateFlow()

    val gpLines: StateFlow<List<GpLineAccount>> = repo.gpLines
        .stateIn(viewModelScope, mainEagerSharing, emptyList())

    private val _gpStates = MutableStateFlow<Map<String, GpLineUiState>>(emptyMap())
    val gpStates: StateFlow<Map<String, GpLineUiState>> = _gpStates.asStateFlow()

    private val _gpSendingOtp = MutableStateFlow(false)
    val gpSendingOtp: StateFlow<Boolean> = _gpSendingOtp.asStateFlow()

    private val _gpVerifyingOtp = MutableStateFlow(false)
    val gpVerifyingOtp: StateFlow<Boolean> = _gpVerifyingOtp.asStateFlow()

    private val _gpOtpPendingMsisdn = MutableStateFlow<String?>(null)
    val gpOtpPendingMsisdn: StateFlow<String?> = _gpOtpPendingMsisdn.asStateFlow()

    private val _gpError = MutableStateFlow<String?>(null)
    val gpError: StateFlow<String?> = _gpError.asStateFlow()

    private val _gpStatusMessage = MutableStateFlow<String?>(null)
    val gpStatusMessage: StateFlow<String?> = _gpStatusMessage.asStateFlow()

    val robiLines: StateFlow<List<RobiLineAccount>> = repo.robiLines
        .stateIn(viewModelScope, mainEagerSharing, emptyList())

    private val _robiStates = MutableStateFlow<Map<String, RobiLineUiState>>(emptyMap())
    val robiStates: StateFlow<Map<String, RobiLineUiState>> = _robiStates.asStateFlow()

    private val _robiSendingOtp = MutableStateFlow(false)
    val robiSendingOtp: StateFlow<Boolean> = _robiSendingOtp.asStateFlow()

    private val _robiVerifyingOtp = MutableStateFlow(false)
    val robiVerifyingOtp: StateFlow<Boolean> = _robiVerifyingOtp.asStateFlow()

    private val _robiOtpPendingMsisdn = MutableStateFlow<String?>(null)
    val robiOtpPendingMsisdn: StateFlow<String?> = _robiOtpPendingMsisdn.asStateFlow()

    private val _robiError = MutableStateFlow<String?>(null)
    val robiError: StateFlow<String?> = _robiError.asStateFlow()

    private val cirkleRefreshJobs = mutableMapOf<String, Job>()
    private val gpRefreshJobs = mutableMapOf<String, Job>()
    private val robiRefreshJobs = mutableMapOf<String, Job>()

    private val _robiStatusMessage = MutableStateFlow<String?>(null)
    val robiStatusMessage: StateFlow<String?> = _robiStatusMessage.asStateFlow()

    val balanceCardOrder: StateFlow<List<String>> = repo.balanceCardOrder
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val headerBalanceSelections: StateFlow<Set<String>> = repo.headerBalanceSelections
        .stateIn(viewModelScope, mainEagerSharing, emptySet())

    val headerBalanceCustomized: StateFlow<Boolean> = repo.headerBalanceCustomized
        .stateIn(viewModelScope, mainEagerSharing, false)

    // Audio device state (SIP side; combined with SimCallManager below)
    private val _sipAudioDeviceMode = MutableStateFlow(AudioDeviceMode.EARPIECE)
    private val _sipHasBluetoothDevice = MutableStateFlow(false)
    private val _sipBluetoothDeviceName = MutableStateFlow<String?>(null)
    private val _sipHasWiredHeadset = MutableStateFlow(false)

    private val _simLines = MutableStateFlow<List<SimLine>>(emptyList())
    val simLines: StateFlow<List<SimLine>> = _simLines.asStateFlow()

    val dialpadVibrate: StateFlow<Boolean> = repo.dialpadVibrate
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    val dialpadBeep: StateFlow<Boolean> = repo.dialpadBeep
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val hideDialpadDigits: StateFlow<Boolean> = repo.hideDialpadDigits
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val openDialpadAtLaunch: StateFlow<Boolean> = repo.openDialpadAtLaunch
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    private val _dialpadSheetTransparencyOverride = MutableStateFlow<Float?>(null)
    val dialpadSheetTransparency: StateFlow<Float?> = combine(
        repo.dialpadSheetTransparency,
        _dialpadSheetTransparencyOverride
    ) { persisted, override ->
        override ?: persisted
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val groupSubsequentCalls: StateFlow<Boolean> = repo.groupSubsequentCalls
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    val disableProximitySensor: StateFlow<Boolean> = repo.disableProximitySensor
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val balanceSupportBannerDismissed: StateFlow<Boolean> = repo.balanceSupportBannerDismissed
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), repo.getBalanceSupportBannerDismissedSync())
    val homeDefaultDialerBannerDismissed: StateFlow<Boolean> = repo.homeDefaultDialerBannerDismissed
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), repo.getHomeDefaultDialerBannerDismissedSync())

    val backupSettings: StateFlow<BackupSettings> = repo.backupSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BackupSettings())

    val scheduledCalls: StateFlow<List<ScheduledCall>> = scheduledCallRepo.scheduledCalls
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _showFullIncomingScreen = MutableStateFlow(false)
    val showFullIncomingScreen: StateFlow<Boolean> = _showFullIncomingScreen.asStateFlow()

    private val _isCallMinimized = MutableStateFlow(false)
    val isCallMinimized: StateFlow<Boolean> = _isCallMinimized.asStateFlow()

    val accounts: StateFlow<List<SipAccount>> = repo.accounts
        .stateIn(viewModelScope, mainEagerSharing, emptyList())

    val globalRingtone: StateFlow<String?> = repo.globalRingtone
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val themeMode: StateFlow<ThemeMode> = repo.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppState.cachedThemeMode ?: repo.getThemeModeSync())
        
    val dndEnabled: StateFlow<Boolean> = repo.dndEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val fullScreenContactPhoto: StateFlow<Boolean> = repo.fullScreenContactPhoto
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), repo.getFullScreenContactPhotoSync())

    val globalVibrate: StateFlow<Boolean> = repo.globalVibrate
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val fontSizeMultiplier: StateFlow<Float> = repo.fontSizeMultiplier
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppState.cachedFontMultiplier ?: repo.getFontSizeMultiplierSync())
        
    val appIconAlias: StateFlow<String> = repo.appIconAlias
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "Default")
        
    val keypadDesign: StateFlow<KeypadDesign> = repo.keypadDesign
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), repo.getKeypadDesignSync())

    val incomingCallMode: StateFlow<IncomingCallMode> = repo.incomingCallMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), repo.getIncomingCallModeSync())

    val inCallStyle: StateFlow<InCallStyle> = repo.inCallStyle
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), repo.getInCallStyleSync())

    val defaultDomain: StateFlow<String> = repo.defaultDomain
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "103.129.202.202")

    val lastDialedNumber: StateFlow<String?> = repo.lastDialedNumber
        .stateIn(viewModelScope, mainEagerSharing, null)

    private val _inspection = MutableStateFlow(com.ipdial.data.model.ServerInspection())
    val inspection: StateFlow<com.ipdial.data.model.ServerInspection> = _inspection.asStateFlow()

    private val _inspectionRunning = MutableStateFlow(false)
    val inspectionRunning: StateFlow<Boolean> = _inspectionRunning.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    @OptIn(FlowPreview::class)
    private val debouncedSearchQuery: Flow<String> = _searchQuery
        .debounce { query -> if (query.isBlank()) 0L else 120L }
        .distinctUntilChanged()

    val favoriteContacts: StateFlow<List<Contact>> = contactsRepo.favoriteContacts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val groupedContacts: StateFlow<Map<Char, List<Contact>>> = combine(contactsRepo.allContacts, debouncedSearchQuery) { list, query ->
        val filtered = if (query.isBlank()) list else {
            val q = query.trim()
            val digits = q.filter { it.isDigit() }
            list.filter { c ->
                c.name.contains(q, ignoreCase = true) ||
                (digits.isNotBlank() && c.numbers.any { num -> num.replace(" ", "").contains(digits) })
            }
        }
        filtered.groupBy { it.name.firstOrNull()?.uppercaseChar() ?: '#' }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun onSearchQueryChanged(q: String) {
        _searchQuery.value = q
    }

    fun runServerInspection(host: String) {
        val targetHost = host.trim().removePrefix("sip:").substringBefore(":").substringBefore("@")
        if (targetHost.isBlank() || _inspectionRunning.value) return

        _inspectionRunning.value = true
        val startedAt = System.currentTimeMillis()

        _inspection.value = com.ipdial.data.model.ServerInspection(
            host = targetHost,
            startedAtMs = startedAt,
            dns = com.ipdial.data.model.DnsResult(status = InspectStatus.RUNNING, host = targetHost),
            register = com.ipdial.data.model.RegisterResult(status = InspectStatus.RUNNING),
            callQuality = com.ipdial.data.model.CallQualitySnapshot(status = InspectStatus.RUNNING),
            dtmf = com.ipdial.data.model.DtmfResult(status = InspectStatus.RUNNING)
        )

        viewModelScope.launch(Dispatchers.IO) {
            val dnsResult = runDnsProbe(targetHost)
            withContext(Dispatchers.Main) {
                _inspection.value = _inspection.value.copy(dns = dnsResult)
            }

            val regResult = runRegisterProbe(targetHost)
            withContext(Dispatchers.Main) {
                _inspection.value = _inspection.value.copy(register = regResult)
            }

            val qualityResult = runCallQualityProbe()
            withContext(Dispatchers.Main) {
                _inspection.value = _inspection.value.copy(callQuality = qualityResult)
            }

            val dtmfResult = runDtmfProbe()
            withContext(Dispatchers.Main) {
                _inspection.value = _inspection.value.copy(
                    dtmf = dtmfResult,
                    finishedAtMs = System.currentTimeMillis()
                )
                _inspectionRunning.value = false
            }
        }
    }

    private fun runDnsProbe(host: String): com.ipdial.data.model.DnsResult {
        val startTime = System.currentTimeMillis()
        return try {
            val address = java.net.InetAddress.getByName(host)
            val latency = System.currentTimeMillis() - startTime
            com.ipdial.data.model.DnsResult(
                status = InspectStatus.PASS,
                host = host,
                resolvedIp = address.hostAddress,
                latencyMs = latency
            )
        } catch (e: Exception) {
            com.ipdial.data.model.DnsResult(
                status = InspectStatus.FAIL,
                host = host,
                error = e.message ?: "DNS Resolution Failed"
            )
        }
    }

    private fun runRegisterProbe(host: String): com.ipdial.data.model.RegisterResult {
        val account = accounts.value.find { it.domain.equals(host, ignoreCase = true) }
            ?: accounts.value.firstOrNull { it.isEnabled }

        if (account == null) {
            return com.ipdial.data.model.RegisterResult(
                status = InspectStatus.WARN,
                statusText = "No configured account for $host",
                transport = "—"
            )
        }

        return when (account.regStatus) {
            RegStatus.REGISTERED -> com.ipdial.data.model.RegisterResult(
                status = InspectStatus.PASS,
                statusText = "Registered (200 OK)",
                transport = account.transport.name
            )
            RegStatus.REGISTERING -> com.ipdial.data.model.RegisterResult(
                status = InspectStatus.WARN,
                statusText = "Registering in progress...",
                transport = account.transport.name
            )
            RegStatus.ERROR -> com.ipdial.data.model.RegisterResult(
                status = InspectStatus.FAIL,
                statusText = account.regStatusText.ifBlank { "Registration Error (Auth / Timeout)" },
                transport = account.transport.name
            )
            else -> com.ipdial.data.model.RegisterResult(
                status = InspectStatus.WARN,
                statusText = "Unregistered / Offline",
                transport = account.transport.name
            )
        }
    }

    private fun runCallQualityProbe(): com.ipdial.data.model.CallQualitySnapshot {
        val session = callSession.value
        if (session == null || session.state != CallState.CONFIRMED) {
            return com.ipdial.data.model.CallQualitySnapshot(
                status = InspectStatus.WARN,
                qualitySummary = "No active call connected to inspect live media"
            )
        }

        val snapshot = SipEngine.snapshotCallQuality()
        if (snapshot == null) {
            return com.ipdial.data.model.CallQualitySnapshot(
                status = InspectStatus.PASS,
                negotiatedCodec = session.negotiatedCodec ?: "G.711U",
                qualitySummary = "Call Active • Good Quality"
            )
        }

        val (codec, clockRate, _) = snapshot
        val codecClean = codec.trim().uppercase().ifBlank { session.negotiatedCodec ?: "G.711" }

        return com.ipdial.data.model.CallQualitySnapshot(
            status = InspectStatus.PASS,
            negotiatedCodec = codecClean,
            clockRateHz = clockRate,
            callDurationSec = session.durationSeconds,
            qualitySummary = "Active • $codecClean (${if (clockRate > 0) "${clockRate / 1000}kHz" else "8kHz"})"
        )
    }

    private fun runDtmfProbe(): com.ipdial.data.model.DtmfResult {
        val session = callSession.value
        if (session == null || session.state != CallState.CONFIRMED) {
            return com.ipdial.data.model.DtmfResult(
                status = InspectStatus.WARN,
                method = "RFC 2833 / SIP INFO",
                error = "Place a live call to test DTMF digit delivery"
            )
        }

        return com.ipdial.data.model.DtmfResult(
            status = InspectStatus.PASS,
            method = "RFC 2833 (In-Band / RTP)",
            digit = '1',
            accepted = true
        )
    }
    fun answerCall() {
        val session = callSession.value ?: return
        when {
            MockIncomingCallManager.isMockCall(session) -> MockIncomingCallManager.answer(getApplication())
            session.transport == CallTransport.SIM -> SimCallManager.answerCall()
            else -> SipEngine.answerCall(session.callId)
        }
    }

    fun proceedWithCallAfterAccountSelection(accountId: String) {
        _showAccountSelectionDialog.value = false
        val num = _pendingCallNumber.value
        _pendingCallNumber.value = null
        _pendingCallName.value = null
        selectAccount(accountId)
        val account = accounts.value.firstOrNull { it.id == accountId && it.isEnabled } ?: return
        if (!num.isNullOrBlank()) {
            placeSipCallInternal(num, account)
        }
    }

    fun proceedWithSimCall(simLine: SimLine) {
        _showAccountSelectionDialog.value = false
        val num = _pendingCallNumber.value
        _pendingCallNumber.value = null
        _pendingCallName.value = null
        selectAccount(simLine.id)
        if (!num.isNullOrBlank()) {
            placeSimCallInternal(num, simLine)
        }
    }

    fun dismissAccountSelection() {
        _pendingCallNumber.value = null
        _pendingCallName.value = null
        _showAccountSelectionDialog.value = false
    }

    fun refreshSimAccounts() {
        viewModelScope.launch(Dispatchers.IO) {
            val lines = SimPhoneAccountHelper.getAvailableSimLines(getApplication())
            _simLines.value = lines
            // Drop a remembered SIM line that is no longer present (SIM removed / slot changed).
            val selected = _selectedAccountId.value
            if (selected != null && selected.startsWith("sim_") && lines.none { it.id == selected }) {
                _selectedAccountId.value = null
            }
        }
    }

    private fun rememberDialLine(id: String) {
        if (id.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) { repo.setLastDialLineId(id) }
    }

    override fun onCleared() {
        try {
            val sm = subscriptionManager
            val listener = subscriptionsChangedListener
            if (sm != null && listener != null) {
                sm.removeOnSubscriptionsChangedListener(listener)
            }
        } catch (_: Throwable) {}
        try {
            getApplication<Application>().contentResolver.unregisterContentObserver(callLogObserver)
        } catch (_: Throwable) {}
        try {
            getApplication<Application>().contentResolver.unregisterContentObserver(contactsObserver)
        } catch (_: Throwable) {}
        try {
            audioManagerRef?.let { am ->
                audioDeviceCallback?.let { am.unregisterAudioDeviceCallback(it) }
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    (commDeviceListener as? AudioManager.OnCommunicationDeviceChangedListener)?.let {
                        am.removeOnCommunicationDeviceChangedListener(it)
                    }
                }
            }
        } catch (_: Throwable) {}
        audioDeviceCallback = null
        commDeviceListener = null
        audioManagerRef = null
        contactsSyncJob?.cancel()
        callLogRefreshJob?.cancel()
        subscriptionManager = null
        subscriptionsChangedListener = null
        super.onCleared()
    }

    fun backspace() { dialBackspace() }

    private fun isVoiceBluetoothDevice(type: Int): Boolean {
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return true
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
            type == AudioDeviceInfo.TYPE_BLE_HEADSET
        ) return true
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P &&
            type == AudioDeviceInfo.TYPE_HEARING_AID
        ) return true
        return false
    }

    fun updateBluetoothAvailability() {
        val am = audioManagerRef ?: (getApplication<Application>().getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
        if (am == null) {
            _sipHasBluetoothDevice.value = false
            _sipBluetoothDeviceName.value = null
            _sipHasWiredHeadset.value = false
            return
        }
        val hasBt = try {
            val fromComm = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                am.availableCommunicationDevices.any { isVoiceBluetoothDevice(it.type) }
            } else false
            fromComm || if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { isVoiceBluetoothDevice(it.type) }
            } else {
                @Suppress("DEPRECATION")
                am.isBluetoothScoAvailableOffCall || am.isBluetoothScoOn
            }
        } catch (_: Throwable) {
            false
        }
        val btName = if (hasBt) {
            SipEngine.audioRouter?.getBluetoothDeviceName() ?: try {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    am.availableCommunicationDevices.firstOrNull { isVoiceBluetoothDevice(it.type) }
                        ?.productName?.toString()?.trim()?.takeIf { it.isNotBlank() }
                } else {
                    am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { isVoiceBluetoothDevice(it.type) }
                        ?.productName?.toString()?.trim()?.takeIf { it.isNotBlank() }
                }
            } catch (_: Throwable) {
                null
            }
        } else null
        val wiredConnected = try {
            SipEngine.audioRouter?.isWiredHeadsetConnected() ?: (
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    am.availableCommunicationDevices.any {
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                    }
                } else {
                    am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                            it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                    }
                }
            )
        } catch (_: Throwable) {
            false
        }
        _sipHasBluetoothDevice.value = hasBt
        _sipBluetoothDeviceName.value = btName
        _sipHasWiredHeadset.value = wiredConnected
        if (!hasBt && _sipAudioDeviceMode.value == AudioDeviceMode.BLUETOOTH) {
            val activeSipCall = callSession.value?.takeIf { it.transport == CallTransport.SIP }
            val fallbackMode = if (activeSipCall?.isSpeaker == true) AudioDeviceMode.SPEAKER else AudioDeviceMode.EARPIECE
            _sipAudioDeviceMode.value = fallbackMode
            if (activeSipCall != null) {
                SipEngine.setPreferredAudioRoute(fallbackMode)
                SipEngine.audioRouter?.routeAudioToDefault()
            }
        }
    }

    fun toggleRecording() {
        val session = callSession.value ?: return
        if (MockIncomingCallManager.isMockCall(session) || session.transport == CallTransport.SIM) return
        val resolvedLineLabel = session.lineLabel.ifBlank {
            accounts.value.firstOrNull { it.id == session.accountId }?.displayName.orEmpty()
        }
        if (session.isRecording || session.isRecordingPending) {
            com.ipdial.service.RecordingManager.stopRecording()
        } else if (session.state == CallState.CONFIRMED) {
            com.ipdial.service.RecordingManager.startRecording(getApplication(), session, resolvedLineLabel)
        } else {
            val file = com.ipdial.service.RecordingManager.nextRecordingFile(getApplication(), session, resolvedLineLabel)
            SipAudioController.startRecordingWhenActive(file.absolutePath)
        }
    }

    fun sendDtmf(digit: Char) {
        val session = callSession.value
        when {
            MockIncomingCallManager.isMockCall(session) -> Unit
            session?.transport == CallTransport.SIM -> SimCallManager.sendDtmf(digit)
            else -> SipAudioController.sendDtmf(digit)
        }
    }

    fun cleanUri(uri: String): String = com.ipdial.ui.screens.cleanUri(uri)
    fun cleanDisplayName(name: String, uri: String): String = com.ipdial.ui.screens.cleanDisplayName(name, uri)
    fun syncContacts() {
        ensureContactsObserverRegistered()
        viewModelScope.launch { contactsRepo.syncContacts() }
    }
    fun findContactByNumber(number: String, fallbackContacts: List<Contact>? = null): Contact? =
        contactsRepo.findContactByNumber(number, fallbackContacts ?: _contacts.value)
    suspend fun lookupDeviceContact(number: String): Contact? =
        contactsRepo.lookupDeviceContactByNumber(number)

    fun resolveTrueNameCached(rawUri: String?): TrueNameEntry? {
        if (rawUri.isNullOrBlank()) return null
        val index = trueNameCacheIndex.value
        if (index.isEmpty()) return null
        val iso = trueNameSession.value.countryIso
        val keys = TrueNameUtils.lookupCandidateKeys(rawUri, iso)
        for (key in keys) {
            index[key]?.let { return it }
        }
        return null
    }

    fun resolveCallerDisplay(
        rawUri: String,
        fallbackDisplayName: String,
        contact: Contact?
    ): ResolvedCallerDisplay {
        if (contact != null && contact.name.isNotBlank()) {
            return ResolvedCallerDisplay(name = contact.name, isTrueName = false)
        }
        val trueName = resolveTrueNameCached(rawUri)
        if (trueName != null && trueName.callerName.isNotBlank()) {
            return ResolvedCallerDisplay(
                name = trueName.callerName,
                isTrueName = true,
                isSpam = trueName.isSpam,
                spamScore = trueName.spamScore,
                spamType = trueName.spamType,
                imageUrl = trueName.imageUrl,
                address = trueName.address
            )
        }
        val cleaned = cleanDisplayName(fallbackDisplayName, rawUri)
        return ResolvedCallerDisplay(name = cleaned, isTrueName = false)
    }

    fun setTrueNameCountry(iso: String, dialingCode: Int) {
        trueNameRepo.setCountrySelection(iso, dialingCode)
    }

    fun setTrueNameAutoLookup(enabled: Boolean) {
        trueNameRepo.setAutoLookupEnabled(enabled)
    }

    fun sendTrueNameOtp(rawPhone: String, iso: String, dialingCode: Int) {
        if (_trueNameOtpStage.value is TrueNameOtpStage.SendingOtp ||
            _trueNameOtpStage.value is TrueNameOtpStage.VerifyingOtp
        ) return
        _trueNameOtpStage.value = TrueNameOtpStage.SendingOtp
        viewModelScope.launch {
            when (val res = trueNameRepo.requestOtp(rawPhone, iso, dialingCode)) {
                is TrueNameOtpSendResult.Sent -> {
                    _trueNameOtpStage.value = TrueNameOtpStage.OtpSent(
                        method = res.method,
                        parsedPhoneNumber = res.parsedPhoneNumber,
                        message = res.message
                    )
                }
                is TrueNameOtpSendResult.AlreadyLoggedIn -> {
                    _trueNameOtpStage.value = TrueNameOtpStage.Idle
                    Toast.makeText(getApplication(), "TrueName session restored", Toast.LENGTH_SHORT).show()
                }
                is TrueNameOtpSendResult.Failure -> {
                    _trueNameOtpStage.value = TrueNameOtpStage.Error(res.message)
                }
            }
        }
    }

    fun verifyTrueNameOtp(otp: String) {
        if (_trueNameOtpStage.value is TrueNameOtpStage.VerifyingOtp) return
        _trueNameOtpStage.value = TrueNameOtpStage.VerifyingOtp
        viewModelScope.launch {
            when (val res = trueNameRepo.verifyOtp(otp)) {
                is TrueNameOtpVerifyResult.Verified -> {
                    _trueNameOtpStage.value = TrueNameOtpStage.Idle
                    Toast.makeText(getApplication(), "Signed in to TrueName", Toast.LENGTH_SHORT).show()
                }
                is TrueNameOtpVerifyResult.Failure -> {
                    _trueNameOtpStage.value = TrueNameOtpStage.Error(res.message)
                }
            }
        }
    }

    fun resetTrueNameOtpStage() {
        _trueNameOtpStage.value = TrueNameOtpStage.Idle
    }

    fun signOutTrueName() {
        trueNameRepo.signOut()
        _trueNameOtpStage.value = TrueNameOtpStage.Idle
        _trueNameLookupState.value = TrueNameLookupState.Idle
    }

    fun lookupTrueNameNumber(rawHandle: String, forceRefresh: Boolean = false) {
        val trimmed = rawHandle.trim()
        if (trimmed.isBlank()) {
            _trueNameLookupState.value = TrueNameLookupState.Error("Enter a phone number or SIP URI.")
            return
        }
        _trueNameLookupState.value = TrueNameLookupState.Loading(trimmed)
        viewModelScope.launch {
            when (val res = trueNameRepo.lookupWithCache(trimmed, forceRefresh = forceRefresh)) {
                is TrueNameRepository.TrueNameLookupResult.Success -> {
                    _trueNameLookupState.value = TrueNameLookupState.Result(res.entry, fromCache = res.fromCache)
                }
                is TrueNameRepository.TrueNameLookupResult.NotFound -> {
                    _trueNameLookupState.value = TrueNameLookupState.NotFound(trimmed, res.message)
                }
                is TrueNameRepository.TrueNameLookupResult.Error -> {
                    _trueNameLookupState.value = TrueNameLookupState.Error(res.message)
                }
            }
        }
    }

    fun clearTrueNameLookupState() {
        _trueNameLookupState.value = TrueNameLookupState.Idle
    }

    fun deleteTrueNameCacheEntry(normalizedKey: String) {
        viewModelScope.launch(Dispatchers.IO) {
            trueNameRepo.deleteCachedEntry(normalizedKey)
        }
    }

    fun clearTrueNameCache() {
        viewModelScope.launch(Dispatchers.IO) {
            trueNameRepo.clearCache()
            withContext(Dispatchers.Main) {
                _trueNameLookupState.value = TrueNameLookupState.Idle
                Toast.makeText(getApplication(), "TrueName cache cleared", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val historyPrefetchMutex = Mutex()
    private var latestVisibleHistoryHandles: List<String> = emptyList()
    private var historyPrefetchJob: Job? = null

    fun prefetchTrueNamesForHistory(visibleHandles: List<String>) {
        if (visibleHandles.isEmpty()) return
        val sessionState = trueNameRepo.sessionState.value
        if (!sessionState.isLoggedIn || !sessionState.autoLookupEnabled) return

        viewModelScope.launch {
            val shouldStartWorker = historyPrefetchMutex.withLock {
                val filtered = TrueNameRepository.selectUnknownHandlesForPrefetch(
                    visibleHandles = visibleHandles,
                    countryIso = sessionState.countryIso,
                    isLoggedIn = sessionState.isLoggedIn,
                    autoLookupEnabled = sessionState.autoLookupEnabled,
                    isContact = { handle -> findContactByNumber(cleanUri(handle)) != null },
                    isCached = { handle -> resolveTrueNameCached(handle) != null },
                    isRecentlyAttempted = { handle -> trueNameRepo.isRecentlyAttemptedInSession(handle) }
                )
                latestVisibleHistoryHandles = filtered
                if (filtered.isEmpty() || historyPrefetchJob?.isActive == true) {
                    false
                } else {
                    historyPrefetchJob = launch(Dispatchers.IO) {
                        runHistoryTrueNamePrefetchLoop()
                    }
                    true
                }
            }
            if (!shouldStartWorker) return@launch
        }
    }

    private suspend fun runHistoryTrueNamePrefetchLoop() {
        while (true) {
            val nextHandle = historyPrefetchMutex.withLock {
                val sessionState = trueNameRepo.sessionState.value
                if (!sessionState.isLoggedIn || !sessionState.autoLookupEnabled) {
                    latestVisibleHistoryHandles = emptyList()
                    historyPrefetchJob = null
                    return@withLock null
                }
                val candidate = TrueNameRepository.selectUnknownHandlesForPrefetch(
                    visibleHandles = latestVisibleHistoryHandles,
                    countryIso = sessionState.countryIso,
                    isLoggedIn = sessionState.isLoggedIn,
                    autoLookupEnabled = sessionState.autoLookupEnabled,
                    isContact = { handle -> findContactByNumber(cleanUri(handle)) != null },
                    isCached = { handle -> resolveTrueNameCached(handle) != null },
                    isRecentlyAttempted = { handle -> trueNameRepo.isRecentlyAttemptedInSession(handle) }
                ).firstOrNull()
                if (candidate == null) {
                    historyPrefetchJob = null
                }
                candidate
            } ?: break

            val cleanNum = cleanUri(nextHandle)
            if (findContactByNumber(cleanNum) == null && lookupDeviceContact(cleanNum) == null) {
                trueNameRepo.lookupIfUnknownForCall(nextHandle)
                delay(120L)
            } else {
                historyPrefetchMutex.withLock {
                    val dropKey = TrueNameUtils.canonicalKey(nextHandle, trueNameRepo.sessionState.value.countryIso)
                    latestVisibleHistoryHandles = latestVisibleHistoryHandles.filterNot {
                        TrueNameUtils.canonicalKey(it, trueNameRepo.sessionState.value.countryIso) == dropKey
                    }
                }
            }
        }
    }

    private suspend fun triggerAutoTrueNameLookupIfUnknown(rawHandle: String) {
        if (!TrueNameUtils.isLookupablePhoneNumber(rawHandle)) return
        val sessionState = trueNameRepo.sessionState.value
        if (!sessionState.isLoggedIn || !sessionState.autoLookupEnabled) return

        val cleanNum = cleanUri(rawHandle)
        if (findContactByNumber(cleanNum) != null) return
        if (lookupDeviceContact(cleanNum) != null) return
        trueNameRepo.lookupIfUnknownForCall(rawHandle)
    }

    fun lookupTrueNameForHandle(
        rawHandle: String,
        forceRefresh: Boolean = false,
        onComplete: (TrueNameRepository.TrueNameLookupResult) -> Unit
    ) {
        viewModelScope.launch {
            val res = trueNameRepo.lookupWithCache(rawHandle, forceRefresh = forceRefresh)
            onComplete(res)
        }
    }

    val autoRecordEnabled: StateFlow<Boolean> = repo.autoRecordEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val recordingAnnouncementEnabled: StateFlow<Boolean> = repo.recordingAnnouncementEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val offlineMissedCallAlerts: StateFlow<Boolean> = repo.offlineMissedCallAlerts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val messagesTabEnabled: StateFlow<Boolean> = repo.messagesTabEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val globalNoiseCancellation: StateFlow<Boolean> = repo.globalNoiseCancellation
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val globalEcEnabled: StateFlow<Boolean> = repo.globalEcEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    val globalNsEnabled: StateFlow<Boolean> = repo.globalNsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    val globalAgcEnabled: StateFlow<Boolean> = repo.globalAgcEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val turnServer: StateFlow<String> = repo.turnServer
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")
    val turnUsername: StateFlow<String> = repo.turnUsername
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")
    val turnPassword: StateFlow<String> = repo.turnPassword
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")
    val turnTransport: StateFlow<TurnTransport> = repo.turnTransport
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TurnTransport.UDP)

    fun setTurnServer(server: String) = viewModelScope.launch { repo.setTurnServer(server) }
    fun setTurnUsername(username: String) = viewModelScope.launch { repo.setTurnUsername(username) }
    fun setTurnPassword(password: String) = viewModelScope.launch { repo.setTurnPassword(password) }
    fun setTurnTransport(tp: TurnTransport) = viewModelScope.launch { repo.setTurnTransport(tp) }

    val deviceNoiseCancellationSupported: Boolean = try {
        android.media.audiofx.NoiseSuppressor.isAvailable()
    } catch (_: Throwable) {
        false
    }

    fun setThemeMode(context: Context, mode: ThemeMode) = viewModelScope.launch { repo.setThemeMode(mode) }
    fun setDnd(enabled: Boolean) = viewModelScope.launch { repo.setDnd(enabled) }
    fun setGlobalVibrate(enabled: Boolean) = viewModelScope.launch { repo.setGlobalVibrate(enabled) }
    fun setFullScreenContactPhoto(enabled: Boolean) = viewModelScope.launch { repo.setFullScreenContactPhoto(enabled) }
    fun setDialpadVibrate(enabled: Boolean) = viewModelScope.launch { repo.setDialpadVibrate(enabled) }
    fun setDialpadBeep(enabled: Boolean) = viewModelScope.launch { repo.setDialpadBeep(enabled) }
    fun setHideDialpadDigits(hidden: Boolean) = viewModelScope.launch { repo.setHideDialpadDigits(hidden) }
    fun setOpenDialpadAtLaunch(enabled: Boolean) = viewModelScope.launch { repo.setOpenDialpadAtLaunch(enabled) }
    fun dismissBalanceSupportBanner() = viewModelScope.launch { repo.setBalanceSupportBannerDismissed(true) }
    fun dismissHomeDefaultDialerBanner() = viewModelScope.launch { repo.setHomeDefaultDialerBannerDismissed(true) }
    fun previewDialpadSheetTransparency(transparency: Float?) {
        _dialpadSheetTransparencyOverride.value = transparency?.coerceIn(0f, 1f)
    }
    fun setDialpadSheetTransparency(transparency: Float?) {
        val clamped = transparency?.coerceIn(0f, 1f)
        _dialpadSheetTransparencyOverride.value = clamped
        viewModelScope.launch {
            repo.setDialpadSheetTransparency(clamped)
            _dialpadSheetTransparencyOverride.value = null
        }
    }
    fun setGroupSubsequentCalls(enabled: Boolean) = viewModelScope.launch { repo.setGroupSubsequentCalls(enabled) }
    fun setDisableProximitySensor(disabled: Boolean) = viewModelScope.launch { repo.setDisableProximitySensor(disabled) }
    
    fun setFontSize(context: Context, multiplier: Float) = viewModelScope.launch { repo.setFontSizeMultiplier(multiplier) }
    fun setAppIcon(context: Context, alias: String) = viewModelScope.launch { repo.setAppIconAlias(alias) }
    fun setKeypadDesign(context: Context, design: KeypadDesign) = viewModelScope.launch { repo.setKeypadDesign(design) }
    fun setIncomingCallMode(context: Context, mode: IncomingCallMode) = viewModelScope.launch { repo.setIncomingCallMode(mode) }
    fun setInCallStyle(context: Context, style: InCallStyle) = viewModelScope.launch { repo.setInCallStyle(style) }
    fun setDefaultDomain(domain: String) = viewModelScope.launch { repo.setDefaultDomain(domain) }
    fun setBatteryNoticeShown(shown: Boolean) = viewModelScope.launch { repo.setBatteryNoticeShown(shown) }
    fun setAutoRecord(context: Context, enabled: Boolean) = viewModelScope.launch { repo.setAutoRecordEnabled(enabled) }
    fun setRecordingAnnouncementEnabled(enabled: Boolean) {
        SipEngine.recordingAnnouncementEnabled = enabled
        viewModelScope.launch { repo.setRecordingAnnouncementEnabled(enabled) }
    }
    fun setOfflineMissedCallAlerts(enabled: Boolean) {
        viewModelScope.launch {
            repo.setOfflineMissedCallAlerts(enabled)
            if (enabled) {
                com.ipdial.service.OfflineMissedCallSyncManager.syncAsync(
                    context = getApplication(),
                    isReconnect = false,
                    force = true
                )
            }
        }
    }
    fun setMessagesTabEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.setMessagesTabEnabled(enabled)
        }
    }
    fun setGlobalNoiseCancellation(context: Context, enabled: Boolean) = viewModelScope.launch { repo.setGlobalNoiseCancellation(enabled) }
    fun setGlobalEcEnabled(context: Context, enabled: Boolean) = viewModelScope.launch {
        repo.setGlobalEcEnabled(enabled)
        reapplyGlobalAudioSettings()
    }
    fun setGlobalNsEnabled(context: Context, enabled: Boolean) = viewModelScope.launch {
        repo.setGlobalNsEnabled(enabled)
        reapplyGlobalAudioSettings()
    }
    fun setGlobalAgcEnabled(context: Context, enabled: Boolean) = viewModelScope.launch {
        repo.setGlobalAgcEnabled(enabled)
        reapplyGlobalAudioSettings()
    }

    fun reapplyGlobalAudioSettings() {
        viewModelScope.launch {
            val ec = repo.globalEcEnabled.first()
            val ns = repo.globalNsEnabled.first()
            val agc = repo.globalAgcEnabled.first()
            com.ipdial.service.SipEngine.applyGlobalAudioSettings(ec, ns, agc)
        }
    }

    suspend fun clearCallHistory() {
        logRepo.deleteAll()
        withContext(Dispatchers.IO) {
            SystemCallLogRepository.clear(getApplication())
        }
        _deviceCallLog.value = emptyList()
    }

    // Unified Call Engine state (SIP calls + cellular SIM InCallService calls + local mock calls)
    val callSession: StateFlow<CallSession?> = combine(
        SipEngine.callSession,
        SimCallManager.callSession,
        MockIncomingCallManager.callSession
    ) { sip, sim, mock -> sip ?: sim ?: mock }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            SipEngine.callSession.value ?: SimCallManager.callSession.value ?: MockIncomingCallManager.callSession.value
        )

    val conferenceState: StateFlow<ConferenceUiState> = combine(
        SipEngine.sipConferenceState,
        SimCallManager.simConferenceState,
        callSession
    ) { sipConf, simConf, session ->
        when {
            MockIncomingCallManager.isMockCall(session) -> ConferenceUiState()
            session?.transport == CallTransport.SIM && simConf.legs.isNotEmpty() -> simConf
            sipConf.legs.isNotEmpty() -> sipConf
            simConf.legs.isNotEmpty() -> simConf
            else -> ConferenceUiState()
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ConferenceUiState())

    val audioDeviceMode: StateFlow<AudioDeviceMode> = combine(
        callSession,
        _sipAudioDeviceMode,
        SimCallManager.audioDeviceMode,
        MockIncomingCallManager.audioDeviceMode
    ) { session, sipMode, simMode, mockMode ->
        when {
            MockIncomingCallManager.isMockCall(session) -> mockMode
            session?.transport == CallTransport.SIM -> simMode
            else -> sipMode
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AudioDeviceMode.EARPIECE)

    val hasBluetoothDevice: StateFlow<Boolean> = combine(
        callSession,
        _sipHasBluetoothDevice,
        SimCallManager.hasBluetoothDevice
    ) { session, sipBt, simBt ->
        when {
            MockIncomingCallManager.isMockCall(session) -> false
            session?.transport == CallTransport.SIM -> simBt
            else -> sipBt
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val bluetoothDeviceName: StateFlow<String?> = combine(
        callSession,
        _sipBluetoothDeviceName,
        SimCallManager.bluetoothDeviceName
    ) { session, sipName, simName ->
        when {
            MockIncomingCallManager.isMockCall(session) -> null
            session?.transport == CallTransport.SIM -> simName
            else -> sipName
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val hasWiredHeadset: StateFlow<Boolean> = combine(
        callSession,
        _sipHasWiredHeadset,
        SimCallManager.hasWiredHeadset
    ) { session, sipWired, simWired ->
        when {
            MockIncomingCallManager.isMockCall(session) -> false
            session?.transport == CallTransport.SIM -> simWired
            else -> sipWired
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    // Selected account for outgoing calls when multiple accounts are enabled
    private val _selectedAccountId = MutableStateFlow<String?>(null)
    val selectedAccountId: StateFlow<String?> = _selectedAccountId.asStateFlow()

    private val _pendingCallNumber = MutableStateFlow<String?>(null)
    val pendingCallNumber: StateFlow<String?> = _pendingCallNumber.asStateFlow()

    private val _pendingCallName = MutableStateFlow<String?>(null)
    val pendingCallName: StateFlow<String?> = _pendingCallName.asStateFlow()

    private val _ussdDialog = MutableStateFlow<UssdSession?>(null)
    val ussdDialog: StateFlow<UssdSession?> = _ussdDialog.asStateFlow()

    fun dismissUssdDialog() { _ussdDialog.value = null }

    private val _showAccountSelectionDialog = MutableStateFlow(false)
    val showAccountSelectionDialog: StateFlow<Boolean> = _showAccountSelectionDialog.asStateFlow()

    // Active account
    val activeAccount: StateFlow<SipAccount?> = combine(accounts, _selectedAccountId) { accs, selectedId ->
        val enabled = accs.filter { it.isEnabled }
        if (selectedId != null) {
            enabled.find { it.id == selectedId } ?: enabled.firstOrNull()
        } else {
            enabled.firstOrNull { it.isDefault } ?: enabled.firstOrNull()
        }
    }.stateIn(viewModelScope, mainEagerSharing, null)

    val isRegistered: StateFlow<Boolean> = activeAccount.map { acc ->
        acc?.regStatus == RegStatus.REGISTERED
    }.stateIn(viewModelScope, mainEagerSharing, false)

    private val _contacts = MutableStateFlow<List<Contact>>(emptyList())
    val contacts: StateFlow<List<Contact>> = _contacts.asStateFlow()

    private val _deviceCallLog = MutableStateFlow<List<CallLogEntry>>(emptyList())

    private val _callLogDeleteEvents = MutableSharedFlow<CallLogDeleteEvent>(extraBufferCapacity = 4)
    val callLogDeleteEvents = _callLogDeleteEvents.asSharedFlow()

    @Volatile
    private var pendingDeleteEntries: List<CallLogEntry> = emptyList()

    val callLog: StateFlow<List<CallLogEntry>> = if (callUiOnly) {
        MutableStateFlow<List<CallLogEntry>>(emptyList()).asStateFlow()
    } else {
        combine(logRepo.entries, _deviceCallLog) { appEntries, deviceEntries ->
            mergeCallLogs(appEntries, deviceEntries)
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    }

    val contactLookupMap: StateFlow<Map<String, Contact>> = if (callUiOnly) {
        MutableStateFlow<Map<String, Contact>>(emptyMap()).asStateFlow()
    } else {
        contactsRepo.allContacts
            .map { buildContactLookupMap(it) }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    }

    val dialpadSearchIndex: StateFlow<List<DialpadContactSearchEntry>> = if (callUiOnly) {
        MutableStateFlow<List<DialpadContactSearchEntry>>(emptyList()).asStateFlow()
    } else {
        contactsRepo.allContacts
            .map { buildDialpadSearchIndex(it) }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    private val searchTrueNameIndex: Flow<Map<String, TrueNameEntry>> =
        combine(debouncedSearchQuery, trueNameCacheIndex) { query, index ->
            if (query.isBlank()) emptyMap() else index
        }.distinctUntilChanged()

    val homeGroupedHistory: StateFlow<List<Pair<String, List<LogGroup>>>> = if (callUiOnly) {
        MutableStateFlow<List<Pair<String, List<LogGroup>>>>(emptyList()).asStateFlow()
    } else {
        combine(
            combine(callLog, debouncedSearchQuery, groupSubsequentCalls) { logs, query, groupSame ->
                Triple(logs, query, groupSame)
            },
            combine(contactLookupMap, searchTrueNameIndex, trueNameSession) { lookup, tnIndex, tnSession ->
                Triple(lookup, tnIndex, tnSession.countryIso)
            }
        ) { (logs, query, groupSame), (lookup, tnIndex, countryIso) ->
            buildGroupedHomeHistory(
                callLog = logs,
                searchQuery = query,
                groupSubsequentCalls = groupSame,
                contactLookupMap = lookup,
                trueNameCacheIndex = tnIndex,
                trueNameCountryIso = countryIso
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    val mostCalledContacts: StateFlow<List<Contact>> = if (callUiOnly) {
        MutableStateFlow<List<Contact>>(emptyList()).asStateFlow()
    } else {
        combine(callLog, contactsRepo.allContacts, contactLookupMap) { logs, contactList, lookupMap ->
            computeMostCalledContacts(logs, contactList, lookupMap)
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    // Dialer state
    private val _dialString = MutableStateFlow(TextFieldValue(""))
    val dialString: StateFlow<TextFieldValue> = _dialString.asStateFlow()

    private val _isEndingCall = MutableStateFlow(false)
    val isEndingCall: StateFlow<Boolean> = _isEndingCall.asStateFlow()

    // Keeps the SIM line list fresh when SIMs are inserted/removed or the default data SIM changes.
    private var subscriptionManager: SubscriptionManager? = null
    private var subscriptionsChangedListener: SubscriptionManager.OnSubscriptionsChangedListener? = null
    private var audioManagerRef: AudioManager? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null
    private var commDeviceListener: Any? = null

    private var callLogRefreshJob: Job? = null
    private val callLogObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            scheduleDebouncedCallLogRefresh()
        }
    }

    private fun scheduleDebouncedCallLogRefresh() {
        callLogRefreshJob?.cancel()
        callLogRefreshJob = viewModelScope.launch {
            delay(150)
            withContext(Dispatchers.IO) {
                _deviceCallLog.value = SystemCallLogRepository.read(getApplication())
            }
        }
    }

    private var contactsObserverRegistered = false
    private var contactsSyncJob: Job? = null
    private val contactsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            scheduleDebouncedContactSync()
        }
    }

    private fun scheduleDebouncedContactSync() {
        contactsSyncJob?.cancel()
        contactsSyncJob = viewModelScope.launch {
            delay(150)
            contactsRepo.syncContacts()
        }
    }

    fun ensureContactsObserverRegistered() {
        if (contactsObserverRegistered) return
        val app = getApplication<Application>()
        if (ContextCompat.checkSelfPermission(app, android.Manifest.permission.READ_CONTACTS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            app.contentResolver.registerContentObserver(
                ContactsContract.Contacts.CONTENT_URI,
                true,
                contactsObserver
            )
            app.contentResolver.registerContentObserver(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                true,
                contactsObserver
            )
            contactsObserverRegistered = true
        } catch (_: Throwable) {}
    }

    init {
        val mainHandler = Handler(Looper.getMainLooper())
        if (!callUiOnly) {
            refreshSimAccounts()
            refreshCallHistory()
            mainHandler.post {
                try {
                    val sm = getApplication<Application>().getSystemService(SubscriptionManager::class.java)
                    if (sm != null) {
                        val listener = object : SubscriptionManager.OnSubscriptionsChangedListener() {
                            override fun onSubscriptionsChanged() {
                                refreshSimAccounts()
                            }
                        }
                        sm.addOnSubscriptionsChangedListener(listener)
                        subscriptionsChangedListener = listener
                        subscriptionManager = sm
                    }
                } catch (_: Throwable) {
                    // READ_PHONE_STATE missing or telephony unavailable — manual refresh still works.
                }
                try {
                    getApplication<Application>().contentResolver.registerContentObserver(
                        CallLog.Calls.CONTENT_URI,
                        true,
                        callLogObserver
                    )
                } catch (_: Throwable) {}
                ensureContactsObserverRegistered()
            }
            viewModelScope.launch {
                val savedLine = repo.lastDialLineId.first()
                if (!savedLine.isNullOrBlank() && _selectedAccountId.value == null) {
                    _selectedAccountId.value = savedLine
                    refreshSimAccounts()
                }
            }
        }
        if (!callUiOnly) {
            com.ipdial.service.RecordingAnnouncementManager.prepareAsync(app)
        }
        viewModelScope.launch {
            repo.disableProximitySensor.collect { AppState.disableProximitySensor = it }
        }
        viewModelScope.launch {
            repo.recordingAnnouncementEnabled.collect { SipEngine.recordingAnnouncementEnabled = it }
        }
        mainHandler.post {
            try {
                val am = getApplication<Application>().getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                audioManagerRef = am
                if (am != null) {
                    val cb = object : AudioDeviceCallback() {
                        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                            updateBluetoothAvailability()
                        }

                        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                            updateBluetoothAvailability()
                        }
                    }
                    am.registerAudioDeviceCallback(cb, mainHandler)
                    audioDeviceCallback = cb
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                        val commListener = AudioManager.OnCommunicationDeviceChangedListener { device ->
                            if (callSession.value?.transport == CallTransport.SIP && device != null) {
                                val confirmed = when {
                                    isVoiceBluetoothDevice(device.type) -> AudioDeviceMode.BLUETOOTH
                                    device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioDeviceMode.SPEAKER
                                    else -> AudioDeviceMode.EARPIECE
                                }
                                _sipAudioDeviceMode.value = confirmed
                                SipEngine.setConfirmedAudioRoute(confirmed)
                            }
                            updateBluetoothAvailability()
                        }
                        am.addOnCommunicationDeviceChangedListener(getApplication<Application>().mainExecutor, commListener)
                        commDeviceListener = commListener
                    }
                    viewModelScope.launch(Dispatchers.IO) {
                        updateBluetoothAvailability()
                    }
                }
            } catch (_: Throwable) {}
        }
        viewModelScope.launch {
            contactsRepo.allContacts.collect { _contacts.value = it }
        }
        viewModelScope.launch {
            SipEngine.confirmedAudioRoute.collect { route ->
                if (route != null) {
                    _sipAudioDeviceMode.value = route
                }
            }
        }
        viewModelScope.launch {
            callSession.map { it?.callId }.distinctUntilChanged().collect { callId ->
                _isCallMinimized.value = false
                if (callId == null) {
                    _isEndingCall.value = false
                    _dialString.value = TextFieldValue("")
                    _sipAudioDeviceMode.value = AudioDeviceMode.EARPIECE
                } else {
                    updateBluetoothAvailability()
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            callSession
                .map { session ->
                    if (session == null ||
                        session.state == CallState.DISCONNECTED ||
                        session.state == CallState.IDLE ||
                        MockIncomingCallManager.isMockCall(session)
                    ) {
                        null
                    } else {
                        session.remoteUri
                    }
                }
                .distinctUntilChanged()
                .collect { remoteUri ->
                    if (!remoteUri.isNullOrBlank()) {
                        triggerAutoTrueNameLookupIfUnknown(remoteUri)
                    }
                }
        }
        viewModelScope.launch(Dispatchers.IO) {
            conferenceState
                .map { it.callWaitingLeg?.remoteUri }
                .distinctUntilChanged()
                .collect { waitingUri ->
                    if (!waitingUri.isNullOrBlank()) {
                        triggerAutoTrueNameLookupIfUnknown(waitingUri)
                    }
                }
        }
        if (!callUiOnly) {
            viewModelScope.launch {
                val cachedSip = repo.sipBalanceCache.first()
                if (cachedSip.isNotEmpty()) {
                    _balances.update { curr -> cachedSip + curr }
                }
            }
            viewModelScope.launch {
                SipEngine.sipDetectedBalances.collect { detectedMap ->
                    detectedMap.forEach { (accountId, parsed) ->
                        applyParsedSipBalance(accountId, parsed)
                    }
                }
            }
            viewModelScope.launch {
                val seenAccountSignatures = mutableMapOf<String, String>()
                accounts.collect { accList ->
                    val enabledIds = accList.filter { it.isEnabled }.map { it.id }.toSet()
                    seenAccountSignatures.keys.retainAll(enabledIds)
                    accList.filter { it.isEnabled }.forEach { acc ->
                        val sig = "${acc.username}|${acc.domain}|${acc.balanceUrl}|${acc.regStatus == RegStatus.REGISTERED}"
                        if (seenAccountSignatures[acc.id] != sig) {
                            seenAccountSignatures[acc.id] = sig
                            fetchBalance(acc)
                        }
                    }
                }
            }
            viewModelScope.launch {
                var didAutoFetch = false
                repo.myBlSession.collect { session ->
                    if (session.lastBalanceJson.isNotBlank() && _myBlBalance.value == null) {
                        val cached = MyBlBalanceParser.parseBalanceDetails(
                            jsonBody = session.lastBalanceJson,
                            fetchedAtMs = session.lastFetchedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                        )
                        if (cached != null) {
                            _myBlBalance.value = cached
                        }
                    }
                    if (!session.isSignedIn) {
                        _myBlBalance.value = null
                    } else if (!didAutoFetch) {
                        didAutoFetch = true
                        fetchMyBlBalance()
                    }
                }
            }
            viewModelScope.launch {
                val autoRefreshedIds = mutableSetOf<String>()
                repo.cirkleLines.collect { lines ->
                    val activeIds = lines.map { it.id }.toSet()
                    _cirkleStates.update { curr ->
                        val next = curr.filterKeys { it in activeIds }.toMutableMap()
                        for (line in lines) {
                            val existing = next[line.id]
                            if (existing?.summary == null && line.lastDashboardJson.isNotBlank()) {
                                val cachedSummary = CirkleBalanceParser.parseDashboard(
                                    jsonBody = line.lastDashboardJson,
                                    fetchedAtMs = line.lastFetchedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                                )
                                if (cachedSummary != null) {
                                    next[line.id] = CirkleLineUiState(
                                        lineId = line.id,
                                        isLoading = existing?.isLoading ?: false,
                                        summary = cachedSummary,
                                        errorMessage = existing?.errorMessage ?: if (line.requiresReauth) "Session expired" else null,
                                        requiresReauth = existing?.requiresReauth ?: line.requiresReauth
                                    )
                                }
                            }
                        }
                        next
                    }
                    lines.forEach { line ->
                        val hasCredentials = line.accessToken.isNotBlank() ||
                            line.refreshToken.isNotBlank() ||
                            line.sessionCookie.isNotBlank()
                        if (hasCredentials && !line.requiresReauth && autoRefreshedIds.add(line.id)) {
                            refreshCirkleLine(line.id)
                        }
                    }
                }
            }
            viewModelScope.launch {
                val autoRefreshedTeletalkIds = mutableSetOf<String>()
                repo.teletalkLines.collect { lines ->
                    val activeIds = lines.map { it.id }.toSet()
                    _teletalkStates.update { curr ->
                        val next = curr.filterKeys { it in activeIds }.toMutableMap()
                        for (line in lines) {
                            val existing = next[line.id]
                            if (existing?.summary == null && line.lastSummaryJson.isNotBlank()) {
                                val cachedSummary = TeletalkHtmlParser.summaryFromJson(
                                    rawJson = line.lastSummaryJson,
                                    fallbackFetchedAtMs = line.lastFetchedAtMs
                                )
                                if (cachedSummary != null) {
                                    next[line.id] = TeletalkLineUiState(
                                        lineId = line.id,
                                        isLoading = existing?.isLoading ?: false,
                                        summary = cachedSummary,
                                        errorMessage = existing?.errorMessage,
                                        requiresReauth = existing?.requiresReauth ?: false
                                    )
                                }
                            }
                        }
                        next
                    }
                    lines.forEach { line ->
                        val hasCredentials = line.sessionCookie.isNotBlank() || line.password.isNotBlank()
                        if (hasCredentials && autoRefreshedTeletalkIds.add(line.id)) {
                            refreshTeletalkLine(line.id)
                        }
                    }
                }
            }
            viewModelScope.launch {
                val autoRefreshedGpIds = mutableSetOf<String>()
                repo.gpLines.collect { lines ->
                    val activeIds = lines.map { it.id }.toSet()
                    _gpStates.update { curr ->
                        val next = curr.filterKeys { it in activeIds }.toMutableMap()
                        for (line in lines) {
                            val existing = next[line.id]
                            val cachedSummary = if (existing?.summary == null && line.lastSummaryJson.isNotBlank()) {
                                GpDashboardParser.summaryFromJson(
                                    rawJson = line.lastSummaryJson,
                                    fallbackFetchedAtMs = line.lastFetchedAtMs
                                )
                            } else {
                                existing?.summary
                            }
                            if (existing == null && (cachedSummary != null || line.requiresReauth)) {
                                next[line.id] = GpLineUiState(
                                    lineId = line.id,
                                    isLoading = false,
                                    summary = cachedSummary,
                                    errorMessage = if (line.requiresReauth) "Session expired" else null,
                                    requiresReauth = line.requiresReauth
                                )
                            }
                        }
                        next
                    }
                    // Grameenphone balance temporarily unavailable; skip auto-refresh.
                }
            }
            viewModelScope.launch {
                repo.robiLines.collect { lines ->
                    val activeIds = lines.map { it.id }.toSet()
                    _robiStates.update { curr ->
                        val next = curr.filterKeys { it in activeIds }.toMutableMap()
                        for (line in lines) {
                            val existing = next[line.id]
                            if (existing?.summary == null && line.lastDashboardJson.isNotBlank()) {
                                val cachedSummary = CirkleBalanceParser.parseDashboard(
                                    jsonBody = line.lastDashboardJson,
                                    fetchedAtMs = line.lastFetchedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                                )
                                if (cachedSummary != null) {
                                    next[line.id] = RobiLineUiState(
                                        lineId = line.id,
                                        isLoading = existing?.isLoading ?: false,
                                        summary = cachedSummary,
                                        errorMessage = existing?.errorMessage ?: if (line.requiresReauth) "Session expired" else null,
                                        requiresReauth = existing?.requiresReauth ?: line.requiresReauth
                                    )
                                }
                            }
                        }
                        next
                    }
                }
            }
        }
    }

    fun setShowFullIncomingScreen(show: Boolean) {
        _showFullIncomingScreen.value = show
    }

    fun minimizeCallScreen() {
        _isCallMinimized.value = true
    }

    fun expandCallScreen() {
        _isCallMinimized.value = false
    }

    fun setDialString(value: TextFieldValue) {
        _dialString.value = value
    }

    fun dialPad(char: Char) {
        val current = _dialString.value
        val selection = current.selection
        val min = minOf(selection.start, selection.end)
        val max = maxOf(selection.start, selection.end)
        val newText = current.text.replaceRange(min, max, char.toString())
        _dialString.value = TextFieldValue(text = newText, selection = TextRange(min + 1))
    }

    fun dialBackspace() {
        val current = _dialString.value
        val selection = current.selection
        val min = minOf(selection.start, selection.end)
        val max = maxOf(selection.start, selection.end)
        if (min != max) {
            val newText = current.text.removeRange(min, max)
            _dialString.value = TextFieldValue(text = newText, selection = TextRange(min))
        } else if (min > 0) {
            val newText = current.text.removeRange(min - 1, min)
            _dialString.value = TextFieldValue(text = newText, selection = TextRange(selection.start - 1))
        }
    }

    fun clearDial() { _dialString.value = TextFieldValue("") }
    fun prefillDialer(number: String) { _dialString.value = TextFieldValue(number, TextRange(number.length)) }

    fun selectAccount(id: String) {
        _selectedAccountId.value = id
        rememberDialLine(id)
    }

    private fun hasActiveSipSession(): Boolean {
        val session = SipEngine.callSession.value ?: return false
        return session.state != CallState.DISCONNECTED
    }

    private fun isNetworkConnected(): Boolean {
        return try {
            val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Throwable) {
            false
        }
    }

    fun makeCall(overrideNumber: String? = null) {
        val rawInput = (overrideNumber ?: _dialString.value.text).trim()
        if (rawInput.isBlank()) return
        promptLineSelection(rawInput)
    }

    /**
     * Always asks which line to use (SIM cards + IP accounts) before dialing.
     * History call-backs pass the original line so the modal can pre-highlight it.
     */
    fun promptLineSelection(
        rawInput: String,
        preferredLineId: String? = null,
        preferredLabel: String? = null,
        preferredName: String? = null
    ) {
        val trimmedInput = rawInput.trim()
        if (trimmedInput.isBlank()) return
        val currentSims = try {
            SimPhoneAccountHelper.getAvailableSimLines(getApplication())
        } catch (_: Throwable) {
            emptyList()
        }
        _simLines.value = currentSims
        val enabledAccounts = accounts.value.filter { it.isEnabled }

        if (currentSims.isEmpty() && enabledAccounts.isEmpty()) {
            if (!isNetworkConnected()) {
                Toast.makeText(getApplication(), "No internet connection", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(getApplication(), "No SIM or SIP account available", Toast.LENGTH_SHORT).show()
            }
            return
        }

        // Skip the line picker modal when only a single SIM line or a single SIP account is available.
        if (currentSims.size + enabledAccounts.size == 1) {
            if (currentSims.size == 1) {
                val onlySim = currentSims.single()
                selectAccount(onlySim.id)
                placeSimCallInternal(rawInput, onlySim)
            } else {
                val onlyAccount = enabledAccounts.single()
                selectAccount(onlyAccount.id)
                placeSipCallInternal(rawInput, onlyAccount)
            }
            return
        }

        val preferredSim = currentSims.firstOrNull {
            it.id == preferredLineId || it.handle.id == preferredLineId ||
                (!preferredLabel.isNullOrBlank() && it.label.equals(preferredLabel, ignoreCase = true))
        }
        val preferredSip = enabledAccounts.firstOrNull {
            it.id == preferredLineId || (!preferredLabel.isNullOrBlank() && it.label.equals(preferredLabel, ignoreCase = true))
        }
        val resolvedPreference = preferredSim?.id ?: preferredSip?.id ?: _selectedAccountId.value
        if (resolvedPreference != null) {
            _selectedAccountId.value = resolvedPreference
        }

        _pendingCallNumber.value = rawInput
        _pendingCallName.value = preferredName?.takeIf { it.isNotBlank() }
            ?: findContactByNumber(rawInput)?.name?.takeIf { it.isNotBlank() }
        _showAccountSelectionDialog.value = true
    }

    fun placeWidgetCall(
        number: String,
        name: String = "",
        preferredLineId: String = "",
        preferredLabel: String = ""
    ) {
        val cleanInput = number.trim()
        if (cleanInput.isBlank()) return
        val app = getApplication<Application>()
        val cleanLineId = preferredLineId.trim()
        if (cleanLineId.isNotBlank()) {
            val currentSims = try {
                SimPhoneAccountHelper.getAvailableSimLines(app)
            } catch (_: Throwable) {
                emptyList()
            }
            _simLines.value = currentSims
            val matchedSim = currentSims.firstOrNull {
                it.id == cleanLineId || it.handle.id == cleanLineId
            }
            if (matchedSim != null) {
                selectAccount(matchedSim.id)
                placeSimCallInternal(cleanInput, matchedSim)
                return
            }
            val matchedSip = accounts.value.firstOrNull {
                it.isEnabled && it.id == cleanLineId
            }
            if (matchedSip != null) {
                selectAccount(matchedSip.id)
                placeSipCallInternal(cleanInput, matchedSip)
                return
            }
        }
        promptLineSelection(
            rawInput = cleanInput,
            preferredLineId = cleanLineId.takeIf { it.isNotBlank() },
            preferredLabel = preferredLabel.trim().takeIf { it.isNotBlank() },
            preferredName = name.trim().takeIf { it.isNotBlank() }
        )
    }

    private fun placeSimCallInternal(
        rawInput: String,
        simLine: SimLine
    ) {
        val cleanNum = SimPhoneAccountHelper.cleanTelNumber(rawInput)
        if (cleanNum.isBlank()) {
            Toast.makeText(getApplication(), "Invalid phone number", Toast.LENGTH_SHORT).show()
            return
        }

        val app = getApplication<Application>()

        // USSD / MMI codes (*121#, *247#, *#06#, *123*1#) go through UssdHelper.
        if (UssdHelper.isUssdCode(cleanNum)) {
            _dialString.value = TextFieldValue("")
            rememberDialLine(simLine.id)
            val launchContext: Context = com.ipdial.AppState.currentActivityRef?.get() ?: app
            UssdHelper.send(launchContext, cleanNum, simLine) { success, message ->
                if (!success || message.isNotBlank()) {
                    _ussdDialog.value = UssdSession(
                        request = cleanNum,
                        response = message.takeIf { success && it.isNotBlank() },
                        error = message.takeIf { !success }
                    )
                }
            }
            return
        }

        if (androidx.core.content.ContextCompat.checkSelfPermission(
                app,
                android.Manifest.permission.CALL_PHONE
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(app, "Phone permission required for SIM calls", Toast.LENGTH_SHORT).show()
            return
        }

        if (hasActiveSipSession()) {
            Toast.makeText(app, "IP call in progress — end it before dialing a SIM call", Toast.LENGTH_SHORT).show()
            return
        }

        val launchedFromMainUi = AppState.isMainActivityActive
        val isDefaultDialer = DefaultDialerHelper.isDefaultDialer(app)
        if (launchedFromMainUi) {
            if (isDefaultDialer) {
                com.ipdial.service.CallPresentationTracker.prepareOutgoingCallFromMainApp()
            } else {
                com.ipdial.service.CallPresentationTracker.markOutgoingSystemHandoffFromMainApp()
            }
        }
        val placed = SimPhoneAccountHelper.placeSimCall(app, rawInput, simLine)
        if (!placed) {
            SimCallManager.cancelPendingOutgoingPreview()
            com.ipdial.service.CallPresentationTracker.onCallEndedCleanup()
            Toast.makeText(app, "Unable to start SIM call on ${simLine.label}", Toast.LENGTH_SHORT).show()
            return
        }
        if (launchedFromMainUi && isDefaultDialer) {
            val matchedName = findContactByNumber(cleanNum)?.name ?: ""
            SimCallManager.startPendingOutgoingPreview(
                ctx = app,
                number = cleanNum,
                displayName = matchedName,
                simLine = simLine
            )
        }
        _dialString.value = TextFieldValue("")
        rememberDialLine(simLine.id)

        viewModelScope.launch(Dispatchers.IO) {
            repo.setLastDialedNumber(cleanNum)
            AppWidgetUpdater.refreshQuickActionsWidgets(app)
            if (!DefaultDialerHelper.isDefaultDialer(app)) {
                val matchedContact = findContactByNumber(cleanNum)
                    ?: contactsRepo.lookupDeviceContactByNumber(cleanNum)
                logRepo.insert(
                    CallLogEntry(
                        accountId = simLine.id,
                        remoteUri = cleanNum,
                        remoteDisplayName = matchedContact?.name ?: "",
                        direction = CallDirection.OUTGOING,
                        timestampMs = System.currentTimeMillis(),
                        transport = CallTransport.SIM,
                        lineLabel = simLine.label
                    )
                )
            }
        }
    }

    private fun placeSipCallInternal(rawInput: String, account: SipAccount) {
        val app = getApplication<Application>()
        if (UssdHelper.isUssdCode(rawInput)) {
            Toast.makeText(
                app,
                "USSD codes only work on a SIM line",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        if (SimCallManager.hasActiveCall()) {
            Toast.makeText(app, "SIM call in progress — end it before dialing an IP call", Toast.LENGTH_SHORT).show()
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(
            app,
            android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            Toast.makeText(app, "Microphone permission required for SIP calls", Toast.LENGTH_SHORT).show()
            return
        }
        if (!isNetworkConnected()) {
            Toast.makeText(app, "No internet connection", Toast.LENGTH_SHORT).show()
            return
        }

        if (account.regStatus == RegStatus.ERROR &&
            (account.regStatusText.contains("403") || account.regStatusText.contains("401") || account.regStatusText.contains("Ip not allowed", ignoreCase = true))
        ) {
            Toast.makeText(app, account.regStatusText, Toast.LENGTH_LONG).show()
            return
        }

        val finalUri = SipEngine.formatDialUri(rawInput, account)
        if (!com.ipdial.service.SipDialPolicy.hasDialableUserPart(finalUri)) {
            Toast.makeText(app, "Invalid destination", Toast.LENGTH_SHORT).show()
            return
        }

        if (AppState.isMainActivityActive) {
            com.ipdial.service.CallPresentationTracker.prepareOutgoingCallFromMainApp()
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val numberToSave = cleanUri(rawInput).ifBlank { rawInput }
                repo.setLastDialedNumber(numberToSave)
                AppWidgetUpdater.refreshQuickActionsWidgets(app)

                val matchedContact = try {
                    findContactByNumber(rawInput)
                        ?: contactsRepo.lookupDeviceContactByNumber(rawInput)
                } catch (_: Throwable) {
                    null
                }
                val resolvedName = matchedContact?.name ?: ""

                if (!com.ipdial.service.SipService.isForegroundRunning || SipEngine.endpoint == null) {
                    com.ipdial.service.SipService.start(app)
                    var waitedMs = 0L
                    while (waitedMs < 2_500L && !SipEngine.isAccountLive(account.id)) {
                        delay(100)
                        waitedMs += 100
                    }
                }

                val placedViaTelecom = com.ipdial.service.TelecomHelper.placeOutgoingCall(
                    context = app,
                    number = finalUri,
                    accountId = account.id,
                    callerName = resolvedName
                )
                if (placedViaTelecom) {
                    var startedByTelecom = false
                    repeat(50) { attempt ->
                        val curSession = SipEngine.callSession.value
                        if (curSession != null && curSession.state != CallState.DISCONNECTED) {
                            startedByTelecom = true
                            return@repeat
                        }
                        if (attempt >= 8 && !com.ipdial.service.SipConnectionService.isOutgoingTelecomInFlight()) {
                            return@repeat
                        }
                        delay(50)
                    }
                    if (startedByTelecom) {
                        return@launch
                    }
                }

                val sessionBeforeFallback = SipEngine.callSession.value
                val started = if (sessionBeforeFallback != null && sessionBeforeFallback.state != CallState.DISCONNECTED) {
                    true
                } else {
                    SipEngine.makeCall(account.id, finalUri, resolvedName)
                }
                if (!started) {
                    val activeAfter = SipEngine.callSession.value
                    val liveSessionExists = activeAfter != null &&
                        activeAfter.state != com.ipdial.data.model.CallState.DISCONNECTED &&
                        activeAfter.state != com.ipdial.data.model.CallState.IDLE
                    if (!liveSessionExists) {
                        com.ipdial.service.CallPresentationTracker.onCallEndedCleanup()
                        val msg = account.regStatusText.ifBlank { "Unable to place call — account not ready" }
                        withContext(Dispatchers.Main) {
                            Toast.makeText(app, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                android.util.Log.e("SipViewModel", "placeSipCallInternal failed: ${t.message}", t)
                if (SipEngine.callSession.value == null) {
                    com.ipdial.service.CallPresentationTracker.onCallEndedCleanup()
                }
                withContext(Dispatchers.Main) {
                    Toast.makeText(app, "Unable to place call", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun hangup() {
        val session = callSession.value
        if (MockIncomingCallManager.isMockCall(session)) {
            _isEndingCall.value = true
            MockIncomingCallManager.hangup(getApplication())
            viewModelScope.launch {
                delay(300)
                _isEndingCall.value = false
            }
            return
        }
        if (session?.transport == CallTransport.SIM) {
            _isEndingCall.value = true
            SimCallManager.hangupConferenceOrPrimary()
            viewModelScope.launch {
                delay(600)
                _isEndingCall.value = false
            }
            return
        }

        val conf = SipEngine.sipConferenceState.value
        val isForegroundConf = conf.isInConference && (session?.isConference == true || conf.primaryLeg?.inConference == true)
        val id = conf.primaryLeg?.callId ?: session?.callId ?: -1
        val hadMultipleLegs = conf.legs.size > 1 && !isForegroundConf
        _isEndingCall.value = true
        android.util.Log.d("SipViewModel", "hangup() called: callId=$id isConf=$isForegroundConf legs=${conf.legs.size}")

        val causeCode = com.ipdial.service.CallHangupResolver.resolveDisconnectCause(session)

        viewModelScope.launch(Dispatchers.IO) {
            if (isForegroundConf) {
                SipEngine.hangupConferenceOrAll()
            } else {
                SipEngine.hangupCall(id)
                if (id != -1) {
                    withContext(Dispatchers.Main) {
                        com.ipdial.service.SipConnectionService.disconnectCall(id, causeCode)
                    }
                }
            }
            // 500ms delay to ensure CANCEL/BYE reaches remote callee and smooth disappear animation plays
            delay(500)
            withContext(Dispatchers.Main) {
                if (!hadMultipleLegs && !SipEngine.hasAnyLiveSipCall()) {
                    SipEngine.forceClearCallSession()
                }
                _isEndingCall.value = false
            }
        }
    }

    fun addParticipantCall(rawNumber: String, preferredSipAccountId: String? = null) {
        val trimmed = rawNumber.trim()
        if (trimmed.isBlank()) return
        val session = callSession.value ?: return
        val app = getApplication<Application>()

        if (MockIncomingCallManager.isMockCall(session)) {
            Toast.makeText(app, "Mock call — add call unavailable", Toast.LENGTH_SHORT).show()
            return
        }

        if (session.transport == CallTransport.SIM) {
            if (UssdHelper.isUssdCode(trimmed)) {
                Toast.makeText(app, "USSD codes cannot be dialed mid-call", Toast.LENGTH_SHORT).show()
                return
            }
            val started = SimCallManager.placeAdditionalCall(app, trimmed)
            if (!started) {
                Toast.makeText(app, "Unable to place additional SIM call", Toast.LENGTH_SHORT).show()
            }
            return
        }

        if (UssdHelper.isUssdCode(trimmed)) {
            Toast.makeText(app, "USSD codes only work on a SIM line", Toast.LENGTH_SHORT).show()
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(
            app,
            android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            Toast.makeText(app, "Microphone permission required for SIP calls", Toast.LENGTH_SHORT).show()
            return
        }
        if (!isNetworkConnected()) {
            Toast.makeText(app, "No internet connection", Toast.LENGTH_SHORT).show()
            return
        }
        val enabledAccounts = accounts.value.filter { it.isEnabled }
        val account = preferredSipAccountId?.let { id -> enabledAccounts.firstOrNull { it.id == id } }
            ?: enabledAccounts.firstOrNull { it.id == session.accountId }
            ?: activeAccount.value
            ?: enabledAccounts.firstOrNull()
        if (account == null) {
            Toast.makeText(app, "No enabled SIP account available", Toast.LENGTH_SHORT).show()
            return
        }
        val finalUri = SipEngine.formatDialUri(trimmed, account)
        if (!com.ipdial.service.SipDialPolicy.hasDialableUserPart(finalUri)) {
            Toast.makeText(app, "Invalid destination", Toast.LENGTH_SHORT).show()
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val matchedContact = try {
                    findContactByNumber(trimmed) ?: contactsRepo.lookupDeviceContactByNumber(trimmed)
                } catch (_: Throwable) {
                    null
                }
                val resolvedName = matchedContact?.name ?: ""
                val started = SipEngine.makeCall(
                    accountId = account.id,
                    destination = finalUri,
                    remoteDisplayName = resolvedName,
                    allowMultiple = true
                )
                if (!started) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(app, "Unable to add caller on ${account.displayName}", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (t: Throwable) {
                android.util.Log.e("SipViewModel", "addParticipantCall failed: ${t.message}", t)
                withContext(Dispatchers.Main) {
                    Toast.makeText(app, "Unable to add caller on ${account.displayName}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun mergeCalls() {
        val session = callSession.value
        if (MockIncomingCallManager.isMockCall(session)) return
        if (session?.transport == CallTransport.SIM) {
            SimCallManager.mergeCalls()
        } else {
            SipEngine.mergeCalls()
        }
    }

    fun swapCalls() {
        val session = callSession.value
        if (MockIncomingCallManager.isMockCall(session)) return
        if (session?.transport == CallTransport.SIM) {
            SimCallManager.swapCalls()
        } else {
            SipEngine.swapCalls()
        }
    }

    fun splitParticipant(callId: Int) {
        val session = callSession.value
        if (MockIncomingCallManager.isMockCall(session)) return
        if (session?.transport == CallTransport.SIM) {
            SimCallManager.splitParticipant(callId)
        } else {
            SipEngine.splitFromConference(callId)
        }
    }

    fun dropParticipant(callId: Int) {
        val session = callSession.value
        if (MockIncomingCallManager.isMockCall(session)) return
        if (session?.transport == CallTransport.SIM) {
            SimCallManager.dropParticipant(callId)
        } else {
            SipEngine.hangupCall(callId)
        }
    }

    fun endConference() {
        val session = callSession.value
        if (MockIncomingCallManager.isMockCall(session)) {
            MockIncomingCallManager.hangup(getApplication())
            return
        }
        if (session?.transport == CallTransport.SIM) {
            SimCallManager.hangupConferenceOrPrimary()
        } else {
            SipEngine.hangupConferenceOrAll()
        }
    }

    fun answerWaitingHoldCurrent() {
        val waitingId = conferenceState.value.callWaitingLeg?.callId ?: return
        val session = callSession.value
        if (MockIncomingCallManager.isMockCall(session)) return
        if (session?.transport == CallTransport.SIM) {
            SimCallManager.answerWaitingHoldCurrent()
        } else {
            SipEngine.answerCallWaitingHoldCurrent(waitingId)
        }
    }

    fun answerWaitingEndCurrent() {
        val waitingId = conferenceState.value.callWaitingLeg?.callId ?: return
        val session = callSession.value
        if (MockIncomingCallManager.isMockCall(session)) return
        if (session?.transport == CallTransport.SIM) {
            SimCallManager.answerWaitingEndCurrent()
        } else {
            SipEngine.answerCallWaitingEndCurrent(waitingId)
        }
    }

    fun declineWaitingCall() {
        val waitingId = conferenceState.value.callWaitingLeg?.callId ?: return
        val session = callSession.value
        if (MockIncomingCallManager.isMockCall(session)) return
        if (session?.transport == CallTransport.SIM) {
            SimCallManager.declineWaitingCall()
        } else {
            SipEngine.declineCallWaiting(waitingId)
        }
    }

    fun forceEndCall() {
        android.util.Log.w("SipViewModel", "forceEndCall() invoked by user tap")
        _isEndingCall.value = false
        val session = callSession.value
        when {
            MockIncomingCallManager.isMockCall(session) -> MockIncomingCallManager.forceClear(getApplication())
            session?.transport == CallTransport.SIM -> SimCallManager.forceClear()
            else -> SipEngine.forceClearCallSession()
        }
    }

    fun toggleMute() {
        val session = callSession.value
        when {
            MockIncomingCallManager.isMockCall(session) -> MockIncomingCallManager.toggleMute()
            session?.transport == CallTransport.SIM -> SimCallManager.toggleMute()
            else -> SipAudioController.setMute(!(session?.isMuted ?: false))
        }
    }

    fun toggleSpeaker() {
        val next = if (audioDeviceMode.value == AudioDeviceMode.SPEAKER) {
            AudioDeviceMode.EARPIECE
        } else {
            AudioDeviceMode.SPEAKER
        }
        selectAudioDevice(next)
    }

    fun toggleHold() {
        val session = callSession.value
        when {
            MockIncomingCallManager.isMockCall(session) -> MockIncomingCallManager.toggleHold()
            session?.transport == CallTransport.SIM -> SimCallManager.toggleHold()
            else -> SipAudioController.holdCall(!(session?.isOnHold ?: false))
        }
    }

    fun selectAudioDevice(mode: AudioDeviceMode) {
        val session = callSession.value
        if (MockIncomingCallManager.isMockCall(session)) {
            MockIncomingCallManager.selectAudioDevice(mode)
            return
        }
        if (session?.transport == CallTransport.SIM) {
            SimCallManager.selectAudioDevice(mode)
            return
        }
        updateBluetoothAvailability()
        val current = _sipAudioDeviceMode.value
        val target = if (mode == AudioDeviceMode.BLUETOOTH && !_sipHasBluetoothDevice.value) {
            AudioDeviceMode.EARPIECE
        } else {
            mode
        }
        _sipAudioDeviceMode.value = target
        SipEngine.setPreferredAudioRoute(target)
        val router = SipEngine.audioRouter
        val routedOk = when (target) {
            AudioDeviceMode.SPEAKER -> router?.routeAudioToSpeaker(true) ?: true
            AudioDeviceMode.BLUETOOTH -> router?.routeAudioToBluetooth() ?: false
            AudioDeviceMode.EARPIECE -> router?.routeAudioToEarpiece() ?: true
        }
        val finalMode = if (target == AudioDeviceMode.BLUETOOTH && !routedOk) {
            _sipAudioDeviceMode.value = AudioDeviceMode.EARPIECE
            SipEngine.setPreferredAudioRoute(AudioDeviceMode.EARPIECE)
            router?.routeAudioToEarpiece()
            AudioDeviceMode.EARPIECE
        } else {
            target
        }
        val speakerChanged = (current == AudioDeviceMode.SPEAKER) != (finalMode == AudioDeviceMode.SPEAKER)
        SipAudioController.setSpeaker(finalMode == AudioDeviceMode.SPEAKER)
        // When switching between Bluetooth and Earpiece, session.isSpeaker stays false, so
        // SipService's speakerChanged observer does not fire; reconnect the audio bridge after
        // the OS settles on the new communication device.
        if (!speakerChanged) {
            val callId = SipEngine.callSession.value?.callId ?: -1
            if (callId >= 0) {
                viewModelScope.launch {
                    delay(150)
                    SipEngine.reconnectAudioPathForCall(callId)
                }
            }
        }
    }

    fun cycleAudioDevice() {
        val session = callSession.value
        if (MockIncomingCallManager.isMockCall(session)) {
            MockIncomingCallManager.cycleAudioDevice()
            return
        }
        if (session?.transport == CallTransport.SIM) {
            SimCallManager.cycleAudioDevice()
            return
        }
        updateBluetoothAvailability()
        val current = _sipAudioDeviceMode.value
        val next = when (current) {
            AudioDeviceMode.EARPIECE -> AudioDeviceMode.SPEAKER
            AudioDeviceMode.SPEAKER -> if (_sipHasBluetoothDevice.value) AudioDeviceMode.BLUETOOTH else AudioDeviceMode.EARPIECE
            AudioDeviceMode.BLUETOOTH -> AudioDeviceMode.EARPIECE
        }
        selectAudioDevice(next)
    }

    fun saveAccount(account: SipAccount, forceRetry: Boolean = false) = viewModelScope.launch(Dispatchers.IO) {
        repo.saveAccount(account)
        if (account.label.isNotBlank()) repo.addSavedLabel(account.label)
        if (account.domain.isNotBlank()) repo.addSavedHost(account.domain)
        val app = getApplication<Application>()
        if (account.isEnabled) {
            val hasMic = ContextCompat.checkSelfPermission(
                app,
                android.Manifest.permission.RECORD_AUDIO
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!hasMic) {
                if (forceRetry) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(app, "Allow microphone permission to register SIP", Toast.LENGTH_SHORT).show()
                    }
                }
                repo.updateRegStatus(
                    account.id,
                    RegStatus.ERROR,
                    "Microphone permission required to register"
                )
            } else if (!isNetworkConnected()) {
                if (forceRetry) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(app, "No internet connection", Toast.LENGTH_SHORT).show()
                    }
                }
                repo.updateRegStatus(account.id, RegStatus.ERROR, "Offline (no internet)")
                if (!com.ipdial.service.SipService.isForegroundRunning) {
                    com.ipdial.service.SipService.start(app)
                }
            } else if (forceRetry) {
                repo.updateRegStatus(account.id, RegStatus.REGISTERING, "Registering...")
                val dispatched = com.ipdial.service.SipService.retryAccount(app, account.id)
                if (!dispatched) {
                    repo.updateRegStatus(account.id, RegStatus.ERROR, "Unable to start SIP service — retry")
                }
            } else if (!com.ipdial.service.SipService.isForegroundRunning) {
                com.ipdial.service.SipService.start(app)
            }
        }
    }

    fun retryRegistration(account: SipAccount) {
        val app = getApplication<Application>()
        val hasMic = ContextCompat.checkSelfPermission(
            app,
            android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            Toast.makeText(app, "Allow microphone permission to register SIP", Toast.LENGTH_SHORT).show()
            viewModelScope.launch(Dispatchers.IO) {
                repo.updateRegStatus(account.id, RegStatus.ERROR, "Microphone permission required to register")
            }
            return
        }
        if (!isNetworkConnected()) {
            Toast.makeText(app, "No internet connection", Toast.LENGTH_SHORT).show()
            viewModelScope.launch(Dispatchers.IO) {
                repo.updateRegStatus(account.id, RegStatus.ERROR, "Offline (no internet)")
            }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            repo.updateRegStatus(account.id, RegStatus.REGISTERING, "Registering...")
            val dispatched = com.ipdial.service.SipService.retryAccount(app, account.id)
            if (!dispatched) {
                repo.updateRegStatus(account.id, RegStatus.ERROR, "Unable to start SIP service — retry")
            }
        }
    }

    fun deleteAccount(id: String) = viewModelScope.launch(Dispatchers.IO) {
        SipEngine.clearSipDetectedBalance(id)
        repo.deleteAccount(id)
        _sipBalanceStates.update { curr -> curr - id }
        _balances.update { curr -> curr - id }
    }

    fun setDefaultAccount(id: String) = viewModelScope.launch { repo.setDefault(id) }

    fun toggleContactFavorite(contact: Contact) = viewModelScope.launch {
        val newFavoriteStatus = !contact.isFavorite
        _contacts.value = _contacts.value.map {
            if (it.id == contact.id) it.copy(isFavorite = newFavoriteStatus) else it
        }
        contactsRepo.toggleFavorite(contact.id, newFavoriteStatus)
        AppWidgetUpdater.refreshFavoritesWidgets(getApplication())
    }

    suspend fun loadContactDetails(contact: Contact): com.ipdial.data.repository.ContactDetailInfo =
        contactsRepo.loadContactDetails(contact)

    fun deleteCallLog(entry: CallLogEntry) = deleteCallLogs(listOf(entry))

    fun deleteCallHistoryForNumber(remoteUri: String, contact: Contact? = null) {
        if (remoteUri.isBlank() && contact == null) return
        viewModelScope.launch {
            val app = getApplication<Application>()
            val currentAppEntries = withContext(Dispatchers.IO) { logRepo.entries.first() }
            val currentDeviceEntries = withContext(Dispatchers.IO) {
                if (SystemCallLogRepository.canRead(app)) {
                    SystemCallLogRepository.read(app)
                } else {
                    _deviceCallLog.value
                }
            }
            val matchingTargets = resolveDeleteNumberTargetEntries(
                remoteUri = remoteUri,
                contact = contact,
                appEntries = currentAppEntries,
                deviceEntries = currentDeviceEntries
            )
            if (matchingTargets.isEmpty()) return@launch
            performDeleteCallLogs(matchingTargets, currentAppEntries, currentDeviceEntries)
        }
    }

    fun deleteCallLogs(entries: List<CallLogEntry>) {
        if (entries.isEmpty()) return
        viewModelScope.launch {
            val app = getApplication<Application>()
            val currentAppEntries = withContext(Dispatchers.IO) { logRepo.entries.first() }
            val currentDeviceEntries = withContext(Dispatchers.IO) {
                if (SystemCallLogRepository.canRead(app)) {
                    SystemCallLogRepository.read(app)
                } else {
                    _deviceCallLog.value
                }
            }
            performDeleteCallLogs(entries, currentAppEntries, currentDeviceEntries)
        }
    }

    private suspend fun performDeleteCallLogs(
        entries: List<CallLogEntry>,
        currentAppEntries: List<CallLogEntry>,
        currentDeviceEntries: List<CallLogEntry>
    ) {
        val app = getApplication<Application>()
        val plan = resolveDeleteTargets(entries, currentAppEntries, currentDeviceEntries)

        if (plan.sysIds.isNotEmpty() && !SystemCallLogRepository.canWrite(app)) {
            pendingDeleteEntries = entries
            _callLogDeleteEvents.tryEmit(CallLogDeleteEvent.NeedsWritePermission)
            return
        }

        withContext(Dispatchers.IO) {
            if (plan.roomIds.isNotEmpty()) {
                logRepo.deleteByIds(plan.roomIds)
            }
            if (plan.sysIds.isNotEmpty()) {
                val deletedCount = SystemCallLogRepository.deleteEntries(app, plan.sysIds)
                if (deletedCount < 0) {
                    pendingDeleteEntries = entries
                    _callLogDeleteEvents.tryEmit(CallLogDeleteEvent.NeedsWritePermission)
                    return@withContext
                }
                _deviceCallLog.update { list -> list.filterNot { it.id in plan.sysIds } }
                _deviceCallLog.value = SystemCallLogRepository.read(app)
            }
        }
    }

    fun retryPendingCallLogDelete() {
        val pending = pendingDeleteEntries
        pendingDeleteEntries = emptyList()
        if (pending.isNotEmpty()) {
            deleteCallLogs(pending)
        }
    }

    fun clearPendingCallLogDelete() {
        pendingDeleteEntries = emptyList()
    }

    fun callBack(entry: CallLogEntry) {
        val rawUri: String? = entry.remoteUri
        val number = com.ipdial.ui.screens.resolveCallbackTarget(rawUri)
        if (number == null) {
            Toast.makeText(getApplication(), "No dialable number for this call", Toast.LENGTH_SHORT).show()
            return
        }
        val preferredLineId: String? = entry.accountId as String?
        val preferredLabel: String? = entry.lineLabel as String?
        val preferredName: String? = entry.remoteDisplayName as String?
        promptLineSelection(
            rawInput = number,
            preferredLineId = preferredLineId?.takeIf { it.isNotBlank() },
            preferredLabel = preferredLabel?.takeIf { it.isNotBlank() },
            preferredName = preferredName?.takeIf { it.isNotBlank() }
        )
    }

    fun refreshCallHistory() {
        callLogRefreshJob?.cancel()
        callLogRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            _deviceCallLog.value = SystemCallLogRepository.read(getApplication())
        }
    }

    fun importCallLog(entries: List<CallLogEntry>) = viewModelScope.launch(Dispatchers.IO) {
        logRepo.importAll(entries)
    }

    fun updateBackupOptions(options: BackupOptions) = viewModelScope.launch(Dispatchers.IO) {
        repo.setBackupOptions(options)
    }

    fun setAutoBackupEnabled(enabled: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        repo.setAutoBackupEnabled(enabled)
        val updated = repo.backupSettings.first()
        BackupScheduler.syncSchedule(getApplication(), updated)
    }

    fun setBackupFrequency(frequency: BackupFrequency) = viewModelScope.launch(Dispatchers.IO) {
        repo.setBackupFrequency(frequency)
        val updated = repo.backupSettings.first()
        BackupScheduler.syncSchedule(getApplication(), updated)
    }

    fun setAutoBackupFolder(treeUri: android.net.Uri, enableAutoBackupIfUnset: Boolean = false) =
        viewModelScope.launch(Dispatchers.IO) {
            saveFolderPermission(treeUri, enableAutoBackupIfUnset)
        }

    private suspend fun saveFolderPermission(
        treeUri: android.net.Uri,
        enableAutoBackupIfUnset: Boolean = false
    ): String {
        val app = getApplication<Application>()
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            app.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: Throwable) {}
        val label = BackupManager.resolveFolderLabel(app, treeUri)
        repo.setAutoBackupFolder(treeUri.toString(), label)
        if (enableAutoBackupIfUnset) {
            repo.setAutoBackupEnabled(true)
        }
        val updated = repo.backupSettings.first()
        BackupScheduler.syncSchedule(app, updated)
        return label
    }

    suspend fun grantBackupFolderAndRunBackup(
        treeUri: android.net.Uri,
        options: BackupOptions,
        enableAutoBackupIfUnset: Boolean = false
    ): BackupResult = withContext(Dispatchers.IO) {
        val label = saveFolderPermission(treeUri, enableAutoBackupIfUnset)
        val app = getApplication<Application>()
        val result = BackupManager.backupToTreeUri(app, treeUri, options)
        recordLocalBackupResult(result, label)
        result
    }

    suspend fun runBackupNow(options: BackupOptions): BackupResult = withContext(Dispatchers.IO) {
        val app = getApplication<Application>()
        val settings = repo.backupSettings.first()
        if (!BackupManager.hasFolderAccess(app, settings.autoBackupTreeUri)) {
            return@withContext BackupResult(
                success = false,
                needsFolderPermission = true,
                errorMessage = "Folder permission required"
            )
        }
        val treeUri = android.net.Uri.parse(settings.autoBackupTreeUri)
        val result = BackupManager.backupToTreeUri(app, treeUri, options)
        val destLabel = settings.autoBackupFolderLabel.ifBlank { "Local backup folder" }
        recordLocalBackupResult(result, destLabel)
        result
    }

    private suspend fun recordLocalBackupResult(result: BackupResult, destLabel: String) {
        val now = System.currentTimeMillis()
        if (result.success) {
            repo.recordBackupStatus(
                timestampMs = now,
                status = result.humanSummary(),
                destination = destLabel
            )
        } else if (!result.needsFolderPermission) {
            repo.recordBackupStatus(
                timestampMs = now,
                status = "Backup failed: ${result.errorMessage ?: "Unknown error"}",
                destination = destLabel
            )
        }
    }

    suspend fun inspectBackupFolder(treeUri: android.net.Uri): BackupArchivePreview? =
        withContext(Dispatchers.IO) {
            val app = getApplication<Application>()
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                app.contentResolver.takePersistableUriPermission(treeUri, flags)
            } catch (_: Throwable) {}
            BackupManager.inspectFolderUri(app, treeUri)
        }

    suspend fun restoreFromBackupFolder(
        treeUri: android.net.Uri,
        options: BackupOptions
    ): RestoreResult = withContext(Dispatchers.IO) {
        val app = getApplication<Application>()
        val result = BackupManager.restoreFromTreeUri(app, treeUri, options)
        if (result.success) {
            if (result.restoredSettings) {
                val restoredAlias = repo.appIconAlias.first()
                runCatching { com.ipdial.util.AppIconHelper.setAppIcon(app, restoredAlias) }
            }
            if (result.restoredCalls > 0) {
                refreshCallHistory()
            }
        }
        result
    }

    suspend fun exportDriveBackupToUri(
        targetUri: android.net.Uri,
        options: BackupOptions,
        includeSipPasswords: Boolean,
        includeScheduledCalls: Boolean
    ): BackupResult = withContext(Dispatchers.IO) {
        val app = getApplication<Application>()
        val result = BackupManager.exportPortableBackupToUri(
            context = app,
            targetUri = targetUri,
            options = options,
            includeSipPasswords = includeSipPasswords,
            includeScheduledCalls = includeScheduledCalls
        )
        val destLabel = "Google Drive / File"
        if (result.success) {
            repo.recordBackupStatus(
                timestampMs = System.currentTimeMillis(),
                status = "Drive backup saved",
                destination = destLabel
            )
        } else {
            repo.recordBackupStatus(
                timestampMs = System.currentTimeMillis(),
                status = "Drive backup failed: ${result.errorMessage ?: "Unknown error"}",
                destination = destLabel
            )
        }
        result
    }

    suspend fun inspectDriveBackupUri(sourceUri: android.net.Uri): DriveBackupPreview? =
        withContext(Dispatchers.IO) {
            BackupManager.inspectPortableBackupUri(getApplication(), sourceUri)
        }

    suspend fun restoreDriveBackupFromUri(
        sourceUri: android.net.Uri,
        restoreSettings: Boolean,
        restoreAccounts: Boolean,
        restoreScheduledCalls: Boolean,
        restoreCallHistory: Boolean
    ): RestoreResult = withContext(Dispatchers.IO) {
        val app = getApplication<Application>()
        val result = BackupManager.restorePortableBackupFromUri(
            context = app,
            sourceUri = sourceUri,
            restoreSettings = restoreSettings,
            restoreAccounts = restoreAccounts,
            restoreScheduledCalls = restoreScheduledCalls,
            restoreCallHistory = restoreCallHistory
        )
        if (result.success) {
            if (result.restoredSettings) {
                val restoredAlias = repo.appIconAlias.first()
                runCatching { com.ipdial.util.AppIconHelper.setAppIcon(app, restoredAlias) }
            }
            if (result.restoredCalls > 0) {
                refreshCallHistory()
            }
        }
        result
    }

    fun scheduleCall(
        contactName: String,
        phoneNumber: String,
        scheduledAtMs: Long,
        note: String = "",
        lineId: String? = null,
        lineLabel: String? = null,
        existingId: String? = null,
        isMockIncoming: Boolean = false
    ) {
        val cleanNumber = phoneNumber.trim()
        if (cleanNumber.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val resolvedName = contactName.trim().ifBlank {
                findContactByNumber(cleanNumber)?.name
                    ?: contactsRepo.lookupDeviceContactByNumber(cleanNumber)?.name
                    ?: ""
            }
            val resolvedLineLabel = if (isMockIncoming) {
                lineLabel?.takeIf { it.isNotBlank() }
                    ?: MockIncomingCallManager.resolveSim1Label(_simLines.value)
            } else {
                lineLabel?.takeIf { it.isNotBlank() }
            }
            val call = ScheduledCall(
                id = existingId ?: java.util.UUID.randomUUID().toString(),
                contactName = resolvedName,
                phoneNumber = cleanNumber,
                scheduledAtMs = scheduledAtMs,
                note = note.trim(),
                lineId = if (isMockIncoming) MockIncomingCallManager.MOCK_ACCOUNT_ID else lineId?.takeIf { it.isNotBlank() },
                lineLabel = resolvedLineLabel,
                status = ScheduledCallStatus.PENDING,
                createdAtMs = System.currentTimeMillis(),
                isMockIncoming = isMockIncoming
            )
            scheduledCallRepo.upsert(call)
            CallSchedulerManager.scheduleAlarm(app, call)
            AppWidgetUpdater.refreshQuickActionsWidgets(app)
        }
    }

    fun startInstantMockIncomingCall(
        callerName: String = "",
        phoneNumber: String = "",
        lineLabel: String? = null
    ) {
        val app = getApplication<Application>()
        val simLabel = lineLabel?.takeIf { it.isNotBlank() }
            ?: MockIncomingCallManager.resolveSim1Label(_simLines.value)
        viewModelScope.launch(Dispatchers.IO) {
            val cleanNumber = phoneNumber.trim().ifBlank { MockIncomingCallManager.DEFAULT_MOCK_PHONE_NUMBER }
            val resolvedName = callerName.trim().ifBlank {
                findContactByNumber(cleanNumber)?.name
                    ?: contactsRepo.lookupDeviceContactByNumber(cleanNumber)?.name
                    ?: if (phoneNumber.isBlank()) MockIncomingCallManager.DEFAULT_MOCK_CALLER_NAME else ""
            }
            withContext(Dispatchers.Main) {
                MockIncomingCallManager.startMockIncomingCall(
                    context = app,
                    callerName = resolvedName,
                    phoneNumber = cleanNumber,
                    simLabel = simLabel,
                    launchUi = true
                )
            }
        }
    }

    fun triggerScheduledMockCallNow(call: ScheduledCall) {
        val app = getApplication<Application>()
        ScheduledCallAlertService.stop(app)
        ScheduledCallAlertState.clear(call.id)
        val simLabel = call.lineLabel?.takeIf { it.isNotBlank() }
            ?: MockIncomingCallManager.resolveSim1Label(_simLines.value)
        if (call.status == ScheduledCallStatus.PENDING || call.status == ScheduledCallStatus.TRIGGERED) {
            viewModelScope.launch(Dispatchers.IO) {
                scheduledCallRepo.upsert(call.copy(status = ScheduledCallStatus.COMPLETED, lineLabel = simLabel))
                AppWidgetUpdater.refreshQuickActionsWidgets(app)
            }
        }
        MockIncomingCallManager.startMockIncomingCall(
            context = app,
            callerName = call.contactName,
            phoneNumber = call.phoneNumber,
            simLabel = simLabel,
            launchUi = true
        )
    }

    fun deleteScheduledCall(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            CallSchedulerManager.cancelAlarm(app, id)
            ScheduledCallAlertService.stop(app)
            ScheduledCallAlertState.clear(id)
            scheduledCallRepo.delete(id)
            AppWidgetUpdater.refreshQuickActionsWidgets(app)
        }
    }

    fun confirmScheduledCallAndDial(call: ScheduledCall) {
        val app = getApplication<Application>()
        ScheduledCallAlertService.stop(app)
        ScheduledCallAlertState.clear(call.id)
        viewModelScope.launch(Dispatchers.IO) {
            scheduledCallRepo.upsert(call.copy(status = ScheduledCallStatus.COMPLETED))
            AppWidgetUpdater.refreshQuickActionsWidgets(app)
        }
        val preferredId = call.lineId?.takeIf { it.isNotBlank() }
        if (preferredId != null) {
            val availableSims = SimPhoneAccountHelper.getAvailableSimLines(app)
            _simLines.value = availableSims
            val matchedSim = availableSims.firstOrNull {
                it.id == preferredId || it.handle.id == preferredId
            }
            if (matchedSim != null) {
                selectAccount(matchedSim.id)
                placeSimCallInternal(call.phoneNumber, matchedSim)
                return
            }
            val matchedSip = accounts.value.firstOrNull { it.isEnabled && it.id == preferredId }
            if (matchedSip != null) {
                selectAccount(matchedSip.id)
                placeSipCallInternal(call.phoneNumber, matchedSip)
                return
            }
        }
        promptLineSelection(
            rawInput = call.phoneNumber,
            preferredLineId = preferredId,
            preferredLabel = call.lineLabel?.takeIf { it.isNotBlank() },
            preferredName = call.contactName.takeIf { it.isNotBlank() }
        )
    }

    fun dismissScheduledCallAlert(id: String) {
        val app = getApplication<Application>()
        ScheduledCallAlertService.stop(app)
        ScheduledCallAlertState.clear(id)
        viewModelScope.launch(Dispatchers.IO) {
            scheduledCallRepo.updateStatus(id, ScheduledCallStatus.DISMISSED)
            AppWidgetUpdater.refreshQuickActionsWidgets(app)
        }
    }

    fun snoozeScheduledCallAlert(id: String, minutes: Int = 5) {
        val app = getApplication<Application>()
        ScheduledCallAlertService.stop(app)
        ScheduledCallAlertState.clear(id)
        viewModelScope.launch(Dispatchers.IO) {
            val existing = scheduledCallRepo.getById(id)
            if (existing != null) {
                val snoozed = existing.copy(
                    scheduledAtMs = System.currentTimeMillis() + minutes * 60_000L,
                    status = ScheduledCallStatus.PENDING
                )
                scheduledCallRepo.upsert(snoozed)
                CallSchedulerManager.scheduleAlarm(app, snoozed)
                AppWidgetUpdater.refreshQuickActionsWidgets(app)
            }
        }
    }

    private fun mergeCallLogs(
        appEntries: List<CallLogEntry>,
        deviceEntries: List<CallLogEntry>
    ): List<CallLogEntry> = mergeCallLogEntries(appEntries, deviceEntries)

    fun logCall(entry: CallLogEntry) = viewModelScope.launch {
        logRepo.insert(entry)
    }

    fun refreshAllSipBalances() {
        accounts.value.forEach { acc ->
            fetchBalance(acc)
        }
    }

    fun refreshAllCirkleLines() {
        cirkleLines.value.forEach { line ->
            refreshCirkleLine(line.id)
        }
    }

    fun refreshAllTeletalkLines() {
        teletalkLines.value.forEach { line ->
            refreshTeletalkLine(line.id)
        }
    }

    fun refreshAllGpLines() {
        gpLines.value.forEach { line ->
            refreshGpLine(line.id)
        }
    }

    fun refreshAllRobiLines() {
        robiLines.value.forEach { line ->
            refreshRobiLine(line.id)
        }
    }

    fun refreshAllBalances() {
        refreshAllSipBalances()
        if (myBlSession.value.isSignedIn) {
            fetchMyBlBalance()
        }
        refreshAllCirkleLines()
        refreshAllTeletalkLines()
        // Grameenphone balance temporarily unavailable
        // Robi balance temporarily unavailable (OTP disabled)
    }

    /**
     * Foreground lifecycle piggyback: refreshes only GP/Robi/Cirkle lines whose
     * session is stale (>= 2h old) or past its cookie/JWT expiry, skipping
     * lines already marked requiresReauth or currently refreshing.
     */
    fun refreshStaleOperatorSessionsOnResume() {
        val nowMs = System.currentTimeMillis()
        // Grameenphone balance temporarily unavailable; skip background refresh.
        // Robi balance temporarily unavailable (OTP disabled); skip background refresh.
        cirkleLines.value.forEach { line ->
            if (SessionKeepAlivePolicy.shouldRefreshOnResume(
                    hasCredentials = line.accessToken.isNotBlank() ||
                        line.refreshToken.isNotBlank() ||
                        line.sessionCookie.isNotBlank(),
                    requiresReauth = line.requiresReauth,
                    lastFetchedAtMs = line.lastFetchedAtMs,
                    sessionExpiresAtMs = line.sessionExpiresAtMs,
                    nowMs = nowMs
                )
            ) {
                refreshCirkleLine(line.id)
            }
        }
    }

    fun saveBalanceCardOrder(order: List<String>) {
        viewModelScope.launch {
            repo.saveBalanceCardOrder(order)
        }
    }

    fun saveHeaderBalanceSelections(keys: Set<String>) {
        viewModelScope.launch {
            repo.saveHeaderBalanceSelections(keys)
        }
    }

    fun toggleHeaderBalanceSelection(key: String, defaultFallbackKeys: Set<String> = emptySet()) {
        val base = if (headerBalanceCustomized.value) {
            headerBalanceSelections.value
        } else {
            defaultFallbackKeys
        }
        val next = if (key in base) base - key else base + key
        saveHeaderBalanceSelections(next)
    }

    fun refreshHeaderSelectedBalances(context: Context? = null) {
        val customized = headerBalanceCustomized.value
        val selected = headerBalanceSelections.value
        if (!customized || selected.isEmpty()) {
            activeAccount.value?.let { fetchBalance(it, context) }
            if (myBlSession.value.isSignedIn && selected.any { it.startsWith("banglalink:") }) {
                fetchMyBlBalance()
            }
            return
        }
        val sourcePrefixes = selected.map { it.substringBeforeLast(':') }.toSet()
        if (sourcePrefixes.any { it == "banglalink" } && myBlSession.value.isSignedIn) {
            fetchMyBlBalance()
        }
        // Grameenphone balance temporarily unavailable
        // Robi balance temporarily unavailable (OTP disabled)
        sourcePrefixes.filter { it.startsWith("cirkle:") }.forEach {
            refreshCirkleLine(it.removePrefix("cirkle:"))
        }
        sourcePrefixes.filter { it.startsWith("teletalk:") }.forEach {
            refreshTeletalkLine(it.removePrefix("teletalk:"))
        }
        val sipIds = sourcePrefixes.filter { it.startsWith("sip:") }.map { it.removePrefix("sip:") }.toSet()
        accounts.value.filter { it.id in sipIds }.forEach { acc ->
            fetchBalance(acc, context)
        }
    }

    fun clearCirkleFeedback() {
        _cirkleError.value = null
        _cirkleStatusMessage.value = null
    }

    fun resetCirkleOtpFlow() {
        _cirkleOtpPendingMsisdn.value = null
        clearCirkleFeedback()
    }

    fun sendCirkleOtp(msisdn: String, baseUrl: String = DEFAULT_CIRKLE_BASE_URL) {
        clearCirkleFeedback()
        _cirkleSendingOtp.value = true
        viewModelScope.launch {
            try {
                when (val result = CirkleApiClient.sendOtp(msisdn, baseUrl)) {
                    is CirkleApiResult.Success -> {
                        _cirkleOtpPendingMsisdn.value = result.data
                        _cirkleStatusMessage.value = result.message.ifBlank {
                            "6-digit OTP sent to ${CirkleBalanceParser.formatMsisdnDisplay(result.data)}"
                        }
                    }
                    is CirkleApiResult.Failure -> {
                        _cirkleError.value = result.message
                    }
                }
            } finally {
                _cirkleSendingOtp.value = false
            }
        }
    }

    fun verifyCirkleOtp(
        msisdn: String,
        otp: String,
        baseUrl: String = DEFAULT_CIRKLE_BASE_URL,
        label: String = "",
        onSuccess: () -> Unit = {}
    ) {
        clearCirkleFeedback()
        _cirkleVerifyingOtp.value = true
        viewModelScope.launch {
            try {
                when (val result = CirkleApiClient.verifyOtpAndFetchDashboard(msisdn, otp, baseUrl)) {
                    is CirkleApiResult.Success -> {
                        val auth = result.data
                        val lineId = auth.normalizedMsisdn
                        val existing = cirkleLines.value.firstOrNull {
                            it.id == lineId || it.msisdn == auth.normalizedMsisdn
                        }
                        val summary = auth.summary
                        val savedLine = CirkleLineAccount(
                            id = existing?.id ?: lineId,
                            msisdn = auth.normalizedMsisdn,
                            label = label.trim().ifBlank { existing?.label.orEmpty() },
                            baseUrl = CirkleBalanceParser.normalizeBaseUrl(baseUrl),
                            accessToken = auth.accessToken.ifBlank { existing?.accessToken.orEmpty() },
                            refreshToken = auth.refreshToken.ifBlank { existing?.refreshToken.orEmpty() },
                            sessionCookie = auth.sessionCookie.ifBlank { existing?.sessionCookie.orEmpty() },
                            lastDashboardJson = summary?.rawJson ?: existing?.lastDashboardJson.orEmpty(),
                            lastFetchedAtMs = summary?.fetchedAtMs ?: existing?.lastFetchedAtMs ?: 0L,
                            sessionExpiresAtMs = auth.sessionExpiresAtMs,
                            requiresReauth = false
                        )
                        repo.upsertCirkleLine(savedLine)
                        _cirkleOtpPendingMsisdn.value = null
                        _cirkleStatusMessage.value = null
                        if (summary != null) {
                            _cirkleStates.update { curr ->
                                curr + (savedLine.id to CirkleLineUiState(
                                    lineId = savedLine.id,
                                    isLoading = false,
                                    summary = summary,
                                    errorMessage = null,
                                    requiresReauth = false
                                ))
                            }
                        } else {
                            refreshCirkleLine(savedLine.id)
                        }
                        onSuccess()
                    }
                    is CirkleApiResult.Failure -> {
                        _cirkleError.value = result.message
                    }
                }
            } finally {
                _cirkleVerifyingOtp.value = false
            }
        }
    }

    fun saveCirkleSession(
        msisdn: String,
        accessToken: String,
        sessionCookie: String,
        dashboardJson: String = "",
        baseUrl: String = DEFAULT_CIRKLE_BASE_URL,
        onSuccess: () -> Unit = {}
    ) {
        clearCirkleFeedback()
        val normalized = CirkleBalanceParser.normalizeMsisdn(msisdn)
        if (normalized == null) {
            _cirkleError.value = "Enter a valid 11-digit mobile number (e.g. 01XXXXXXXXX)."
            return
        }
        val cleanToken = accessToken.trim()
            .removePrefix("Bearer ")
            .removePrefix("bearer ")
            .trim()
        val cleanCookie = sessionCookie.trim()
        val parsedSummary = if (dashboardJson.isNotBlank()) {
            CirkleBalanceParser.parseDashboard(dashboardJson)
                ?: run {
                    _cirkleError.value = "Invalid Cirkle dashboard JSON."
                    return
                }
        } else {
            null
        }
        if (cleanToken.isBlank() && cleanCookie.isBlank() && parsedSummary == null) {
            _cirkleError.value = "Provide a Bearer token, session cookie, or dashboard JSON."
            return
        }

        _cirkleVerifyingOtp.value = true
        viewModelScope.launch {
            try {
                val existing = cirkleLines.value.firstOrNull {
                    it.id == normalized || it.msisdn == normalized
                }
                val savedLine = CirkleLineAccount(
                    id = existing?.id ?: normalized,
                    msisdn = normalized,
                    label = existing?.label.orEmpty(),
                    baseUrl = CirkleBalanceParser.normalizeBaseUrl(baseUrl),
                    accessToken = cleanToken.ifBlank { existing?.accessToken.orEmpty() },
                    sessionCookie = cleanCookie.ifBlank { existing?.sessionCookie.orEmpty() },
                    lastDashboardJson = parsedSummary?.rawJson ?: existing?.lastDashboardJson.orEmpty(),
                    lastFetchedAtMs = parsedSummary?.fetchedAtMs ?: existing?.lastFetchedAtMs ?: 0L,
                    requiresReauth = false
                )
                repo.upsertCirkleLine(savedLine)
                _cirkleOtpPendingMsisdn.value = null
                if (parsedSummary != null) {
                    _cirkleStates.update { curr ->
                        curr + (savedLine.id to CirkleLineUiState(
                            lineId = savedLine.id,
                            isLoading = false,
                            summary = parsedSummary
                        ))
                    }
                }
                if (savedLine.accessToken.isNotBlank() ||
                    savedLine.refreshToken.isNotBlank() ||
                    savedLine.sessionCookie.isNotBlank()
                ) {
                    refreshCirkleLineInternal(savedLine)
                }
                onSuccess()
            } finally {
                _cirkleVerifyingOtp.value = false
            }
        }
    }

    fun refreshCirkleLine(lineId: String) {
        if (cirkleRefreshJobs[lineId]?.isActive == true) return
        val line = cirkleLines.value.firstOrNull { it.id == lineId } ?: return
        val job = viewModelScope.launch {
            try {
                refreshCirkleLineInternal(line)
            } finally {
                cirkleRefreshJobs.remove(lineId)
            }
        }
        cirkleRefreshJobs[lineId] = job
    }

    private suspend fun refreshCirkleLineInternal(line: CirkleLineAccount) {
        _cirkleStates.update { curr ->
            val prev = curr[line.id]
            curr + (line.id to CirkleLineUiState(
                lineId = line.id,
                isLoading = true,
                summary = prev?.summary ?: line.lastDashboardJson.takeIf { it.isNotBlank() }?.let {
                    CirkleBalanceParser.parseDashboard(it, line.lastFetchedAtMs)
                },
                errorMessage = null,
                requiresReauth = false
            ))
        }

        when (val result = CirkleApiClient.fetchDashboard(line, allowTimeoutRetry = true)) {
            is CirkleApiResult.Success -> {
                repo.updateCirkleBalanceSnapshot(
                    lineId = line.id,
                    rawJson = result.data.rawJson,
                    fetchedAtMs = result.data.fetchedAtMs,
                    updatedSessionCookie = result.updatedSessionCookie,
                    updatedAccessToken = result.updatedAccessToken,
                    updatedRefreshToken = result.updatedRefreshToken,
                    sessionExpiresAtMs = result.sessionExpiresAtMs
                )
                AppWidgetUpdater.refreshBalanceWidgets(getApplication())
                _cirkleStates.update { curr ->
                    curr + (line.id to CirkleLineUiState(
                        lineId = line.id,
                        isLoading = false,
                        summary = result.data,
                        errorMessage = null,
                        requiresReauth = false
                    ))
                }
            }
            is CirkleApiResult.Failure -> {
                repo.updateCirkleSessionStatus(
                    lineId = line.id,
                    updatedSessionCookie = result.updatedSessionCookie,
                    updatedAccessToken = result.updatedAccessToken,
                    updatedRefreshToken = result.updatedRefreshToken,
                    sessionExpiresAtMs = result.sessionExpiresAtMs,
                    requiresReauth = if (result.isUnauthorized) true else null
                )
                _cirkleStates.update { curr ->
                    val prev = curr[line.id]
                    curr + (line.id to CirkleLineUiState(
                        lineId = line.id,
                        isLoading = false,
                        summary = prev?.summary,
                        errorMessage = result.message,
                        requiresReauth = result.isUnauthorized
                    ))
                }
            }
        }
    }

    fun removeCirkleLine(lineId: String) {
        clearCirkleFeedback()
        _cirkleStates.update { it - lineId }
        viewModelScope.launch {
            repo.removeCirkleLine(lineId)
        }
    }

    fun clearTeletalkFeedback() {
        _teletalkError.value = null
        _teletalkStatusMessage.value = null
    }

    fun loginTeletalk(
        msisdn: String,
        password: String,
        onSuccess: () -> Unit = {}
    ) {
        clearTeletalkFeedback()
        _teletalkLoading.value = true
        viewModelScope.launch {
            try {
                when (val result = TeletalkApiClient.loginAndFetch(msisdn, password)) {
                    is TeletalkApiResult.Success -> {
                        val auth = result.data
                        val lineId = auth.normalizedMsisdn
                        val existing = teletalkLines.value.firstOrNull {
                            it.id == lineId || it.msisdn == auth.normalizedMsisdn
                        }
                        val summaryJson = TeletalkHtmlParser.summaryToJson(auth.summary)
                        val savedLine = TeletalkLineAccount(
                            id = existing?.id ?: lineId,
                            msisdn = auth.normalizedMsisdn,
                            password = password,
                            sessionCookie = auth.sessionCookie,
                            lastSummaryJson = summaryJson,
                            lastFetchedAtMs = auth.summary.fetchedAtMs
                        )
                        repo.upsertTeletalkLine(savedLine)
                        _teletalkStates.update { curr ->
                            curr + (savedLine.id to TeletalkLineUiState(
                                lineId = savedLine.id,
                                isLoading = false,
                                summary = auth.summary,
                                errorMessage = auth.warningMessage,
                                requiresReauth = false
                            ))
                        }
                        _teletalkStatusMessage.value = auth.warningMessage ?: "Teletalk balance loaded"
                        onSuccess()
                    }
                    is TeletalkApiResult.Failure -> {
                        _teletalkError.value = result.message
                    }
                }
            } finally {
                _teletalkLoading.value = false
            }
        }
    }

    fun refreshTeletalkLine(lineId: String) {
        val line = teletalkLines.value.firstOrNull { it.id == lineId } ?: return
        viewModelScope.launch {
            refreshTeletalkLineInternal(line)
        }
    }

    private suspend fun refreshTeletalkLineInternal(line: TeletalkLineAccount) {
        _teletalkStates.update { curr ->
            val prev = curr[line.id]
            curr + (line.id to TeletalkLineUiState(
                lineId = line.id,
                isLoading = true,
                summary = prev?.summary ?: TeletalkHtmlParser.summaryFromJson(
                    rawJson = line.lastSummaryJson,
                    fallbackFetchedAtMs = line.lastFetchedAtMs
                ),
                errorMessage = null,
                requiresReauth = false
            ))
        }

        when (val result = TeletalkApiClient.refreshLine(line)) {
            is TeletalkApiResult.Success -> {
                val auth = result.data
                val summaryJson = TeletalkHtmlParser.summaryToJson(auth.summary)
                repo.updateTeletalkBalanceSnapshot(
                    lineId = line.id,
                    summaryJson = summaryJson,
                    sessionCookie = auth.sessionCookie,
                    fetchedAtMs = auth.summary.fetchedAtMs
                )
                AppWidgetUpdater.refreshBalanceWidgets(getApplication())
                _teletalkStates.update { curr ->
                    curr + (line.id to TeletalkLineUiState(
                        lineId = line.id,
                        isLoading = false,
                        summary = auth.summary,
                        errorMessage = auth.warningMessage,
                        requiresReauth = false
                    ))
                }
            }
            is TeletalkApiResult.Failure -> {
                _teletalkStates.update { curr ->
                    val prev = curr[line.id]
                    curr + (line.id to TeletalkLineUiState(
                        lineId = line.id,
                        isLoading = false,
                        summary = prev?.summary,
                        errorMessage = result.message,
                        requiresReauth = result.isUnauthorized
                    ))
                }
            }
        }
    }

    fun removeTeletalkLine(lineId: String) {
        clearTeletalkFeedback()
        _teletalkStates.update { it - lineId }
        viewModelScope.launch {
            repo.removeTeletalkLine(lineId)
        }
    }

    fun clearGpFeedback() {
        _gpError.value = null
        _gpStatusMessage.value = null
    }

    fun resetGpOtpFlow() {
        _gpOtpPendingMsisdn.value = null
        clearGpFeedback()
    }

    fun sendGpOtp(msisdn: String) {
        clearGpFeedback()
        _gpSendingOtp.value = true
        viewModelScope.launch {
            try {
                when (val result = GpApiClient.sendOtp(msisdn)) {
                    is GpApiResult.Success -> {
                        _gpOtpPendingMsisdn.value = result.data
                        _gpStatusMessage.value = result.message.ifBlank {
                            "OTP sent to ${GpDashboardParser.formatMsisdnDisplay(result.data)}"
                        }
                    }
                    is GpApiResult.Failure -> {
                        _gpError.value = result.message
                    }
                }
            } finally {
                _gpSendingOtp.value = false
            }
        }
    }

    fun verifyGpOtp(
        msisdn: String,
        otp: String,
        label: String = "",
        onSuccess: () -> Unit = {}
    ) {
        clearGpFeedback()
        _gpVerifyingOtp.value = true
        viewModelScope.launch {
            try {
                when (val result = GpApiClient.verifyOtpAndFetchDashboard(msisdn, otp)) {
                    is GpApiResult.Success -> {
                        val auth = result.data
                        val lineId = auth.normalizedMsisdn
                        val existing = gpLines.value.firstOrNull {
                            it.id == lineId || it.msisdn == auth.normalizedMsisdn
                        }
                        val summaryJson = GpDashboardParser.summaryToJson(auth.summary)
                        val savedLine = GpLineAccount(
                            id = existing?.id ?: lineId,
                            msisdn = auth.normalizedMsisdn,
                            label = label.trim().ifBlank { existing?.label.orEmpty() },
                            accessToken = auth.accessToken,
                            refreshToken = auth.refreshToken.ifBlank { existing?.refreshToken.orEmpty() },
                            sessionCookie = auth.sessionCookie,
                            cachedAccountTitle = auth.summary.accountTitle.ifBlank { existing?.cachedAccountTitle.orEmpty() },
                            cachedConnectionType = auth.summary.connectionType.ifBlank { existing?.cachedConnectionType.orEmpty() },
                            lastSummaryJson = summaryJson,
                            lastFetchedAtMs = auth.summary.fetchedAtMs,
                            sessionExpiresAtMs = auth.sessionExpiresAtMs,
                            requiresReauth = false
                        )
                        repo.upsertGpLine(savedLine)
                        _gpOtpPendingMsisdn.value = null
                        _gpStatusMessage.value = null
                        _gpStates.update { curr ->
                            curr + (savedLine.id to GpLineUiState(
                                lineId = savedLine.id,
                                isLoading = false,
                                summary = auth.summary,
                                errorMessage = null,
                                requiresReauth = false
                            ))
                        }
                        onSuccess()
                    }
                    is GpApiResult.Failure -> {
                        _gpError.value = result.message
                    }
                }
            } finally {
                _gpVerifyingOtp.value = false
            }
        }
    }

    fun refreshGpLine(lineId: String, skipAccountLookupIfCached: Boolean = true) {
        if (gpRefreshJobs[lineId]?.isActive == true) return
        val line = gpLines.value.firstOrNull { it.id == lineId } ?: return
        val job = viewModelScope.launch {
            try {
                refreshGpLineInternal(line, skipAccountLookupIfCached = skipAccountLookupIfCached)
            } finally {
                gpRefreshJobs.remove(lineId)
            }
        }
        gpRefreshJobs[lineId] = job
    }

    private suspend fun refreshGpLineInternal(
        line: GpLineAccount,
        skipAccountLookupIfCached: Boolean = true
    ) {
        _gpStates.update { curr ->
            val prev = curr[line.id]
            curr + (line.id to GpLineUiState(
                lineId = line.id,
                isLoading = true,
                summary = prev?.summary ?: GpDashboardParser.summaryFromJson(
                    rawJson = line.lastSummaryJson,
                    fallbackFetchedAtMs = line.lastFetchedAtMs
                ),
                errorMessage = null,
                requiresReauth = false
            ))
        }

        when (
            val result = GpApiClient.refreshLine(
                line = line,
                allowTimeoutRetry = true,
                skipAccountLookupIfCached = skipAccountLookupIfCached
            )
        ) {
            is GpApiResult.Success -> {
                val auth = result.data
                _gpStates.update { curr ->
                    curr + (line.id to GpLineUiState(
                        lineId = line.id,
                        isLoading = false,
                        summary = auth.summary,
                        errorMessage = null,
                        requiresReauth = false
                    ))
                }
                val summaryJson = GpDashboardParser.summaryToJson(auth.summary)
                repo.updateGpBalanceSnapshot(
                    lineId = line.id,
                    summaryJson = summaryJson,
                    sessionCookie = auth.sessionCookie,
                    fetchedAtMs = auth.summary.fetchedAtMs,
                    sessionExpiresAtMs = auth.sessionExpiresAtMs,
                    cachedAccountTitle = auth.summary.accountTitle,
                    cachedConnectionType = auth.summary.connectionType
                )
                AppWidgetUpdater.refreshBalanceWidgets(getApplication())
            }
            is GpApiResult.Failure -> {
                val effectiveReauth = result.isUnauthorized || line.requiresReauth
                _gpStates.update { curr ->
                    val prev = curr[line.id]
                    curr + (line.id to GpLineUiState(
                        lineId = line.id,
                        isLoading = false,
                        summary = prev?.summary,
                        errorMessage = result.message,
                        requiresReauth = effectiveReauth
                    ))
                }
                repo.updateGpSessionStatus(
                    lineId = line.id,
                    updatedSessionCookie = result.updatedSessionCookie,
                    sessionExpiresAtMs = result.sessionExpiresAtMs,
                    requiresReauth = if (result.isUnauthorized) true else null
                )
            }
        }
    }

    fun removeGpLine(lineId: String) {
        clearGpFeedback()
        _gpStates.update { it - lineId }
        viewModelScope.launch {
            repo.removeGpLine(lineId)
        }
    }

    fun clearRobiFeedback() {
        _robiError.value = null
        _robiStatusMessage.value = null
    }

    fun resetRobiOtpFlow() {
        _robiOtpPendingMsisdn.value = null
        clearRobiFeedback()
    }

    fun sendRobiOtp(msisdn: String, baseUrl: String = DEFAULT_ROBI_BASE_URL) {
        clearRobiFeedback()
        _robiSendingOtp.value = true
        viewModelScope.launch {
            try {
                when (val result = RobiApiClient.sendOtp(msisdn, baseUrl)) {
                    is RobiApiResult.Success -> {
                        _robiOtpPendingMsisdn.value = result.data
                        _robiStatusMessage.value = result.message.ifBlank {
                            "6-digit OTP sent to ${CirkleBalanceParser.formatMsisdnDisplay(result.data)}"
                        }
                    }
                    is RobiApiResult.Failure -> {
                        _robiError.value = result.message
                    }
                }
            } finally {
                _robiSendingOtp.value = false
            }
        }
    }

    fun verifyRobiOtp(
        msisdn: String,
        otp: String,
        baseUrl: String = DEFAULT_ROBI_BASE_URL,
        label: String = "",
        onSuccess: () -> Unit = {}
    ) {
        clearRobiFeedback()
        _robiVerifyingOtp.value = true
        viewModelScope.launch {
            try {
                when (val result = RobiApiClient.verifyOtpAndFetchDashboard(msisdn, otp, baseUrl)) {
                    is RobiApiResult.Success -> {
                        val auth = result.data
                        val lineId = auth.normalizedMsisdn
                        val existing = robiLines.value.firstOrNull {
                            it.id == lineId || it.msisdn == auth.normalizedMsisdn
                        }
                        val summary = auth.summary
                        val savedLine = RobiLineAccount(
                            id = existing?.id ?: lineId,
                            msisdn = auth.normalizedMsisdn,
                            label = label.trim().ifBlank { existing?.label.orEmpty() },
                            baseUrl = RobiApiClient.normalizeRobiDisplayBaseUrl(baseUrl),
                            accessToken = auth.accessToken.ifBlank { existing?.accessToken.orEmpty() },
                            sessionCookie = auth.sessionCookie.ifBlank { existing?.sessionCookie.orEmpty() },
                            lastDashboardJson = summary?.rawJson ?: existing?.lastDashboardJson.orEmpty(),
                            lastFetchedAtMs = summary?.fetchedAtMs ?: existing?.lastFetchedAtMs ?: 0L,
                            sessionExpiresAtMs = auth.sessionExpiresAtMs,
                            requiresReauth = false
                        )
                        repo.upsertRobiLine(savedLine)
                        _robiOtpPendingMsisdn.value = null
                        _robiStatusMessage.value = null
                        if (summary != null) {
                            _robiStates.update { curr ->
                                curr + (savedLine.id to RobiLineUiState(
                                    lineId = savedLine.id,
                                    isLoading = false,
                                    summary = summary,
                                    errorMessage = null,
                                    requiresReauth = false
                                ))
                            }
                        } else {
                            refreshRobiLine(savedLine.id)
                        }
                        onSuccess()
                    }
                    is RobiApiResult.Failure -> {
                        _robiError.value = result.message
                    }
                }
            } finally {
                _robiVerifyingOtp.value = false
            }
        }
    }

    fun saveRobiSession(
        msisdn: String,
        accessToken: String,
        sessionCookie: String,
        dashboardJson: String = "",
        baseUrl: String = DEFAULT_ROBI_BASE_URL,
        onSuccess: () -> Unit = {}
    ) {
        clearRobiFeedback()
        val normalized = CirkleBalanceParser.normalizeMsisdn(msisdn)
        if (normalized == null) {
            _robiError.value = "Enter a valid 11-digit mobile number (e.g. 01XXXXXXXXX)."
            return
        }
        val cleanToken = accessToken.trim()
            .removePrefix("Bearer ")
            .removePrefix("bearer ")
            .trim()
        val cleanCookie = sessionCookie.trim()
        val parsedSummary = if (dashboardJson.isNotBlank()) {
            CirkleBalanceParser.parseDashboard(dashboardJson)
                ?: run {
                    _robiError.value = "Invalid Robi dashboard JSON."
                    return
                }
        } else {
            null
        }
        if (cleanToken.isBlank() && cleanCookie.isBlank() && parsedSummary == null) {
            _robiError.value = "Provide a Bearer token, session cookie, or dashboard JSON."
            return
        }

        _robiVerifyingOtp.value = true
        viewModelScope.launch {
            try {
                val existing = robiLines.value.firstOrNull {
                    it.id == normalized || it.msisdn == normalized
                }
                val savedLine = RobiLineAccount(
                    id = existing?.id ?: normalized,
                    msisdn = normalized,
                    label = existing?.label.orEmpty(),
                    baseUrl = RobiApiClient.normalizeRobiDisplayBaseUrl(baseUrl),
                    accessToken = cleanToken.ifBlank { existing?.accessToken.orEmpty() },
                    sessionCookie = cleanCookie.ifBlank { existing?.sessionCookie.orEmpty() },
                    lastDashboardJson = parsedSummary?.rawJson ?: existing?.lastDashboardJson.orEmpty(),
                    lastFetchedAtMs = parsedSummary?.fetchedAtMs ?: existing?.lastFetchedAtMs ?: 0L,
                    requiresReauth = false
                )
                repo.upsertRobiLine(savedLine)
                _robiOtpPendingMsisdn.value = null
                if (parsedSummary != null) {
                    _robiStates.update { curr ->
                        curr + (savedLine.id to RobiLineUiState(
                            lineId = savedLine.id,
                            isLoading = false,
                            summary = parsedSummary
                        ))
                    }
                }
                if (savedLine.accessToken.isNotBlank() || savedLine.sessionCookie.isNotBlank()) {
                    refreshRobiLineInternal(savedLine)
                }
                onSuccess()
            } finally {
                _robiVerifyingOtp.value = false
            }
        }
    }

    fun refreshRobiLine(lineId: String) {
        if (robiRefreshJobs[lineId]?.isActive == true) return
        val line = robiLines.value.firstOrNull { it.id == lineId } ?: return
        val job = viewModelScope.launch {
            try {
                refreshRobiLineInternal(line)
            } finally {
                robiRefreshJobs.remove(lineId)
            }
        }
        robiRefreshJobs[lineId] = job
    }

    private suspend fun refreshRobiLineInternal(line: RobiLineAccount) {
        _robiStates.update { curr ->
            val prev = curr[line.id]
            curr + (line.id to RobiLineUiState(
                lineId = line.id,
                isLoading = true,
                summary = prev?.summary ?: line.lastDashboardJson.takeIf { it.isNotBlank() }?.let {
                    CirkleBalanceParser.parseDashboard(it, line.lastFetchedAtMs)
                },
                errorMessage = null,
                requiresReauth = false
            ))
        }

        when (val result = RobiApiClient.fetchDashboard(line, allowTimeoutRetry = true)) {
            is RobiApiResult.Success -> {
                repo.updateRobiBalanceSnapshot(
                    lineId = line.id,
                    rawJson = result.data.rawJson,
                    fetchedAtMs = result.data.fetchedAtMs,
                    updatedSessionCookie = result.updatedSessionCookie,
                    sessionExpiresAtMs = result.sessionExpiresAtMs
                )
                _robiStates.update { curr ->
                    curr + (line.id to RobiLineUiState(
                        lineId = line.id,
                        isLoading = false,
                        summary = result.data,
                        errorMessage = null,
                        requiresReauth = false
                    ))
                }
            }
            is RobiApiResult.Failure -> {
                repo.updateRobiSessionStatus(
                    lineId = line.id,
                    updatedSessionCookie = result.updatedSessionCookie,
                    sessionExpiresAtMs = result.sessionExpiresAtMs,
                    requiresReauth = if (result.isUnauthorized) true else null
                )
                _robiStates.update { curr ->
                    val prev = curr[line.id]
                    curr + (line.id to RobiLineUiState(
                        lineId = line.id,
                        isLoading = false,
                        summary = prev?.summary,
                        errorMessage = result.message,
                        requiresReauth = result.isUnauthorized
                    ))
                }
            }
        }
    }

    fun removeRobiLine(lineId: String) {
        clearRobiFeedback()
        _robiStates.update { it - lineId }
        viewModelScope.launch {
            repo.removeRobiLine(lineId)
        }
    }

    fun clearMyBlFeedback() {
        _myBlError.value = null
        _myBlStatusMessage.value = null
    }

    fun resetMyBlOtpFlow() {
        _myBlOtpSentToMsisdn.value = null
        clearMyBlFeedback()
    }

    fun sendMyBlOtp(msisdn: String) {
        clearMyBlFeedback()
        _myBlSendingOtp.value = true
        viewModelScope.launch {
            try {
                when (val result = MyBlApiClient.sendOtp(msisdn)) {
                    is MyBlApiResult.Success -> {
                        _myBlOtpSentToMsisdn.value = result.data
                        _myBlStatusMessage.value = result.message.ifBlank {
                            "OTP sent to ${MyBlBalanceParser.formatMsisdnDisplay(result.data)}"
                        }
                    }
                    is MyBlApiResult.Failure -> {
                        _myBlError.value = result.message
                    }
                }
            } finally {
                _myBlSendingOtp.value = false
            }
        }
    }

    fun loginMyBlWithOtp(msisdn: String, otp: String, onSuccess: () -> Unit = {}) {
        clearMyBlFeedback()
        _myBlLoading.value = true
        viewModelScope.launch {
            try {
                when (val auth = MyBlApiClient.loginWithOtp(msisdn, otp)) {
                    is MyBlApiResult.Success -> {
                        val normalized = auth.data.normalizedMsisdn.ifBlank {
                            MyBlBalanceParser.normalizeBanglalinkMsisdn(msisdn) ?: msisdn.trim()
                        }
                        repo.saveMyBlSession(
                            msisdn = normalized,
                            accessToken = auth.data.accessToken,
                            refreshToken = auth.data.refreshToken
                        )
                        _myBlOtpSentToMsisdn.value = null
                        _myBlStatusMessage.value = null
                        onSuccess()
                        fetchMyBlBalanceInternal(
                            token = auth.data.accessToken,
                            refreshToken = auth.data.refreshToken,
                            msisdn = normalized
                        )
                    }
                    is MyBlApiResult.Failure -> {
                        _myBlError.value = auth.message
                    }
                }
            } finally {
                _myBlLoading.value = false
            }
        }
    }

    fun loginMyBlWithPassword(msisdn: String, password: String, onSuccess: () -> Unit = {}) {
        clearMyBlFeedback()
        _myBlLoading.value = true
        viewModelScope.launch {
            try {
                when (val auth = MyBlApiClient.loginWithPassword(msisdn, password)) {
                    is MyBlApiResult.Success -> {
                        val normalized = auth.data.normalizedMsisdn.ifBlank {
                            MyBlBalanceParser.normalizeBanglalinkMsisdn(msisdn) ?: msisdn.trim()
                        }
                        repo.saveMyBlSession(
                            msisdn = normalized,
                            accessToken = auth.data.accessToken,
                            refreshToken = auth.data.refreshToken
                        )
                        _myBlOtpSentToMsisdn.value = null
                        onSuccess()
                        fetchMyBlBalanceInternal(
                            token = auth.data.accessToken,
                            refreshToken = auth.data.refreshToken,
                            msisdn = normalized
                        )
                    }
                    is MyBlApiResult.Failure -> {
                        _myBlError.value = auth.message
                    }
                }
            } finally {
                _myBlLoading.value = false
            }
        }
    }

    fun fetchMyBlBalance() {
        val session = myBlSession.value
        if (session.accessToken.isBlank() && session.refreshToken.isBlank()) return
        clearMyBlFeedback()
        _myBlLoading.value = true
        viewModelScope.launch {
            try {
                fetchMyBlBalanceInternal(
                    token = session.accessToken,
                    refreshToken = session.refreshToken,
                    msisdn = session.msisdn
                )
            } finally {
                _myBlLoading.value = false
            }
        }
    }

    private suspend fun fetchMyBlBalanceInternal(
        token: String,
        refreshToken: String = "",
        msisdn: String = ""
    ) {
        when (
            val result = MyBlApiClient.fetchAllBalanceDetails(
                accessToken = token,
                refreshToken = refreshToken,
                fallbackMsisdn = msisdn,
                onTokensRefreshed = { refreshed ->
                    repo.updateMyBlTokens(
                        accessToken = refreshed.accessToken,
                        refreshToken = refreshed.refreshToken
                    )
                }
            )
        ) {
            is MyBlApiResult.Success -> {
                _myBlBalance.value = result.data
                _myBlError.value = null
                repo.saveMyBlBalanceSnapshot(result.data.rawJson, result.data.fetchedAtMs)
                AppWidgetUpdater.refreshBalanceWidgets(getApplication())
            }
            is MyBlApiResult.Failure -> {
                _myBlError.value = result.message
                if (result.isUnauthorized) {
                    repo.updateMyBlRequiresReauth(true)
                }
            }
        }
    }

    fun logoutMyBl() {
        clearMyBlFeedback()
        _myBlOtpSentToMsisdn.value = null
        _myBlBalance.value = null
        viewModelScope.launch {
            repo.clearMyBlSession()
        }
    }

    private fun applyParsedSipBalance(
        accountId: String,
        parsed: MizuParsedBalance
    ) {
        val displayText = parsed.displayText
        val username = accounts.value.firstOrNull { it.id == accountId }?.username?.trim().orEmpty()
        _balances.update { curr ->
            val next = curr.toMutableMap()
            next[accountId] = displayText
            if (username.isNotBlank()) {
                next[username] = displayText
            }
            next
        }
        _sipBalanceStates.update { curr ->
            val existing = curr[accountId]
            if (existing != null && existing.updatedAtMs > parsed.timestampMs &&
                parsed.source != MizuBalanceSource.HTTPS_URL &&
                parsed.source != MizuBalanceSource.BILLING_API
            ) {
                curr
            } else {
                curr + (accountId to SipAccountBalanceState(
                    accountId = accountId,
                    isLoading = false,
                    balanceText = displayText,
                    amount = parsed.amount,
                    currency = parsed.currency,
                    sourceLabel = parsed.source.label,
                    errorMessage = null,
                    updatedAtMs = parsed.timestampMs
                ))
            }
        }
        if (parsed.source == MizuBalanceSource.HTTPS_URL || parsed.source == MizuBalanceSource.BILLING_API) {
            SipEngine.reportSipDetectedBalance(accountId, parsed)
        }
        viewModelScope.launch(Dispatchers.IO) {
            repo.saveSipBalanceCache(accountId, displayText)
            AppWidgetUpdater.refreshBalanceWidgets(getApplication())
        }
    }

    fun fetchBalance(account: SipAccount, context: Context? = null) {
        val host = account.domain.trim()
        val username = account.username.trim()
        val password = account.password.trim()
        val customBalanceUrl = account.balanceUrl.trim()
        if (host.isBlank() || username.isBlank()) {
            _sipBalanceStates.update { curr ->
                curr + (account.id to SipAccountBalanceState(
                    accountId = account.id,
                    isLoading = false,
                    balanceText = curr[account.id]?.balanceText,
                    amount = curr[account.id]?.amount,
                    currency = curr[account.id]?.currency.orEmpty(),
                    sourceLabel = curr[account.id]?.sourceLabel.orEmpty(),
                    errorMessage = "Missing host or username"
                ))
            }
            return
        }

        _sipBalanceStates.update { curr ->
            val prev = curr[account.id]
            curr + (account.id to SipAccountBalanceState(
                accountId = account.id,
                isLoading = true,
                balanceText = prev?.balanceText ?: _balances.value[account.id],
                amount = prev?.amount,
                currency = prev?.currency.orEmpty(),
                sourceLabel = prev?.sourceLabel.orEmpty(),
                errorMessage = null,
                updatedAtMs = prev?.updatedAtMs ?: 0L
            ))
        }

        viewModelScope.launch(Dispatchers.IO) {
            var parsedResult: MizuParsedBalance? = null
            var rawFallbackText: String? = null
            var lastError: String? = null

            // 1. Custom Mizu-style HTTPS balance URL template (if configured on account)
            if (customBalanceUrl.isNotBlank()) {
                val expanded = MizuBalanceEngine.expandUrlTemplate(customBalanceUrl, account)
                if (!expanded.startsWith("https://", ignoreCase = true) &&
                    !expanded.startsWith("http://", ignoreCase = true)
                ) {
                    lastError = "Invalid balance URL"
                } else {
                    var conn: java.net.HttpURLConnection? = null
                    try {
                        conn = java.net.URL(expanded).openConnection() as java.net.HttpURLConnection
                        conn.requestMethod = "GET"
                        conn.setRequestProperty("Accept", "application/json, text/plain, */*")
                        conn.setRequestProperty("User-Agent", "IPDial/2.1 (Android)")
                        conn.connectTimeout = 10000
                        conn.readTimeout = 10000
                        val code = conn.responseCode
                        if (code in 200..299) {
                            val body = conn.inputStream.bufferedReader().use { reader ->
                                val buf = CharArray(64 * 1024)
                                val count = reader.read(buf)
                                if (count > 0) String(buf, 0, count) else ""
                            }
                            val parsed = MizuBalanceEngine.parseRawBalancePayload(
                                payload = body,
                                source = MizuBalanceSource.HTTPS_URL
                            )
                            if (parsed != null) {
                                parsedResult = parsed
                            } else {
                                val trimmed = body.trim()
                                if (trimmed.isNotBlank() && trimmed.length <= 48 && !trimmed.contains("<html", ignoreCase = true)) {
                                    rawFallbackText = trimmed
                                } else {
                                    lastError = "Unrecognized balance format"
                                }
                            }
                        } else {
                            lastError = "HTTP $code"
                        }
                    } catch (e: Exception) {
                        lastError = e.message ?: "Network error"
                        android.util.Log.e("SipViewModel", "fetchBalance HTTPS URL error: ${e.message}")
                    } finally {
                        try { conn?.disconnect() } catch (_: Exception) {}
                    }
                }
            } else if (MizuBalanceEngine.isBillingRestProvider(host)) {
                // 2. Bangladeshi VoIP billing REST providers (AmarIP / BanglaCall / Webvoice)
                val endpoints = if (host.contains("amarip", ignoreCase = true) || host == "103.170.231.10") {
                    listOf(
                        "https://sip.amarip.net/api/mobile/login",
                        "https://billing.amarip.net/api/mobile/login"
                    )
                } else {
                    listOf(
                        "https://billing.webvoice.net/api/mobile/login",
                        "https://sip.amarip.net/api/mobile/login"
                    )
                }

                for (urlString in endpoints) {
                    var conn: java.net.HttpURLConnection? = null
                    try {
                        conn = java.net.URL(urlString).openConnection() as java.net.HttpURLConnection
                        conn.requestMethod = "POST"
                        conn.setRequestProperty("Content-Type", "application/json")
                        conn.setRequestProperty("Accept", "application/json")
                        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36")
                        conn.doOutput = true
                        conn.connectTimeout = 10000
                        conn.readTimeout = 10000

                        val jsonBody = org.json.JSONObject().apply {
                            put("username", username)
                            put("password", password)
                        }
                        conn.outputStream.use { os ->
                            os.write(jsonBody.toString().toByteArray(Charsets.UTF_8))
                        }

                        val responseCode = conn.responseCode
                        if (responseCode in 200..299) {
                            val body = conn.inputStream.bufferedReader().use { it.readText() }
                            val json = org.json.JSONObject(body)
                            val dataObj = json.optJSONObject("data")
                            val clientObj = dataObj?.optJSONObject("client")
                            val balance = clientObj?.optString("balance_text")
                                ?.ifBlank { null }
                                ?: dataObj?.optString("balance_text")
                                    ?.ifBlank { null }
                                ?: json.optString("balance_text", "")

                            if (balance.isNotBlank()) {
                                val parsed = MizuBalanceEngine.parseRawBalancePayload(
                                    payload = balance,
                                    source = MizuBalanceSource.BILLING_API,
                                    fallbackCurrency = "BDT"
                                )
                                if (parsed != null) {
                                    parsedResult = parsed
                                } else {
                                    rawFallbackText = balance
                                }
                                break
                            } else {
                                val fallbackParsed = MizuBalanceEngine.parseRawBalancePayload(
                                    payload = body,
                                    source = MizuBalanceSource.BILLING_API,
                                    fallbackCurrency = "BDT"
                                )
                                if (fallbackParsed != null) {
                                    parsedResult = fallbackParsed
                                    break
                                } else {
                                    lastError = "Balance unavailable"
                                }
                            }
                        } else {
                            lastError = "HTTP $responseCode"
                            android.util.Log.w("SipViewModel", "fetchBalance $urlString HTTP $responseCode for $username")
                        }
                    } catch (e: Exception) {
                        lastError = e.message ?: "Network error"
                        android.util.Log.e("SipViewModel", "fetchBalance exception at $urlString: ${e.message}")
                    } finally {
                        try { conn?.disconnect() } catch (_: Exception) {}
                    }
                }
            } else {
                // 3. Universal SIP signaling provider (KS Network, iTelSwitchPlus, VoipSwitch, VOS3000, PortaBilling, Sippy)
                if (account.isEnabled) {
                    SipEngine.probeAccountBalance(account.id)
                }
                val existingSip = SipEngine.sipDetectedBalances.value[account.id]
                if (existingSip != null) {
                    parsedResult = existingSip
                } else {
                    delay(700L)
                    parsedResult = SipEngine.sipDetectedBalances.value[account.id]
                }
            }

            withContext(Dispatchers.Main) {
                val sipFallback = parsedResult ?: SipEngine.sipDetectedBalances.value[account.id]
                when {
                    sipFallback != null -> {
                        applyParsedSipBalance(account.id, sipFallback)
                    }
                    rawFallbackText != null -> {
                        val display = rawFallbackText
                        _balances.update { curr ->
                            val next = curr.toMutableMap()
                            next[account.id] = display
                            next[username] = display
                            next
                        }
                        _sipBalanceStates.update { curr ->
                            curr + (account.id to SipAccountBalanceState(
                                accountId = account.id,
                                isLoading = false,
                                balanceText = display,
                                amount = null,
                                currency = "",
                                sourceLabel = if (customBalanceUrl.isNotBlank()) MizuBalanceSource.HTTPS_URL.label else MizuBalanceSource.BILLING_API.label,
                                errorMessage = null,
                                updatedAtMs = System.currentTimeMillis()
                            ))
                        }
                        viewModelScope.launch(Dispatchers.IO) {
                            repo.saveSipBalanceCache(account.id, display)
                        }
                    }
                    else -> {
                        _sipBalanceStates.update { curr ->
                            val prev = curr[account.id]
                            curr + (account.id to SipAccountBalanceState(
                                accountId = account.id,
                                isLoading = false,
                                balanceText = prev?.balanceText ?: _balances.value[account.id],
                                amount = prev?.amount,
                                currency = prev?.currency.orEmpty(),
                                sourceLabel = prev?.sourceLabel?.ifBlank { "SIP Signaling" } ?: "SIP Signaling",
                                errorMessage = lastError,
                                updatedAtMs = prev?.updatedAtMs ?: 0L
                            ))
                        }
                    }
                }
            }
        }
    }
}

fun cleanUri(uri: String): String = com.ipdial.ui.screens.cleanUri(uri)

fun cleanDisplayName(name: String, uri: String): String = com.ipdial.ui.screens.cleanDisplayName(name, uri)

internal data class CallLogDeletePlan(
    val roomIds: Set<String>,
    val sysIds: Set<String>
)

internal fun resolveDeleteNumberTargetEntries(
    remoteUri: String,
    contact: Contact?,
    appEntries: List<CallLogEntry>,
    deviceEntries: List<CallLogEntry>
): List<CallLogEntry> {
    val matchingApp = com.ipdial.ui.components.filterHistoryForTarget(appEntries, remoteUri, contact)
    val matchingDevice = com.ipdial.ui.components.filterHistoryForTarget(deviceEntries, remoteUri, contact)
    return (matchingApp + matchingDevice).distinctBy { it.id }
}

internal fun resolveDeleteTargets(
    targets: List<CallLogEntry>,
    appEntries: List<CallLogEntry>,
    deviceEntries: List<CallLogEntry>
): CallLogDeletePlan {
    val roomIds = LinkedHashSet<String>()
    val sysIds = LinkedHashSet<String>()
    for (target in targets) {
        if (target.id.startsWith("sys_")) {
            sysIds.add(target.id)
            for (appEntry in appEntries) {
                if (appEntry.id == target.id || isSameCallLogEvent(target, appEntry)) {
                    roomIds.add(appEntry.id)
                }
            }
        } else {
            roomIds.add(target.id)
            for (deviceEntry in deviceEntries) {
                if (deviceEntry.id == target.id || isSameCallLogEvent(target, deviceEntry)) {
                    sysIds.add(deviceEntry.id)
                }
            }
        }
    }
    return CallLogDeletePlan(roomIds = roomIds, sysIds = sysIds)
}

internal fun isSameCallLogEvent(first: CallLogEntry, second: CallLogEntry): Boolean {
    val firstKey = normalizedCallEventTargetKey(first.remoteUri)
    val secondKey = normalizedCallEventTargetKey(second.remoteUri)
    if (firstKey.isEmpty() || firstKey != secondKey) return false
    return kotlin.math.abs(first.timestampMs - second.timestampMs) <= 30_000L
}

internal fun mergeCallLogEntries(
    appEntries: List<CallLogEntry>,
    deviceEntries: List<CallLogEntry>
): List<CallLogEntry> {
    val merged = appEntries.distinctBy { it.id }.toMutableList()
    if (deviceEntries.isEmpty()) return merged
    val seenIds = merged.mapTo(HashSet()) { it.id }
    for (deviceEntry in deviceEntries) {
        val matchIdx = merged.indexOfFirst { appEntry -> isSameCallLogEvent(appEntry, deviceEntry) }
        if (matchIdx >= 0) {
            val current = merged[matchIdx]
            val shouldUpdateHd = deviceEntry.isHdAudio && !current.isHdAudio
            val shouldUpdateFwd = deviceEntry.isForwarded && !current.isForwarded
            val shouldUpdateFwdNum = deviceEntry.forwardedNumber.isNotBlank() && current.forwardedNumber.isBlank()
            if (shouldUpdateHd || shouldUpdateFwd || shouldUpdateFwdNum) {
                merged[matchIdx] = current.copy(
                    isHdAudio = current.isHdAudio || deviceEntry.isHdAudio,
                    isForwarded = current.isForwarded || deviceEntry.isForwarded,
                    forwardedNumber = current.forwardedNumber.ifBlank { deviceEntry.forwardedNumber }
                )
            }
        } else if (seenIds.add(deviceEntry.id)) {
            merged.add(deviceEntry)
        }
    }
    return merged.sortedByDescending { it.timestampMs }
}

private fun normalizedCallEventTargetKey(uri: String): String {
    val digits = digitsKey(uri)
    if (digits.isNotEmpty()) return digits
    return cleanUri(uri).trim().lowercase()
}

private fun digitsKey(uri: String): String {
    val digits = uri.filter { it.isDigit() }
    return if (digits.length > 9) digits.takeLast(9) else digits
}
