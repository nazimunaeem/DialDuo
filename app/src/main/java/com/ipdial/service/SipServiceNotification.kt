package com.ipdial.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import com.ipdial.MainActivity
import com.ipdial.R
import com.ipdial.data.cirkle.CirkleBalanceParser
import com.ipdial.data.cirkle.CirkleLineAccount
import com.ipdial.data.cirkle.CirkleLineUiState
import com.ipdial.data.gp.GpDashboardParser
import com.ipdial.data.gp.GpLineAccount
import com.ipdial.data.gp.GpLineUiState
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.model.HeaderBalanceMetric
import com.ipdial.data.model.HeaderBalanceResolver
import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.SipAccount
import com.ipdial.data.mybl.MyBlBalanceParser
import com.ipdial.data.mybl.MyBlSession
import com.ipdial.data.mybl.SipAccountBalanceState
import com.ipdial.data.robi.RobiLineAccount
import com.ipdial.data.robi.RobiLineUiState
import com.ipdial.data.sip.MizuParsedBalance
import com.ipdial.data.teletalk.TeletalkHtmlParser
import com.ipdial.data.teletalk.TeletalkLineAccount
import com.ipdial.data.teletalk.TeletalkLineUiState

const val NOTIF_CHANNEL_SIP = "sip_service_v1"
// Bump the channel ID so devices that created the previous non-vibrating
// channel receive the updated call-alert behavior (channel settings are immutable).
const val NOTIF_CHANNEL_CALL = "incoming_call_v6"
const val NOTIF_CHANNEL_CALL_SILENT = "incoming_call_silent_v1"
const val NOTIF_CHANNEL_ONGOING_CALL = "ongoing_call_panel_v1"
const val NOTIF_CHANNEL_MISSED = "missed_calls_v1"
const val NOTIF_CHANNEL_SMS = "sms_messages_v1"
const val NOTIF_ID_SERVICE = 1001
const val NOTIF_ID_INCOMING = 1002
const val NOTIF_ID_MISSED = 1003
private const val LEGACY_NOTIF_ID_SIM_MINIMIZED_BANNER = 1004
const val NOTIF_ID_ONGOING_CALL = 1005
private const val NOTIF_ID_OFFLINE_MISSED_BASE = 20000

const val EXTRA_MISSED_CALLER_NUMBER = "extra_missed_caller_number"
const val EXTRA_FROM_MISSED_CALL_NOTIF = "extra_from_missed_call_notif"
private const val EXTRA_IS_MISSED_CALL_NOTIF = "extra_is_missed_call_notif"

const val ACTION_ANSWER = "com.ipdial.ANSWER"
const val ACTION_DECLINE = "com.ipdial.DECLINE"
const val ACTION_HANGUP = "com.ipdial.HANGUP"
const val ACTION_START = "com.ipdial.START"
const val ACTION_STOP = "com.ipdial.STOP"
const val ACTION_TEST_CALL = "com.ipdial.TEST_CALL"
const val ACTION_SET_AUDIO_DEVICE = "com.ipdial.SET_AUDIO_DEVICE"
const val ACTION_SILENCE_RINGER = "com.ipdial.SILENCE_RINGER"
const val ACTION_CHECK_REGISTRATION = "com.ipdial.CHECK_REGISTRATION"
const val ACTION_RETRY_ACCOUNT = "com.ipdial.RETRY_ACCOUNT"
const val ACTION_KEEPALIVE_TICK = "com.ipdial.KEEPALIVE_TICK"

@Volatile var activeCallStartTime: Long = 0L

@Volatile private var channelsInitialized: Boolean = false

