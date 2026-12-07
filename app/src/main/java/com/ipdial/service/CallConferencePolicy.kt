package com.ipdial.service

import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallLegInfo
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.model.CallTransport
import com.ipdial.data.model.ConferenceUiState

/**
 * Pure, JVM-testable rules for resolving multi-call, call-waiting, and conference
 * presentation states across both SIP (including cross-account SIP) and SIM transports.
 */
object CallConferencePolicy {

    const val MAX_SIP_CALLS = 5

    fun isLegLive(leg: CallLegInfo): Boolean =
        leg.state != CallState.DISCONNECTED && leg.state != CallState.IDLE

    fun isIncomingRingingLeg(leg: CallLegInfo): Boolean =
        leg.direction == CallDirection.INCOMING &&
            (leg.state == CallState.INCOMING || leg.state == CallState.EARLY)

    fun buildSipConferenceState(
        legs: List<CallLegInfo>,
        focusCallId: Int?,
        conferenceCallIds: Set<Int>
    ): ConferenceUiState {
        val liveLegs = legs.filter(::isLegLive)
        if (liveLegs.isEmpty()) return ConferenceUiState()

        val waitingCandidates = liveLegs.filter(::isIncomingRingingLeg)
        val hasEstablishedOrOutgoing = liveLegs.any { !isIncomingRingingLeg(it) }
        val callWaitingLeg = if (hasEstablishedOrOutgoing) {
            waitingCandidates.lastOrNull()
        } else {
            null
        }

        val nonWaitingLegs = liveLegs.filter { it.callId != callWaitingLeg?.callId }
        val normalizedLegs = nonWaitingLegs.map { leg ->
            val inConf = leg.callId in conferenceCallIds && conferenceCallIds.count { id ->
                nonWaitingLegs.any { it.callId == id }
            } >= 2
            leg.copy(
                inConference = inConf,
                canSplit = inConf,
                canDrop = true
            )
        }

        val confParticipants = normalizedLegs.filter { it.inConference }
        val isInConference = confParticipants.size >= 2

        val primaryLeg = when {
            focusCallId != null && normalizedLegs.any { it.callId == focusCallId } ->
                normalizedLegs.first { it.callId == focusCallId }
            else ->
                normalizedLegs.firstOrNull { !it.isOnHold && it.state == CallState.CONFIRMED }
                    ?: normalizedLegs.firstOrNull { !it.isOnHold }
                    ?: normalizedLegs.firstOrNull()
        }

        val secondaryHeldLeg = when {
            isInConference && primaryLeg != null && !primaryLeg.inConference -> {
                // User split a private 1:1 call out of the conference or is dialing a new leg;
                // show the held conference (represented by its lead participant) in the top pill.
                confParticipants.firstOrNull()
            }
            else -> {
                val otherNonConf = normalizedLegs.filter {
                    it.callId != primaryLeg?.callId && !it.inConference
                }
                otherNonConf.firstOrNull { it.isOnHold } ?: otherNonConf.firstOrNull()
            }
        }

        val isConferenceOnHold = isInConference && confParticipants.all { it.isOnHold }
        val anyConfirmed = normalizedLegs.any { it.state == CallState.CONFIRMED }
        val canAddCall = anyConfirmed && liveLegs.size < MAX_SIP_CALLS && callWaitingLeg == null

        val hasNonConfConfirmed = normalizedLegs.any { !it.inConference && it.state == CallState.CONFIRMED }
        val canMerge = if (isInConference) {
            hasNonConfConfirmed && normalizedLegs.any { !it.inConference }
        } else {
            normalizedLegs.count { it.state == CallState.CONFIRMED } >= 2
        }

        val canSwap = secondaryHeldLeg != null && primaryLeg != null && (
            !isInConference || !primaryLeg.inConference
            ) && (
            primaryLeg.state == CallState.CONFIRMED || secondaryHeldLeg.state == CallState.CONFIRMED
            )

        val allAnnotatedLegs = buildList {
            addAll(normalizedLegs)
            if (callWaitingLeg != null) {
                add(callWaitingLeg.copy(inConference = false, canSplit = false, canDrop = true))
            }
        }

        return ConferenceUiState(
            transport = CallTransport.SIP,
            legs = allAnnotatedLegs,
            primaryLeg = primaryLeg,
            secondaryHeldLeg = secondaryHeldLeg,
            callWaitingLeg = callWaitingLeg,
            conferenceParticipants = confParticipants,
            isInConference = isInConference,
            isConferenceOnHold = isConferenceOnHold,
            canAddCall = canAddCall,
            canMerge = canMerge,
            canSwap = canSwap,
            canManageParticipants = isInConference,
            conferenceSplitSupported = true,
            conferenceDropSupported = true
        )
    }

