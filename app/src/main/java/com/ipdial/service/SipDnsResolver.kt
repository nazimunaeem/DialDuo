package com.ipdial.service

import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import com.ipdial.data.model.Transport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight RFC 1035 / 2782 / 3263 DNS SRV & address-family helper for SIP registration.
 *
 * PJSIP disables SRV lookups whenever `UaConfig.nameserver` is left empty (which DialDuo does
 * intentionally so Android system/VPN/carrier DNS stays authoritative across handovers). Resolving
 * `_sip._udp.<domain>`, `_sip._tcp.<domain>`, or `_sips._tcp.<domain>` here in Kotlin allows
 * domains hosted via SIP SRV records to route to the right host:port instead of timing out with 408.
 */
object SipDnsResolver {
    private const val TAG = "SipDnsResolver"
    private const val DNS_PORT = 53
    private const val QTYPE_SRV = 33
    private const val QCLASS_IN = 1
    private const val CACHE_TTL_MS = 300_000L

    data class SrvRecord(
        val priority: Int,
        val weight: Int,
        val port: Int,
        val target: String
    )

    data class HostAddressFamily(
        val hasIpv4: Boolean,
        val hasIpv6: Boolean,
        val ipv4Address: String? = null
    ) {
        val isIpv6Only: Boolean get() = hasIpv6 && !hasIpv4
        val isDualStack: Boolean get() = hasIpv4 && hasIpv6
    }

    private data class CachedSrvEntry(
        val records: List<SrvRecord>,
        val expiresAtMs: Long
    )

    private data class CachedFamilyEntry(
        val family: HostAddressFamily,
        val expiresAtMs: Long
    )

    private val srvCache = ConcurrentHashMap<String, CachedSrvEntry>()
    private val addressFamilyCache = ConcurrentHashMap<String, CachedFamilyEntry>()

    fun buildSrvQueryName(domain: String, transport: Transport): String? {
        val clean = domain.trim().trimEnd('.')
        if (clean.isBlank() || SipRegistrationPolicy.isIpAddressLiteral(clean)) return null
        val prefix = when (transport) {
            Transport.TCP -> "_sip._tcp."
            Transport.TLS -> "_sips._tcp."
            Transport.UDP -> "_sip._udp."
        }
        return "$prefix$clean"
    }

    fun getCachedSrvTargets(domain: String, transport: Transport, networkHandle: Long = 0L): List<SrvRecord> {
        val key = cacheKey(domain, transport, networkHandle)
        val entry = srvCache[key] ?: return emptyList()
        if (System.currentTimeMillis() > entry.expiresAtMs) {
            srvCache.remove(key, entry)
            return emptyList()
        }
        return entry.records
    }

    fun getCachedSrvTarget(domain: String, transport: Transport, networkHandle: Long = 0L): SrvRecord? =
        getCachedSrvTargets(domain, transport, networkHandle).firstOrNull()

    fun selectSrvTarget(
        domain: String,
        transport: Transport,
        networkHandle: Long = 0L,
        attemptIndex: Int = 0
    ): SrvRecord? {
        val targets = getCachedSrvTargets(domain, transport, networkHandle)
        if (targets.isEmpty()) return null
        val idx = attemptIndex.coerceAtLeast(0) % targets.size
        return targets[idx]
    }

    fun getHostAddressFamily(host: String, networkHandle: Long = 0L): HostAddressFamily? {
        val clean = host.trim().removePrefix("[").removeSuffix("]")
        if (clean.isBlank()) return null
        if (SipRegistrationPolicy.isIpv6Literal(clean)) return HostAddressFamily(hasIpv4 = false, hasIpv6 = true)
        if (SipRegistrationPolicy.isIpv4Literal(clean)) return HostAddressFamily(hasIpv4 = true, hasIpv6 = false)
        val key = familyCacheKey(clean, networkHandle)
        val entry = addressFamilyCache[key] ?: return null
        if (System.currentTimeMillis() > entry.expiresAtMs) {
            addressFamilyCache.remove(key, entry)
            return null
        }
        return entry.family
    }