fun createNotificationChannels(context: Context, force: Boolean = false) {
    if (channelsInitialized && !force) return
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    nm.createNotificationChannel(
        NotificationChannel(NOTIF_CHANNEL_SIP, "SIP Service", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Background SIP registration"
            setShowBadge(false)
        }
    )

    try { nm.deleteNotificationChannel("incoming_call_v5") } catch (_: Throwable) {}
    nm.createNotificationChannel(
        NotificationChannel(NOTIF_CHANNEL_CALL, "Incoming Calls", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Incoming VoIP call alerts"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
            setSound(null, null)
            enableVibration(false)
        }
    )

    nm.createNotificationChannel(
        NotificationChannel(NOTIF_CHANNEL_CALL_SILENT, "Incoming Calls (Silent)", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Silent incoming call alerts when Do Not Disturb is active"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
            setSound(null, null)
            enableVibration(false)
        }
    )

    try { nm.deleteNotificationChannel("ongoing_call_v2") } catch (_: Throwable) {}
    try { nm.deleteNotificationChannel("ongoing_call_banner_v1") } catch (_: Throwable) {}
    try { nm.deleteNotificationChannel("ongoing_call_banner_v2") } catch (_: Throwable) {}

    nm.createNotificationChannel(
        NotificationChannel(NOTIF_CHANNEL_ONGOING_CALL, "Ongoing Calls", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Persistent ongoing voice call controls in notification panel"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
    )

    nm.createNotificationChannel(
        NotificationChannel(NOTIF_CHANNEL_MISSED, "Missed Calls", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Missed VoIP call alerts"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
        }
    )

    nm.createNotificationChannel(
        NotificationChannel(NOTIF_CHANNEL_SMS, "Messages (SMS)", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Incoming SMS messages and one-tap OTP copy alerts"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
            enableVibration(true)
        }
    )

    try { nm.deleteNotificationChannel("connectivity_status_v1") } catch (_: Throwable) {}
    channelsInitialized = true
}

data class ServiceNotificationBalanceSummary(
    val collapsedText: String,
    val expandedLines: List<String>,
    val unbalancedSipLines: List<String> = emptyList()
)

data class ServiceNotificationRegistrationSummary(
    val collapsedText: String,
    val headerBadge: String,
    val expandedLines: List<String>
)

private val sipCodeInStatusRegex = Regex("""\b([3-6]\d{2})\b""")

internal fun formatServiceNotificationSipStatus(
    account: SipAccount,
    isConnected: Boolean = true
): String {
    if (!account.isEnabled) return "Disabled"
    val raw = account.regStatusText.trim()
    val lower = raw.lowercase()
    return when (account.regStatus) {
        RegStatus.REGISTERED -> "Online"
        RegStatus.REGISTERING -> "Registering…"
        RegStatus.UNREGISTERED -> if (!isConnected) "Offline" else "Waiting…"
        RegStatus.ERROR -> {
            val code = sipCodeInStatusRegex.find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()
            when {
                !isConnected || lower.contains("offline") || lower.contains("no internet") -> "Offline"
                code == 503 -> "Server busy (503)"
                code == 486 || code == 600 || code == 603 || lower.contains("busy") ->
                    if (code != null) "Server busy ($code)" else "Server busy"
                code == 500 || code == 502 || code == 504 -> "Unavailable ($code)"
                code == 408 || lower.contains("timed out") || lower.contains("timeout") || lower.contains("not responding") ->
                    "Unavailable (timeout)"
                lower.contains("unavailable") -> "Server unavailable"
                code == 401 || code == 403 || code == 407 ||
                    lower.contains("unauthorized") || lower.contains("forbidden") || lower.contains("auth") ->
                    if (code != null) "Auth failed ($code)" else "Auth failed"
                lower.contains("dns") || lower.contains("resolve") -> "DNS error"
                lower.contains("refused") -> "Connection refused"
                lower.contains("unreachable") -> "Unreachable"
                lower.contains("retrying") -> "Retrying…"
                code != null && code >= 300 -> "Error ($code)"
                raw.isNotBlank() -> raw.take(28)
                else -> "Unavailable"
            }
        }
    }
}

internal fun formatServiceNotificationSipStatusEmoji(
    account: SipAccount,
    isConnected: Boolean = true
): String {
    if (!account.isEnabled || !isConnected) return "🔴"
    return when (account.regStatus) {
        RegStatus.REGISTERED -> "🟢"
        RegStatus.REGISTERING -> "🟠"
        RegStatus.UNREGISTERED, RegStatus.ERROR -> "🔴"
    }
}

fun buildServiceNotificationRegistrationSummary(
    accounts: List<SipAccount>,
    isConnected: Boolean = true
): ServiceNotificationRegistrationSummary {
    if (accounts.isEmpty()) {
        return ServiceNotificationRegistrationSummary(
            collapsedText = "No SIP accounts",
            headerBadge = "",
            expandedLines = emptyList()
        )
    }
    val enabled = accounts.filter { it.isEnabled }
    if (enabled.isEmpty()) {
        return ServiceNotificationRegistrationSummary(
            collapsedText = "SIP disabled",
            headerBadge = "",
            expandedLines = emptyList()
        )
    }

    val fullNames = enabled.map { acc ->
        acc.label.trim().ifBlank {
            when {
                acc.username.isNotBlank() && acc.domain.isNotBlank() -> "${acc.username}@${acc.domain}"
                acc.domain.isNotBlank() -> acc.domain
                else -> acc.username.ifBlank { "SIP" }
            }
        }
    }
    val nameCounts = fullNames.groupingBy { it }.eachCount()

    val entries = enabled.mapIndexed { index, acc ->
        val baseName = fullNames[index]
        val fullLabel = if ((nameCounts[baseName] ?: 0) > 1 && acc.username.isNotBlank()) {
            "$baseName (${acc.username})"
        } else {
            baseName
        }
        val shortName = if ((nameCounts[baseName] ?: 0) > 1 && acc.username.isNotBlank()) {
            acc.username.take(10).trim()
        } else {
            baseName.take(12).trim()
        }
        val statusLabel = formatServiceNotificationSipStatus(acc, isConnected)
        Triple(acc, fullLabel, shortName to statusLabel)
    }

    val total = entries.size
    val expandedLines = if (total > 1) {
        entries.map { (acc, fullLabel, pair) ->
            val indicator = formatServiceNotificationSipStatusEmoji(acc, isConnected)
            "$indicator $fullLabel — ${pair.second}"
        }
    } else {
        emptyList()
    }

    val onlineCount = entries.count { isConnected && it.first.regStatus == RegStatus.REGISTERED }
    val registeringCount = entries.count { isConnected && it.first.regStatus == RegStatus.REGISTERING }
    val downCount = total - onlineCount - registeringCount
    val allOffline = !isConnected || entries.all { it.third.second == "Offline" }
    val allRegistering = isConnected && registeringCount == total

    val collapsedText = when {
        total == 1 -> {
            val (acc, fullLabel, pair) = entries.first()
            val status = pair.second
            val indicator = formatServiceNotificationSipStatusEmoji(acc, isConnected)
            when {
                !isConnected || status == "Offline" -> "🔴 Offline"
                acc.regStatus == RegStatus.REGISTERED -> "$indicator $fullLabel"
                acc.regStatus == RegStatus.REGISTERING -> "$indicator $fullLabel · Registering"
                else -> "$indicator $fullLabel · $status"
            }
        }
        allOffline -> "🔴 Offline"
        total <= 3 -> entries.joinToString("  ") { (acc, _, pair) ->
            "${formatServiceNotificationSipStatusEmoji(acc, isConnected)} ${pair.first}"
        }
        onlineCount == total -> "🟢 $onlineCount/$total online"
        allRegistering -> "🟠 Registering ($total)"
        else -> buildList {
            if (onlineCount > 0) add("🟢 $onlineCount/$total")
            if (registeringCount > 0) add("🟠 $registeringCount")
            if (downCount > 0) add("🔴 $downCount")
        }.joinToString(" · ")
    }

    val headerBadge = when {
        allOffline -> "🔴 Offline"
        onlineCount == total -> "🟢 $onlineCount/$total"
        allRegistering -> "🟠 Registering"
        else -> "🟢 $onlineCount/$total"
    }

    return ServiceNotificationRegistrationSummary(
        collapsedText = collapsedText,
        headerBadge = headerBadge,
        expandedLines = expandedLines
    )
}

fun buildServiceNotificationBalanceSummary(
    accounts: List<SipAccount>,
    detectedSipBalances: Map<String, MizuParsedBalance>,
    cachedSipBalances: Map<String, String>,
    myBlSession: MyBlSession,
    gpLines: List<GpLineAccount>,
    robiLines: List<RobiLineAccount>,
    cirkleLines: List<CirkleLineAccount>,
    teletalkLines: List<TeletalkLineAccount>,
    selectedKeys: Set<String> = emptySet(),
    isCustomized: Boolean = false,
    isConnected: Boolean = true
): ServiceNotificationBalanceSummary? {
    val sipStates = detectedSipBalances.mapValues { (accountId, parsed) ->
        SipAccountBalanceState(
            accountId = accountId,
            isLoading = false,
            balanceText = parsed.displayText,
            amount = parsed.amount,
            currency = parsed.currency,
            sourceLabel = parsed.source.label,
            updatedAtMs = parsed.timestampMs
        )
    }

    val myBlBalance = if (myBlSession.isSignedIn && myBlSession.lastBalanceJson.isNotBlank()) {
        MyBlBalanceParser.parseBalanceDetails(
            jsonBody = myBlSession.lastBalanceJson,
            fetchedAtMs = myBlSession.lastFetchedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
    } else null

    val gpStates = gpLines.mapNotNull { line ->
        val summary = line.lastSummaryJson.takeIf { it.isNotBlank() }?.let {
            GpDashboardParser.summaryFromJson(it, line.lastFetchedAtMs)
        } ?: return@mapNotNull null
        line.id to GpLineUiState(lineId = line.id, summary = summary)
    }.toMap()

    val robiStates = robiLines.mapNotNull { line ->
        val summary = line.lastDashboardJson.takeIf { it.isNotBlank() }?.let {
            CirkleBalanceParser.parseDashboard(
                jsonBody = it,
                fetchedAtMs = line.lastFetchedAtMs.takeIf { ts -> ts > 0L } ?: System.currentTimeMillis()
            )
        } ?: return@mapNotNull null
        line.id to RobiLineUiState(lineId = line.id, summary = summary)
    }.toMap()

    val cirkleStates = cirkleLines.mapNotNull { line ->
        val summary = line.lastDashboardJson.takeIf { it.isNotBlank() }?.let {
            CirkleBalanceParser.parseDashboard(
                jsonBody = it,
                fetchedAtMs = line.lastFetchedAtMs.takeIf { ts -> ts > 0L } ?: System.currentTimeMillis()
            )
        } ?: return@mapNotNull null
        line.id to CirkleLineUiState(lineId = line.id, summary = summary)
    }.toMap()

    val teletalkStates = teletalkLines.mapNotNull { line ->
        val summary = line.lastSummaryJson.takeIf { it.isNotBlank() }?.let {
            TeletalkHtmlParser.summaryFromJson(it, line.lastFetchedAtMs)
        } ?: return@mapNotNull null
        line.id to TeletalkLineUiState(lineId = line.id, summary = summary)
    }.toMap()

    val groups = HeaderBalanceResolver.buildSourceGroups(
        accounts = accounts,
        balances = cachedSipBalances,
        sipBalanceStates = sipStates,
        myBlSession = myBlSession,
        myBlBalance = myBlBalance,
        gpLines = gpLines,
        gpStates = gpStates,
        robiLines = robiLines,
        robiStates = robiStates,
        cirkleLines = cirkleLines,
        cirkleStates = cirkleStates,
        teletalkLines = teletalkLines,
        teletalkStates = teletalkStates
    )

    val sipEmojiByAccountId = accounts.associate { acc ->
        acc.id to formatServiceNotificationSipStatusEmoji(acc, isConnected)
    }

    val sipAccountIdsWithBalance = mutableSetOf<String>()
    val duplicateTitles = groups.groupingBy { it.title }.eachCount()
    val expandedLines = groups.mapNotNull { group ->
        val validItems = group.items.filter { it.fullValue.isNotBlank() && it.fullValue != "—" }
        if (validItems.isEmpty()) return@mapNotNull null
        if (!group.isSim && group.sourceId.startsWith("sip:")) {
            val accountId = group.sourceId.removePrefix("sip:")
            sipAccountIdsWithBalance.add(accountId)
            val mainItem = validItems.firstOrNull { it.metric == HeaderBalanceMetric.MAIN } ?: validItems.first()
            val emoji = sipEmojiByAccountId[accountId]
            val amount = mainItem.compactValue
            return@mapNotNull listOfNotNull(emoji, group.shortTag, amount).joinToString(" ")
        }
        val metrics = validItems.joinToString(" • ") { item ->
            if (item.metric == HeaderBalanceMetric.MAIN) item.fullValue
            else "${item.metric.label}: ${item.fullValue}"
        }
        val label = if ((duplicateTitles[group.title] ?: 0) > 1 && group.subtitle.isNotBlank()) {
            "${group.title} (${group.subtitle})"
        } else {
            group.title
        }
        "$label: $metrics"
    }

    if (expandedLines.isEmpty()) return null

    val unbalancedSipLines = accounts
        .filter { it.isEnabled && it.id !in sipAccountIdsWithBalance }
        .map { acc ->
            val shortTag = acc.displayName.filter { it.isLetterOrDigit() }.take(3).uppercase().ifBlank { "SIP" }
            val emoji = formatServiceNotificationSipStatusEmoji(acc, isConnected)
            "$emoji $shortTag"
        }

    val customizedItems = if (isCustomized && selectedKeys.isNotEmpty()) {
        HeaderBalanceResolver.resolveSelectedItems(
            groups = groups,
            selectedKeys = selectedKeys,
            isCustomized = true,
            activeSipAccountId = null
        ).filter { it.compactValue.isNotBlank() && it.compactValue != "—" }
    } else emptyList()

    val collapsedItems = if (customizedItems.isNotEmpty()) {
        customizedItems
    } else {
        groups.mapNotNull { group ->
            group.items.firstOrNull {
                it.metric == HeaderBalanceMetric.MAIN && it.compactValue.isNotBlank() && it.compactValue != "—"
            } ?: group.items.firstOrNull { it.compactValue.isNotBlank() && it.compactValue != "—" }
        }
    }

    val collapsedText = collapsedItems.joinToString(" • ") { item ->
        if (!item.isSim && item.sourceId.startsWith("sip:")) {
            val emoji = sipEmojiByAccountId[item.sourceId.removePrefix("sip:")]
            listOfNotNull(emoji, item.shortTag, item.compactValue).joinToString(" ")
        } else if (item.metric == HeaderBalanceMetric.MAIN) {
            "${item.shortTag}: ${item.compactValue}"
        } else {
            "${item.shortTag} ${item.metric.label}: ${item.compactValue}"
        }
    }

    if (collapsedText.isBlank()) return null
    return ServiceNotificationBalanceSummary(
        collapsedText = collapsedText,
        expandedLines = expandedLines,
        unbalancedSipLines = unbalancedSipLines
    )
}

fun buildServiceNotification(
    context: Context,
    balanceSummary: ServiceNotificationBalanceSummary? = null,
    registrationSummary: ServiceNotificationRegistrationSummary? = null
): Notification {
    val intent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE
    )
    val builder = NotificationCompat.Builder(context, NOTIF_CHANNEL_SIP)
        .setContentTitle("Keep this for incoming calls")
        .setSmallIcon(R.drawable.ic_notif_call)
        .setContentIntent(intent)
        .setPriority(NotificationCompat.PRIORITY_MIN)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setShowWhen(false)
        .setLocalOnly(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setOngoing(true)

    val text = balanceSummary?.collapsedText?.takeIf { it.isNotBlank() }
        ?: registrationSummary?.collapsedText?.takeIf { it.isNotBlank() }
        ?: "Ready"
    builder.setContentText(text)
    val expandedLines = when {
        balanceSummary != null && balanceSummary.expandedLines.isNotEmpty() ->
            balanceSummary.expandedLines + balanceSummary.unbalancedSipLines
        registrationSummary != null && registrationSummary.expandedLines.isNotEmpty() ->
            registrationSummary.expandedLines
        else -> emptyList()
    }
    if (expandedLines.isNotEmpty()) {
        builder.setStyle(
            NotificationCompat.BigTextStyle()
                .bigText(expandedLines.joinToString("\n"))
        )
    }

    val notif = builder.build()
    notif.flags = notif.flags or Notification.FLAG_NO_CLEAR
    return notif
}

fun buildOngoingCallNotification(
    context: Context,
    session: CallSession,
    callerNameOverride: String = "",
    conferenceState: com.ipdial.data.model.ConferenceUiState? = null
): Notification {
    val isSimCall = session.transport == com.ipdial.data.model.CallTransport.SIM
    val targetCallId = session.callId
    val activeConferenceState = conferenceState?.takeIf {
        callerNameOverride.isBlank() &&
            (it.isInConference || it.secondaryHeldLeg != null || it.callWaitingLeg != null)
    }
    val isConferenceFormatted = activeConferenceState != null
    val callerInfo = CallerNameResolver.resolveCachedSync(
        context = context,
        remoteUri = session.remoteUri,
        existingName = callerNameOverride.ifBlank { session.remoteDisplayName }
    )
    val baseFormattedText = if (activeConferenceState != null) {
        CallConferencePolicy.formatOngoingConferenceNotification(session, activeConferenceState)
    } else {
        val effectiveOverride = if (callerInfo.hasResolvedName) {
            CallerNameResolver.formatPrimaryTitle(callerInfo)
        } else {
            callerNameOverride
        }
        CallPresentationPolicy.formatOngoingCallNotificationText(
            session = session,
            callerNameOverride = effectiveOverride
        )
    }
    val secondaryLine = if (!isConferenceFormatted && callerInfo.isTrueName) {
        "${baseFormattedText.secondaryLine} · TrueName"
    } else {
        baseFormattedText.secondaryLine
    }

    val safeCallerTitle = baseFormattedText.callerTitle.trim().ifBlank { "Unknown" }

    val callerPerson = androidx.core.app.Person.Builder()
        .setName(safeCallerTitle)
        .setImportant(true)
        .build()

    val showCallIntent = IncomingCallPresentationHelper.buildActiveCallUiIntent(
        context = context,
        isIncomingRinging = false,
        callId = targetCallId,
        hostInMainActivity = CallPresentationTracker.isCallHostedInMainActivity(session)
    )
    val contentRequestCode = (targetCallId and 0xFFFF) + 20000
    val contentPi = PendingIntent.getActivity(
        context,
        contentRequestCode,
        showCallIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val hangupPi = if (isSimCall) {
        PendingIntent.getBroadcast(
            context,
            12,
            Intent(context, com.ipdial.service.sim.SimCallActionReceiver::class.java).apply {
                action = com.ipdial.service.sim.SimCallActionReceiver.ACTION_SIM_HANGUP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    } else {
        PendingIntent.getService(
            context,
            2,
            Intent(context, SipService::class.java).apply {
                action = ACTION_HANGUP
                putExtra("callId", targetCallId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    val builder = NotificationCompat.Builder(context, NOTIF_CHANNEL_ONGOING_CALL)
        .setSmallIcon(R.drawable.ic_notif_call)
        .setContentTitle(safeCallerTitle)
        .setContentText(secondaryLine)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setContentIntent(contentPi)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setAutoCancel(false)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setOngoing(true)
        .setColor(android.graphics.Color.parseColor("#1B5E20"))
        .addPerson(callerPerson)
        .setStyle(NotificationCompat.CallStyle.forOngoingCall(callerPerson, hangupPi))

    if (!isSimCall) {
        builder.setColorized(true)
    }

    if (session.state == CallState.CONFIRMED) {
        if (activeCallStartTime == 0L) {
            activeCallStartTime = System.currentTimeMillis()
        }
        builder
            .setUsesChronometer(true)
            .setWhen(activeCallStartTime)
            .setChronometerCountDown(false)
    }

    val notif = builder.build()
    notif.flags = notif.flags or Notification.FLAG_NO_CLEAR
    return notif
}

fun buildFallbackOngoingCallNotification(
    context: Context,
    session: CallSession,
    callerNameOverride: String = "",
    conferenceState: com.ipdial.data.model.ConferenceUiState? = null
): Notification {
    val isSimCall = session.transport == com.ipdial.data.model.CallTransport.SIM
    val targetCallId = session.callId
    val activeConferenceState = conferenceState?.takeIf {
        callerNameOverride.isBlank() &&
            (it.isInConference || it.secondaryHeldLeg != null || it.callWaitingLeg != null)
    }
    val isConferenceFormatted = activeConferenceState != null
    val callerInfo = CallerNameResolver.resolveCachedSync(
        context = context,
        remoteUri = session.remoteUri,
        existingName = callerNameOverride.ifBlank { session.remoteDisplayName }
    )
    val baseFormattedText = if (activeConferenceState != null) {
        CallConferencePolicy.formatOngoingConferenceNotification(session, activeConferenceState)
    } else {
        val effectiveOverride = if (callerInfo.hasResolvedName) {
            CallerNameResolver.formatPrimaryTitle(callerInfo)
        } else {
            callerNameOverride
        }
        CallPresentationPolicy.formatOngoingCallNotificationText(
            session = session,
            callerNameOverride = effectiveOverride
        )
    }
    val secondaryLine = if (!isConferenceFormatted && callerInfo.isTrueName) {
        "${baseFormattedText.secondaryLine} · TrueName"
    } else {
        baseFormattedText.secondaryLine
    }
    val safeCallerTitle = baseFormattedText.callerTitle.trim().ifBlank { "Unknown" }

    val showCallIntent = IncomingCallPresentationHelper.buildActiveCallUiIntent(
        context = context,
        isIncomingRinging = false,
        callId = targetCallId,
        hostInMainActivity = CallPresentationTracker.isCallHostedInMainActivity(session)
    )
    val contentRequestCode = (targetCallId and 0xFFFF) + 21000
    val contentPi = PendingIntent.getActivity(
        context,
        contentRequestCode,
        showCallIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val hangupPi = if (isSimCall) {
        PendingIntent.getBroadcast(
            context,
            15,
            Intent(context, com.ipdial.service.sim.SimCallActionReceiver::class.java).apply {
                action = com.ipdial.service.sim.SimCallActionReceiver.ACTION_SIM_HANGUP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    } else {
        PendingIntent.getService(
            context,
            22,
            Intent(context, SipService::class.java).apply {
                action = ACTION_HANGUP
                putExtra("callId", targetCallId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    val builder = NotificationCompat.Builder(context, NOTIF_CHANNEL_ONGOING_CALL)
        .setSmallIcon(R.drawable.ic_notif_call)
        .setContentTitle(safeCallerTitle)
        .setContentText(secondaryLine)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setContentIntent(contentPi)
        .addAction(R.drawable.ic_notif_call, "Return", contentPi)
        .addAction(R.drawable.ic_notif_call, "Hang up", hangupPi)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setAutoCancel(false)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setOngoing(true)
        .setColor(android.graphics.Color.parseColor("#1B5E20"))

    if (session.state == CallState.CONFIRMED) {
        if (activeCallStartTime == 0L) {
            activeCallStartTime = System.currentTimeMillis()
        }
        builder
            .setUsesChronometer(true)
            .setWhen(activeCallStartTime)
            .setChronometerCountDown(false)
    }

    val notif = builder.build()
    notif.flags = notif.flags or Notification.FLAG_NO_CLEAR
    return notif
}

fun cancelIncomingNotification(context: Context) {
    com.ipdial.service.sim.SimOngoingCallService.stop(context)
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    try { nm?.cancel(NOTIF_ID_INCOMING) } catch (_: Throwable) {}
    try { nm?.cancel(LEGACY_NOTIF_ID_SIM_MINIMIZED_BANNER) } catch (_: Throwable) {}
}

fun cancelSipIncomingNotification(context: Context) {
    if (CallPresentationPolicy.shouldCancelCallNotificationsFromSip(
            hasActiveSimCall = com.ipdial.service.sim.SimCallManager.hasActiveCall()
        )
    ) {
        cancelIncomingNotification(context)
    }
}

private fun hasPostNotificationsPermission(context: Context): Boolean {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return true
    return androidx.core.content.ContextCompat.checkSelfPermission(
        context,
        android.Manifest.permission.POST_NOTIFICATIONS
    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
}

internal fun extractDialableNumberFromSipTarget(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val insideAngles = Regex("<([^>]+)>").find(trimmed)?.groupValues?.getOrNull(1) ?: trimmed
    val withoutScheme = insideAngles
        .removePrefix("sip:")
        .removePrefix("sips:")
        .removePrefix("tel:")
        .removePrefix("voicemail:")
        .substringBefore("@")
        .substringBefore(";")
        .substringBefore("?")
        .trim()
    if (withoutScheme.equals("unknown", ignoreCase = true) ||
        withoutScheme.equals("anonymous", ignoreCase = true) ||
        withoutScheme.equals("private", ignoreCase = true) ||
        withoutScheme.equals("unavailable", ignoreCase = true)
    ) {
        return ""
    }
    return withoutScheme
}

internal fun resolveMissedCallDialNumber(remoteUri: String, callerName: String = ""): String {
    val fromUri = extractDialableNumberFromSipTarget(remoteUri)
    if (fromUri.isNotBlank()) return fromUri
    val nameCandidate = extractDialableNumberFromSipTarget(callerName)
    val looksLikePhone = nameCandidate.count(Char::isDigit) >= 3 &&
        nameCandidate.all { it.isDigit() || it in "+- ()*#" }
    return if (looksLikePhone) nameCandidate else ""
}

private fun buildMissedCallTapIntent(
    context: Context,
    remoteUri: String,
    callerName: String = ""
): Intent {
    val dialNumber = resolveMissedCallDialNumber(remoteUri, callerName)
    return Intent(context, MainActivity::class.java).apply {
        if (dialNumber.isNotBlank()) {
            action = Intent.ACTION_DIAL
            data = android.net.Uri.fromParts("tel", dialNumber, null)
            putExtra(EXTRA_MISSED_CALLER_NUMBER, dialNumber)
        }
        putExtra(EXTRA_FROM_MISSED_CALL_NOTIF, true)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
}

/**
 * Dismisses any active app missed-call notifications matching [remoteUriOrNumber],
 * marks matching rows read in the system CallLog, and clears Android Telecom's
 * Call Management missed-call notification if no unread missed calls remain.
 */
fun dismissMissedCallNotificationsForNumber(context: Context, remoteUriOrNumber: String) {
    val targetNumber = resolveMissedCallDialNumber(remoteUriOrNumber, remoteUriOrNumber)
        .ifBlank { remoteUriOrNumber.trim() }
    if (targetNumber.isBlank()) return
    try {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.activeNotifications?.forEach { sbn ->
            val notif = sbn.notification ?: return@forEach
            val isMissedNotif = notif.channelId == NOTIF_CHANNEL_MISSED ||
                notif.extras?.getBoolean(EXTRA_IS_MISSED_CALL_NOTIF, false) == true
            if (!isMissedNotif) return@forEach
            val storedCaller = notif.extras?.getString(EXTRA_MISSED_CALLER_NUMBER).orEmpty()
            if (storedCaller.isNotBlank() &&
                com.ipdial.data.sip.SipCdrSyncClient.numbersMatch(storedCaller, targetNumber)
            ) {
                nm.cancel(sbn.tag, sbn.id)
            }
        }
    } catch (t: Throwable) {
        Log.w("SipService", "Failed to cancel missed call notification: ${t.message}")
    }

    try {
        com.ipdial.data.repository.SystemCallLogRepository.markMissedCallsReadForNumber(
            context = context,
            rawNumber = targetNumber
        )
        if (com.ipdial.data.repository.SystemCallLogRepository.countUnreadMissedCalls(context) == 0) {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? android.telecom.TelecomManager
            runCatching { tm?.cancelMissedCallsNotification() }
        }
    } catch (t: Throwable) {
        Log.w("SipService", "Failed to clear system missed call state: ${t.message}")
    }
}

fun showMissedCallNotification(
    context: Context,
    callerName: String,
    remoteUri: String,
    isTrueName: Boolean = false
) {
    if (!hasPostNotificationsPermission(context)) return
    try {
        createNotificationChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val resolved = CallerNameResolver.resolveCachedSync(context, remoteUri, callerName)
        val dialNumber = resolved.dialNumber.ifBlank { resolveMissedCallDialNumber(remoteUri, callerName) }
        val resolvedName = resolved.name.ifBlank { callerName }
        val displayName = CallerNameResolver.formatNameWithNumber(resolvedName, dialNumber)
        val showTrueNameBadge = isTrueName || resolved.isTrueName

        val tapIntent = buildMissedCallTapIntent(context, remoteUri, resolvedName)
        val tapPi = PendingIntent.getActivity(
            context, NOTIF_ID_MISSED, tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val extras = android.os.Bundle().apply {
            putBoolean(EXTRA_IS_MISSED_CALL_NOTIF, true)
            putString(EXTRA_MISSED_CALLER_NUMBER, dialNumber.ifBlank { remoteUri })
        }

        val builder = NotificationCompat.Builder(context, NOTIF_CHANNEL_MISSED)
            .setContentTitle("Missed call")
            .setContentText(displayName)
            .setSmallIcon(R.drawable.ic_notif_call)
            .setContentIntent(tapPi)
            .setExtras(extras)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        if (showTrueNameBadge) {
            builder.setSubText("TrueName")
        }
        nm.notify(NOTIF_ID_MISSED, builder.build())
    } catch (t: Throwable) {
        Log.w("SipService", "Failed to post missed call notification: ${t.message}")
    }
}

fun showOfflineMissedCallNotification(
    context: Context,
    accountId: String,
    callerName: String,
    callerNumber: String,
    lineLabel: String,
    count: Int,
    timestampMs: Long,
    isTrueName: Boolean = false
) {
    if (!hasPostNotificationsPermission(context)) return
    try {
        createNotificationChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val safeLine = lineLabel.trim().ifBlank { "SIP" }
        val formattedCaller = CallerNameResolver.formatNameWithNumber(callerName, callerNumber)

        val title = if (count > 1) {
            "$count missed calls · $safeLine"
        } else {
            "Missed call · $safeLine"
        }
        val body = if (count > 1) {
            "Latest: $formattedCaller while offline"
        } else {
            "$formattedCaller may have called while offline"
        }

        val tapIntent = buildMissedCallTapIntent(context, callerNumber, callerName)
        val notifId = NOTIF_ID_OFFLINE_MISSED_BASE + (accountId.hashCode() and 0x7FFF)
        val tapPi = PendingIntent.getActivity(
            context,
            notifId,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val extras = android.os.Bundle().apply {
            putBoolean(EXTRA_IS_MISSED_CALL_NOTIF, true)
            putString(EXTRA_MISSED_CALLER_NUMBER, callerNumber)
        }

        val builder = NotificationCompat.Builder(context, NOTIF_CHANNEL_MISSED)
            .setContentTitle(title)
            .setContentText(body)
            .setSmallIcon(R.drawable.ic_notif_call)
            .setContentIntent(tapPi)
            .setExtras(extras)
            .setWhen(timestampMs)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        if (isTrueName) {
            builder.setSubText("TrueName")
        }
        nm.notify(notifId, builder.build())
    } catch (t: Throwable) {
        Log.w("SipService", "Failed to post offline missed call notification: ${t.message}")
    }
}

private fun buildFallbackIncomingCallNotification(
    context: Context,
    channelId: String,
    callerTitle: String,
    secondaryLine: String,
    contentPi: PendingIntent,
    declinePi: PendingIntent,
    answerPi: PendingIntent
): android.app.Notification {
    return NotificationCompat.Builder(context, channelId)
        .setSmallIcon(R.drawable.ic_notif_call)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setContentIntent(contentPi)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setAutoCancel(false)
        .setOnlyAlertOnce(true)
        .setOngoing(true)
        .setContentTitle(callerTitle.ifBlank { "Unknown" })
        .setContentText(secondaryLine)
        .setFullScreenIntent(contentPi, true)
        .addAction(0, "Decline", declinePi)
        .addAction(0, "Answer", answerPi)
        .build()
}

fun showCallNotificationStatic(
    context: Context,
    callerName: String = "",
    callId: Int = -1
) {
    Log.d("SipService", "showCallNotificationStatic: caller=$callerName, isForeground=${com.ipdial.AppState.isForeground}")

    val sipSession = SipEngine.callSession.value?.takeIf {
        it.state != CallState.DISCONNECTED && it.state != CallState.IDLE
    }
    val simSession = com.ipdial.service.sim.SimCallManager.callSession.value?.takeIf {
        it.state != CallState.DISCONNECTED && it.state != CallState.IDLE
    }
    val session = sipSession ?: simSession
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    if (session == null) {
        try { nm.cancel(NOTIF_ID_INCOMING) } catch (_: Throwable) {}
        return
    }

    try {
        createNotificationChannels(context)
    } catch (t: Throwable) {
        Log.w("SipService", "Failed to create notification channels: ${t.message}")
    }

    val isSimCall = session.transport == com.ipdial.data.model.CallTransport.SIM
    val targetCallId = if (callId >= 0) callId else session.callId
    val isIncomingRinging = session.direction == CallDirection.INCOMING &&
        (session.state == CallState.INCOMING || session.state == CallState.EARLY)

    if (!isIncomingRinging) {
        if (isSimCall) {
            val simConfState = com.ipdial.service.sim.SimCallManager.simConferenceState.value
            val startedFgs = com.ipdial.service.sim.SimOngoingCallService.startOrUpdate(
                context = context,
                callerName = callerName,
                callId = targetCallId
            )
            if (!startedFgs) {
                try {
                    val fallbackNotif = buildFallbackOngoingCallNotification(
                        context = context,
                        session = session,
                        callerNameOverride = callerName,
                        conferenceState = simConfState
                    )
                    nm.notify(NOTIF_ID_INCOMING, fallbackNotif)
                } catch (t: Throwable) {
                    Log.w("SipService", "Failed to post fallback SIM ongoing notification: ${t.message}")
                }
            }
        } else {
            val sipConfState = SipEngine.sipConferenceState.value
            try {
                val notif = buildOngoingCallNotification(
                    context = context,
                    session = session,
                    callerNameOverride = callerName,
                    conferenceState = sipConfState
                )
                nm.notify(NOTIF_ID_ONGOING_CALL, notif)
            } catch (t: Throwable) {
                Log.w("SipService", "CallStyle ongoing SIP notification failed, using fallback: ${t.message}")
                try {
                    val fallbackNotif = buildFallbackOngoingCallNotification(
                        context = context,
                        session = session,
                        callerNameOverride = callerName,
                        conferenceState = sipConfState
                    )
                    nm.notify(NOTIF_ID_ONGOING_CALL, fallbackNotif)
                } catch (fallbackErr: Throwable) {
                    Log.w("SipService", "Failed to post fallback ongoing SIP call notification: ${fallbackErr.message}")
                }
            }
        }
        return
    }

    val callerInfo = CallerNameResolver.resolveCachedSync(
        context = context,
        remoteUri = session.remoteUri,
        existingName = callerName.ifBlank { session.remoteDisplayName }
    )
    val effectiveIncomingName = if (callerInfo.hasResolvedName) {
        CallerNameResolver.formatPrimaryTitle(callerInfo)
    } else {
        callerName
    }
    val formattedIncoming = CallPresentationPolicy.formatIncomingCallNotificationText(
        session = session,
        callerNameOverride = effectiveIncomingName
    )
    val incomingSecondaryLine = if (callerInfo.isTrueName) {
        "${formattedIncoming.secondaryLine} · TrueName"
    } else {
        formattedIncoming.secondaryLine
    }
    val safeCallerTitle = formattedIncoming.callerTitle.trim().ifBlank { "Unknown" }

    val fullscreenIntent = IncomingCallPresentationHelper.buildActiveCallUiIntent(
        context = context,
        isIncomingRinging = true,
        callId = targetCallId,
        hostInMainActivity = CallPresentationTracker.isCallHostedInMainActivity(session)
    )
    val contentRequestCode = (targetCallId and 0xFFFF) + 10000
    val contentPi = PendingIntent.getActivity(
        context, contentRequestCode, fullscreenIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val channelId = if (!isSimCall && SipEngine.isDndActive()) {
        NOTIF_CHANNEL_CALL_SILENT
    } else {
        NOTIF_CHANNEL_CALL
    }

    val answerPi = if (isSimCall) {
        PendingIntent.getBroadcast(
            context, 11,
            Intent(context, com.ipdial.service.sim.SimCallActionReceiver::class.java).apply {
                action = com.ipdial.service.sim.SimCallActionReceiver.ACTION_SIM_ANSWER
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    } else {
        PendingIntent.getService(
            context, 1,
            Intent(context, SipService::class.java).apply {
                action = ACTION_ANSWER
                putExtra("callId", targetCallId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    val declinePi = if (isSimCall) {
        PendingIntent.getBroadcast(
            context, 13,
            Intent(context, com.ipdial.service.sim.SimCallActionReceiver::class.java).apply {
                action = com.ipdial.service.sim.SimCallActionReceiver.ACTION_SIM_DECLINE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    } else {
        PendingIntent.getService(
            context, 3,
            Intent(context, SipService::class.java).apply {
                action = ACTION_DECLINE
                putExtra("callId", targetCallId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    val notif = try {
        val callerPerson = androidx.core.app.Person.Builder()
            .setName(safeCallerTitle)
            .setImportant(true)
            .build()

        NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notif_call)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(contentPi)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentTitle(safeCallerTitle)
            .setContentText(incomingSecondaryLine)
            .setFullScreenIntent(contentPi, true)
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(callerPerson, declinePi, answerPi))
            .build()
    } catch (t: Throwable) {
        Log.w("SipService", "CallStyle incoming notification failed, using fallback: ${t.message}")
        try {
            buildFallbackIncomingCallNotification(
                context = context,
                channelId = channelId,
                callerTitle = safeCallerTitle,
                secondaryLine = incomingSecondaryLine,
                contentPi = contentPi,
                declinePi = declinePi,
                answerPi = answerPi
            )
        } catch (fallbackErr: Throwable) {
            Log.e("SipService", "Fallback incoming call notification failed: ${fallbackErr.message}")
            return
        }
    }

    try {
        nm.notify(NOTIF_ID_INCOMING, notif)
    } catch (t: Throwable) {
        Log.w("SipService", "Failed to post CallStyle incoming notification, retrying fallback: ${t.message}")
        try {
            val fallback = buildFallbackIncomingCallNotification(
                context = context,
                channelId = channelId,
                callerTitle = safeCallerTitle,
                secondaryLine = incomingSecondaryLine,
                contentPi = contentPi,
                declinePi = declinePi,
                answerPi = answerPi
            )
            nm.notify(NOTIF_ID_INCOMING, fallback)
        } catch (retryErr: Throwable) {
            Log.w("SipService", "Failed to post fallback incoming call notification: ${retryErr.message}")
        }
    }
}

fun showIncomingCallNotificationStatic(context: Context, callerName: String, callId: Int) {
    showCallNotificationStatic(context, callerName, callId)
}
