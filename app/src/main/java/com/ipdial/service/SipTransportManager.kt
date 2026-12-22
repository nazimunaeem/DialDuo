package com.ipdial.service

import android.util.Log
import com.ipdial.data.model.Transport
import org.pjsip.pjsua2.Endpoint
import org.pjsip.pjsua2.TransportConfig
import org.pjsip.pjsua2.pjsip_transport_type_e

class SipTransportManager {
    private val TAG = "SipEngine"

    var udpTransportId = -1
    var tcpTransportId = -1
    var tlsTransportId = -1
    var udp6TransportId = -1
    var tcp6TransportId = -1
    var tls6TransportId = -1

    private var hadUdp = false
    private var hadTcp = false
    private var hadTls = false
    private var hadUdp6 = false
    private var hadTcp6 = false
    private var hadTls6 = false

    private val closedTransportIds = mutableSetOf<Int>()

    @Volatile
    var lastCreateErrorWasTooMany: Boolean = false
        private set

    fun clearLastError() {
        lastCreateErrorWasTooMany = false
    }

    fun getNativeTransportCount(ep: Endpoint): Int = try {
        ep.transportEnum()?.size?.toInt() ?: 0
    } catch (_: Throwable) {
        0
    }

    private fun resolveTransportType(tp: Transport, ipv6: Boolean): pjsip_transport_type_e =
        if (ipv6) {
            when (tp) {
                Transport.UDP -> pjsip_transport_type_e.PJSIP_TRANSPORT_UDP6
                Transport.TCP -> pjsip_transport_type_e.PJSIP_TRANSPORT_TCP6
                Transport.TLS -> pjsip_transport_type_e.PJSIP_TRANSPORT_TLS6
            }
        } else {
            when (tp) {
                Transport.UDP -> pjsip_transport_type_e.PJSIP_TRANSPORT_UDP
                Transport.TCP -> pjsip_transport_type_e.PJSIP_TRANSPORT_TCP
                Transport.TLS -> pjsip_transport_type_e.PJSIP_TRANSPORT_TLS
            }
        }

    private fun findReusableNativeTransportId(
        ep: Endpoint,
        targetType: pjsip_transport_type_e
    ): Int {
        return try {
            val ids = ep.transportEnum() ?: return -1
            for (i in 0 until ids.size.toInt()) {
                val id = ids.get(i)
                if (id in closedTransportIds) continue
                val info = try { ep.transportGetInfo(id) } catch (_: Throwable) { null } ?: continue
                if (info.type == targetType) {
                    return id
                }
            }
            -1
        } catch (_: Throwable) {
            -1
        }
    }

    private fun setTransportId(tp: Transport, ipv6: Boolean, id: Int) {
        if (ipv6) {
            when (tp) {
                Transport.UDP -> udp6TransportId = id
                Transport.TCP -> tcp6TransportId = id
                Transport.TLS -> tls6TransportId = id
            }
        } else {
            when (tp) {
                Transport.UDP -> udpTransportId = id
                Transport.TCP -> tcpTransportId = id
                Transport.TLS -> tlsTransportId = id
            }
        }
    }

    private fun markHadTransport(tp: Transport, ipv6: Boolean) {
        if (ipv6) {
            when (tp) {
                Transport.UDP -> hadUdp6 = true
                Transport.TCP -> hadTcp6 = true
                Transport.TLS -> hadTls6 = true
            }
        } else {
            when (tp) {
                Transport.UDP -> hadUdp = true
                Transport.TCP -> hadTcp = true
                Transport.TLS -> hadTls = true
            }
        }
    }

    /**
     * Create only the transport specified by [tp] (IPv4 or IPv6 when [ipv6] is true).
     * Reuses any matching unclosed native transport already registered with [ep] before
     * allocating a new slot in PJSIP 2.5's fixed transport table (`PJSUA_MAX_TRANSPORTS = 8`).
     */
    fun createTransport(ep: Endpoint, tp: Transport, log: (String, Boolean) -> Unit, ipv6: Boolean = false) {
        lastCreateErrorWasTooMany = false
        try {
            markHadTransport(tp, ipv6)
            val existingId = getTransportId(tp, ipv6)
            if (existingId != -1) return

            val targetType = resolveTransportType(tp, ipv6)
            val reusableId = findReusableNativeTransportId(ep, targetType)
            if (reusableId != -1) {
                setTransportId(tp, ipv6, reusableId)
                log("Reused existing ${if (ipv6) "${tp}6" else tp} transport id=$reusableId", false)
                return
            }

            val cfg = TransportConfig().apply {
                port = 0
                if (tp == Transport.TLS) {
                    // Disable strict TLS verification by default for better compatibility
                    // with common IP-based SIP providers.
                    tlsConfig.verifyServer = false
                    tlsConfig.verifyClient = false
                }
            }
            val newId = ep.transportCreate(targetType, cfg)
            closedTransportIds.remove(newId)
            setTransportId(tp, ipv6, newId)
            log("Created ${if (ipv6) "${tp}6" else tp} transport id=$newId", false)
        } catch (e: Exception) {
            if (isTooManyTransportsError(e)) {
                lastCreateErrorWasTooMany = true
            }
            log("Failed to create ${if (ipv6) "${tp}6" else tp} transport: ${e.message}", true)
        }
    }