    fun isHostIpv6Only(host: String, networkHandle: Long = 0L): Boolean =
        getHostAddressFamily(host, networkHandle)?.isIpv6Only == true

    fun isHostDualStack(host: String, networkHandle: Long = 0L): Boolean =
        getHostAddressFamily(host, networkHandle)?.isDualStack == true

    fun getCachedIpv4Address(host: String, networkHandle: Long = 0L): String? {
        val clean = host.trim().removePrefix("[").removeSuffix("]")
        if (clean.isBlank()) return null
        if (SipRegistrationPolicy.isIpv4Literal(clean)) return clean
        return getHostAddressFamily(clean, networkHandle)?.ipv4Address
    }

    fun invalidateForRetry(
        domain: String,
        transport: Transport,
        proxyHost: String = "",
        srvTarget: String = ""
    ) {
        val cleanDomain = domain.trim().removePrefix("[").removeSuffix("]").lowercase()
        val suffix = "|${transport.name}|$cleanDomain"
        if (cleanDomain.isNotEmpty()) {
            srvCache.keys.filter { it.endsWith(suffix) }.forEach { srvCache.remove(it) }
            removeFamilyEntriesForHost(cleanDomain)
        }
        val cleanProxy = proxyHost.trim().removePrefix("[").removeSuffix("]").lowercase()
        if (cleanProxy.isNotEmpty()) {
            removeFamilyEntriesForHost(cleanProxy)
        }
        val cleanSrvTarget = srvTarget.trim().removePrefix("[").removeSuffix("]").lowercase()
        if (cleanSrvTarget.isNotEmpty()) {
            removeFamilyEntriesForHost(cleanSrvTarget)
        }
    }

    private fun removeFamilyEntriesForHost(cleanLowerHost: String) {
        val suffix = "|$cleanLowerHost"
        addressFamilyCache.keys.filter { it.endsWith(suffix) }.forEach { addressFamilyCache.remove(it) }
    }

    fun clearCaches() {
        srvCache.clear()
        addressFamilyCache.clear()
    }

    internal fun cacheSrvRecords(
        domain: String,
        transport: Transport,
        records: List<SrvRecord>,
        networkHandle: Long = 0L
    ) {
        val key = cacheKey(domain, transport, networkHandle)
        srvCache[key] = CachedSrvEntry(
            records = records,
            expiresAtMs = System.currentTimeMillis() + CACHE_TTL_MS
        )
    }

    internal fun recordAddressFamilyResult(
        host: String,
        addresses: Array<out InetAddress>,
        networkHandle: Long = 0L
    ) {
        val clean = host.trim().removePrefix("[").removeSuffix("]").lowercase()
        if (clean.isBlank() || SipRegistrationPolicy.isIpAddressLiteral(clean)) return
        val firstV4 = addresses.firstOrNull { it is Inet4Address }?.hostAddress
        val hasV4 = firstV4 != null
        val hasV6 = addresses.any { it is Inet6Address }
        addressFamilyCache[familyCacheKey(clean, networkHandle)] = CachedFamilyEntry(
            family = HostAddressFamily(hasIpv4 = hasV4, hasIpv6 = hasV6, ipv4Address = firstV4),
            expiresAtMs = System.currentTimeMillis() + CACHE_TTL_MS
        )
    }

