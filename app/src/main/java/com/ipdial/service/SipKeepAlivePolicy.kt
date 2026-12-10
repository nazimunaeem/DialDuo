package com.ipdial.service

/**
 * Pure, JVM-testable policy governing background SIP keep-alive scheduling,
 * Doze wakeup intervals, and proactive registration refresh throttling.
 */
object SipKeepAlivePolicy {

    const val DEFAULT_WAKE_INTERVAL_MS = 75_000L
    const val MIN_WAKE_INTERVAL_MS = 60_000L
    const val OFFLINE_WAKE_INTERVAL_MS = 120_000L
    const val STALE_REFRESH_THRESHOLD_MS = 60_000L
    const val WORK_WATCHDOG_REPEAT_MINUTES = 15L

    fun shouldScheduleBackgroundKeepAlive(
        hasEnabledAccounts: Boolean,
        isExplicitStop: Boolean,
        hasRecordAudioPermission: Boolean
    ): Boolean = hasEnabledAccounts && !isExplicitStop && hasRecordAudioPermission

    fun computeWakeIntervalMs(
        hasActiveCall: Boolean,
        hasRegisteredAccount: Boolean,
        isConnected: Boolean
    ): Long = when {
        hasActiveCall -> MIN_WAKE_INTERVAL_MS
        !isConnected -> OFFLINE_WAKE_INTERVAL_MS
        !hasRegisteredAccount -> MIN_WAKE_INTERVAL_MS
        else -> DEFAULT_WAKE_INTERVAL_MS
    }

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
