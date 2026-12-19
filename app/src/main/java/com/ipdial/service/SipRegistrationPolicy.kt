package com.ipdial.service

import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.SipAccount

/**
 * Pure, testable decision logic for SIP account registration status classification,
 * config diffing, retry backoff, and network-transition detection.
 */
object SipRegistrationPolicy {

    const val REGISTERING_STUCK_TIMEOUT_MS = 45_000L
    const val NETWORK_CHANGE_DEBOUNCE_MS = 600L
    const val RESUME_REFRESH_MIN_INTERVAL_MS = 15_000L

    data class AccountNatRewritePolicy(
        val contactRewriteUse: Int,
        val viaRewriteUse: Int,
        val contactUseSrcPort: Int,
        val sipOutboundUse: Int,
        val udpKeepAliveIntervalSec: Int
    )

    /**
     * PJSIP 2.5.0 calls acc_check_nat_addr() whenever contactRewriteUse != 0 and
     * aborts the process with SIGABRT on `pj_assert(contact_hdr != NULL)` in
     * pjsua_acc.c:1628 if a registrar/middlebox omits/alters Contact or a mobile
     * interface transition occurs mid-REGISTER. Disabling contactRewriteUse skips
     * acc_check_nat_addr() completely while viaRewriteUse + contactUseSrcPort +
     * 15s UDP keep-alives maintain NAT pinhole routing via Via received/rport.
     */
    fun resolveAccountNatRewritePolicy(): AccountNatRewritePolicy = AccountNatRewritePolicy(
        contactRewriteUse = 0,
        viaRewriteUse = 1,
        contactUseSrcPort = 1,
        sipOutboundUse = 0,
        udpKeepAliveIntervalSec = 15
    )

    fun shouldRefreshRegisteredOnResume(
        lastHealthyAtMs: Long?,
        nowMs: Long,
        minIntervalMs: Long = RESUME_REFRESH_MIN_INTERVAL_MS
    ): Boolean {
        if (lastHealthyAtMs == null || lastHealthyAtMs <= 0L) return true
        return (nowMs - lastHealthyAtMs) >= minIntervalMs
    }

    private val enumValueRegex = Regex("""value\s+(-?\d+)""", RegexOption.IGNORE_CASE)

    /**
     * Safely resolves a SIP status code from PJSIP's SWIG enum or exception message.
     * SWIG's `swigToEnum` throws `IllegalArgumentException("No enum ... with value XXX")`
     * when a server returns a non-standard SIP code (e.g. 488/502/599), which previously
     * collapsed the status code to 0 (`REGISTERING`).
     */
    fun extractSipStatusCode(rawEnumValue: Int?, exceptionMessage: String? = null): Int {
        if (rawEnumValue != null && rawEnumValue > 0) return rawEnumValue
        if (!exceptionMessage.isNullOrBlank()) {
            val match = enumValueRegex.find(exceptionMessage)
            val parsed = match?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (parsed != null && parsed > 0) return parsed
        }
        return rawEnumValue ?: 0
    }

    fun isPermanentAuthFailure(statusCode: Int): Boolean =
        statusCode == 401 || statusCode == 403

    fun isTransientTransportFailure(statusCode: Int, regLastErr: Int = 0): Boolean =
        statusCode == 0 ||
            statusCode == 408 ||
            statusCode == 502 ||
            statusCode == 503 ||
            statusCode == 504 ||
            regLastErr != 0

    fun classifyRegistrationOutcome(
        statusCode: Int,
        isActive: Boolean,
        regLastErr: Int = 0,
        reason: String = ""
    ): RegStatus = when {
        isPermanentAuthFailure(statusCode) -> RegStatus.ERROR
        statusCode == 423 -> RegStatus.REGISTERING
        statusCode >= 300 -> RegStatus.ERROR
        isActive && (statusCode == 0 || statusCode in 200..299) -> RegStatus.REGISTERED
        !isActive && statusCode in 200..299 -> RegStatus.UNREGISTERED
        !isActive && statusCode == 0 && (regLastErr != 0 || looksLikeFailureReason(reason)) -> RegStatus.ERROR
        statusCode == 0 || statusCode in 100..199 -> RegStatus.REGISTERING
        else -> RegStatus.UNREGISTERED
    }

