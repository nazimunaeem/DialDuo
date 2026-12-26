package com.ipdial.service

import com.ipdial.data.model.Transport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

class SipDnsResolverTest {

    @After
    fun tearDown() {
        SipDnsResolver.clearCaches()
    }

    @Test
    fun `buildSrvQueryName maps UDP TCP TLS domains and ignores IP literals`() {
        assertEquals("_sip._udp.example.com", SipDnsResolver.buildSrvQueryName("example.com.", Transport.UDP))
        assertEquals("_sip._tcp.example.com", SipDnsResolver.buildSrvQueryName(" example.com ", Transport.TCP))
        assertEquals("_sips._tcp.example.com", SipDnsResolver.buildSrvQueryName("example.com", Transport.TLS))

        assertNull(SipDnsResolver.buildSrvQueryName("103.129.202.202", Transport.UDP))
        assertNull(SipDnsResolver.buildSrvQueryName("[2001:db8::1]", Transport.UDP))
        assertNull(SipDnsResolver.buildSrvQueryName("2001:db8::1", Transport.TCP))
        assertNull(SipDnsResolver.buildSrvQueryName("   ", Transport.UDP))
    }

    @Test
    fun `parseSrvResponsePacket decodes compressed SRV answers and sorts by priority and weight`() {
        val txId = 0x1234
        val packet = buildSyntheticSrvResponse(
            txId = txId,
            qName = "_sip._udp.example.com",
            answers = listOf(
                Triple(20, 10, 5060 to "backup.example.com"),
                Triple(10, 5, 5080 to "sip2.example.com"),
                Triple(10, 50, 5062 to "sip1.example.com")
            )
        )

        val parsed = SipDnsResolver.parseSrvResponsePacket(packet, expectedTxId = txId)
        assertEquals(3, parsed.size)
        assertEquals(SipDnsResolver.SrvRecord(10, 50, 5062, "sip1.example.com"), parsed[0])
        assertEquals(SipDnsResolver.SrvRecord(10, 5, 5080, "sip2.example.com"), parsed[1])
        assertEquals(SipDnsResolver.SrvRecord(20, 10, 5060, "backup.example.com"), parsed[2])
    }

    @Test
    fun `parseSrvResponsePacket ignores mismatched transaction id and non-zero rcode`() {
        val packet = buildSyntheticSrvResponse(
            txId = 0x2222,
            qName = "_sip._udp.example.com",
            answers = listOf(Triple(10, 10, 5060 to "sip.example.com"))
        )
        assertTrue(SipDnsResolver.parseSrvResponsePacket(packet, expectedTxId = 0x1111).isEmpty())

        packet[3] = (packet[3].toInt() or 0x03).toByte() // NXDOMAIN rcode=3
        assertTrue(SipDnsResolver.parseSrvResponsePacket(packet, expectedTxId = 0x2222).isEmpty())
    }

    @Test
    fun `recordAddressFamilyResult identifies IPv6-only vs dual-stack and IPv4 hosts`() {
        val v6Only = InetAddress.getByAddress("v6only.example.com", ByteArray(16).apply { this[0] = 0x20; this[1] = 0x01; this[15] = 1 }) as Inet6Address
        val v4Only = InetAddress.getByAddress("dual.example.com", byteArrayOf(192.toByte(), 0, 2, 1)) as Inet4Address

        SipDnsResolver.recordAddressFamilyResult("v6only.example.com", arrayOf(v6Only))
        assertTrue(SipDnsResolver.isHostIpv6Only("v6only.example.com"))
        assertFalse(SipDnsResolver.isHostDualStack("v6only.example.com"))

        SipDnsResolver.recordAddressFamilyResult("dual.example.com", arrayOf(v6Only, v4Only))
        assertFalse(SipDnsResolver.isHostIpv6Only("dual.example.com"))
        assertTrue(SipDnsResolver.isHostDualStack("dual.example.com"))

        assertTrue(SipDnsResolver.isHostIpv6Only("2001:db8::1"))
        assertFalse(SipDnsResolver.isHostIpv6Only("192.0.2.1"))
    }

