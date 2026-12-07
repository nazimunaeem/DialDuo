package com.ipdial.data.session

import com.ipdial.data.gp.DEFAULT_GP_DASHBOARD_URL
import com.ipdial.data.gp.GpApiClient
import com.ipdial.data.gp.GpApiResult
import com.ipdial.data.gp.GpHttpRequest
import com.ipdial.data.gp.GpHttpResponse
import com.ipdial.data.gp.GpHttpTransport
import com.ipdial.data.gp.GpLineAccount
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class SessionKeepAliveAndCookieTest {

    @After
    fun tearDown() {
        GpApiClient.resetTransportForTests()
    }

    @Test
    fun applySetCookieHeaders_tracksAuthExpiryAndDeletesExpiredCookies() {
        val nowMs = 1_700_000_000_000L
        val cookies = linkedMapOf(
            "connect.sid" to "old_sid",
            "stale_token" to "abc"
        )

        val res = OperatorCookieHelper.applySetCookieHeaders(
            rawHeaders = listOf(
                "connect.sid=new_sid; Path=/; HttpOnly; Max-Age=86400",
                "analytics_id=xyz; Max-Age=60",
                "stale_token=deleted; Expires=Thu, 01 Jan 1970 00:00:00 GMT"
            ),
            target = cookies,
            nowMs = nowMs
        )

        assertEquals("new_sid", cookies["connect.sid"])
        assertEquals("xyz", cookies["analytics_id"])
        assertNull(cookies["stale_token"])
        // Prefers auth cookie expiry (86400s) over non-auth analytics cookie (60s)
        assertEquals(nowMs + 86_400_000L, res.earliestExpiryMs)
    }

    @Test
    fun decodeJwtExpiryMs_parsesValidJwtAndIgnoresMalformedTokens() {
        val header = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray())
        val payload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"01712345678","exp":1800000000}""".toByteArray())
        val jwt = "$header.$payload.sig"

        assertEquals(1_800_000_000_000L, OperatorCookieHelper.decodeJwtExpiryMs("Bearer $jwt"))
        assertEquals(0L, OperatorCookieHelper.decodeJwtExpiryMs("not_a_jwt"))
    }

    @Test
    fun discoverActionIdFromHtml_picksBalanceActionOverFallback() {
        val fallback = "4040e4eb400b7683fb92c179f32069a949876bb141"
        val newer = "7a9b1c2d3e4f5061728394a5b6c7d8e9f012345678"
        val html = """
            <script>
            self.__next_f.push([1,"otherHash":"0123456789abcdef0123456789abcdef0123456789"]);
            self.__next_f.push([1,"getBalanceAction":"$newer"]);
            </script>
        """.trimIndent()

        assertEquals(newer, OperatorCookieHelper.discoverActionIdFromHtml(html, fallback))
        assertEquals(fallback, OperatorCookieHelper.discoverActionIdFromHtml("", fallback))
    }

    @Test
    fun sessionKeepAlivePolicy_skipsFreshAndReauthAndRefreshesStaleOrNearExpiry() {
        val nowMs = 1_700_000_000_000L

        assertFalse(
            SessionKeepAlivePolicy.shouldRefreshInBackground(
                hasCredentials = true,
                requiresReauth = true,
                lastFetchedAtMs = 0L,
                sessionExpiresAtMs = 0L,
                nowMs = nowMs
            )
        )
        // Fresh within min 4h window -> skip
        assertFalse(
            SessionKeepAlivePolicy.shouldRefreshInBackground(
                hasCredentials = true,
                requiresReauth = false,
                lastFetchedAtMs = nowMs - 2 * 3_600_000L,
                sessionExpiresAtMs = nowMs + 12 * 3_600_000L,
                nowMs = nowMs
            )
        )
        // Past 4h and expiring within 6h buffer -> refresh
        assertTrue(
            SessionKeepAlivePolicy.shouldRefreshInBackground(
                hasCredentials = true,
                requiresReauth = false,
                lastFetchedAtMs = nowMs - 5 * 3_600_000L,
                sessionExpiresAtMs = nowMs + 4 * 3_600_000L,
                nowMs = nowMs
            )
        )
        // Past 4h with sliding session (no explicit expiry) -> refresh
        assertTrue(
            SessionKeepAlivePolicy.shouldRefreshInBackground(
                hasCredentials = true,
                requiresReauth = false,
                lastFetchedAtMs = nowMs - 6 * 3_600_000L,
                sessionExpiresAtMs = 0L,
                nowMs = nowMs
            )
        )
        // Long TTL + 5h old -> still within 12h fresh skip window
        assertFalse(
            SessionKeepAlivePolicy.shouldRefreshInBackground(
                hasCredentials = true,
                requiresReauth = false,
                lastFetchedAtMs = nowMs - 5 * 3_600_000L,
                sessionExpiresAtMs = nowMs + 48 * 3_600_000L,
                nowMs = nowMs
            )
        )

        // Foreground resume check
        assertFalse(
            SessionKeepAlivePolicy.shouldRefreshOnResume(
                hasCredentials = true,
                requiresReauth = false,
                lastFetchedAtMs = nowMs - 30 * 60_000L,
                sessionExpiresAtMs = nowMs + 10 * 3_600_000L,
                nowMs = nowMs
            )
        )
        assertTrue(
            SessionKeepAlivePolicy.shouldRefreshOnResume(
                hasCredentials = true,
                requiresReauth = false,
                lastFetchedAtMs = nowMs - 3 * 3_600_000L,
                sessionExpiresAtMs = nowMs + 10 * 3_600_000L,
                nowMs = nowMs
            )
        )
    }

    @Test
    fun gpRefreshLine_withCachedProfileUsesSingleRequestAndKeepsTitle() = runBlocking {
        val urls = mutableListOf<String>()
        GpApiClient.transport = object : GpHttpTransport {
            override fun execute(
                request: GpHttpRequest,
                sessionCookies: MutableMap<String, String>
            ): GpHttpResponse {
                urls.add(request.url)
                sessionCookies["gp_web_token"] = "rotated_cookie_1"
                return GpHttpResponse.Response(
                    code = 200,
                    finalUrl = request.url,
                    body = """<script id="__NEXT_DATA__">{"props":{"pageProps":{"dashboard_basic_data":{"balance":42.5,"int_available":"1.5 GB","voice_available":25,"sms_available":5}}}}</script>""",
                    setCookies = listOf("gp_web_token=rotated_cookie_1; Max-Age=43200")
                )
            }
        }

        val res = GpApiClient.refreshLine(
            line = GpLineAccount(
                id = "gp_01712345678",
                msisdn = "01712345678",
                accessToken = "gp_jwt",
                cachedAccountTitle = "My GP",
                cachedConnectionType = "Prepaid"
            ),
            allowTimeoutRetry = false,
            skipAccountLookupIfCached = true
        )

        assertTrue(res is GpApiResult.Success)
        val auth = (res as GpApiResult.Success).data
        assertEquals(listOf(DEFAULT_GP_DASHBOARD_URL), urls)
        assertEquals("My GP", auth.summary.accountTitle)
        assertEquals("Prepaid", auth.summary.connectionType)
        assertEquals("৳ 42.50", auth.summary.mainBalanceText)
        assertTrue(auth.sessionExpiresAtMs > System.currentTimeMillis())
    }
}
