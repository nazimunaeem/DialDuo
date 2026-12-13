package com.ipdial.service

internal object SipPushWakeParser {

    fun isIncomingCallWakePayload(data: Map<String, String>): Boolean {
        if (data.isEmpty()) return true
        val type = (data["type"] ?: data["event"] ?: data["action"] ?: "").trim().lowercase()
        if (type.isEmpty()) return true
        return type in setOf("incoming_call", "call", "wake", "sip_wake", "push_call")
    }

    fun extractCallerInfo(
        data: Map<String, String>,
        notificationTitle: String? = null
    ): Pair<String, String> {
        val callerName = (
            data["caller_name"]
                ?: data["callerName"]
                ?: data["display_name"]
                ?: notificationTitle
                ?: ""
            ).trim()
        val callerNumber = (
            data["caller"]
                ?: data["from"]
                ?: data["caller_number"]
                ?: data["number"]
                ?: ""
            ).trim()
        return callerName to callerNumber
    }
}
