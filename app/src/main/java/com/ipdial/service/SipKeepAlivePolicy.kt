package com.ipdial.service

/**
 * Pure, JVM-testable policy governing background SIP keep-alive scheduling,
 * Doze wakeup intervals, and proactive registration refresh throttling.
 */
object SipKeepAlivePolicy {

    const val DEFAULT_WAKE_INTERVAL_MS = 240_000L
    const val MIN_WAKE_INTERVAL_MS = 60_000L
    const val ACTIVE_CALL_WAKE_INTERVAL_MS = 120_000L
    const val RECOVERY_WAKE_INTERVAL_MS = 90_000L
    const val WIFI_UDP_WAKE_INTERVAL_MS = 240_000L
    const val CELLULAR_UDP_WAKE_INTERVAL_MS = 180_000L
    const val TCP_TLS_WIFI_WAKE_INTERVAL_MS = 480_000L
    const val TCP_TLS_CELLULAR_WAKE_INTERVAL_MS = 360_000L
    const val OFFLINE_WAKE_INTERVAL_MS = 600_000L

    const val STALE_REFRESH_THRESHOLD_MS = 180_000L
    const val WIFI_UDP_REFRESH_THRESHOLD_MS = 240_000L
    const val CELLULAR_UDP_REFRESH_THRESHOLD_MS = 150_000L
    const val TCP_TLS_REFRESH_THRESHOLD_MS = 480_000L
    const val WORK_WATCHDOG_REPEAT_MINUTES = 30L

    fun shouldScheduleBackgroundKeepAlive(
        hasEnabledAccounts: Boolean,
        isExplicitStop: Boolean,
        hasRecordAudioPermission: Boolean
    ): Boolean = hasEnabledAccounts && !isExplicitStop && hasRecordAudioPermission

    fun computeWakeIntervalMs(
        hasActiveCall: Boolean,
        hasRegisteredAccount: Boolean,
        isConnected: Boolean,
        networkKind: SipRegistrationPolicy.NetworkKind = SipRegistrationPolicy.NetworkKind.OTHER,
        allRegisteredUseTcpOrTls: Boolean = false
    ): Long = when {
        !isConnected -> OFFLINE_WAKE_INTERVAL_MS
        hasActiveCall -> ACTIVE_CALL_WAKE_INTERVAL_MS
        !hasRegisteredAccount -> RECOVERY_WAKE_INTERVAL_MS
        allRegisteredUseTcpOrTls && networkKind == SipRegistrationPolicy.NetworkKind.WIFI ->
            TCP_TLS_WIFI_WAKE_INTERVAL_MS
        allRegisteredUseTcpOrTls -> TCP_TLS_CELLULAR_WAKE_INTERVAL_MS
        networkKind == SipRegistrationPolicy.NetworkKind.WIFI -> WIFI_UDP_WAKE_INTERVAL_MS
        networkKind == SipRegistrationPolicy.NetworkKind.CELLULAR -> CELLULAR_UDP_WAKE_INTERVAL_MS
        else -> DEFAULT_WAKE_INTERVAL_MS
    }

    fun computeRefreshThresholdMs(
        networkKind: SipRegistrationPolicy.NetworkKind = SipRegistrationPolicy.NetworkKind.OTHER,
        useTcpOrTls: Boolean = false
    ): Long = when {
        useTcpOrTls -> TCP_TLS_REFRESH_THRESHOLD_MS
        networkKind == SipRegistrationPolicy.NetworkKind.WIFI -> WIFI_UDP_REFRESH_THRESHOLD_MS
        networkKind == SipRegistrationPolicy.NetworkKind.CELLULAR -> CELLULAR_UDP_REFRESH_THRESHOLD_MS
        else -> STALE_REFRESH_THRESHOLD_MS
    }

    /**
     * Reserve exact Doze alarms only when online and actively recovering registration;
     * healthy idle registrations and offline fallbacks use inexact setAndAllowWhileIdle
     * so Android can batch CPU/modem wakeups with other maintenance work.
     */
    fun shouldUseExactAlarm(
        hasActiveCall: Boolean,
        hasRegisteredAccount: Boolean,
        isConnected: Boolean
    ): Boolean = isConnected && !hasRegisteredAccount && !hasActiveCall

    /**
     * Avoid waking SipService from background receivers/workers when offline or when
     * the service is already running and every enabled account is healthy and fresh.
     */
    fun shouldSkipKeepAliveWake(
        isConnected: Boolean,
        isServiceRunning: Boolean,
        allEnabledHealthyAndFresh: Boolean
    ): Boolean = !isConnected || (isServiceRunning && allEnabledHealthyAndFresh)

    fun shouldTriggerProactiveRefresh(
        lastRefreshAtMs: Long,
        nowMs: Long,
        minIntervalMs: Long = STALE_REFRESH_THRESHOLD_MS
    ): Boolean {
        if (lastRefreshAtMs <= 0L) return true
        return (nowMs - lastRefreshAtMs) >= minIntervalMs
    }

    /**
     * True when the process is allowed to invoke startForegroundService() for SipService.
     * On Android 12+ (API 31+), background FGS starts are restricted unless the app is
     * battery-unrestricted or launched from a system-exempted background trigger.
     */
    fun canStartForegroundFromBackground(
        sdkInt: Int,
        isAppForeground: Boolean,
        isIgnoringBatteryOptimizations: Boolean,
        fromAllowlistedTrigger: Boolean = false
    ): Boolean =
        sdkInt < 31 ||
            isAppForeground ||
            isIgnoringBatteryOptimizations ||
            fromAllowlistedTrigger

    /**
     * Only defer startForeground() when SipService is NOT already running in foreground
     * and the OS would throw ForegroundServiceStartNotAllowedException.
     */
    fun shouldDelayForegroundStart(
        sdkInt: Int,
        isAppForeground: Boolean,
        isIgnoringBatteryOptimizations: Boolean,
        fromAllowlistedTrigger: Boolean,
        isServiceAlreadyForeground: Boolean
    ): Boolean =
        !isServiceAlreadyForeground &&
            !canStartForegroundFromBackground(
                sdkInt = sdkInt,
                isAppForeground = isAppForeground,
                isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                fromAllowlistedTrigger = fromAllowlistedTrigger
            )
}
