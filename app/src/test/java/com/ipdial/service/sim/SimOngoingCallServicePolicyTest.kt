package com.ipdial.service.sim

import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.model.CallTransport
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimOngoingCallServicePolicyTest {

    @Test
    fun shouldAcceptOngoingServiceStart_rejectsDisconnectedIdleNullSipAndRingingCalls() {
        assertFalse(SimOngoingCallService.shouldAcceptOngoingServiceStart(null))
        assertFalse(
            SimOngoingCallService.shouldAcceptOngoingServiceStart(
                CallSession(
                    callId = 1,
                    state = CallState.DISCONNECTED,
                    transport = CallTransport.SIM
                )
            )
        )
        assertFalse(
            SimOngoingCallService.shouldAcceptOngoingServiceStart(
                CallSession(
                    callId = 2,
                    state = CallState.IDLE,
                    transport = CallTransport.SIM
                )
            )
        )
        assertFalse(
            SimOngoingCallService.shouldAcceptOngoingServiceStart(
                CallSession(
                    callId = 3,
                    state = CallState.CONFIRMED,
                    transport = CallTransport.SIP
                )
            )
        )
        assertFalse(
            SimOngoingCallService.shouldAcceptOngoingServiceStart(
                CallSession(
                    callId = 4,
                    direction = CallDirection.INCOMING,
                    state = CallState.INCOMING,
                    transport = CallTransport.SIM
                )
            )
        )
        assertFalse(
            SimOngoingCallService.shouldAcceptOngoingServiceStart(
                CallSession(
                    callId = 5,
                    direction = CallDirection.INCOMING,
                    state = CallState.EARLY,
                    transport = CallTransport.SIM
                )
            )
        )
    }

    @Test
    fun shouldAcceptOngoingServiceStart_acceptsActiveAndOutgoingSimCalls() {
        assertTrue(
            SimOngoingCallService.shouldAcceptOngoingServiceStart(
                CallSession(
                    callId = 10,
                    direction = CallDirection.OUTGOING,
                    state = CallState.CALLING,
                    transport = CallTransport.SIM
                )
            )
        )
        assertTrue(
            SimOngoingCallService.shouldAcceptOngoingServiceStart(
                CallSession(
                    callId = 11,
                    direction = CallDirection.INCOMING,
                    state = CallState.CONFIRMED,
                    transport = CallTransport.SIM
                )
            )
        )
    }
}