    suspend fun resolveAndCacheSrv(
        domain: String,
        transport: Transport,
        cm: ConnectivityManager? = null,
        network: Network? = null,
        timeoutMs: Int = 800
    ): SrvRecord? {
        val srvName = buildSrvQueryName(domain, transport) ?: return null
        val netHandle = try {
            network?.networkHandle ?: 0L
        } catch (_: Throwable) {
            0L
        }
        val key = cacheKey(domain, transport, netHandle)
        val cached = srvCache[key]
        if (cached != null && System.currentTimeMillis() <= cached.expiresAtMs) {
            return cached.records.firstOrNull()
        }

        return withContext(Dispatchers.IO) {
            val servers = resolveDnsServers(cm, network)
            val resolvedList = querySrvRecords(
                srvName = srvName,
                dnsServers = servers,
                network = network,
                timeoutMs = timeoutMs
            )

            resolvedList.take(3).forEach { record ->
                try {
                    val addrs = if (network != null) {
                        network.getAllByName(record.target)
                    } else {
                        InetAddress.getAllByName(record.target)
                    }
                    recordAddressFamilyResult(record.target, addrs, netHandle)
                } catch (_: Throwable) {}
            }
            val primary = resolvedList.firstOrNull()
            if (primary != null) {
                Log.d(TAG, "Resolved SRV $srvName -> ${primary.target}:${primary.port} (${resolvedList.size} record(s))")
            }

            srvCache[key] = CachedSrvEntry(
                records = resolvedList,
                expiresAtMs = System.currentTimeMillis() + CACHE_TTL_MS
            )
            primary
        }
    }

    private fun resolveDnsServers(cm: ConnectivityManager?, network: Network?): List<InetAddress> {
        val fromLink = try {
            val target = network ?: cm?.activeNetwork
            if (cm != null && target != null) {
                cm.getLinkProperties(target)?.dnsServers.orEmpty()
            } else {
                emptyList()
            }
        } catch (_: Throwable) {
            emptyList()
        }
        if (fromLink.isNotEmpty()) return fromLink
        return listOfNotNull(
            runCatching { InetAddress.getByName("1.1.1.1") }.getOrNull(),
            runCatching { InetAddress.getByName("8.8.8.8") }.getOrNull()
        )
    }

