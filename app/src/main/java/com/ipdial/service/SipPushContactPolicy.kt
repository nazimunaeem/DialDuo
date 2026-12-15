package com.ipdial.service

/**
 * Pure, testable helper for building RFC 8599 SIP Push Notification Contact URI
 * parameters and fallback REGISTER headers from the device's FCM registration token.
 */
object SipPushContactPolicy {
    const val PROVIDER_FCM = "fcm"

    data class PushRegistrationConfig(
        val enabled: Boolean = true,
        val fcmToken: String = "",
        val senderId: String = ""
    ) {
        val sanitizedToken: String get() = sanitizeParamValue(fcmToken)
        val sanitizedSenderId: String get() = sanitizeParamValue(senderId)
        val isActive: Boolean get() = enabled && sanitizedToken.isNotEmpty()
    }

    /**
     * Retains only RFC 3261 `paramchar`-safe characters (`alphanumeric` and `-_.!~*'():+&$/[]`)
     * so quotes, semicolons, whitespace, or angle brackets never break PJSIP Contact URI parsing.
     */
    fun sanitizeParamValue(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.trim().filter { ch ->
            ch.isLetterOrDigit() || ch in "-_.!~*'():+&$/[]"
        }
    }

    /**
     * Builds the RFC 8599 Contact URI parameter suffix for `AccountSipConfig.contactUriParams`,
     * e.g. `;pn-provider=fcm;pn-param=750652547225;pn-prid=<token>`.
     * Returns an empty string when push calls are disabled or no FCM token is available yet.
     */
    fun buildContactUriParams(config: PushRegistrationConfig): String {
        if (!config.isActive) return ""
        return buildString {
            append(";pn-provider=").append(PROVIDER_FCM)
            if (config.sanitizedSenderId.isNotEmpty()) {
                append(";pn-param=").append(config.sanitizedSenderId)
            }
            append(";pn-prid=").append(config.sanitizedToken)
        }
    }

    /**
     * Builds compact SIP REGISTER headers (`X-Push-Provider`, `X-Push-Param`, `X-Push-Token`)
     * used automatically as a fallback if PJSIP rejects `contactUriParams` for exceeding
     * `PJSIP_MAX_URL_SIZE` (e.g. long SIP usernames or IPv6 + TLS Contact URIs).
     */
    fun buildFallbackRegisterHeaders(config: PushRegistrationConfig): List<Pair<String, String>> {
        if (!config.isActive) return emptyList()
        val headers = mutableListOf(
            "X-Push-Provider" to PROVIDER_FCM,
            "X-Push-Token" to config.sanitizedToken
        )
        if (config.sanitizedSenderId.isNotEmpty()) {
            headers.add("X-Push-Param" to config.sanitizedSenderId)
        }
        return headers
    }

    fun hasEffectiveConfigChanged(
        prev: PushRegistrationConfig?,
        next: PushRegistrationConfig
    ): Boolean {
        if (prev == null) return next.isActive
        return buildContactUriParams(prev) != buildContactUriParams(next)
    }

    fun isContactUriTooLongError(error: Throwable): Boolean {
        var cur: Throwable? = error
        while (cur != null) {
            val msg = cur.message.orEmpty()
            if (msg.contains("URI too long", ignoreCase = true) ||
                msg.contains("171039") ||
                msg.contains("PJSIP_EURITOOLONG", ignoreCase = true)
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    const val PUSH_REGISTER_STALL_FALLBACK_MS = 7_000L

    // PJSIP timeout codes that represent remote non-response rather than DNS/unreachable errors.
    private val timeoutErrorCodes = setOf(0, 70009, 170408, 171040)

    /**
     * When a SIP server, carrier SIP ALG, or >1300-byte UDP MTU path drops/rejects
     * REGISTER packets carrying RFC 8599 `pn-*` Contact URI params or push headers,
     * the registration times out with 408 (or fails with 400/414/501).
     * Falling back to a clean standard RFC 3261 Contact URI lets those registrars register.
     */
    fun shouldFallbackToCleanContact(
        statusCode: Int,
        regLastErr: Int,
        usedPushInLastAttempt: Boolean
    ): Boolean {
        if (!usedPushInLastAttempt) return false
        if (statusCode == 408) {
            return regLastErr in timeoutErrorCodes
        }
        if (regLastErr != 0) return false
        return statusCode == 400 || statusCode == 414 || statusCode == 501
    }

    /**
     * Detects when an initial push-annotated REGISTER has received zero SIP replies
     * across multiple UDP retransmissions (0s, 0.5s, 1.5s, 3.5s, 7.5s) so we can fall back
     * promptly to a clean RFC 3261 Contact URI without waiting 32-45s for Timer F.
     */
    fun shouldFallbackStalledPushRegistration(
        usedPushInLastAttempt: Boolean,
        alreadyInCleanFallback: Boolean,
        startedAtMs: Long?,
        nowMs: Long,
        stallTimeoutMs: Long = PUSH_REGISTER_STALL_FALLBACK_MS
    ): Boolean {
        if (!usedPushInLastAttempt || alreadyInCleanFallback) return false
        if (startedAtMs == null || startedAtMs <= 0L) return false
        return (nowMs - startedAtMs) >= stallTimeoutMs
    }

    fun cleanContactAccountKey(account: com.ipdial.data.model.SipAccount): String = buildString {
        append(account.id)
        append('|')
        append(account.domain.trim().lowercase())
        append('|')
        append(account.proxy.trim().lowercase())
        append('|')
        append(account.port ?: "")
        append('|')
        append(account.transport.name)
    }
}
