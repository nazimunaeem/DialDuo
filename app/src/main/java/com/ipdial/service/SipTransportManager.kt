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

    /**
     * Create only the transport specified by [tp] (IPv4 or IPv6 when [ipv6] is true).
     * This avoids creating unused transports at startup while supporting IPv6-only networks/hosts.
     */
    fun createTransport(ep: Endpoint, tp: Transport, log: (String, Boolean) -> Unit, ipv6: Boolean = false) {
        try {
            if (ipv6) {
                when (tp) {
                    Transport.UDP -> {
                        hadUdp6 = true
                        if (udp6TransportId != -1) return
                        val sipTpCfg = TransportConfig().apply { port = 0 }
                        udp6TransportId = ep.transportCreate(pjsip_transport_type_e.PJSIP_TRANSPORT_UDP6, sipTpCfg)
                        log("Created UDP6 transport id=$udp6TransportId", false)
                    }
                    Transport.TCP -> {
                        hadTcp6 = true
                        if (tcp6TransportId != -1) return
                        val tcpTpCfg = TransportConfig().apply { port = 0 }
                        tcp6TransportId = ep.transportCreate(pjsip_transport_type_e.PJSIP_TRANSPORT_TCP6, tcpTpCfg)
                        log("Created TCP6 transport id=$tcp6TransportId", false)
                    }
                    Transport.TLS -> {
                        hadTls6 = true
                        if (tls6TransportId != -1) return
                        val tlsTpCfg = TransportConfig().apply {
                            port = 0
                            tlsConfig.verifyServer = false
                            tlsConfig.verifyClient = false
                        }
                        tls6TransportId = ep.transportCreate(pjsip_transport_type_e.PJSIP_TRANSPORT_TLS6, tlsTpCfg)
                        log("Created TLS6 transport id=$tls6TransportId", false)
                    }
                }
                return
            }

            when (tp) {
                Transport.UDP -> {
                    hadUdp = true
                    if (udpTransportId != -1) return
                    val sipTpCfg = TransportConfig().apply { port = 0 }
                    udpTransportId = ep.transportCreate(pjsip_transport_type_e.PJSIP_TRANSPORT_UDP, sipTpCfg)
                    log("Created UDP transport id=$udpTransportId", false)
                }
                Transport.TCP -> {
                    hadTcp = true
                    if (tcpTransportId != -1) return
                    val tcpTpCfg = TransportConfig().apply { port = 0 }
                    tcpTransportId = ep.transportCreate(pjsip_transport_type_e.PJSIP_TRANSPORT_TCP, tcpTpCfg)
                    log("Created TCP transport id=$tcpTransportId", false)
                }
                Transport.TLS -> {
                    hadTls = true
                    if (tlsTransportId != -1) return
                    val tlsTpCfg = TransportConfig().apply {
                        port = 0
                        // Disable strict TLS verification by default for better compatibility
                        // with common IP-based SIP providers.
                        tlsConfig.verifyServer = false
                        tlsConfig.verifyClient = false
                    }
                    tlsTransportId = ep.transportCreate(pjsip_transport_type_e.PJSIP_TRANSPORT_TLS, tlsTpCfg)
                    log("Created TLS transport id=$tlsTransportId", false)
                }
            }
        } catch (e: Exception) {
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
        if (udpTransportId != -1) {
            try { ep.transportClose(udpTransportId) } catch (e: Throwable) { log("close UDP transport failed: ${e.message}", true) }
            udpTransportId = -1
        }
        if (tcpTransportId != -1) {
            try { ep.transportClose(tcpTransportId) } catch (e: Throwable) { log("close TCP transport failed: ${e.message}", true) }
            tcpTransportId = -1
        }
        if (tlsTransportId != -1) {
            try { ep.transportClose(tlsTransportId) } catch (e: Throwable) { log("close TLS transport failed: ${e.message}", true) }
            tlsTransportId = -1
        }
        if (udp6TransportId != -1) {
            try { ep.transportClose(udp6TransportId) } catch (e: Throwable) { log("close UDP6 transport failed: ${e.message}", true) }
            udp6TransportId = -1
        }
        if (tcp6TransportId != -1) {
            try { ep.transportClose(tcp6TransportId) } catch (e: Throwable) { log("close TCP6 transport failed: ${e.message}", true) }
            tcp6TransportId = -1
        }
        if (tls6TransportId != -1) {
            try { ep.transportClose(tls6TransportId) } catch (e: Throwable) { log("close TLS6 transport failed: ${e.message}", true) }
            tls6TransportId = -1
        }
    }

    fun resetIds() {
        udpTransportId = -1
        tcpTransportId = -1
        tlsTransportId = -1
        udp6TransportId = -1
        tcp6TransportId = -1
        tls6TransportId = -1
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
}
