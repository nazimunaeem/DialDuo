package com.ipdial.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SipTransportManagerTest {

    @Test
    fun isTooManyTransportsMessage_matchesPjsip70010AndRejectsOtherErrors() {
        assertTrue(
            SipTransportManager.isTooManyTransportsMessage(
                "Error creating transport: Too many objects of the specified type (PJ_ETOOMANY) [status=70010]"
            )
        )
        assertTrue(SipTransportManager.isTooManyTransportsMessage("Code: 70010"))
        assertTrue(SipTransportManager.isTooManyTransportsMessage("pj_etoomany"))
        assertFalse(SipTransportManager.isTooManyTransportsMessage("Connection refused (120111)"))
        assertFalse(SipTransportManager.isTooManyTransportsMessage(null))
    }

    @Test
    fun isUnsupportedTransportMessage_matchesPjsip171060AndRejectsOtherErrors() {
        assertTrue(
            SipTransportManager.isUnsupportedTransportMessage(
                "Unable to create registration: Unsupported transport (PJSIP_EUNSUPTRANSPORT) [status=171060]"
            )
        )
        assertTrue(SipTransportManager.isUnsupportedTransportMessage("status=171060"))
        assertFalse(SipTransportManager.isUnsupportedTransportMessage("Request Timeout (408)"))
        assertFalse(SipTransportManager.isUnsupportedTransportMessage(""))
    }

    @Test
    fun shouldRecycleEndpointForTransportPool_triggersBeforeEightSlotLimit() {
        assertFalse(
            SipTransportManager.shouldRecycleEndpointForTransportPool(
                nativeTransportCount = 0,
                neededSlots = 1
            )
        )
        assertFalse(
            SipTransportManager.shouldRecycleEndpointForTransportPool(
                nativeTransportCount = 4,
                neededSlots = 2
            )
        )
        assertTrue(
            SipTransportManager.shouldRecycleEndpointForTransportPool(
                nativeTransportCount = 5,
                neededSlots = 2
            )
        )
        assertTrue(
            SipTransportManager.shouldRecycleEndpointForTransportPool(
                nativeTransportCount = 6,
                neededSlots = 1
            )
        )
        assertTrue(
            SipTransportManager.shouldRecycleEndpointForTransportPool(
                nativeTransportCount = 8,
                neededSlots = 1
            )
        )
    }
}
