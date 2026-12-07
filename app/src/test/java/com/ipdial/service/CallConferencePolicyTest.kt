package com.ipdial.service

import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallLegInfo
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.model.CallTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallConferencePolicyTest {

    @Test
    fun buildSipConferenceState_singleActiveCall_allowsAddButNotMergeOrSwap() {
        val leg1 = CallLegInfo(
            callId = 1,
            accountId = "sip_1",
            lineLabel = "Office SIP",
            remoteUri = "sip:1001@pbx.example.com",
            remoteDisplayName = "Alice",
            state = CallState.CONFIRMED,
            isOnHold = false
        )
        val state = CallConferencePolicy.buildSipConferenceState(
            legs = listOf(leg1),
            focusCallId = 1,
            conferenceCallIds = emptySet()
        )
        assertEquals(CallTransport.SIP, state.transport)
        assertFalse(state.isInConference)
        assertTrue(state.canAddCall)
        assertFalse(state.canMerge)
        assertFalse(state.canSwap)
        assertFalse(state.canManageParticipants)
        assertEquals(1, state.primaryLeg?.callId)
        assertNull(state.secondaryHeldLeg)
        assertNull(state.callWaitingLeg)
    }

    @Test
    fun buildSipConferenceState_twoCrossAccountSipCalls_allowsSwapMergeAndAdd() {
        val leg1 = CallLegInfo(
            callId = 1,
            accountId = "sip_ks",
            lineLabel = "KS Network",
            remoteUri = "sip:096520001@110.76.128.122",
            remoteDisplayName = "Alice",
            state = CallState.CONFIRMED,
            isOnHold = true
        )
        val leg2 = CallLegInfo(
            callId = 2,
            accountId = "sip_amarip",
            lineLabel = "AmarIP",
            remoteUri = "sip:096120002@sip.amarip.net",
            remoteDisplayName = "Bob",
            state = CallState.CONFIRMED,
            isOnHold = false
        )
        val state = CallConferencePolicy.buildSipConferenceState(
            legs = listOf(leg1, leg2),
            focusCallId = 2,
            conferenceCallIds = emptySet()
        )
        assertFalse(state.isInConference)
        assertTrue(state.canAddCall)
        assertTrue(state.canMerge)
        assertTrue(state.canSwap)
        assertEquals(2, state.primaryLeg?.callId)
        assertEquals(1, state.secondaryHeldLeg?.callId)
    }

    @Test
    fun buildSipConferenceState_activeCrossAccountConferenceAndSplitParticipant() {
        val leg1 = CallLegInfo(
            callId = 1,
            accountId = "sip_1",
            lineLabel = "Account A",
            remoteUri = "sip:101@a.com",
            remoteDisplayName = "Alice",
            state = CallState.CONFIRMED,
            isOnHold = false
        )
        val leg2 = CallLegInfo(
            callId = 2,
            accountId = "sip_2",
            lineLabel = "Account B",
            remoteUri = "sip:202@b.com",
            remoteDisplayName = "Bob",
            state = CallState.CONFIRMED,
            isOnHold = false
        )
        val leg3 = CallLegInfo(
            callId = 3,
            accountId = "sip_2",
            lineLabel = "Account B",
            remoteUri = "sip:303@b.com",
            remoteDisplayName = "Charlie",
            state = CallState.CONFIRMED,
            isOnHold = false
        )

        // Merged 3-party cross-account conference
        val merged = CallConferencePolicy.buildSipConferenceState(
            legs = listOf(leg1, leg2, leg3),
            focusCallId = 1,
            conferenceCallIds = setOf(1, 2, 3)
        )
        assertTrue(merged.isInConference)
        assertTrue(merged.canManageParticipants)
        assertEquals(3, merged.conferenceParticipants.size)
        assertTrue(merged.conferenceParticipants.all { it.canSplit && it.canDrop })
        assertFalse(merged.canSwap)
        assertFalse(merged.canMerge)
        assertTrue(merged.canAddCall)

        // Split leg3 out for a private 1:1 call while legs 1+2 remain a held conference
        val afterSplit = CallConferencePolicy.buildSipConferenceState(
            legs = listOf(
                leg1.copy(isOnHold = true),
                leg2.copy(isOnHold = true),
                leg3.copy(isOnHold = false)
            ),
            focusCallId = 3,
            conferenceCallIds = setOf(1, 2)
        )
        assertTrue(afterSplit.isInConference)
        assertTrue(afterSplit.isConferenceOnHold)
        assertEquals(3, afterSplit.primaryLeg?.callId)
        assertFalse(afterSplit.primaryLeg!!.inConference)
        assertNotNull(afterSplit.secondaryHeldLeg)
        assertTrue(afterSplit.canSwap)
        assertTrue(afterSplit.canMerge)
    }

    @Test
    fun buildSipConferenceState_callWaitingAndMaxCallsCap() {
        val legs = (1..4).map { id ->
            CallLegInfo(
                callId = id,
                accountId = "sip_1",
                remoteUri = "sip:100$id@pbx.com",
                remoteDisplayName = "User $id",
                state = CallState.CONFIRMED,
                isOnHold = id != 1
            )
        } + CallLegInfo(
            callId = 5,
            accountId = "sip_1",
            remoteUri = "sip:1005@pbx.com",
            remoteDisplayName = "Waiting Caller",
            direction = CallDirection.INCOMING,
            state = CallState.INCOMING
        )

        val state = CallConferencePolicy.buildSipConferenceState(
            legs = legs,
            focusCallId = 1,
            conferenceCallIds = setOf(1, 2, 3, 4)
        )
        assertEquals(5, state.callWaitingLeg?.callId)
        assertFalse(state.canAddCall)
        assertTrue(state.isInConference)
        assertEquals(4, state.conferenceParticipants.size)
    }

    @Test
    fun buildSimConferenceState_respectsCarrierCapabilitiesAndCallWaiting() {
        val part1 = CallLegInfo(
            callId = 11,
            lineLabel = "SIM 1",
            remoteUri = "+15551111111",
            remoteDisplayName = "Alice",
            state = CallState.CONFIRMED,
            inConference = true,
            canSplit = false,
            canDrop = true,
            transport = CallTransport.SIM
        )
        val part2 = CallLegInfo(
            callId = 12,
            lineLabel = "SIM 1",
            remoteUri = "+15552222222",
            remoteDisplayName = "Bob",
            state = CallState.CONFIRMED,
            inConference = true,
            canSplit = false,
            canDrop = false,
            transport = CallTransport.SIM
        )
        val waiting = CallLegInfo(
            callId = 13,
            lineLabel = "SIM 1",
            remoteUri = "+15553333333",
            remoteDisplayName = "Eve",
            direction = CallDirection.INCOMING,
            state = CallState.INCOMING,
            transport = CallTransport.SIM
        )

        val state = CallConferencePolicy.buildSimConferenceState(
            standaloneLegs = emptyList(),
            conferenceParticipants = listOf(part1, part2),
            isConferenceOnHold = false,
            telecomCanMerge = false,
            telecomCanSwap = false,
            callWaitingLeg = waiting
        )
        assertEquals(CallTransport.SIM, state.transport)
        assertTrue(state.isInConference)
        assertFalse(state.conferenceSplitSupported)
        assertTrue(state.conferenceDropSupported)
        assertEquals(13, state.callWaitingLeg?.callId)
        assertFalse(state.canAddCall)
    }

    @Test
    fun formatHelpers_formatTitleSummaryAndOngoingNotification() {
        val participants = listOf(
            CallLegInfo(callId = 1, remoteDisplayName = "Alice", remoteUri = "101", state = CallState.CONFIRMED, inConference = true),
            CallLegInfo(callId = 2, remoteDisplayName = "Bob", remoteUri = "102", state = CallState.CONFIRMED, inConference = true),
            CallLegInfo(callId = 3, remoteDisplayName = "Charlie", remoteUri = "103", state = CallState.CONFIRMED, inConference = true)
        )
        assertEquals("Conference (3)", CallConferencePolicy.formatConferenceTitle(participants))
        assertEquals("Alice, Bob +1", CallConferencePolicy.formatParticipantNamesSummary(participants))

        val session = CallSession(
            callId = 1,
            state = CallState.CONFIRMED,
            transport = CallTransport.SIP,
            isConference = true,
            participantCount = 3
        )
        val confState = CallConferencePolicy.buildSipConferenceState(
            legs = participants,
            focusCallId = 1,
            conferenceCallIds = setOf(1, 2, 3)
        )
        val notif = CallConferencePolicy.formatOngoingConferenceNotification(session, confState)
        assertEquals("Conference (3)", notif.callerTitle)
        assertEquals("Alice, Bob +1", notif.secondaryLine)
    }
}