    fun buildSimConferenceState(
        standaloneLegs: List<CallLegInfo>,
        conferenceParticipants: List<CallLegInfo>,
        isConferenceOnHold: Boolean,
        telecomCanMerge: Boolean,
        telecomCanSwap: Boolean,
        callWaitingLeg: CallLegInfo?
    ): ConferenceUiState {
        val liveStandalone = standaloneLegs.filter { isLegLive(it) && it.callId != callWaitingLeg?.callId }
        val liveParticipants = conferenceParticipants.filter(::isLegLive)
        val isInConference = liveParticipants.isNotEmpty()
        if (!isInConference && liveStandalone.isEmpty() && callWaitingLeg == null) {
            return ConferenceUiState()
        }

        // Primary focus: active unheld standalone leg (if calling/holding/private) OR active conference leg.
        val unheldStandalone = liveStandalone.firstOrNull { !it.isOnHold }
        val primaryLeg = when {
            unheldStandalone != null -> unheldStandalone
            isInConference && !isConferenceOnHold -> liveParticipants.first()
            liveStandalone.isNotEmpty() -> liveStandalone.first()
            isInConference -> liveParticipants.first()
            else -> callWaitingLeg
        }

        val secondaryHeldLeg = when {
            isInConference && primaryLeg != null && !primaryLeg.inConference -> liveParticipants.first()
            isInConference && liveStandalone.isNotEmpty() -> liveStandalone.first()
            liveStandalone.size >= 2 -> liveStandalone.firstOrNull { it.callId != primaryLeg?.callId }
            else -> null
        }

        val anyConfirmed = isInConference || liveStandalone.any { it.state == CallState.CONFIRMED }
        val totalLiveCount = liveStandalone.size + liveParticipants.size + if (callWaitingLeg != null) 1 else 0
        val canAddCall = anyConfirmed && callWaitingLeg == null && totalLiveCount < 5

        val splitSupported = liveParticipants.any { it.canSplit }
        val dropSupported = liveParticipants.any { it.canDrop }

        val allLegs = buildList {
            addAll(liveParticipants)
            addAll(liveStandalone)
            if (callWaitingLeg != null) add(callWaitingLeg)
        }

        val showConferenceForeground = isInConference && (
            primaryLeg == null || primaryLeg.inConference || !isConferenceOnHold
            )

        return ConferenceUiState(
            transport = CallTransport.SIM,
            legs = allLegs,
            primaryLeg = primaryLeg,
            secondaryHeldLeg = secondaryHeldLeg,
            callWaitingLeg = callWaitingLeg,
            conferenceParticipants = liveParticipants,
            isInConference = showConferenceForeground,
            isConferenceOnHold = isInConference && isConferenceOnHold,
            canAddCall = canAddCall,
            canMerge = telecomCanMerge && (liveStandalone.size >= 2 || (isInConference && liveStandalone.isNotEmpty())),
            canSwap = telecomCanSwap || (secondaryHeldLeg != null && primaryLeg != null &&
                (primaryLeg.state == CallState.CONFIRMED || secondaryHeldLeg.state == CallState.CONFIRMED)),
            canManageParticipants = isInConference,
            conferenceSplitSupported = splitSupported,
            conferenceDropSupported = dropSupported
        )
    }

    fun formatConferenceTitle(participants: List<CallLegInfo>): String {
        val count = participants.size
        return if (count >= 2) "Conference ($count)" else "Conference Call"
    }

    fun formatParticipantNamesSummary(participants: List<CallLegInfo>): String {
        val names = participants.map { leg ->
            leg.remoteDisplayName.ifBlank {
                leg.remoteUri.removePrefix("sip:").removePrefix("sips:").substringBefore("@")
            }.ifBlank { "Participant" }
        }
        return when {
            names.isEmpty() -> ""
            names.size <= 2 -> names.joinToString(", ")
            else -> "${names[0]}, ${names[1]} +${names.size - 2}"
        }
    }

    fun formatOngoingConferenceNotification(
        session: CallSession,
        conferenceState: ConferenceUiState
    ): CallPresentationPolicy.OngoingNotificationText {
        val waiting = conferenceState.callWaitingLeg
        val held = conferenceState.secondaryHeldLeg
        return when {
            conferenceState.isInConference && conferenceState.conferenceParticipants.size >= 2 -> {
                val title = formatConferenceTitle(conferenceState.conferenceParticipants)
                val summary = formatParticipantNamesSummary(conferenceState.conferenceParticipants)
                val waitingSuffix = if (waiting != null) " • Call waiting" else ""
                val holdPrefix = if (conferenceState.isConferenceOnHold) "On Hold • " else ""
                CallPresentationPolicy.OngoingNotificationText(
                    callerTitle = title,
                    secondaryLine = "$holdPrefix$summary$waitingSuffix".trim()
                )
            }
            held != null -> {
                val base = CallPresentationPolicy.formatOngoingCallNotificationText(session)
                val heldName = held.remoteDisplayName.ifBlank { held.remoteUri.removePrefix("sip:").substringBefore("@") }
                CallPresentationPolicy.OngoingNotificationText(
                    callerTitle = base.callerTitle,
                    secondaryLine = "${base.secondaryLine} • Hold: $heldName"
                )
            }
            else -> CallPresentationPolicy.formatOngoingCallNotificationText(session)
        }
    }
}