    fun getTransportId(tp: Transport, ipv6: Boolean = false): Int =
        if (ipv6) {
            when (tp) {
                Transport.UDP -> udp6TransportId
                Transport.TCP -> tcp6TransportId
                Transport.TLS -> tls6TransportId
            }
        } else {
            when (tp) {
                Transport.UDP -> udpTransportId
                Transport.TCP -> tcpTransportId
                Transport.TLS -> tlsTransportId
            }
        }

    fun createTransports(ep: Endpoint, log: (String, Boolean) -> Unit) {
        createTransport(ep, Transport.UDP, log)
        createTransport(ep, Transport.TCP, log)
        createTransport(ep, Transport.TLS, log)
    }

    fun closeTransports(ep: Endpoint, log: (String, Boolean) -> Unit) {
        fun closeOne(label: String, id: Int) {
            if (id == -1) return
            closedTransportIds.add(id)
            try {
                ep.transportClose(id)
            } catch (e: Throwable) {
                log("close $label transport failed: ${e.message}", true)
            }
        }
        closeOne("UDP", udpTransportId); udpTransportId = -1
        closeOne("TCP", tcpTransportId); tcpTransportId = -1
        closeOne("TLS", tlsTransportId); tlsTransportId = -1
        closeOne("UDP6", udp6TransportId); udp6TransportId = -1
        closeOne("TCP6", tcp6TransportId); tcp6TransportId = -1
        closeOne("TLS6", tls6TransportId); tls6TransportId = -1
    }

    fun resetIds() {
        udpTransportId = -1
        tcpTransportId = -1
        tlsTransportId = -1
        udp6TransportId = -1
        tcp6TransportId = -1
        tls6TransportId = -1
        closedTransportIds.clear()
        lastCreateErrorWasTooMany = false
    }

    fun recreateTransports(ep: Endpoint, log: (String, Boolean) -> Unit) {
        if (hadUdp) createTransport(ep, Transport.UDP, log, ipv6 = false)
        if (hadTcp) createTransport(ep, Transport.TCP, log, ipv6 = false)
        if (hadTls) createTransport(ep, Transport.TLS, log, ipv6 = false)
        if (hadUdp6) createTransport(ep, Transport.UDP, log, ipv6 = true)
        if (hadTcp6) createTransport(ep, Transport.TCP, log, ipv6 = true)
        if (hadTls6) createTransport(ep, Transport.TLS, log, ipv6 = true)
        log("Transports recreated: UDP=$udpTransportId, TCP=$tcpTransportId, TLS=$tlsTransportId, UDP6=$udp6TransportId, TCP6=$tcp6TransportId, TLS6=$tls6TransportId", false)
    }

    companion object {
        const val PJSIP_STATUS_TOO_MANY = 70010
        const val PJSIP_STATUS_UNSUPPORTED_TRANSPORT = 171060
        const val RECYCLE_TRANSPORT_THRESHOLD = 6

        fun isTooManyTransportsError(error: Throwable?): Boolean =
            isTooManyTransportsMessage(error?.message)

        fun isTooManyTransportsMessage(message: String?): Boolean {
            if (message.isNullOrBlank()) return false
            return message.contains("70010") ||
                message.contains("PJ_ETOOMANY", ignoreCase = true) ||
                message.contains("Too many objects", ignoreCase = true)
        }

        fun isUnsupportedTransportError(error: Throwable?): Boolean =
            isUnsupportedTransportMessage(error?.message)

        fun isUnsupportedTransportMessage(message: String?): Boolean {
            if (message.isNullOrBlank()) return false
            return message.contains("171060") ||
                message.contains("PJSIP_EUNSUPTRANSPORT", ignoreCase = true) ||
                message.contains("Unsupported transport", ignoreCase = true)
        }

        /**
         * PJSIP 2.5.0 reserves a fixed table of 8 transport slots (`PJSUA_MAX_TRANSPORTS`),
         * and `Endpoint.transportClose(id)` invokes `pjsua_transport_close(id, PJ_FALSE)`,
         * which can leave closed slots occupied. Recycling the endpoint proactively when
         * the native slot count approaches the ceiling prevents permanent `PJ_ETOOMANY`.
         */
        fun shouldRecycleEndpointForTransportPool(
            nativeTransportCount: Int,
            neededSlots: Int = 1,
            maxSlotsBeforeRecycle: Int = RECYCLE_TRANSPORT_THRESHOLD
        ): Boolean {
            val safeNeeded = neededSlots.coerceAtLeast(1)
            return nativeTransportCount >= maxSlotsBeforeRecycle ||
                (nativeTransportCount + safeNeeded) > maxSlotsBeforeRecycle
        }
    }
}
