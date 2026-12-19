package com.ipdial.service.sim

import android.os.Bundle
import android.telecom.Call
import android.telecom.Connection

/**
 * Pure and Telecom-facing helpers for detecting forwarded cellular (SIM) calls.
 *
 * Android exposes two main forwarding signals depending on carrier, IMS stack, and OEM:
 * 1. [Connection.EXTRA_LAST_FORWARDED_NUMBER] in [Call.Details.getExtras],
 *    [Call.Details.getIntentExtras], or connection-event extras (typically an
 *    `ArrayList<String>`, occasionally `Array<String>` or `String`).
 * 2. Telephony connection event `"android.telephony.event.EVENT_CALL_FORWARDED"`,
 *    emitted via [Call.Callback.onConnectionEvent] when a forwarding supplementary
 *    service notification is received.
 */
object CallForwardingHelper {

    const val EVENT_CALL_FORWARDED = "android.telephony.event.EVENT_CALL_FORWARDED"
    const val EXTRA_LAST_FORWARDED_NUMBER = Connection.EXTRA_LAST_FORWARDED_NUMBER

    data class ForwardingSignal(
        val isForwarded: Boolean,
        val forwardedNumber: String = ""
    )

    fun extractFromDetails(details: Call.Details?): ForwardingSignal {
        if (details == null) return ForwardingSignal(isForwarded = false)
        val fromExtras = try {
            extractForwardedNumberFromBundle(details.extras)
        } catch (_: Throwable) {
            ""
        }
        val fromIntentExtras = if (fromExtras.isBlank()) {
            try {
                extractForwardedNumberFromBundle(details.intentExtras)
            } catch (_: Throwable) {
                ""
            }
        } else {
            ""
        }
        val number = fromExtras.ifBlank { fromIntentExtras }
        return ForwardingSignal(
            isForwarded = number.isNotBlank(),
            forwardedNumber = number
        )
    }

    fun isForwardedFromDetails(details: Call.Details?): Boolean =
        extractFromDetails(details).isForwarded

    fun extractForwardedNumber(details: Call.Details?): String =
        extractFromDetails(details).forwardedNumber

    fun extractFromConnectionEvent(event: String?, extras: Bundle?): ForwardingSignal {
        val number = extractForwardedNumberFromBundle(extras)
        val flaggedByEvent = isForwardedEventName(event)
        return ForwardingSignal(
            isForwarded = flaggedByEvent || number.isNotBlank(),
            forwardedNumber = number
        )
    }

    fun isForwardedConnectionEvent(event: String?, extras: Bundle?): Boolean =
        extractFromConnectionEvent(event, extras).isForwarded

    fun isForwardedEventName(event: String?): Boolean =
        event?.trim() == EVENT_CALL_FORWARDED

    fun extractForwardedNumberFromBundle(extras: Bundle?): String {
        if (extras == null) return ""
        val hasKey = try {
            extras.containsKey(EXTRA_LAST_FORWARDED_NUMBER)
        } catch (_: Throwable) {
            false
        }
        if (!hasKey) return ""

        val listValue = runCatching {
            extras.getStringArrayList(EXTRA_LAST_FORWARDED_NUMBER)
        }.getOrNull()
        extractFirstNonBlankNumber(listValue).takeIf { it.isNotBlank() }?.let { return it }

        val arrayValue = runCatching {
            extras.getStringArray(EXTRA_LAST_FORWARDED_NUMBER)
        }.getOrNull()
        extractFirstNonBlankNumber(arrayValue).takeIf { it.isNotBlank() }?.let { return it }

        val stringValue = runCatching {
            extras.getString(EXTRA_LAST_FORWARDED_NUMBER)
        }.getOrNull()
        return extractFirstNonBlankNumber(stringValue)
    }

    fun extractFirstNonBlankNumber(value: Any?): String = when (value) {
        is String -> value.trim()
        is Iterable<*> -> value.asSequence()
            .filterIsInstance<String>()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
        is Array<*> -> value.asSequence()
            .filterIsInstance<String>()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
        else -> ""
    }

    fun mergeForwardingState(
        currentForwarded: Boolean,
        currentNumber: String,
        incoming: ForwardingSignal
    ): ForwardingSignal {
        val mergedForwarded = currentForwarded || incoming.isForwarded
        val mergedNumber = incoming.forwardedNumber.trim().ifBlank { currentNumber.trim() }
        return ForwardingSignal(
            isForwarded = mergedForwarded,
            forwardedNumber = mergedNumber
        )
    }

    fun badgeText(isForwarded: Boolean): String? =
        if (isForwarded) "Forwarded" else null

    fun detailLabel(isForwarded: Boolean, forwardedNumber: String = ""): String? {
        if (!isForwarded) return null
        val clean = forwardedNumber.trim()
        return if (clean.isNotEmpty()) "Forwarded from $clean" else "Forwarded call"
    }
}
