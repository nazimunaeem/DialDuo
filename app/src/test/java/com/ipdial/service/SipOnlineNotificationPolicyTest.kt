package com.ipdial.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SipOnlineNotificationPolicyTest {

    @Test
    fun `does not trigger if already online without going offline`() {
        val policy = SipOnlineNotificationPolicy(minOfflineGapMs = 2_000L)
        policy.onConnectivityChanged(isOnline = true, nowMs = 10_000L)

        assertEquals(
            SipOnlineNotificationPolicy.OnlineTriggerAction.NONE,
            policy.evaluateConnectedAction(
                hasEnabledSipAccounts = false,
                hasAnyRegisteredAccount = false,
                notifyEnabled = true
            )
        )
    }

    @Test
    fun `ignores brief handoff blip shorter than minimum offline gap`() {
        val policy = SipOnlineNotificationPolicy(minOfflineGapMs = 2_000L)
        policy.onConnectivityChanged(isOnline = false, nowMs = 1_000L)
        policy.onConnectivityChanged(isOnline = true, nowMs = 2_500L)

        assertEquals(
            SipOnlineNotificationPolicy.OnlineTriggerAction.NONE,
            policy.evaluateConnectedAction(
                hasEnabledSipAccounts = false,
                hasAnyRegisteredAccount = false,
                notifyEnabled = true
            )
        )
    }

    @Test
    fun `notifies immediately after offline gap when no SIP accounts are enabled`() {
        val policy = SipOnlineNotificationPolicy(minOfflineGapMs = 2_000L)
        policy.onConnectivityChanged(isOnline = false, nowMs = 1_000L)
        policy.onConnectivityChanged(isOnline = true, nowMs = 5_000L)

        assertEquals(
            SipOnlineNotificationPolicy.OnlineTriggerAction.NOTIFY_NOW,
            policy.evaluateConnectedAction(
                hasEnabledSipAccounts = false,
                hasAnyRegisteredAccount = false,
                notifyEnabled = true
            )
        )
        // Single-shot per cycle
        assertEquals(
            SipOnlineNotificationPolicy.OnlineTriggerAction.NONE,
            policy.evaluateConnectedAction(
                hasEnabledSipAccounts = false,
                hasAnyRegisteredAccount = false,
                notifyEnabled = true
            )
        )
    }

    @Test
    fun `waits for SIP registration and fires once when SIP registers`() {
        val policy = SipOnlineNotificationPolicy(minOfflineGapMs = 2_000L)
        policy.onConnectivityChanged(isOnline = false, nowMs = 1_000L)
        policy.onConnectivityChanged(isOnline = true, nowMs = 5_000L)

        assertEquals(
            SipOnlineNotificationPolicy.OnlineTriggerAction.WAIT_FOR_SIP_REGISTRATION,
            policy.evaluateConnectedAction(
                hasEnabledSipAccounts = true,
                hasAnyRegisteredAccount = false,
                notifyEnabled = true
            )
        )
        assertTrue(policy.onSipAccountRegistered(notifyEnabled = true))
        assertFalse(policy.onSipAccountRegistered(notifyEnabled = true))
        assertFalse(policy.onSipWaitTimeout(notifyEnabled = true))
    }

    @Test
    fun `timeout fires fallback notification if SIP did not register yet`() {
        val policy = SipOnlineNotificationPolicy(minOfflineGapMs = 2_000L)
        policy.onConnectivityChanged(isOnline = false, nowMs = 1_000L)
        policy.onConnectivityChanged(isOnline = true, nowMs = 4_000L)

        assertEquals(
            SipOnlineNotificationPolicy.OnlineTriggerAction.WAIT_FOR_SIP_REGISTRATION,
            policy.evaluateConnectedAction(
                hasEnabledSipAccounts = true,
                hasAnyRegisteredAccount = false,
                notifyEnabled = true
            )
        )
        assertTrue(policy.onSipWaitTimeout(notifyEnabled = true))
        assertFalse(policy.onSipAccountRegistered(notifyEnabled = true))
    }

    @Test
    fun `formatBackOnlineMessage builds clear titles for SIP and non-SIP states`() {
        val (sipTitle, sipBody) = SipOnlineNotificationPolicy.formatBackOnlineMessage(
            registeredAccountLabels = listOf("Office SIP", "Home Line"),
            hasEnabledSipAccounts = true
        )
        assertEquals("Back Online — Ready for Calls", sipTitle)
        assertEquals("Internet restored • Office SIP, Home Line connected", sipBody)

        val (connectingTitle, connectingBody) = SipOnlineNotificationPolicy.formatBackOnlineMessage(
            registeredAccountLabels = emptyList(),
            hasEnabledSipAccounts = true
        )
        assertEquals("Back Online", connectingTitle)
        assertEquals("Internet connection restored — reconnecting SIP lines…", connectingBody)

        val (basicTitle, basicBody) = SipOnlineNotificationPolicy.formatBackOnlineMessage(
            registeredAccountLabels = emptyList(),
            hasEnabledSipAccounts = false
        )
        assertEquals("Back Online", basicTitle)
        assertEquals("Internet connection restored", basicBody)
    }
}
