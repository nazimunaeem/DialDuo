package com.ipdial.service.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallForwardingHelperTest {

    @Test
    fun isForwardedEventName_matchesExactTelephonyEventOnly() {
        assertTrue(CallForwardingHelper.isForwardedEventName("android.telephony.event.EVENT_CALL_FORWARDED"))
        assertTrue(CallForwardingHelper.isForwardedEventName("  android.telephony.event.EVENT_CALL_FORWARDED  "))
        assertFalse(CallForwardingHelper.isForwardedEventName("android.telephony.event.EVENT_CALL_REMOTELY_HELD"))
        assertFalse(CallForwardingHelper.isForwardedEventName(""))
        assertFalse(CallForwardingHelper.isForwardedEventName(null))
    }

    @Test
    fun extractFirstNonBlankNumber_supportsStringListAndArray() {
        assertEquals("+8801711000000", CallForwardingHelper.extractFirstNonBlankNumber("  +8801711000000 "))
        assertEquals(
            "+8801811000000",
            CallForwardingHelper.extractFirstNonBlankNumber(arrayListOf("", "  ", "+8801811000000", "+8801911000000"))
        )
        assertEquals(
            "+8801911000000",
            CallForwardingHelper.extractFirstNonBlankNumber(arrayOf(" ", "+8801911000000"))
        )
        assertEquals("", CallForwardingHelper.extractFirstNonBlankNumber(emptyList<String>()))
        assertEquals("", CallForwardingHelper.extractFirstNonBlankNumber(arrayOf<String>()))
        assertEquals("", CallForwardingHelper.extractFirstNonBlankNumber(null))
        assertEquals("", CallForwardingHelper.extractFirstNonBlankNumber(12345))
    }

    @Test
    fun mergeForwardingState_preservesStickyFlagAndNonBlankNumber() {
        val initial = CallForwardingHelper.mergeForwardingState(
            currentForwarded = false,
            currentNumber = "",
            incoming = CallForwardingHelper.ForwardingSignal(isForwarded = true, forwardedNumber = "")
        )
        assertTrue(initial.isForwarded)
        assertEquals("", initial.forwardedNumber)

        val enriched = CallForwardingHelper.mergeForwardingState(
            currentForwarded = initial.isForwarded,
            currentNumber = initial.forwardedNumber,
            incoming = CallForwardingHelper.ForwardingSignal(isForwarded = true, forwardedNumber = " +8801700000000 ")
        )
        assertTrue(enriched.isForwarded)
        assertEquals("+8801700000000", enriched.forwardedNumber)

        val afterEmptyUpdate = CallForwardingHelper.mergeForwardingState(
            currentForwarded = enriched.isForwarded,
            currentNumber = enriched.forwardedNumber,
            incoming = CallForwardingHelper.ForwardingSignal(isForwarded = false, forwardedNumber = "")
        )
        assertTrue(afterEmptyUpdate.isForwarded)
        assertEquals("+8801700000000", afterEmptyUpdate.forwardedNumber)
    }

    @Test
    fun badgeAndDetailLabels_formatProperly() {
        assertNull(CallForwardingHelper.badgeText(false))
        assertEquals("Forwarded", CallForwardingHelper.badgeText(true))

        assertNull(CallForwardingHelper.detailLabel(false, "+8801700000000"))
        assertEquals("Forwarded call", CallForwardingHelper.detailLabel(true, ""))
        assertEquals("Forwarded from +8801700000000", CallForwardingHelper.detailLabel(true, " +8801700000000 "))
    }
}