    private fun looksLikeFailureReason(reason: String): Boolean {
        if (reason.isBlank()) return false
        val lower = reason.lowercase()
        return lower.contains("timeout") ||
            lower.contains("timed out") ||
            lower.contains("fail") ||
            lower.contains("error") ||
            lower.contains("reset") ||
            lower.contains("refused") ||
            lower.contains("unreachable") ||
            lower.contains("unavailable") ||
            lower.contains("resolve") ||
            lower.contains("dns") ||
            lower.contains("tls") ||
            lower.contains("network") ||
            lower.contains("connection") ||
            lower.contains("host not found")
    }

    fun formatRegistrationErrorReason(
        statusCode: Int,
        regLastErr: Int,
        rawReason: String,
        nativeErrText: String = ""
    ): String {
        val cleanRaw = rawReason.trim()
        val cleanNative = nativeErrText.trim()
        val combinedLower = "$cleanRaw $cleanNative".lowercase()

        return when {
            statusCode == 408 -> "Server not responding (408 timeout)"
            statusCode == 502 || statusCode == 503 || statusCode == 504 ->
                if (cleanRaw.isNotBlank() && !cleanRaw.equals("Service Unavailable", ignoreCase = true)) {
                    "Server unavailable ($statusCode: $cleanRaw)"
                } else {
                    "Server unavailable ($statusCode)"
                }
            regLastErr == 70018 || combinedLower.contains("resolve") || combinedLower.contains("host not found") || combinedLower.contains("dns") ->
                "Server DNS unreachable — retrying"
            regLastErr == 120111 || combinedLower.contains("refused") ->
                "Server unavailable (connection refused)"
            regLastErr == 120101 || regLastErr == 120113 || combinedLower.contains("unreachable") ->
                "Server unreachable — retrying"
            combinedLower.contains("timed out") || combinedLower.contains("timeout") ->
                "Connection timed out — server may be down"
            cleanRaw.isNotBlank() -> cleanRaw
            cleanNative.isNotBlank() -> cleanNative
            regLastErr != 0 -> "Server/network error ($regLastErr)"
            else -> ""
        }
    }

    fun computeRetryDelayMs(attempt: Int): Long = when {
        attempt <= 1 -> 5_000L
        attempt == 2 -> 10_000L
        attempt == 3 -> 20_000L
        else -> 30_000L
    }

    /**
     * Avoid tearing down PJSIP sockets/transports on every server-down retry when the
     * device's network interface has not changed. Rebuild immediately only if transports
     * are actually marked dirty, or periodically (every 3rd failure when no other account
     * is healthy) to escape silent carrier NAT port blackholes.
     */
    fun shouldRebuildTransportsOnRetry(
        attempt: Int,
        transportDirty: Boolean,
        hasActiveCall: Boolean,
        otherHealthyRegistered: Boolean,
        isTransientTransportFailure: Boolean
    ): Boolean {
        if (hasActiveCall) return false
        if (transportDirty) return true
        if (!isTransientTransportFailure) return false
        if (otherHealthyRegistered) {
            return attempt >= 3 && attempt % 3 == 0
        }
        return attempt >= 2 && attempt % 2 == 0
    }

    fun shouldPreferIpv6OnAttempt(
        isIpv6Literal: Boolean,
        isIpv6Only: Boolean,
        isDualStack: Boolean,
        retryAttempt: Int
    ): Boolean {
        if (isIpv6Literal || isIpv6Only) return true
        if (isDualStack && retryAttempt > 0) {
            return retryAttempt % 2 == 1
        }
        return false
    }

    fun shouldEnableMediaIpv6(usingIpv6Transport: Boolean): Boolean = usingIpv6Transport

