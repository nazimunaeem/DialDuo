package com.ipdial.service

import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.SipAccount
import com.ipdial.data.model.Transport

/**
 * Pure, testable decision logic for SIP account registration status classification,
 * config diffing, retry backoff, and network-transition detection.
 */
object SipRegistrationPolicy {

    const val REGISTERING_STUCK_TIMEOUT_MS = 45_000L
    const val NETWORK_CHANGE_DEBOUNCE_MS = 600L
    const val OFFLINE_DEBOUNCE_MS = 1_200L
    const val RESUME_REFRESH_MIN_INTERVAL_MS = 15_000L

    enum class NetworkKind {
        OFFLINE,
        WIFI,
        CELLULAR,
        OTHER
    }

    data class AccountNatRewritePolicy(
        val contactRewriteUse: Int,
        val viaRewriteUse: Int,
        val contactUseSrcPort: Int,
        val sipOutboundUse: Int,
        val udpKeepAliveIntervalSec: Int
    )

    data class RegistrationTimingPolicy(
        val timeoutSec: Int,
        val delayBeforeRefreshSec: Int
    )

    /**
     * PJSIP 2.5.0 calls acc_check_nat_addr() whenever contactRewriteUse != 0 and
     * aborts the process with SIGABRT on `pj_assert(contact_hdr != NULL)` in
     * pjsua_acc.c:1628 if a registrar/middlebox omits/alters Contact or a mobile
     * interface transition occurs mid-REGISTER. Disabling contactRewriteUse skips
     * acc_check_nat_addr() completely.
     *
     * On 464XLAT/CLAT or NAT64 mobile networks, carrier NAT64/SIP-ALG middleboxes
     * rewrite Via/received to a synthesized IPv6 literal (e.g. `[64:ff9b::c000:2]`)
     * even when the app socket is IPv4 CLAT (`192.0.0.2`). Leaving viaRewriteUse = 1
     * causes PJSIP to copy that IPv6 Via back into subsequent IPv4 REGISTER/INVITE
     * requests while Contact and destination remain IPv4. Disabling viaRewriteUse on
     * NAT64/CLAT networks preserves address-family consistency while RFC 3581 `;rport`
     * and transport/network-tuned UDP keep-alives maintain symmetric NAT routing
     * without constantly preventing cellular modems from entering idle/DRX.
     */
    fun resolveAccountNatRewritePolicy(
        isNat64OrClatNetwork: Boolean = false,
        transport: Transport = Transport.UDP,
        networkKind: NetworkKind = NetworkKind.OTHER
    ): AccountNatRewritePolicy {
        val udpKaSec = when {
            transport == Transport.TCP || transport == Transport.TLS -> 0
            isNat64OrClatNetwork -> 25
            networkKind == NetworkKind.WIFI -> 45
            networkKind == NetworkKind.CELLULAR -> 30
            else -> 30
        }
        return AccountNatRewritePolicy(
            contactRewriteUse = 0,
            viaRewriteUse = if (isNat64OrClatNetwork) 0 else 1,
            contactUseSrcPort = 1,
            sipOutboundUse = 0,
            udpKeepAliveIntervalSec = udpKaSec
        )
    }

