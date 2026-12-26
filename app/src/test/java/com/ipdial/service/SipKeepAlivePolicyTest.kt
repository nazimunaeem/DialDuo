package com.ipdial.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SipKeepAlivePolicyTest {

    @Test
    fun shouldScheduleBackgroundKeepAlive_requiresEnabledAccountsNoExplicitStopAndMicPermission() {
        assertTrue(
            SipKeepAlivePolicy.shouldScheduleBackgroundKeepAlive(
                hasEnabledAccounts = true,
                isExplicitStop = false,
                hasRecordAudioPermission = true
            )
        )
        assertFalse(
            SipKeepAlivePolicy.shouldScheduleBackgroundKeepAlive(
                hasEnabledAccounts = false,
                isExplicitStop = false,
                hasRecordAudioPermission = true
            )
        )
        assertFalse(
            SipKeepAlivePolicy.shouldScheduleBackgroundKeepAlive(
                hasEnabledAccounts = true,
                isExplicitStop = true,
                hasRecordAudioPermission = true
            )
        )
        assertFalse(
            SipKeepAlivePolicy.shouldScheduleBackgroundKeepAlive(
                hasEnabledAccounts = true,
                isExplicitStop = false,
                hasRecordAudioPermission = false
            )
        )
    }

    @Test
    fun computeWakeIntervalMs_adaptsToOfflineActiveCallRecoveryWifiCellularAndTcpTls() {
        assertEquals(
            SipKeepAlivePolicy.ACTIVE_CALL_WAKE_INTERVAL_MS,
            SipKeepAlivePolicy.computeWakeIntervalMs(
                hasActiveCall = true,
                hasRegisteredAccount = true,
                isConnected = true
            )
        )
        assertEquals(
            SipKeepAlivePolicy.OFFLINE_WAKE_INTERVAL_MS,
            SipKeepAlivePolicy.computeWakeIntervalMs(
                hasActiveCall = false,
                hasRegisteredAccount = false,
                isConnected = false
            )
        )
        assertEquals(
            SipKeepAlivePolicy.RECOVERY_WAKE_INTERVAL_MS,
            SipKeepAlivePolicy.computeWakeIntervalMs(
                hasActiveCall = false,
                hasRegisteredAccount = false,
                isConnected = true
            )
        )
        assertEquals(
            SipKeepAlivePolicy.WIFI_UDP_WAKE_INTERVAL_MS,
            SipKeepAlivePolicy.computeWakeIntervalMs(
                hasActiveCall = false,
                hasRegisteredAccount = true,
                isConnected = true,
                networkKind = SipRegistrationPolicy.NetworkKind.WIFI,
                allRegisteredUseTcpOrTls = false
            )
        )
        assertEquals(
            SipKeepAlivePolicy.CELLULAR_UDP_WAKE_INTERVAL_MS,
            SipKeepAlivePolicy.computeWakeIntervalMs(
                hasActiveCall = false,
                hasRegisteredAccount = true,
                isConnected = true,
                networkKind = SipRegistrationPolicy.NetworkKind.CELLULAR,
                allRegisteredUseTcpOrTls = false
            )
        )
        assertEquals(
            SipKeepAlivePolicy.TCP_TLS_WIFI_WAKE_INTERVAL_MS,
            SipKeepAlivePolicy.computeWakeIntervalMs(
                hasActiveCall = false,
                hasRegisteredAccount = true,
                isConnected = true,
                networkKind = SipRegistrationPolicy.NetworkKind.WIFI,
                allRegisteredUseTcpOrTls = true
            )
        )
        assertEquals(
            SipKeepAlivePolicy.TCP_TLS_CELLULAR_WAKE_INTERVAL_MS,
            SipKeepAlivePolicy.computeWakeIntervalMs(
                hasActiveCall = false,
                hasRegisteredAccount = true,
                isConnected = true,
                networkKind = SipRegistrationPolicy.NetworkKind.CELLULAR,
                allRegisteredUseTcpOrTls = true
            )
        )
    }

    @Test
    fun shouldUseExactAlarm_reservesExactAlarmsForOnlineRecoveryOnly() {
        assertFalse(
            SipKeepAlivePolicy.shouldUseExactAlarm(
                hasActiveCall = false,
                hasRegisteredAccount = true,
                isConnected = true
            )
        )
        assertFalse(
            SipKeepAlivePolicy.shouldUseExactAlarm(
                hasActiveCall = false,
                hasRegisteredAccount = false,
                isConnected = false
            )
        )
        assertFalse(
            SipKeepAlivePolicy.shouldUseExactAlarm(
                hasActiveCall = true,
                hasRegisteredAccount = false,
                isConnected = true
            )
        )
        assertTrue(
            SipKeepAlivePolicy.shouldUseExactAlarm(
                hasActiveCall = false,
                hasRegisteredAccount = false,
                isConnected = true
            )
        )
    }

    @Test
    fun shouldSkipKeepAliveWake_skipsWhenOfflineOrServiceHealthyAndFresh() {
        assertTrue(
            SipKeepAlivePolicy.shouldSkipKeepAliveWake(
                isConnected = false,
                isServiceRunning = false,
                allEnabledHealthyAndFresh = false
            )
        )
        assertTrue(
            SipKeepAlivePolicy.shouldSkipKeepAliveWake(
                isConnected = true,
                isServiceRunning = true,
                allEnabledHealthyAndFresh = true
            )
        )
        assertFalse(
            SipKeepAlivePolicy.shouldSkipKeepAliveWake(
                isConnected = true,
                isServiceRunning = false,
                allEnabledHealthyAndFresh = true
            )
        )
        assertFalse(
            SipKeepAlivePolicy.shouldSkipKeepAliveWake(
                isConnected = true,
                isServiceRunning = true,
                allEnabledHealthyAndFresh = false
            )
        )
    }

    @Test
    fun computeRefreshThresholdMs_scalesByNetworkAndTransport() {
        assertEquals(
            SipKeepAlivePolicy.TCP_TLS_REFRESH_THRESHOLD_MS,
            SipKeepAlivePolicy.computeRefreshThresholdMs(
                networkKind = SipRegistrationPolicy.NetworkKind.CELLULAR,
                useTcpOrTls = true
            )
        )
        assertEquals(
            SipKeepAlivePolicy.WIFI_UDP_REFRESH_THRESHOLD_MS,
            SipKeepAlivePolicy.computeRefreshThresholdMs(
                networkKind = SipRegistrationPolicy.NetworkKind.WIFI,
                useTcpOrTls = false
            )
        )
        assertEquals(
            SipKeepAlivePolicy.CELLULAR_UDP_REFRESH_THRESHOLD_MS,
            SipKeepAlivePolicy.computeRefreshThresholdMs(
                networkKind = SipRegistrationPolicy.NetworkKind.CELLULAR,
                useTcpOrTls = false
            )
        )
    }

    @Test
    fun shouldTriggerProactiveRefresh_respectsMinimumCooldown() {
        assertTrue(SipKeepAlivePolicy.shouldTriggerProactiveRefresh(lastRefreshAtMs = 0L, nowMs = 10_000L))
        assertFalse(
            SipKeepAlivePolicy.shouldTriggerProactiveRefresh(
                lastRefreshAtMs = 100_000L,
                nowMs = 100_000L + SipKeepAlivePolicy.STALE_REFRESH_THRESHOLD_MS - 1L
            )
        )
        assertTrue(
            SipKeepAlivePolicy.shouldTriggerProactiveRefresh(
                lastRefreshAtMs = 100_000L,
                nowMs = 100_000L + SipKeepAlivePolicy.STALE_REFRESH_THRESHOLD_MS
            )
        )
    }

    @Test
    fun canStartForegroundFromBackground_allowsPreSForegroundBatteryExemptionAndAllowlistedTriggers() {
        assertTrue(
            SipKeepAlivePolicy.canStartForegroundFromBackground(
                sdkInt = 30,
                isAppForeground = false,
                isIgnoringBatteryOptimizations = false,
                fromAllowlistedTrigger = false
            )
        )
        assertFalse(
            SipKeepAlivePolicy.canStartForegroundFromBackground(
                sdkInt = 34,
                isAppForeground = false,
                isIgnoringBatteryOptimizations = false,
                fromAllowlistedTrigger = false
            )
        )
        assertTrue(
            SipKeepAlivePolicy.canStartForegroundFromBackground(
                sdkInt = 34,
                isAppForeground = true,
                isIgnoringBatteryOptimizations = false,
                fromAllowlistedTrigger = false
            )
        )
        assertTrue(
            SipKeepAlivePolicy.canStartForegroundFromBackground(
                sdkInt = 34,
                isAppForeground = false,
                isIgnoringBatteryOptimizations = true,
                fromAllowlistedTrigger = false
            )
        )
        assertTrue(
            SipKeepAlivePolicy.canStartForegroundFromBackground(
                sdkInt = 34,
                isAppForeground = false,
                isIgnoringBatteryOptimizations = false,
                fromAllowlistedTrigger = true
            )
        )
    }

    @Test
    fun shouldDelayForegroundStart_skipsDelayWhenAlreadyForegroundOrExempt() {
        assertFalse(
            SipKeepAlivePolicy.shouldDelayForegroundStart(
                sdkInt = 34,
                isAppForeground = false,
                isIgnoringBatteryOptimizations = false,
                fromAllowlistedTrigger = false,
                isServiceAlreadyForeground = true
            )
        )
        assertFalse(
            SipKeepAlivePolicy.shouldDelayForegroundStart(
                sdkInt = 34,
                isAppForeground = false,
                isIgnoringBatteryOptimizations = true,
                fromAllowlistedTrigger = false,
                isServiceAlreadyForeground = false
            )
        )
        assertTrue(
            SipKeepAlivePolicy.shouldDelayForegroundStart(
                sdkInt = 34,
                isAppForeground = false,
                isIgnoringBatteryOptimizations = false,
                fromAllowlistedTrigger = false,
                isServiceAlreadyForeground = false
            )
        )
    }
}
