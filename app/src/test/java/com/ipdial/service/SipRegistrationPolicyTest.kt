package com.ipdial.service

import com.ipdial.data.model.PreferredCodec
import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.SipAccount
import com.ipdial.data.model.Transport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SipRegistrationPolicyTest {

    @Test
    fun extractSipStatusCode_parsesSwigEnumErrorFallback() {
        val code = SipRegistrationPolicy.extractSipStatusCode(
            rawEnumValue = null,
            exceptionMessage = "No enum class org.pjsip.pjsua2.pjsip_status_code with value 502"
        )
        assertEquals(502, code)
    }

    @Test
    fun classifyRegistrationOutcome_flagsTransportErrorsInsteadOfStuckRegistering() {
        assertEquals(
            RegStatus.ERROR,
            SipRegistrationPolicy.classifyRegistrationOutcome(
                statusCode = 0,
                isActive = false,
                regLastErr = 171060,
                reason = ""
            )
        )
        assertEquals(
            RegStatus.ERROR,
            SipRegistrationPolicy.classifyRegistrationOutcome(
                statusCode = 0,
                isActive = false,
                regLastErr = 0,
                reason = "Request Timeout"
            )
        )
        assertEquals(
            RegStatus.REGISTERING,
            SipRegistrationPolicy.classifyRegistrationOutcome(
                statusCode = 0,
                isActive = false,
                regLastErr = 0,
                reason = ""
            )
        )
    }

    @Test
    fun computeRetryDelayMs_growsExponentiallyAndCapsAt5Minutes() {
        assertEquals(5_000L, SipRegistrationPolicy.computeRetryDelayMs(1))
        assertEquals(10_000L, SipRegistrationPolicy.computeRetryDelayMs(2))
        assertEquals(20_000L, SipRegistrationPolicy.computeRetryDelayMs(3))
        assertEquals(40_000L, SipRegistrationPolicy.computeRetryDelayMs(4))
        assertEquals(80_000L, SipRegistrationPolicy.computeRetryDelayMs(5))
        assertEquals(150_000L, SipRegistrationPolicy.computeRetryDelayMs(6))
        assertEquals(300_000L, SipRegistrationPolicy.computeRetryDelayMs(7))
        assertEquals(300_000L, SipRegistrationPolicy.computeRetryDelayMs(12))
    }

    @Test
    fun isRegisteringStuck_respectsTimeoutThreshold() {
        assertFalse(SipRegistrationPolicy.isRegisteringStuck(null, 100_000L))
        assertFalse(SipRegistrationPolicy.isRegisteringStuck(60_000L, 104_999L))
        assertTrue(SipRegistrationPolicy.isRegisteringStuck(60_000L, 105_000L))
    }

    @Test
    fun hasAccountRegistrationConfigChanged_ignoresLabelAndNormalizedBlankAuthUser() {
        val base = SipAccount(
            id = "acc-1",
            label = "Work",
            username = "1001",
            authUsername = null,
            password = "secret",
            domain = "sip.example.com",
            transport = Transport.UDP,
            enabledCodecs = setOf(PreferredCodec.G711A, PreferredCodec.G729)
        )
        val sameWithBlankAuth = base.copy(label = "Office", authUsername = "", isDefault = true)
        assertFalse(SipRegistrationPolicy.hasAccountRegistrationConfigChanged(base, sameWithBlankAuth))

        val changedDomain = base.copy(domain = "sip2.example.com")
        assertTrue(SipRegistrationPolicy.hasAccountRegistrationConfigChanged(base, changedDomain))

        val changedTransport = base.copy(transport = Transport.TCP)
        assertTrue(SipRegistrationPolicy.hasAccountRegistrationConfigChanged(base, changedTransport))
    }

    @Test
    fun shouldReconnectOnNetworkTransition_detectsIpOrLinkChanges() {
        assertFalse(
            SipRegistrationPolicy.shouldReconnectOnNetworkTransition(
                prevNetworkKey = "100|v=true|t=wifi|a=192.168.1.10",
                nextNetworkKey = "100|v=true|t=wifi|a=192.168.1.10",
                isOnline = true,
                hasUnregisteredOrMissingAccount = false
            )
        )
        assertTrue(
            SipRegistrationPolicy.shouldReconnectOnNetworkTransition(
                prevNetworkKey = "100|v=true|t=wifi|a=192.168.1.10",
                nextNetworkKey = "100|v=true|t=wifi|a=192.168.1.44",
                isOnline = true,
                hasUnregisteredOrMissingAccount = false
            )
        )
        assertFalse(
            SipRegistrationPolicy.shouldReconnectOnNetworkTransition(
                prevNetworkKey = "100|v=true|t=wifi|a=192.168.1.10",
                nextNetworkKey = "200|v=true|t=cell|a=10.0.0.2",
                isOnline = false,
                hasUnregisteredOrMissingAccount = true
            )
        )
    }

    @Test
    fun evaluateNetworkTransition_rebuildsTransportsAfterWifiLostGapToSimData() {
        val wifiSig = "100|t=wifi|a=192.168.1.10|d=192.168.1.1"
        val simSig = "200|t=cell|a=10.22.33.44|d=10.0.0.1"
        val action = SipRegistrationPolicy.evaluateNetworkTransition(
            lastTransportSignature = wifiSig,
            lastFullKey = null, // wiped when onLost(wifi) went temporarily offline
            nextTransportSignature = simSig,
            nextFullKey = "$simSig|v=true",
            isOnline = true,
            hasUnregisteredOrMissingAccount = true,
            hasPendingTransportDirty = true
        )
        assertTrue(action.shouldRecover)
        assertTrue(action.shouldRebuildTransports)
    }

    @Test
    fun evaluateNetworkTransition_rebuildsTransportsOnDirectWifiToSimHandover() {
        val wifiSig = "100|t=wifi|a=192.168.1.10|d=192.168.1.1"
        val simSig = "200|t=cell|a=192.0.0.4,fe80::1|d=2001:4860:4860::8888"
        val action = SipRegistrationPolicy.evaluateNetworkTransition(
            lastTransportSignature = wifiSig,
            lastFullKey = "$wifiSig|v=true",
            nextTransportSignature = simSig,
            nextFullKey = "$simSig|v=false",
            isOnline = true,
            hasUnregisteredOrMissingAccount = false,
            hasPendingTransportDirty = false
        )
        assertTrue(action.shouldRecover)
        assertTrue(action.shouldRebuildTransports)
    }

    @Test
    fun evaluateNetworkTransition_respectsValidationFlipOnlyWhenUnregistered() {
        val simSig = "200|t=cell|a=10.22.33.44|d=10.0.0.1"
        val steadyAction = SipRegistrationPolicy.evaluateNetworkTransition(
            lastTransportSignature = simSig,
            lastFullKey = "$simSig|v=false",
            nextTransportSignature = simSig,
            nextFullKey = "$simSig|v=true",
            isOnline = true,
            hasUnregisteredOrMissingAccount = false,
            hasPendingTransportDirty = false
        )
        assertFalse(steadyAction.shouldRecover)
        assertFalse(steadyAction.shouldRebuildTransports)

        val failedWhileUnvalidated = SipRegistrationPolicy.evaluateNetworkTransition(
            lastTransportSignature = simSig,
            lastFullKey = "$simSig|v=false",
            nextTransportSignature = simSig,
            nextFullKey = "$simSig|v=true",
            isOnline = true,
            hasUnregisteredOrMissingAccount = true,
            hasPendingTransportDirty = false
        )
        assertTrue(failedWhileUnvalidated.shouldRecover)
        assertTrue(failedWhileUnvalidated.shouldRebuildTransports)
    }

    @Test
    fun evaluateNetworkTransition_rebuildsAfterOfflineDirtyEvenOnSameSignature() {
        val simSig = "200|t=cell|a=10.22.33.44|d=10.0.0.1"
        val action = SipRegistrationPolicy.evaluateNetworkTransition(
            lastTransportSignature = simSig,
            lastFullKey = null,
            nextTransportSignature = simSig,
            nextFullKey = "$simSig|v=true",
            isOnline = true,
            hasUnregisteredOrMissingAccount = false,
            hasPendingTransportDirty = true
        )
        assertTrue(action.shouldRecover)
        assertTrue(action.shouldRebuildTransports)
    }

    @Test
    fun isTransientTransportFailure_flagsNativeErrEvenWhenSipCodeZero() {
        assertTrue(SipRegistrationPolicy.isTransientTransportFailure(statusCode = 0, regLastErr = 120101))
        assertTrue(SipRegistrationPolicy.isTransientTransportFailure(statusCode = 503, regLastErr = 0))
        assertTrue(SipRegistrationPolicy.isTransientTransportFailure(statusCode = 408, regLastErr = 0))
        assertFalse(SipRegistrationPolicy.isTransientTransportFailure(statusCode = 403, regLastErr = 0))
    }

    @Test
    fun shouldRefreshRegisteredOnResume_throttlesRecentSuccessAndRefreshesStale() {
        assertTrue(SipRegistrationPolicy.shouldRefreshRegisteredOnResume(lastHealthyAtMs = null, nowMs = 50_000L))
        assertTrue(SipRegistrationPolicy.shouldRefreshRegisteredOnResume(lastHealthyAtMs = 0L, nowMs = 50_000L))
        assertFalse(SipRegistrationPolicy.shouldRefreshRegisteredOnResume(lastHealthyAtMs = 40_000L, nowMs = 54_999L))
        assertTrue(SipRegistrationPolicy.shouldRefreshRegisteredOnResume(lastHealthyAtMs = 40_000L, nowMs = 55_000L))
    }

    @Test
    fun needsNetworkRecovery_respectsInFlightAndAuthFailedStates() {
        assertFalse(
            SipRegistrationPolicy.needsNetworkRecovery(
                regStatus = RegStatus.REGISTERED,
                isLiveInEngine = true,
                isAuthFailed = false,
                registeringSinceMs = null,
                nowMs = 100_000L
            )
        )
        assertFalse(
            SipRegistrationPolicy.needsNetworkRecovery(
                regStatus = RegStatus.REGISTERING,
                isLiveInEngine = true,
                isAuthFailed = false,
                registeringSinceMs = 80_000L,
                nowMs = 100_000L
            )
        )
        assertTrue(
            SipRegistrationPolicy.needsNetworkRecovery(
                regStatus = RegStatus.REGISTERING,
                isLiveInEngine = true,
                isAuthFailed = false,
                registeringSinceMs = 40_000L,
                nowMs = 100_000L
            )
        )
        assertTrue(
            SipRegistrationPolicy.needsNetworkRecovery(
                regStatus = RegStatus.REGISTERING,
                isLiveInEngine = false,
                isAuthFailed = false,
                registeringSinceMs = 95_000L,
                nowMs = 100_000L
            )
        )
        assertFalse(
            SipRegistrationPolicy.needsNetworkRecovery(
                regStatus = RegStatus.ERROR,
                isLiveInEngine = false,
                isAuthFailed = true,
                registeringSinceMs = null,
                nowMs = 100_000L
            )
        )
    }

    @Test
    fun sanitizeDomainAndPort_stripsSchemesParamsUserAndParsesPort() {
        assertEquals(
            "pbx.example.com" to 5060,
            SipRegistrationPolicy.sanitizeDomainAndPort("  sip:pbx.example.com:5060;transport=tcp  ", null)
        )
        assertEquals(
            "pbx.example.com" to 5061,
            SipRegistrationPolicy.sanitizeDomainAndPort("SIPS:user@pbx.example.com:5061/register", null)
        )
        assertEquals(
            "103.129.202.202" to 5080,
            SipRegistrationPolicy.sanitizeDomainAndPort("103.129.202.202:5060", 5080)
        )
        assertEquals(
            "[2001:db8::1]" to 5061,
            SipRegistrationPolicy.sanitizeDomainAndPort("sip:[2001:db8::1]:5061;transport=tls", null)
        )
        assertEquals(
            "[2001:db8::1]" to null,
            SipRegistrationPolicy.sanitizeDomainAndPort("2001:db8::1", null)
        )
        assertEquals(
            "sip.amarip.net" to null,
            SipRegistrationPolicy.sanitizeDomainAndPort("sip.amarip.net:99999", null)
        )
    }

    @Test
    fun ipLiteralHelpers_distinguishIpv4Ipv6AndHostnames() {
        assertTrue(SipRegistrationPolicy.isIpv4Literal("103.129.202.202"))
        assertFalse(SipRegistrationPolicy.isIpv4Literal("sip.example.com"))
        assertTrue(SipRegistrationPolicy.isIpv6Literal("2001:db8::1"))
        assertTrue(SipRegistrationPolicy.isIpv6Literal("[2001:db8::1]"))
        assertFalse(SipRegistrationPolicy.isIpv6Literal("sip.example.com:5060"))
        assertTrue(SipRegistrationPolicy.isIpAddressLiteral("2001:db8::1"))
        assertFalse(SipRegistrationPolicy.isIpAddressLiteral("pbx.example.com"))

        assertEquals("[2001:db8::1]", SipRegistrationPolicy.formatHostForUri("2001:db8::1"))
        assertEquals("[2001:db8::1]", SipRegistrationPolicy.formatHostForUri("[2001:db8::1]"))
        assertEquals("pbx.example.com", SipRegistrationPolicy.formatHostForUri("pbx.example.com"))
    }

    @Test
    fun sanitizeProxyHost_stripsSchemeUserAndWhitespaceWhilePreservingParams() {
        assertEquals("", SipRegistrationPolicy.sanitizeProxyHost("   "))
        assertEquals(
            "10.0.0.1:5060;transport=tcp",
            SipRegistrationPolicy.sanitizeProxyHost("  sip:10.0.0.1:5060;transport=tcp ")
        )
        assertEquals(
            "proxy.example.com;lr",
            SipRegistrationPolicy.sanitizeProxyHost("sips:user@proxy.example.com;lr")
        )
    }

    @Test
    fun resolveAccountNatRewritePolicy_disablesContactRewriteToPreventPjsip25Abort() {
        val policy = SipRegistrationPolicy.resolveAccountNatRewritePolicy()
        assertEquals(0, policy.contactRewriteUse)
        assertEquals(1, policy.viaRewriteUse)
        assertEquals(1, policy.contactUseSrcPort)
        assertEquals(0, policy.sipOutboundUse)
        assertEquals(30, policy.udpKeepAliveIntervalSec)
    }

    @Test
    fun resolveAccountNatRewritePolicy_tunesKeepAliveByNetworkAndTransport() {
        val wifiUdp = SipRegistrationPolicy.resolveAccountNatRewritePolicy(
            isNat64OrClatNetwork = false,
            transport = com.ipdial.data.model.Transport.UDP,
            networkKind = SipRegistrationPolicy.NetworkKind.WIFI
        )
        assertEquals(45, wifiUdp.udpKeepAliveIntervalSec)

        val cellUdp = SipRegistrationPolicy.resolveAccountNatRewritePolicy(
            isNat64OrClatNetwork = false,
            transport = com.ipdial.data.model.Transport.UDP,
            networkKind = SipRegistrationPolicy.NetworkKind.CELLULAR
        )
        assertEquals(30, cellUdp.udpKeepAliveIntervalSec)

        val tcp = SipRegistrationPolicy.resolveAccountNatRewritePolicy(
            isNat64OrClatNetwork = false,
            transport = com.ipdial.data.model.Transport.TCP,
            networkKind = SipRegistrationPolicy.NetworkKind.CELLULAR
        )
        assertEquals(0, tcp.udpKeepAliveIntervalSec)

        val tls = SipRegistrationPolicy.resolveAccountNatRewritePolicy(
            isNat64OrClatNetwork = true,
            transport = com.ipdial.data.model.Transport.TLS,
            networkKind = SipRegistrationPolicy.NetworkKind.WIFI
        )
        assertEquals(0, tls.udpKeepAliveIntervalSec)
        assertEquals(0, tls.viaRewriteUse)
    }

    @Test
    fun resolveRegistrationTimingPolicy_scalesByTransportAndNetwork() {
        val tcp = SipRegistrationPolicy.resolveRegistrationTimingPolicy(
            transport = com.ipdial.data.model.Transport.TCP,
            networkKind = SipRegistrationPolicy.NetworkKind.CELLULAR
        )
        assertEquals(600, tcp.timeoutSec)
        assertEquals(30, tcp.delayBeforeRefreshSec)

        val wifiUdp = SipRegistrationPolicy.resolveRegistrationTimingPolicy(
            transport = com.ipdial.data.model.Transport.UDP,
            networkKind = SipRegistrationPolicy.NetworkKind.WIFI
        )
        assertEquals(300, wifiUdp.timeoutSec)
        assertEquals(25, wifiUdp.delayBeforeRefreshSec)

        val cellUdp = SipRegistrationPolicy.resolveRegistrationTimingPolicy(
            transport = com.ipdial.data.model.Transport.UDP,
            networkKind = SipRegistrationPolicy.NetworkKind.CELLULAR
        )
        assertEquals(180, cellUdp.timeoutSec)
        assertEquals(20, cellUdp.delayBeforeRefreshSec)
    }

    @Test
    fun classifyRegistrationOutcome_flagsServerUnavailableAndConnectionResetReasons() {
        assertEquals(
            RegStatus.ERROR,
            SipRegistrationPolicy.classifyRegistrationOutcome(
                statusCode = 0,
                isActive = false,
                regLastErr = 0,
                reason = "Server unavailable"
            )
        )
        assertEquals(
            RegStatus.ERROR,
            SipRegistrationPolicy.classifyRegistrationOutcome(
                statusCode = 0,
                isActive = false,
                regLastErr = 0,
                reason = "Connection reset by peer"
            )
        )
    }

    @Test
    fun formatRegistrationErrorReason_producesClearMessagesForServerAndTransportFailures() {
        assertEquals(
            "Server not responding (408 timeout)",
            SipRegistrationPolicy.formatRegistrationErrorReason(
                statusCode = 408,
                regLastErr = 0,
                rawReason = "Request Timeout"
            )
        )
        assertEquals(
            "Server unavailable (503)",
            SipRegistrationPolicy.formatRegistrationErrorReason(
                statusCode = 503,
                regLastErr = 0,
                rawReason = "Service Unavailable"
            )
        )
        assertEquals(
            "Server unavailable (502: Bad Gateway)",
            SipRegistrationPolicy.formatRegistrationErrorReason(
                statusCode = 502,
                regLastErr = 0,
                rawReason = "Bad Gateway"
            )
        )
        assertEquals(
            "Server DNS unreachable — retrying",
            SipRegistrationPolicy.formatRegistrationErrorReason(
                statusCode = 0,
                regLastErr = 70018,
                rawReason = ""
            )
        )
        assertEquals(
            "Server unavailable (connection refused)",
            SipRegistrationPolicy.formatRegistrationErrorReason(
                statusCode = 0,
                regLastErr = 120111,
                rawReason = ""
            )
        )
        assertEquals(
            "Server unreachable — retrying",
            SipRegistrationPolicy.formatRegistrationErrorReason(
                statusCode = 0,
                regLastErr = 120101,
                rawReason = ""
            )
        )
        assertEquals(
            "Custom gateway down",
            SipRegistrationPolicy.formatRegistrationErrorReason(
                statusCode = 0,
                regLastErr = 171060,
                rawReason = "",
                nativeErrText = "Custom gateway down"
            )
        )
    }

    @Test
    fun shouldRebuildTransportsOnRetry_avoidsTearingDownCleanSocketsOnEveryServerDownRetry() {
        assertFalse(
            SipRegistrationPolicy.shouldRebuildTransportsOnRetry(
                attempt = 1,
                transportDirty = true,
                hasActiveCall = true,
                otherHealthyRegistered = false,
                isTransientTransportFailure = true
            )
        )
        assertTrue(
            SipRegistrationPolicy.shouldRebuildTransportsOnRetry(
                attempt = 1,
                transportDirty = true,
                hasActiveCall = false,
                otherHealthyRegistered = true,
                isTransientTransportFailure = true
            )
        )
        assertFalse(
            SipRegistrationPolicy.shouldRebuildTransportsOnRetry(
                attempt = 1,
                transportDirty = false,
                hasActiveCall = false,
                otherHealthyRegistered = false,
                isTransientTransportFailure = true
            )
        )
        assertTrue(
            SipRegistrationPolicy.shouldRebuildTransportsOnRetry(
                attempt = 2,
                transportDirty = false,
                hasActiveCall = false,
                otherHealthyRegistered = false,
                isTransientTransportFailure = true
            )
        )
        assertFalse(
            SipRegistrationPolicy.shouldRebuildTransportsOnRetry(
                attempt = 3,
                transportDirty = false,
                hasActiveCall = false,
                otherHealthyRegistered = false,
                isTransientTransportFailure = true
            )
        )
        assertTrue(
            SipRegistrationPolicy.shouldRebuildTransportsOnRetry(
                attempt = 4,
                transportDirty = false,
                hasActiveCall = false,
                otherHealthyRegistered = false,
                isTransientTransportFailure = true
            )
        )
        assertFalse(
            SipRegistrationPolicy.shouldRebuildTransportsOnRetry(
                attempt = 2,
                transportDirty = false,
                hasActiveCall = false,
                otherHealthyRegistered = true,
                isTransientTransportFailure = true
            )
        )
        assertTrue(
            SipRegistrationPolicy.shouldRebuildTransportsOnRetry(
                attempt = 3,
                transportDirty = false,
                hasActiveCall = false,
                otherHealthyRegistered = true,
                isTransientTransportFailure = true
            )
        )
    }

    @Test
    fun shouldPreferIpv6OnAttempt_alternatesOnDualStackAndHonorsIpv6Only() {
        assertTrue(
            SipRegistrationPolicy.shouldPreferIpv6OnAttempt(
                isIpv6Literal = true,
                isIpv6Only = false,
                isDualStack = false,
                retryAttempt = 0
            )
        )
        assertTrue(
            SipRegistrationPolicy.shouldPreferIpv6OnAttempt(
                isIpv6Literal = false,
                isIpv6Only = true,
                isDualStack = false,
                retryAttempt = 0
            )
        )
        assertFalse(
            SipRegistrationPolicy.shouldPreferIpv6OnAttempt(
                isIpv6Literal = false,
                isIpv6Only = false,
                isDualStack = true,
                retryAttempt = 0
            )
        )
        assertTrue(
            SipRegistrationPolicy.shouldPreferIpv6OnAttempt(
                isIpv6Literal = false,
                isIpv6Only = false,
                isDualStack = true,
                retryAttempt = 1
            )
        )
        assertFalse(
            SipRegistrationPolicy.shouldPreferIpv6OnAttempt(
                isIpv6Literal = false,
                isIpv6Only = false,
                isDualStack = true,
                retryAttempt = 2
            )
        )
    }

    @Test
    fun shouldForceRecreateOnRetry_recreatesMissingOrPeriodicTransientAccounts() {
        assertTrue(
            SipRegistrationPolicy.shouldForceRecreateOnRetry(
                attempt = 1,
                isLiveInEngine = false,
                isTransientTransportFailure = false
            )
        )
        assertFalse(
            SipRegistrationPolicy.shouldForceRecreateOnRetry(
                attempt = 1,
                isLiveInEngine = true,
                isTransientTransportFailure = true
            )
        )
        assertTrue(
            SipRegistrationPolicy.shouldForceRecreateOnRetry(
                attempt = 2,
                isLiveInEngine = true,
                isTransientTransportFailure = true
            )
        )
    }

    @Test
    fun shouldWakeRetryOnResume_respectsSourceStatusAndAuthFailure() {
        assertTrue(SipRegistrationPolicy.shouldWakeRetryOnResume("resume check", RegStatus.ERROR, false))
        assertTrue(SipRegistrationPolicy.shouldWakeRetryOnResume("transport disconnected", RegStatus.ERROR, false))
        assertFalse(SipRegistrationPolicy.shouldWakeRetryOnResume("resume check", RegStatus.ERROR, true))
        assertFalse(SipRegistrationPolicy.shouldWakeRetryOnResume("resume check", RegStatus.REGISTERED, false))
        assertFalse(SipRegistrationPolicy.shouldWakeRetryOnResume("periodic check", RegStatus.ERROR, false))
    }

    @Test
    fun shouldRecoverAfterCallEnded_detectsDirtyTransportOrNonRegisteredAccount() {
        assertFalse(SipRegistrationPolicy.shouldRecoverAfterCallEnded(false, false))
        assertTrue(SipRegistrationPolicy.shouldRecoverAfterCallEnded(true, false))
        assertTrue(SipRegistrationPolicy.shouldRecoverAfterCallEnded(false, true))
    }

    @Test
    fun shouldEnableMediaIpv6_matchesTransportAddressFamily() {
        assertTrue(SipRegistrationPolicy.shouldEnableMediaIpv6(usingIpv6Transport = true))
        assertFalse(SipRegistrationPolicy.shouldEnableMediaIpv6(usingIpv6Transport = false))
    }

    @Test
    fun summarizeSdpAddressLines_extractsConnectionAndMediaLines() {
        val sampleSdp = """
            v=0
            o=- 123 123 IN IP6 64:ff9b::c000:2
            s=pjmedia
            c=IN IP6 64:ff9b::c000:2
            t=0 0
            m=audio 4000 RTP/AVP 0 8 101
            a=rtpmap:0 PCMU/8000
        """.trimIndent()
        assertEquals(
            "c=IN IP6 64:ff9b::c000:2 | m=audio 4000 RTP/AVP 0 8 101",
            SipRegistrationPolicy.summarizeSdpAddressLines(sampleSdp)
        )
        assertEquals("none", SipRegistrationPolicy.summarizeSdpAddressLines(null))
        assertEquals("none", SipRegistrationPolicy.summarizeSdpAddressLines(""))
        assertEquals("none", SipRegistrationPolicy.summarizeSdpAddressLines("v=0\ns=empty"))
    }

    @Test
    fun isClatIpv4Address_matchesOnlyRfc7335Range() {
        assertTrue(SipRegistrationPolicy.isClatIpv4Address("192.0.0.0"))
        assertTrue(SipRegistrationPolicy.isClatIpv4Address("192.0.0.2"))
        assertTrue(SipRegistrationPolicy.isClatIpv4Address("192.0.0.4"))
        assertTrue(SipRegistrationPolicy.isClatIpv4Address("192.0.0.7"))
        assertFalse(SipRegistrationPolicy.isClatIpv4Address("192.0.0.8"))
        assertFalse(SipRegistrationPolicy.isClatIpv4Address("192.168.1.10"))
        assertFalse(SipRegistrationPolicy.isClatIpv4Address("10.0.0.2"))
        assertFalse(SipRegistrationPolicy.isClatIpv4Address("64:ff9b::c000:2"))
    }

    @Test
    fun isNat64OrClatLink_detectsClatNat64PrefixAndIpv6OnlyLinks() {
        assertTrue(
            SipRegistrationPolicy.isNat64OrClatLink(
                linkAddressHosts = listOf("192.0.0.2", "2400:c620::1234"),
                hasNat64Prefix = false
            )
        )
        assertTrue(
            SipRegistrationPolicy.isNat64OrClatLink(
                linkAddressHosts = listOf("10.22.33.44"),
                hasNat64Prefix = true
            )
        )
        assertTrue(
            SipRegistrationPolicy.isNat64OrClatLink(
                linkAddressHosts = listOf("fe80::1", "2400:c620::1234"),
                hasNat64Prefix = false
            )
        )
        assertFalse(
            SipRegistrationPolicy.isNat64OrClatLink(
                linkAddressHosts = listOf("192.168.1.10", "fe80::1"),
                hasNat64Prefix = false
            )
        )
        assertFalse(
            SipRegistrationPolicy.isNat64OrClatLink(
                linkAddressHosts = listOf("10.22.33.44", "2400:c620::1234"),
                hasNat64Prefix = false
            )
        )
    }

    @Test
    fun resolveAccountNatRewritePolicy_disablesViaRewriteOnNat64OrClatNetwork() {
        val defaultPolicy = SipRegistrationPolicy.resolveAccountNatRewritePolicy()
        assertEquals(0, defaultPolicy.contactRewriteUse)
        assertEquals(1, defaultPolicy.viaRewriteUse)

        val nat64Policy = SipRegistrationPolicy.resolveAccountNatRewritePolicy(isNat64OrClatNetwork = true)
        assertEquals(0, nat64Policy.contactRewriteUse)
        assertEquals(0, nat64Policy.viaRewriteUse)
        assertEquals(1, nat64Policy.contactUseSrcPort)
        assertEquals(0, nat64Policy.sipOutboundUse)
        assertEquals(25, nat64Policy.udpKeepAliveIntervalSec)
    }

    @Test
    fun synthesizeNat64Ipv6_handlesWellKnownAndCustom96Prefixes() {
        assertEquals(
            "64:ff9b::67aa:e70a",
            SipRegistrationPolicy.synthesizeNat64Ipv6("64:ff9b::/96", "103.170.231.10")
        )
        assertEquals(
            "64:ff9b::c000:2",
            SipRegistrationPolicy.synthesizeNat64Ipv6("64:ff9b::/96", "192.0.0.2")
        )
        assertEquals(
            "2001:db8:64::c000:2",
            SipRegistrationPolicy.synthesizeNat64Ipv6("2001:db8:64::/96", "192.0.0.2")
        )
        assertEquals(
            "64:ff9b:0:0:0:0:67aa:e70a",
            SipRegistrationPolicy.synthesizeNat64Ipv6("64:ff9b::0/96", "103.170.231.10")
        )
        assertEquals(null, SipRegistrationPolicy.synthesizeNat64Ipv6("64:ff9b::/64", "103.170.231.10"))
        assertEquals(null, SipRegistrationPolicy.synthesizeNat64Ipv6("64:ff9b::/96", "sip.amarip.net"))
        assertEquals(null, SipRegistrationPolicy.synthesizeNat64Ipv6(null, "103.170.231.10"))
    }

    @Test
    fun shouldPreferIpv6OnAttempt_alternatesOnNat64FallbackRetries() {
        assertFalse(
            SipRegistrationPolicy.shouldPreferIpv6OnAttempt(
                isIpv6Literal = false,
                isIpv6Only = false,
                isDualStack = false,
                retryAttempt = 0,
                hasNat64Fallback = true
            )
        )
        assertTrue(
            SipRegistrationPolicy.shouldPreferIpv6OnAttempt(
                isIpv6Literal = false,
                isIpv6Only = false,
                isDualStack = false,
                retryAttempt = 1,
                hasNat64Fallback = true
            )
        )
        assertFalse(
            SipRegistrationPolicy.shouldPreferIpv6OnAttempt(
                isIpv6Literal = false,
                isIpv6Only = false,
                isDualStack = false,
                retryAttempt = 2,
                hasNat64Fallback = true
            )
        )
        assertTrue(
            SipRegistrationPolicy.shouldPreferIpv6OnAttempt(
                isIpv6Literal = false,
                isIpv6Only = false,
                isDualStack = false,
                retryAttempt = 0,
                hasNat64Fallback = true,
                forceNat64Ipv6 = true
            )
        )
    }

    @Test
    fun detectNat64Ipv6Rewrite_matchesExactSignal183AndRegisterHeadersAndIgnoresIpv4() {
        val signal183 = """
            SIP/2.0 183 Session Progress
            Via: SIP/2.0/UDP [64:ff9b::67aa:e70a]:5060;rport;branch=z9hG4bKPja7558e0e
            Contact: <sip:gw@[64:ff9b::67aa:e70a]:5060>
            Server: SIGNAL/1.0
            Content-Type: application/sdp

            v=0
            o=SemuxGW 8226040713 4556778122 IN IP6 64:ff9b::67aa:e70a
            c=IN IP6 64:ff9b::67aa:e70a
            m=audio 10128 RTP/AVP 8 96
        """.trimIndent()
        assertEquals(
            "64:ff9b::67aa:e70a",
            SipRegistrationPolicy.detectNat64Ipv6Rewrite(signal183)
        )

        val reg200 = """
            SIP/2.0 200 OK
            Via: SIP/2.0/UDP [64:ff9b::c000:2]:37654;rport;branch=z9hG4bK123
            Contact: <sip:09649915711@[64:ff9b::c000:2]:37654>;expires=180
        """.trimIndent()
        assertEquals(
            "64:ff9b::c000:2",
            SipRegistrationPolicy.detectNat64Ipv6Rewrite(reg200)
        )

        val customPrefix = """
            v=0
            c=IN IP6 2001:db8:64::67aa:e70a
        """.trimIndent()
        assertEquals(
            "2001:db8:64::67aa:e70a",
            SipRegistrationPolicy.detectNat64Ipv6Rewrite(customPrefix, "2001:db8:64::/96")
        )

        val normalIpv4 = """
            SIP/2.0 200 OK
            Via: SIP/2.0/UDP 192.168.1.10:5060;rport;branch=z9hG4bK123
            Contact: <sip:09649915711@192.168.1.10:5060>;expires=180
            c=IN IP4 103.170.231.10
        """.trimIndent()
        assertEquals(null, SipRegistrationPolicy.detectNat64Ipv6Rewrite(normalIpv4))
    }

    @Test
    fun hasSdpAddressFamilyMismatch_flagsIp4LocalWithIp6Remote() {
        val localV4 = "v=0\no=- 1 1 IN IP4 192.0.0.2\nc=IN IP4 192.0.0.2\nm=audio 4008 RTP/AVP 8"
        val remoteV6 = "v=0\no=SemuxGW 1 1 IN IP6 64:ff9b::67aa:e70a\nc=IN IP6 64:ff9b::67aa:e70a\nm=audio 10128 RTP/AVP 8"
        val remoteV4 = "v=0\no=SemuxGW 1 1 IN IP4 103.170.231.10\nc=IN IP4 103.170.231.10\nm=audio 10128 RTP/AVP 8"

        assertTrue(SipRegistrationPolicy.hasSdpAddressFamilyMismatch(localV4, remoteV6))
        assertFalse(SipRegistrationPolicy.hasSdpAddressFamilyMismatch(localV4, remoteV4))
        assertFalse(SipRegistrationPolicy.hasSdpAddressFamilyMismatch(remoteV6, remoteV6))
        assertFalse(SipRegistrationPolicy.hasSdpAddressFamilyMismatch(null, remoteV6))
    }
}