    /**
     * Selects battery-efficient SIP REGISTER expiry and pre-refresh margin based on
     * transport (TCP/TLS holds long-lived sockets; UDP relies on NAT pinhole expiry)
     * and network type (Wi-Fi routers typically retain bindings longer than carrier CGNAT).
     */
    fun resolveRegistrationTimingPolicy(
        transport: Transport = Transport.UDP,
        networkKind: NetworkKind = NetworkKind.OTHER,
        isNat64OrClatNetwork: Boolean = false
    ): RegistrationTimingPolicy = when {
        transport == Transport.TCP || transport == Transport.TLS ->
            RegistrationTimingPolicy(timeoutSec = 600, delayBeforeRefreshSec = 30)
        isNat64OrClatNetwork || networkKind == NetworkKind.CELLULAR ->
            RegistrationTimingPolicy(timeoutSec = 180, delayBeforeRefreshSec = 20)
        networkKind == NetworkKind.WIFI ->
            RegistrationTimingPolicy(timeoutSec = 300, delayBeforeRefreshSec = 25)
        else ->
            RegistrationTimingPolicy(timeoutSec = 240, delayBeforeRefreshSec = 20)
    }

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
        attempt == 4 -> 40_000L
        attempt == 5 -> 80_000L
        attempt == 6 -> 150_000L
        else -> 300_000L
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
        retryAttempt: Int,
        hasNat64Fallback: Boolean = false,
        forceNat64Ipv6: Boolean = false
    ): Boolean {
        if (isIpv6Literal || isIpv6Only || forceNat64Ipv6) return true
        if ((isDualStack || hasNat64Fallback) && retryAttempt > 0) {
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

    /**
     * Returns true for RFC 7335 IPv4 service-continuity addresses (`192.0.0.0/29`),
     * used locally by Android 464XLAT (`clatd`) on IPv6-only cellular networks
     * (commonly `192.0.0.2` or `192.0.0.4`).
     */
    fun isClatIpv4Address(host: String): Boolean {
        val clean = host.trim().removePrefix("[").removeSuffix("]")
        if (!isIpv4Literal(clean)) return false
        val octets = clean.split('.').mapNotNull { it.toIntOrNull() }
        return octets.size == 4 &&
            octets[0] == 192 &&
            octets[1] == 0 &&
            octets[2] == 0 &&
            octets[3] in 0..7
    }

    /**
     * Returns true when the active Android network uses 464XLAT/CLAT, advertises a
     * NAT64 prefix, or has only global IPv6 connectivity without a native IPv4 address.
     */
    fun isNat64OrClatLink(
        linkAddressHosts: Collection<String>,
        hasNat64Prefix: Boolean
    ): Boolean {
        if (hasNat64Prefix) return true
        var hasNativeIpv4 = false
        var hasGlobalIpv6 = false
        for (raw in linkAddressHosts) {
            val clean = raw.trim().removePrefix("[").removeSuffix("]").substringBefore('%')
            if (clean.isEmpty()) continue
            when {
                isClatIpv4Address(clean) -> return true
                isIpv4Literal(clean) -> {
                    if (!clean.startsWith("127.")) {
                        hasNativeIpv4 = true
                    }
                }
                isIpv6Literal(clean) -> {
                    val lower = clean.lowercase()
                    if (lower != "::1" && !lower.startsWith("fe80:")) {
                        hasGlobalIpv6 = true
                    }
                }
            }
        }
        return hasGlobalIpv6 && !hasNativeIpv4
    }

    /**
     * Synthesizes an RFC 6052 IPv6 address from a `/96` NAT64 prefix (e.g. `64:ff9b::/96`)
     * and an IPv4 literal (e.g. `103.170.231.10` -> `64:ff9b::67aa:e70a`).
     */
    fun synthesizeNat64Ipv6(nat64Prefix: String?, ipv4Address: String): String? {
        val rawPrefix = nat64Prefix?.trim().orEmpty()
        val cleanIpv4 = ipv4Address.trim().removePrefix("[").removeSuffix("]")
        if (rawPrefix.isEmpty() || !isIpv4Literal(cleanIpv4)) return null

        val prefixParts = rawPrefix.split('/')
        if (prefixParts.size == 2) {
            val prefixLen = prefixParts[1].toIntOrNull() ?: return null
            if (prefixLen != 96) return null
        } else if (prefixParts.size > 2) {
            return null
        }

        val prefixHost = prefixParts[0].trim().removePrefix("[").removeSuffix("]")
        if (!isIpv6Literal(prefixHost)) return null

        val octets = cleanIpv4.split('.').mapNotNull { it.toIntOrNull() }
        if (octets.size != 4) return null

        val highHextet = ((octets[0] shl 8) or octets[1]).toString(16)
        val lowHextet = ((octets[2] shl 8) or octets[3]).toString(16)
        val normalizedPrefix = when {
            prefixHost.endsWith("::") -> prefixHost
            prefixHost.endsWith(":") -> "$prefixHost:"
            else -> {
                val expanded = expandIpv6PrefixHextets(prefixHost) ?: return null
                expanded.take(6).joinToString(":") + ":"
            }
        }
        return "$normalizedPrefix$highHextet:$lowHextet"
    }

    private fun expandIpv6PrefixHextets(ipv6: String): List<String>? {
        val clean = ipv6.substringBefore('%')
        val sides = clean.split("::")
        if (sides.size > 2) return null
        val left = if (sides[0].isEmpty()) emptyList() else sides[0].split(':')
        val right = if (sides.size == 2 && sides[1].isNotEmpty()) sides[1].split(':') else emptyList()
        val missing = 8 - (left.size + right.size)
        if (missing < 0) return null
        val zeros = if (sides.size == 2) List(missing) { "0" } else emptyList()
        val full = left + zeros + right
        if (full.size != 8) return null
        return full.map { it.trimStart('0').ifEmpty { "0" }.lowercase() }
    }

    private val nat64SipLineRegex = Regex(
        """^(?:Via|Contact|c=|o=|a=rtcp:)""",
        RegexOption.IGNORE_CASE
    )
    private val ipv6CandidateRegex = Regex(
        """\[([0-9a-fA-F:]+)]|IN\s+IP6\s+([0-9a-fA-F:]+)|received=([0-9a-fA-F:]+)""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Extracts a NAT64 IPv6 address (e.g. `64:ff9b::67aa:e70a` or `64:ff9b::c000:2`) from
     * a raw SIP message or SDP body when a carrier NAT64/SIP-ALG middlebox rewrites `Via`,
     * `Contact`, `c=`, `o=`, or `a=rtcp:` lines to IPv6.
     */
    fun detectNat64Ipv6Rewrite(rawMessageOrSdp: String?, nat64Prefix: String? = null): String? {
        if (rawMessageOrSdp.isNullOrBlank()) return null
        val matchPrefixes = buildList {
            add("64:ff9b:")
            val clean = nat64Prefix?.trim()?.substringBefore('/')?.trim()?.removePrefix("[")?.removeSuffix("]")
            if (!clean.isNullOrBlank() && isIpv6Literal(clean)) {
                val expanded = expandIpv6PrefixHextets(clean)
                if (expanded != null) {
                    add(expanded.take(3).joinToString(":") + ":")
                    val compactPrefix = clean.substringBefore("::").lowercase()
                    if (compactPrefix.isNotEmpty()) {
                        add("$compactPrefix:")
                    }
                }
            }
        }.distinct()

        for (rawLine in rawMessageOrSdp.lineSequence()) {
            val line = rawLine.trim()
            if (!nat64SipLineRegex.containsMatchIn(line)) continue
            for (match in ipv6CandidateRegex.findAll(line)) {
                val candidate = match.groupValues
                    .drop(1)
                    .firstOrNull { it.isNotBlank() }
                    ?.trim()
                    ?: continue
                if (!isIpv6Literal(candidate)) continue
                val lower = candidate.lowercase()
                if (matchPrefixes.any { lower.startsWith(it) }) {
                    return candidate
                }
                val expandedCandidate = expandIpv6PrefixHextets(lower)
                if (expandedCandidate != null) {
                    val candidateHead = expandedCandidate.take(3).joinToString(":") + ":"
                    if (matchPrefixes.any { it == candidateHead }) {
                        return candidate
                    }
                }
            }
        }
        return null
    }

    /**
     * Returns true when local and remote SDP connection lines (`c=IN IP4` vs `c=IN IP6`)
     * use different IP address families.
     */
    fun hasSdpAddressFamilyMismatch(localSdp: String?, remoteSdp: String?): Boolean {
        if (localSdp.isNullOrBlank() || remoteSdp.isNullOrBlank()) return false
        val localIsV4 = localSdp.contains("IN IP4 ", ignoreCase = true)
        val localIsV6 = localSdp.contains("IN IP6 ", ignoreCase = true)
        val remoteIsV4 = remoteSdp.contains("IN IP4 ", ignoreCase = true)
        val remoteIsV6 = remoteSdp.contains("IN IP6 ", ignoreCase = true)
        return (localIsV4 && !localIsV6 && remoteIsV6 && !remoteIsV4) ||
            (localIsV6 && !localIsV4 && remoteIsV4 && !remoteIsV6)
    }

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