    @Test
    fun `selectSrvTarget rotates across SRV records and invalidateForRetry clears stale entries`() {
        val srv1 = SipDnsResolver.SrvRecord(10, 50, 5060, "edge1.example.com")
        val srv2 = SipDnsResolver.SrvRecord(20, 10, 5080, "edge2.example.com")
        SipDnsResolver.cacheSrvRecords("example.com", Transport.UDP, listOf(srv1, srv2), networkHandle = 42L)

        val v6 = InetAddress.getByAddress("edge1.example.com", ByteArray(16).apply { this[0] = 0x20; this[1] = 0x01; this[15] = 2 }) as Inet6Address
        val v4 = InetAddress.getByAddress("edge1.example.com", byteArrayOf(198.toByte(), 51, 100, 1)) as Inet4Address
        SipDnsResolver.recordAddressFamilyResult("edge1.example.com", arrayOf(v6, v4))

        assertEquals(srv1, SipDnsResolver.selectSrvTarget("example.com", Transport.UDP, networkHandle = 42L, attemptIndex = 0))
        assertEquals(srv2, SipDnsResolver.selectSrvTarget("example.com", Transport.UDP, networkHandle = 42L, attemptIndex = 1))
        assertEquals(srv1, SipDnsResolver.selectSrvTarget("example.com", Transport.UDP, networkHandle = 42L, attemptIndex = 2))

        SipDnsResolver.invalidateForRetry("example.com", Transport.UDP, srvTarget = "edge1.example.com")
        assertNull(SipDnsResolver.selectSrvTarget("example.com", Transport.UDP, networkHandle = 42L, attemptIndex = 0))
        assertNull(SipDnsResolver.getHostAddressFamily("edge1.example.com"))
    }

    @Test
    fun `address family cache is isolated per networkHandle`() {
        val v4 = InetAddress.getByAddress("sip.example.com", byteArrayOf(192.toByte(), 0, 2, 10)) as Inet4Address
        val v6 = InetAddress.getByAddress("sip.example.com", ByteArray(16).apply { this[0] = 0x20; this[1] = 0x01; this[15] = 10 }) as Inet6Address

        SipDnsResolver.recordAddressFamilyResult("sip.example.com", arrayOf(v4), networkHandle = 101L)
        SipDnsResolver.recordAddressFamilyResult("sip.example.com", arrayOf(v6), networkHandle = 202L)

        assertFalse(SipDnsResolver.isHostIpv6Only("sip.example.com", networkHandle = 101L))
        assertEquals("192.0.2.10", SipDnsResolver.getCachedIpv4Address("sip.example.com", networkHandle = 101L))
        assertTrue(SipDnsResolver.isHostIpv6Only("sip.example.com", networkHandle = 202L))
        assertNull(SipDnsResolver.getCachedIpv4Address("sip.example.com", networkHandle = 202L))
        assertNull(SipDnsResolver.getHostAddressFamily("sip.example.com", networkHandle = 303L))

        SipDnsResolver.invalidateForRetry("sip.example.com", Transport.UDP)
        assertNull(SipDnsResolver.getHostAddressFamily("sip.example.com", networkHandle = 101L))
        assertNull(SipDnsResolver.getHostAddressFamily("sip.example.com", networkHandle = 202L))
    }

    private fun buildSyntheticSrvResponse(
        txId: Int,
        qName: String,
        answers: List<Triple<Int, Int, Pair<Int, String>>>
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeShort(txId)
        out.writeShort(0x8180) // Standard response, no error
        out.writeShort(1)      // QDCOUNT
        out.writeShort(answers.size) // ANCOUNT
        out.writeShort(0)      // NSCOUNT
        out.writeShort(0)      // ARCOUNT

        val qNameOffset = baos.size()
        writeDomainLabels(out, qName)
        out.writeShort(33) // QTYPE SRV
        out.writeShort(1)  // QCLASS IN

        for ((priority, weight, targetPair) in answers) {
            val (port, target) = targetPair
            out.writeShort(0xC000 or qNameOffset) // Compression pointer to question QNAME
            out.writeShort(33) // TYPE SRV
            out.writeShort(1)  // CLASS IN
            out.writeInt(300)  // TTL

            val rdataBaos = ByteArrayOutputStream()
            val rdataOut = DataOutputStream(rdataBaos)
            rdataOut.writeShort(priority)
            rdataOut.writeShort(weight)
            rdataOut.writeShort(port)
            writeDomainLabels(rdataOut, target)
            rdataOut.flush()
            val rdata = rdataBaos.toByteArray()

            out.writeShort(rdata.size)
            out.write(rdata)
        }
        out.flush()
        return baos.toByteArray()
    }

    private fun writeDomainLabels(out: DataOutputStream, name: String) {
        name.trimEnd('.').split('.').filter { it.isNotEmpty() }.forEach { label ->
            val bytes = label.toByteArray(Charsets.UTF_8)
            out.writeByte(bytes.size)
            out.write(bytes)
        }
        out.writeByte(0)
    }
}
