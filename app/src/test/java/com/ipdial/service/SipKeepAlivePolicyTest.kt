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
    fun computeWakeIntervalMs_prioritizesActiveCallsAndRecoveryOverIdleAndOffline() {
        assertEquals(
            SipKeepAlivePolicy.MIN_WAKE_INTERVAL_MS,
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
            SipKeepAlivePolicy.MIN_WAKE_INTERVAL_MS,
            SipKeepAlivePolicy.computeWakeIntervalMs(
                hasActiveCall = false,
                hasRegisteredAccount = false,
                isConnected = true
            )
        )
        assertEquals(
            SipKeepAlivePolicy.DEFAULT_WAKE_INTERVAL_MS,
            SipKeepAlivePolicy.computeWakeIntervalMs(
                hasActiveCall = false,
                hasRegisteredAccount = true,
                isConnected = true
            )
        )
    }

    @Test
    fun shouldTriggerProactiveRefresh_respectsMinimumCooldown() {
        assertTrue(SipKeepAlivePolicy.shouldTriggerProactiveRefresh(lastRefreshAtMs = 0L, nowMs = 10_000L))
        assertFalse(SipKeepAlivePolicy.shouldTriggerProactiveRefresh(lastRefreshAtMs = 100_000L, nowMs = 159_999L))
        assertTrue(SipKeepAlivePolicy.shouldTriggerProactiveRefresh(lastRefreshAtMs = 100_000L, nowMs = 160_000L))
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
