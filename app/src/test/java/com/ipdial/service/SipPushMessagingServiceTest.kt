package com.ipdial.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SipPushMessagingServiceTest {

    @Test
    fun `isIncomingCallWakePayload accepts empty and call wake types`() {
        assertTrue(SipPushMessagingService.isIncomingCallWakePayload(emptyMap()))
        assertTrue(SipPushMessagingService.isIncomingCallWakePayload(mapOf("caller" to "1001")))
        assertTrue(SipPushMessagingService.isIncomingCallWakePayload(mapOf("type" to "incoming_call")))
        assertTrue(SipPushMessagingService.isIncomingCallWakePayload(mapOf("event" to "PUSH_CALL")))
        assertTrue(SipPushMessagingService.isIncomingCallWakePayload(mapOf("action" to "sip_wake")))
        assertFalse(SipPushMessagingService.isIncomingCallWakePayload(mapOf("type" to "chat_message")))
    }

    @Test
    fun `extractCallerInfo prefers data payload and falls back to notification title`() {
        val fromData = SipPushMessagingService.extractCallerInfo(
            data = mapOf("caller_name" to "Alice", "caller" to "+8801700000000"),
            notificationTitle = "Fallback Title"
        )
        assertEquals("Alice" to "+8801700000000", fromData)

        val fromNotif = SipPushMessagingService.extractCallerInfo(
            data = mapOf("from" to "1002"),
            notificationTitle = "Support Desk"
        )
        assertEquals("Support Desk" to "1002", fromNotif)

        val emptyWake = SipPushMessagingService.extractCallerInfo(emptyMap(), null)
        assertEquals("" to "", emptyWake)
    }
}
