package com.ipdial.service

/**
 * Pure state machine governing when DialDuo posts a "Back Online" notification
 * after recovering from an actual offline period, avoiding spurious alerts on
 * minor Wi-Fi <-> cellular handoffs or app cold starts when already online.
 */
class SipOnlineNotificationPolicy(
    private val minOfflineGapMs: Long = DEFAULT_MIN_OFFLINE_GAP_MS
) {
    companion object {
        const val DEFAULT_MIN_OFFLINE_GAP_MS = 2_000L
        const val WAIT_FOR_SIP_REGISTRATION_MS = 8_000L

        fun formatBackOnlineMessage(
            registeredAccountLabels: List<String>,
            hasEnabledSipAccounts: Boolean
        ): Pair<String, String> {
            val cleanLabels = registeredAccountLabels.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            return when {
                cleanLabels.isNotEmpty() -> {
                    val summary = if (cleanLabels.size == 1) {
                        "${cleanLabels.first()} connected"
                    } else {
                        "${cleanLabels.joinToString(", ")} connected"
                    }
                    "Back Online — Ready for Calls" to "Internet restored • $summary"
                }
                hasEnabledSipAccounts -> {
                    "Back Online" to "Internet connection restored — reconnecting SIP lines…"
                }
                else -> {
                    "Back Online" to "Internet connection restored"
                }
            }
        }
    }

    enum class OnlineTriggerAction {
        NONE,
        NOTIFY_NOW,
        WAIT_FOR_SIP_REGISTRATION
    }

    private var isCurrentlyOffline = false
    private var wentOfflineAtMs: Long? = null
    private var pendingNotificationForCycle = false
    private var awaitingSipReg = false

    @Synchronized
    fun onConnectivityChanged(isOnline: Boolean, nowMs: Long) {
        if (!isOnline) {
            if (!isCurrentlyOffline) {
                isCurrentlyOffline = true
                wentOfflineAtMs = nowMs
                pendingNotificationForCycle = false
                awaitingSipReg = false
            }
        } else {
            if (isCurrentlyOffline) {
                isCurrentlyOffline = false
                val offlineSince = wentOfflineAtMs
                wentOfflineAtMs = null
                if (offlineSince != null && (nowMs - offlineSince) >= minOfflineGapMs) {
                    pendingNotificationForCycle = true
                }
            }
        }
    }

    @Synchronized
    fun evaluateConnectedAction(
        hasEnabledSipAccounts: Boolean,
        hasAnyRegisteredAccount: Boolean,
        notifyEnabled: Boolean
    ): OnlineTriggerAction {
        if (!notifyEnabled) {
            pendingNotificationForCycle = false
            awaitingSipReg = false
            return OnlineTriggerAction.NONE
        }
        if (!pendingNotificationForCycle) {
            return OnlineTriggerAction.NONE
        }
        if (!hasEnabledSipAccounts || hasAnyRegisteredAccount) {
            pendingNotificationForCycle = false
            awaitingSipReg = false
            return OnlineTriggerAction.NOTIFY_NOW
        }
        awaitingSipReg = true
        return OnlineTriggerAction.WAIT_FOR_SIP_REGISTRATION
    }

    @Synchronized
    fun onSipAccountRegistered(notifyEnabled: Boolean): Boolean {
        if (!notifyEnabled) {
            pendingNotificationForCycle = false
            awaitingSipReg = false
            return false
        }
        if (pendingNotificationForCycle && awaitingSipReg) {
            pendingNotificationForCycle = false
            awaitingSipReg = false
            return true
        }
        return false
    }

    @Synchronized
    fun onSipWaitTimeout(notifyEnabled: Boolean): Boolean {
        if (!notifyEnabled) {
            pendingNotificationForCycle = false
            awaitingSipReg = false
            return false
        }
        if (pendingNotificationForCycle && awaitingSipReg) {
            pendingNotificationForCycle = false
            awaitingSipReg = false
            return true
        }
        return false
    }
}