    fun summarizeSdpAddressLines(sdp: String?): String {
        if (sdp.isNullOrBlank()) return "none"
        val relevant = sdp.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("c=") || it.startsWith("m=") }
            .take(6)
            .toList()
        return if (relevant.isEmpty()) "none" else relevant.joinToString(" | ")
    }

    fun shouldForceRecreateOnRetry(
        attempt: Int,
        isLiveInEngine: Boolean,
        isTransientTransportFailure: Boolean
    ): Boolean {
        if (!isLiveInEngine) return true
        return isTransientTransportFailure && attempt >= 2 && attempt % 2 == 0
    }

    fun shouldWakeRetryOnResume(
        source: String,
        regStatus: RegStatus,
        isAuthFailed: Boolean
    ): Boolean {
        if (isAuthFailed || regStatus != RegStatus.ERROR) return false
        return source == "resume check" ||
            source == "transport disconnected"
    }

    fun shouldRecoverAfterCallEnded(
        transportDirty: Boolean,
        hasRecoverableNonRegisteredAccount: Boolean
    ): Boolean = transportDirty || hasRecoverableNonRegisteredAccount

    fun isRegisteringStuck(
        startedAtMs: Long?,
        nowMs: Long,
        timeoutMs: Long = REGISTERING_STUCK_TIMEOUT_MS
    ): Boolean {
        if (startedAtMs == null || startedAtMs <= 0L) return false
        return (nowMs - startedAtMs) >= timeoutMs
    }

    /**
     * Returns true when an enabled account needs recovery on a network callback or health check.
     * In-flight registrations that are live in the engine and within [REGISTERING_STUCK_TIMEOUT_MS]
     * are allowed to complete without being torn down or reset back to 0ms.
     */
    fun needsNetworkRecovery(
        regStatus: RegStatus,
        isLiveInEngine: Boolean,
        isAuthFailed: Boolean,
        registeringSinceMs: Long?,
        nowMs: Long,
        stuckTimeoutMs: Long = REGISTERING_STUCK_TIMEOUT_MS
    ): Boolean {
        if (isAuthFailed) return false
        if (!isLiveInEngine) return true
        return when (regStatus) {
            RegStatus.REGISTERED -> false
            RegStatus.REGISTERING -> isRegisteringStuck(registeringSinceMs, nowMs, stuckTimeoutMs)
            RegStatus.ERROR, RegStatus.UNREGISTERED -> true
        }
    }

    fun hasAccountRegistrationConfigChanged(prev: SipAccount?, next: SipAccount): Boolean {
        if (prev == null) return true
        return prev.username != next.username ||
            (prev.authUsername ?: "") != (next.authUsername ?: "") ||
            prev.password != next.password ||
            prev.domain != next.domain ||
            prev.proxy != next.proxy ||
            prev.port != next.port ||
            prev.transport != next.transport ||
            prev.codec != next.codec ||
            prev.enabledCodecs != next.enabledCodecs ||
            prev.ecEnabled != next.ecEnabled ||
            prev.nsEnabled != next.nsEnabled ||
            prev.agcEnabled != next.agcEnabled
    }

    data class NetworkTransitionAction(
        val shouldRecover: Boolean,
        val shouldRebuildTransports: Boolean
    )

    /**
     * Evaluates whether a default-network callback snapshot requires registration recovery
     * and whether PJSIP transports/sockets must be closed and recreated.
     *
     * Key Android handover case (Wi-Fi -> SIM cellular data):
     * `onLost(wifi)` frequently runs slightly before cellular becomes default, creating a brief
     * offline gap (`lastFullKey == null`). Preserving `lastTransportSignature` plus setting
     * `hasPendingTransportDirty = true` ensures that when SIM data arrives, we still recognize
     * the interface change and rebuild dead Wi-Fi sockets before re-registering.
     */
    fun evaluateNetworkTransition(
        lastTransportSignature: String?,
        lastFullKey: String?,
        nextTransportSignature: String?,
        nextFullKey: String?,
        isOnline: Boolean,
        hasUnregisteredOrMissingAccount: Boolean,
        hasPendingTransportDirty: Boolean
    ): NetworkTransitionAction {
        if (!isOnline || nextTransportSignature.isNullOrBlank() || nextFullKey.isNullOrBlank()) {
            return NetworkTransitionAction(shouldRecover = false, shouldRebuildTransports = false)
        }
        val interfaceChanged = lastTransportSignature != null && lastTransportSignature != nextTransportSignature
        if (interfaceChanged || hasPendingTransportDirty) {
            return NetworkTransitionAction(shouldRecover = true, shouldRebuildTransports = true)
        }
        if (lastFullKey == null) {
            return NetworkTransitionAction(
                shouldRecover = hasUnregisteredOrMissingAccount,
                shouldRebuildTransports = false
            )
        }
        if (lastFullKey != nextFullKey) {
            // e.g. NET_CAPABILITY_VALIDATED flipped false -> true on the exact same interface/IPs/DNS.
            // If accounts already registered cleanly, do not tear down working sockets;
            // if any account failed/stalled while unvalidated, rebuild transports and retry.
            return if (hasUnregisteredOrMissingAccount) {
                NetworkTransitionAction(shouldRecover = true, shouldRebuildTransports = true)
            } else {
                NetworkTransitionAction(shouldRecover = false, shouldRebuildTransports = false)
            }
        }
        return NetworkTransitionAction(
            shouldRecover = hasUnregisteredOrMissingAccount,
            shouldRebuildTransports = false
        )
    }

    fun shouldReconnectOnNetworkTransition(
        prevNetworkKey: String?,
        nextNetworkKey: String?,
        isOnline: Boolean,
        hasUnregisteredOrMissingAccount: Boolean
    ): Boolean {
        if (!isOnline || nextNetworkKey.isNullOrBlank()) return false
        if (prevNetworkKey == null) return hasUnregisteredOrMissingAccount
        if (prevNetworkKey != nextNetworkKey) return true
        return hasUnregisteredOrMissingAccount
    }

    /**
     * Strips accidental URI schemes (`sip:`/`sips:`), user info (`user@`), path/query/params
     * (`;transport=tcp`, `/...`), and whitespace from a SIP domain/host string, extracting any
     * embedded `:port` when [explicitPort] is absent.
     */
    fun sanitizeDomainAndPort(rawDomain: String, explicitPort: Int?): Pair<String, Int?> {
        var cleaned = rawDomain.trim()
        cleaned = stripSipSchemePrefix(cleaned)
        cleaned = cleaned
            .substringBefore(';')
            .substringBefore('?')
            .substringBefore('/')
            .trim()
        if (cleaned.contains('@')) {
            cleaned = cleaned.substringAfterLast('@').trim()
        }
        cleaned = cleaned.filter { !it.isWhitespace() }

        var parsedPort: Int? = null
        val host: String
        if (cleaned.startsWith("[")) {
            val closeIdx = cleaned.indexOf(']')
            if (closeIdx > 0) {
                host = cleaned.substring(0, closeIdx + 1)
                val remainder = cleaned.substring(closeIdx + 1)
                if (remainder.startsWith(":")) {
                    parsedPort = remainder.substring(1).toIntOrNull()?.takeIf { it in 1..65535 }
                }
            } else {
                host = cleaned
            }
        } else if (cleaned.count { it == ':' } > 1) {
            host = "[$cleaned]"
        } else if (cleaned.contains(':')) {
            val firstColon = cleaned.indexOf(':')
            host = cleaned.substring(0, firstColon)
            parsedPort = cleaned.substring(firstColon + 1).toIntOrNull()?.takeIf { it in 1..65535 }
        } else {
            host = cleaned
        }

        val resolvedPort = explicitPort?.takeIf { it in 1..65535 } ?: parsedPort
        return host to resolvedPort
    }

    fun isIpv4Literal(host: String): Boolean {
        val clean = host.trim().removePrefix("[").removeSuffix("]")
        if (clean.isEmpty()) return false
        val parts = clean.split('.')
        return parts.size == 4 && parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all { it.isDigit() } &&
                (part.toIntOrNull()?.let { it in 0..255 } == true)
        }
    }

    fun isIpv6Literal(host: String): Boolean {
        val clean = host.trim().removePrefix("[").removeSuffix("]").substringBefore('%')
        if (clean.count { it == ':' } < 2) return false
        return clean.all { ch -> ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F' || ch == ':' || ch == '.' }
    }

    fun isIpAddressLiteral(host: String): Boolean = isIpv4Literal(host) || isIpv6Literal(host)

    fun formatHostForUri(host: String): String {
        val clean = host.trim()
        if (clean.isEmpty()) return ""
        return if (isIpv6Literal(clean) && !clean.startsWith("[")) {
            "[$clean]"
        } else {
            clean
        }
    }

    /**
     * Strips accidental `sip:`/`sips:` scheme prefixes, `user@` parts, and whitespace from an
     * outbound proxy host string while preserving optional `;lr` / `;transport=` parameters.
     */
    fun sanitizeProxyHost(rawProxy: String): String {
        var cleaned = rawProxy.trim()
        if (cleaned.isEmpty()) return ""
        cleaned = stripSipSchemePrefix(cleaned)
        if (cleaned.contains('@')) {
            cleaned = cleaned.substringAfterLast('@')
        }
        return cleaned.filter { !it.isWhitespace() }
    }

    private fun stripSipSchemePrefix(value: String): String = when {
        value.startsWith("sips:", ignoreCase = true) -> value.substring(5)
        value.startsWith("sip:", ignoreCase = true) -> value.substring(4)
        else -> value
    }
}