    private fun querySrvRecords(
        srvName: String,
        dnsServers: List<InetAddress>,
        network: Network?,
        timeoutMs: Int
    ): List<SrvRecord> {
        val txId = (System.nanoTime().toInt() and 0x7FFF).coerceAtLeast(1)
        val query = buildDnsQueryPacket(srvName, QTYPE_SRV, txId)
        for (server in dnsServers.take(2)) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply {
                    soTimeout = timeoutMs
                }
                if (network != null) {
                    runCatching { network.bindSocket(socket) }
                }
                val request = DatagramPacket(query, query.size, server, DNS_PORT)
                socket.send(request)
                val buf = ByteArray(1500)
                val response = DatagramPacket(buf, buf.size)
                socket.receive(response)
                val records = parseSrvResponsePacket(buf.copyOf(response.length), txId)
                if (records.isNotEmpty()) {
                    return records
                }
            } catch (_: Throwable) {
                // Try next DNS server or fall back cleanly to A/AAAA lookup
            } finally {
                runCatching { socket?.close() }
            }
        }
        return emptyList()
    }

    internal fun buildDnsQueryPacket(domainName: String, qType: Int = QTYPE_SRV, transactionId: Int = 1): ByteArray {
        val out = ByteArrayOutputStream()
        val data = DataOutputStream(out)
        data.writeShort(transactionId and 0xFFFF)
        data.writeShort(0x0100) // Standard query with recursion desired
        data.writeShort(1)      // QDCOUNT = 1
        data.writeShort(0)      // ANCOUNT = 0
        data.writeShort(0)      // NSCOUNT = 0
        data.writeShort(0)      // ARCOUNT = 0

        domainName.trim().trimEnd('.').split('.').filter { it.isNotEmpty() }.forEach { label ->
            val bytes = label.toByteArray(Charsets.UTF_8)
            val len = bytes.size.coerceAtMost(63)
            data.writeByte(len)
            data.write(bytes, 0, len)
        }
        data.writeByte(0)
        data.writeShort(qType and 0xFFFF)
        data.writeShort(QCLASS_IN)
        data.flush()
        return out.toByteArray()
    }

    internal fun parseSrvResponsePacket(packet: ByteArray, expectedTxId: Int? = null): List<SrvRecord> {
        if (packet.size < 12) return emptyList()
        val txId = readU16(packet, 0)
        if (expectedTxId != null && txId != (expectedTxId and 0xFFFF)) return emptyList()
        val flags = readU16(packet, 2)
        val rcode = flags and 0x000F
        if (rcode != 0) return emptyList()

        val qdCount = readU16(packet, 4)
        val anCount = readU16(packet, 6)
        if (anCount <= 0) return emptyList()

        var offset = 12
        repeat(qdCount) {
            val next = skipDnsName(packet, offset) ?: return emptyList()
            offset = next + 4 // QTYPE + QCLASS
            if (offset > packet.size) return emptyList()
        }

        val results = mutableListOf<SrvRecord>()
        repeat(anCount) {
            val afterName = skipDnsName(packet, offset) ?: return@repeat
            if (afterName + 10 > packet.size) return@repeat
            val type = readU16(packet, afterName)
            val rdLength = readU16(packet, afterName + 8)
            val rdataStart = afterName + 10
            val rdataEnd = rdataStart + rdLength
            if (rdataEnd > packet.size) return@repeat

            if (type == QTYPE_SRV && rdLength > 6) {
                val priority = readU16(packet, rdataStart)
                val weight = readU16(packet, rdataStart + 2)
                val port = readU16(packet, rdataStart + 4)
                val targetPair = readDnsName(packet, rdataStart + 6)
                val target = targetPair?.first?.trimEnd('.').orEmpty()
                if (port in 1..65535 && target.isNotBlank() && target != ".") {
                    results.add(SrvRecord(priority = priority, weight = weight, port = port, target = target))
                }
            }
            offset = rdataEnd
        }

        return results.sortedWith(compareBy<SrvRecord> { it.priority }.thenByDescending { it.weight })
    }

    private fun readU16(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
    }

    private fun skipDnsName(packet: ByteArray, startOffset: Int): Int? {
        var offset = startOffset
        var steps = 0
        while (offset < packet.size && steps++ < 128) {
            val len = packet[offset].toInt() and 0xFF
            when {
                len == 0 -> return offset + 1
                (len and 0xC0) == 0xC0 -> {
                    return if (offset + 2 <= packet.size) offset + 2 else null
                }
                else -> offset += 1 + len
            }
        }
        return null
    }

    private fun readDnsName(packet: ByteArray, startOffset: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var offset = startOffset
        var jumped = false
        var endOffset = -1
        var steps = 0
        while (offset < packet.size && steps++ < 128) {
            val len = packet[offset].toInt() and 0xFF
            if (len == 0) {
                if (!jumped) endOffset = offset + 1
                return sb.toString() to endOffset
            }
            if ((len and 0xC0) == 0xC0) {
                if (offset + 1 >= packet.size) return null
                val ptr = ((len and 0x3F) shl 8) or (packet[offset + 1].toInt() and 0xFF)
                if (!jumped) endOffset = offset + 2
                jumped = true
                offset = ptr
            } else {
                val labelStart = offset + 1
                val labelEnd = labelStart + len
                if (labelEnd > packet.size) return null
                if (sb.isNotEmpty()) sb.append('.')
                sb.append(String(packet, labelStart, len, Charsets.UTF_8))
                offset = labelEnd
            }
        }
        return null
    }

    private fun cacheKey(domain: String, transport: Transport, networkHandle: Long): String =
        "${networkHandle}|${transport.name}|${domain.trim().lowercase()}"

    private fun familyCacheKey(cleanHost: String, networkHandle: Long): String =
        "${networkHandle}|${cleanHost.trim().lowercase()}"
}
