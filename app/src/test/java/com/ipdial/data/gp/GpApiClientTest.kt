package com.ipdial.data.gp

import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GpApiClientTest {

    @After
    fun tearDown() {
        GpApiClient.resetTransportForTests()
    }

    @Test
    fun fullOtpAndRefreshFlow_sendsExpectedHeadersCookiesAndParsesDashboard() = runBlocking {
        val recordedRequests = java.util.Collections.synchronizedList(mutableListOf<Pair<GpHttpRequest, Map<String, String>>>())

        GpApiClient.transport = object : GpHttpTransport {
            override fun execute(
                request: GpHttpRequest,
                sessionCookies: MutableMap<String, String>
            ): GpHttpResponse {
                recordedRequests.add(request to LinkedHashMap(sessionCookies))
                return when {
                    request.method == "GET" && request.url == DEFAULT_GP_BOOTSTRAP_URL -> {
                        sessionCookies["lb_session"] = "lb_cookie_1"
                        GpHttpResponse.Response(200, request.url, "<html></html>")
                    }
                    request.method == "POST" && request.url == "$DEFAULT_GP_OTP_API/otp" -> {
                        val bodyObj = JsonParser.parseString(request.body!!).asJsonObject
                        assertEquals("01712345678", bodyObj.get("msisdn").asString)
                        GpHttpResponse.Response(200, request.url, """{"status":true,"message":"OTP sent"}""")
                    }
                    request.method == "GET" && request.url == "$DEFAULT_GP_OTP_API/otp-permission" -> {
                        sessionCookies["XSRF-TOKEN"] = "xsrf%3Dtoken_value"
                        GpHttpResponse.Response(200, request.url, """{"status":true}""")
                    }
                    request.method == "POST" && request.url == "$DEFAULT_GP_OTP_API/verify_otp" -> {
                        assertEquals("xsrf=token_value", request.headers["X-XSRF-TOKEN"])
                        val bodyObj = JsonParser.parseString(request.body!!).asJsonObject
                        assertEquals("01712345678", bodyObj.get("msisdn").asString)
                        assertEquals("1234", bodyObj.get("otp_value").asString)
                        assertTrue(bodyObj.get("keepAlive").asBoolean)
                        assertEquals(DEFAULT_GP_REFERRER, bodyObj.get("referrer").asString)
                        GpHttpResponse.Response(200, request.url, """{"status":true,"token":{"token":"gp_jwt_999"}}""")
                    }
                    request.method == "GET" && request.url == DEFAULT_GP_ACCOUNT_API -> {
                        assertEquals("Bearer gp_jwt_999", request.headers["Authorization"])
                        assertEquals("weblogin", request.headers["channelId"])
                        GpHttpResponse.Response(
                            200,
                            request.url,
                            """{"status":true,"data":{"customerName":"Nabil","connectionType":"Prepaid"}}"""
                        )
                    }
                    request.method == "GET" && request.url == DEFAULT_GP_DASHBOARD_URL -> {
                        assertEquals("gp_jwt_999", sessionCookies["gp_web_token"])
                        assertEquals("Bearer gp_jwt_999", request.headers["Authorization"])
                        assertEquals("weblogin", request.headers["channelId"])
                        assertEquals("text/html,application/xhtml+xml", request.headers["Accept"])
                        GpHttpResponse.Response(
                            200,
                            request.url,
                            """<script id="__NEXT_DATA__">{"props":{"pageProps":{"dashboard_basic_data":{"balance":88.2,"int_available":"2 GB","voice_available":50,"sms_available":10}}}}</script>"""
                        )
                    }
                    else -> error("Unexpected request: ${request.method} ${request.url}")
                }
            }
        }

        val sendRes = GpApiClient.sendOtp("+8801712345678")
        assertTrue(sendRes is GpApiResult.Success)
        assertEquals("01712345678", (sendRes as GpApiResult.Success).data)

        val verifyRes = GpApiClient.verifyOtpAndFetchDashboard("01712345678", "1234")
        assertTrue(verifyRes is GpApiResult.Success)
        val auth = (verifyRes as GpApiResult.Success).data
        assertEquals("gp_jwt_999", auth.accessToken)
        assertEquals("৳ 88.20", auth.summary.mainBalanceText)
        assertEquals("2 GB", auth.summary.internetAvailable)
        assertEquals("50 Min", auth.summary.voiceDisplay)
        assertEquals("10 SMS", auth.summary.smsDisplay)
        assertEquals("Nabil", auth.summary.accountTitle)
        assertEquals("Prepaid", auth.summary.connectionType)
        assertEquals(6, recordedRequests.size)

        val refreshRes = GpApiClient.refreshLine(
            GpLineAccount(
                id = "gp_01712345678",
                msisdn = auth.normalizedMsisdn,
                accessToken = auth.accessToken,
                sessionCookie = auth.sessionCookie
            )
        )
        assertTrue(refreshRes is GpApiResult.Success)
    }

    @Test
    fun refreshLine_marksUnauthorizedOn401AndDomainAllowlistBlocksUntrustedUrls() = runBlocking {
        assertTrue(GpApiClient.isTrustedGpUrl("https://www.grameenphone.com/dashboard"))
        assertTrue(GpApiClient.isTrustedGpUrl("https://webloginda.grameenphone.com/backend/api/v1/otp"))
        assertFalse(GpApiClient.isTrustedGpUrl("http://www.grameenphone.com/dashboard"))
        assertFalse(GpApiClient.isTrustedGpUrl("https://evil-grameenphone.com/dashboard"))
        assertFalse(GpApiClient.isTrustedGpUrl("https://grameenphone.com.attacker.test/"))

        GpApiClient.transport = object : GpHttpTransport {
            override fun execute(
                request: GpHttpRequest,
                sessionCookies: MutableMap<String, String>
            ): GpHttpResponse {
                return GpHttpResponse.Response(401, request.url, """{"message":"Token expired"}""")
            }
        }

        val res = GpApiClient.refreshLine(
            GpLineAccount(
                id = "gp_01712345678",
                msisdn = "01712345678",
                accessToken = "stale_token"
            )
        )
        assertTrue(res is GpApiResult.Failure)
        val fail = res as GpApiResult.Failure
        assertTrue(fail.isUnauthorized)
        assertEquals(401, fail.httpCode)
    }

    @Test
    fun refreshLine_skipsAccountLookupWhenPreviouslyFetchedEvenWithoutTitleOrType() = runBlocking {
        val urls = mutableListOf<String>()
        GpApiClient.transport = object : GpHttpTransport {
            override fun execute(
                request: GpHttpRequest,
                sessionCookies: MutableMap<String, String>
            ): GpHttpResponse {
                urls.add(request.url)
                return GpHttpResponse.Response(
                    code = 200,
                    finalUrl = request.url,
                    body = """<script id="__NEXT_DATA__">{"props":{"pageProps":{"dashboard_basic_data":{"balance":15.0,"int_available":"1 GB","voice_available":20,"sms_available":5}}}}</script>"""
                )
            }
        }

        val res = GpApiClient.refreshLine(
            line = GpLineAccount(
                id = "gp_01712345678",
                msisdn = "01712345678",
                accessToken = "gp_jwt",
                lastFetchedAtMs = 1_700_000_000_000L
            ),
            allowTimeoutRetry = false,
            skipAccountLookupIfCached = true
        )

        assertTrue(res is GpApiResult.Success)
        assertEquals(listOf(DEFAULT_GP_DASHBOARD_URL), urls)
    }

    @Test
    fun refreshLine_retriesOnceWhenDashboardBalanceIsNullAndAcceptsPopulatedRetry() = runBlocking {
        var dashCalls = 0
        GpApiClient.transport = object : GpHttpTransport {
            override fun execute(
                request: GpHttpRequest,
                sessionCookies: MutableMap<String, String>
            ): GpHttpResponse {
                return when (request.url) {
                    DEFAULT_GP_ACCOUNT_API -> GpHttpResponse.Response(
                        code = 200,
                        finalUrl = request.url,
                        body = """{"status":true,"data":{"customerName":"GP User","connectionType":"Prepaid"}}"""
                    )
                    DEFAULT_GP_DASHBOARD_URL -> {
                        dashCalls++
                        val body = if (dashCalls == 1) {
                            """<script id="__NEXT_DATA__">{"props":{"pageProps":{"dashboard_basic_data":{"balance":null,"int_available":null,"voice_available":12,"sms_available":3}}}}</script>"""
                        } else {
                            """<script id="__NEXT_DATA__">{"props":{"pageProps":{"dashboard_basic_data":{"balance":44.0,"int_available":"500 MB","voice_available":12,"sms_available":3}}}}</script>"""
                        }
                        GpHttpResponse.Response(200, request.url, body)
                    }
                    else -> error("Unexpected URL: ${request.url}")
                }
            }
        }

        val res = GpApiClient.refreshLine(
            line = GpLineAccount(
                id = "gp_01712345678",
                msisdn = "01712345678",
                accessToken = "gp_jwt"
            ),
            allowTimeoutRetry = true,
            skipAccountLookupIfCached = false
        )

        assertTrue(res is GpApiResult.Success)
        val summary = (res as GpApiResult.Success).data.summary
        assertEquals(2, dashCalls)
        assertEquals("৳ 44.00", summary.mainBalanceText)
        assertEquals("500 MB", summary.internetAvailable)
    }

    @Test
    fun refreshLine_succeedsWithPlaceholderBalanceWhenDashboardStaysNullAfterRetry() = runBlocking {
        var dashCalls = 0
        GpApiClient.transport = object : GpHttpTransport {
            override fun execute(
                request: GpHttpRequest,
                sessionCookies: MutableMap<String, String>
            ): GpHttpResponse {
                return when (request.url) {
                    DEFAULT_GP_ACCOUNT_API -> GpHttpResponse.Response(
                        code = 200,
                        finalUrl = request.url,
                        body = """{"status":true,"data":{"customerName":"GP User","connectionType":"Prepaid"}}"""
                    )
                    DEFAULT_GP_DASHBOARD_URL -> {
                        dashCalls++
                        GpHttpResponse.Response(
                            code = 200,
                            finalUrl = request.url,
                            body = """<script id="__NEXT_DATA__">{"props":{"pageProps":{"dashboard_basic_data":{"balance":null,"int_available":null,"voice_available":0,"sms_available":0}}}}</script>"""
                        )
                    }
                    else -> error("Unexpected URL: ${request.url}")
                }
            }
        }

        val res = GpApiClient.refreshLine(
            line = GpLineAccount(
                id = "gp_01712345678",
                msisdn = "01712345678",
                accessToken = "gp_jwt"
            ),
            allowTimeoutRetry = true,
            skipAccountLookupIfCached = false
        )

        assertTrue(res is GpApiResult.Success)
        val summary = (res as GpApiResult.Success).data.summary
        assertEquals(2, dashCalls)
        assertEquals("—", summary.mainBalanceText)
        assertEquals("0 MB", summary.internetAvailable)
        assertEquals("0 Min", summary.voiceDisplay)
        assertEquals("0 SMS", summary.smsDisplay)
    }
}
