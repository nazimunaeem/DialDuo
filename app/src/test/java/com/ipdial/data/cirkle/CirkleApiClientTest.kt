package com.ipdial.data.cirkle

import com.ipdial.data.session.OperatorCookieHelper
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CirkleApiClientTest {

    @After
    fun tearDown() {
        CirkleApiClient.resetTransportForTests()
    }

    @Test
    fun sendOtp_409StaleActionDiscoversNewHashFromNextChunkAndRetriesOnce() = runBlocking {
        val postedActions = mutableListOf<String>()
        val newSendAction = "7fa1b2c3d4e5f60718293a4b5c6d7e8f9012345678"

        CirkleApiClient.transport = object : CirkleApiClient.CirkleHttpTransport {
            override fun get(urlString: String, cookiesToSend: Map<String, String>): CirkleApiClient.RawHttpResult {
                return when (urlString) {
                    "https://cirkle.digital/en" -> CirkleApiClient.RawHttpResult.Success(
                        code = 200,
                        body = """<html><script src="/_next/static/chunks/app/en/page-abc123.js"></script></html>""",
                        rawCookies = listOf("sid=initial; Path=/"),
                        finalUrl = "https://cirkle.digital/en"
                    )
                    "https://cirkle.digital/_next/static/chunks/app/en/page-abc123.js" ->
                        CirkleApiClient.RawHttpResult.Success(
                            code = 200,
                            body = """const a=(0,r.createServerReference)("$newSendAction",r.callServer,void 0,r.findSourceMapURL,"sendOtp");""",
                            rawCookies = emptyList()
                        )
                    else -> error("Unexpected GET: $urlString")
                }
            }

            override fun post(
                urlString: String,
                actionId: String,
                routerState: String,
                body: String,
                cookiesToSend: Map<String, String>,
                originUrl: String,
                accessToken: String
            ): CirkleApiClient.RawHttpResult {
                postedActions.add(actionId)
                assertEquals("https://cirkle.digital", originUrl)
                return if (actionId != newSendAction) {
                    CirkleApiClient.RawHttpResult.HttpError(
                        code = 409,
                        body = """Server Action "$actionId" was not found on the server.""",
                        rawCookies = emptyList()
                    )
                } else {
                    CirkleApiClient.RawHttpResult.Success(
                        code = 200,
                        body = "0:{\"a\":\"$@1\"}\n1:{\"success\":true,\"ref\":\"ref_new_1\",\"message\":\"OTP sent\"}",
                        rawCookies = emptyList()
                    )
                }
            }
        }

        val res = CirkleApiClient.sendOtp("01612345678")
        assertTrue(res is CirkleApiResult.Success)
        assertEquals("01612345678", (res as CirkleApiResult.Success).data)
        assertEquals(2, postedActions.size)
        assertEquals(newSendAction, postedActions[1])

        // Second call uses cached discovered action ID directly without hitting 409 again.
        postedActions.clear()
        val res2 = CirkleApiClient.sendOtp("01612345678")
        assertTrue(res2 is CirkleApiResult.Success)
        assertEquals(listOf(newSendAction), postedActions)
    }

    @Test
    fun sendOtp_409BackendCooldownDoesNotRetryAndSurfacesServerMessage() = runBlocking {
        var postCalls = 0

        CirkleApiClient.transport = object : CirkleApiClient.CirkleHttpTransport {
            override fun get(urlString: String, cookiesToSend: Map<String, String>): CirkleApiClient.RawHttpResult =
                CirkleApiClient.RawHttpResult.Success(
                    code = 200,
                    body = """<html><script src="/_next/static/chunks/page.js"></script></html>""",
                    rawCookies = emptyList()
                )

            override fun post(
                urlString: String,
                actionId: String,
                routerState: String,
                body: String,
                cookiesToSend: Map<String, String>,
                originUrl: String,
                accessToken: String
            ): CirkleApiClient.RawHttpResult {
                postCalls++
                return CirkleApiClient.RawHttpResult.HttpError(
                    code = 409,
                    body = """1:{"success":false,"message":"OTP already sent. Please wait 60 seconds."}""",
                    rawCookies = emptyList()
                )
            }
        }

        val res = CirkleApiClient.sendOtp("01612345678")
        assertTrue(res is CirkleApiResult.Failure)
        assertEquals(409, (res as CirkleApiResult.Failure).httpCode)
        assertEquals("OTP already sent. Please wait 60 seconds.", res.message)
        assertEquals(1, postCalls)
    }

    @Test
    fun sendOtp_409RscErrorFrameExtractsMessageWithoutRetryingCooldown() = runBlocking {
        var postCalls = 0

        CirkleApiClient.transport = object : CirkleApiClient.CirkleHttpTransport {
            override fun get(urlString: String, cookiesToSend: Map<String, String>): CirkleApiClient.RawHttpResult =
                CirkleApiClient.RawHttpResult.Success(200, "<html></html>", emptyList())

            override fun post(
                urlString: String,
                actionId: String,
                routerState: String,
                body: String,
                cookiesToSend: Map<String, String>,
                originUrl: String,
                accessToken: String
            ): CirkleApiClient.RawHttpResult {
                postCalls++
                return CirkleApiClient.RawHttpResult.HttpError(
                    code = 409,
                    body = """0:{"a":"$@1"}\n1:E{"digest":"123","message":"Too many requests. Please wait."}""".replace("\\n", "\n"),
                    rawCookies = emptyList()
                )
            }
        }

        val res = CirkleApiClient.sendOtp("01612345678")
        assertTrue(res is CirkleApiResult.Failure)
        assertEquals("Too many requests. Please wait.", (res as CirkleApiResult.Failure).message)
        assertEquals(1, postCalls)
    }

    @Test
    fun sendOtp_409EmptyBodyReturnsActionableConflictMessage() = runBlocking {
        CirkleApiClient.transport = object : CirkleApiClient.CirkleHttpTransport {
            override fun get(urlString: String, cookiesToSend: Map<String, String>): CirkleApiClient.RawHttpResult =
                CirkleApiClient.RawHttpResult.Success(200, "<html></html>", emptyList())

            override fun post(
                urlString: String,
                actionId: String,
                routerState: String,
                body: String,
                cookiesToSend: Map<String, String>,
                originUrl: String,
                accessToken: String
            ): CirkleApiClient.RawHttpResult =
                CirkleApiClient.RawHttpResult.HttpError(409, "", emptyList())
        }

        val res = CirkleApiClient.sendOtp("01612345678")
        assertTrue(res is CirkleApiResult.Failure)
        val failure = res as CirkleApiResult.Failure
        assertEquals(409, failure.httpCode)
        assertTrue(failure.message.contains("409"))
    }

    @Test
    fun sendOtp_usesRedirectedFinalUrlAndOrigin() = runBlocking {
        var capturedUrl = ""
        var capturedOrigin = ""

        CirkleApiClient.transport = object : CirkleApiClient.CirkleHttpTransport {
            override fun get(urlString: String, cookiesToSend: Map<String, String>): CirkleApiClient.RawHttpResult =
                CirkleApiClient.RawHttpResult.Success(
                    code = 200,
                    body = "<html></html>",
                    rawCookies = emptyList(),
                    finalUrl = "https://www.cirkle.digital/en"
                )

            override fun post(
                urlString: String,
                actionId: String,
                routerState: String,
                body: String,
                cookiesToSend: Map<String, String>,
                originUrl: String,
                accessToken: String
            ): CirkleApiClient.RawHttpResult {
                capturedUrl = urlString
                capturedOrigin = originUrl
                return CirkleApiClient.RawHttpResult.Success(
                    code = 200,
                    body = """1:{"success":true,"ref":"ref_www"}""",
                    rawCookies = emptyList()
                )
            }
        }

        val res = CirkleApiClient.sendOtp("01612345678")
        assertTrue(res is CirkleApiResult.Success)
        assertEquals("https://www.cirkle.digital/en", capturedUrl)
        assertEquals("https://www.cirkle.digital", capturedOrigin)
    }

    @Test
    fun extractNextScriptUrls_prioritizesPageAndAuthChunks() {
        val html = """
            <script src="/_next/static/chunks/vendors-111.js"></script>
            <script src="/_next/static/chunks/app/en/page-222.js"></script>
            <script src="/_next/static/chunks/auth-login-333.js"></script>
        """.trimIndent()
        val urls = OperatorCookieHelper.extractNextScriptUrls(html, "https://cirkle.digital/")
        assertEquals(3, urls.size)
        assertEquals("https://cirkle.digital/_next/static/chunks/auth-login-333.js", urls[0])
        assertEquals("https://cirkle.digital/_next/static/chunks/app/en/page-222.js", urls[1])
        assertEquals("https://cirkle.digital/_next/static/chunks/vendors-111.js", urls[2])
    }

    @Test
    fun parseAuthSessionResponse_extractsTokensAndIsoExpiry() {
        val json = """
            {
              "user": {
                "name": "Test User",
                "msisdn": "01612345678",
                "operator": "airtel",
                "accessToken": "acc_token_123",
                "refreshToken": "ref_token_456"
              },
              "expires": "2027-01-19T18:26:49.731Z"
            }
        """.trimIndent()
        val parsed = CirkleBalanceParser.parseAuthSessionResponse(json)
        assertNotNull(parsed)
        assertEquals("acc_token_123", parsed!!.accessToken)
        assertEquals("ref_token_456", parsed.refreshToken)
        assertEquals("Test User", parsed.name)
        assertEquals("01612345678", parsed.msisdn)
        assertEquals("airtel", parsed.operator)
        assertEquals(java.time.Instant.parse("2027-01-19T18:26:49.731Z").toEpochMilli(), parsed.sessionExpiresAtMs)
    }

    @Test
    fun verifyOtpAndFetchDashboard_callsAuthSessionAndPersistsTokensAndRollingExpiry() = runBlocking {
        var sessionCalled = false
        var dashboardAuthHeader = ""
        val rollingExpiryIso = "2027-01-19T18:26:49.731Z"
        val rollingExpiryMs = java.time.Instant.parse(rollingExpiryIso).toEpochMilli()

        CirkleApiClient.transport = object : CirkleApiClient.CirkleHttpTransport {
            override fun get(urlString: String, cookiesToSend: Map<String, String>): CirkleApiClient.RawHttpResult =
                CirkleApiClient.RawHttpResult.Success(200, "<html></html>", listOf("sid=s1; Path=/"))

            override fun getSession(
                urlString: String,
                cookiesToSend: Map<String, String>,
                refererUrl: String
            ): CirkleApiClient.RawHttpResult {
                sessionCalled = true
                assertEquals("https://cirkle.digital/api/auth/session", urlString)
                assertEquals("https://cirkle.digital/en/account-details", refererUrl)
                return CirkleApiClient.RawHttpResult.Success(
                    code = 200,
                    body = """{"user":{"msisdn":"01612345678","accessToken":"tok_a","refreshToken":"tok_r"},"expires":"$rollingExpiryIso"}""",
                    rawCookies = listOf("next-auth.session-token=rotated_1; Path=/")
                )
            }

            override fun post(
                urlString: String,
                actionId: String,
                routerState: String,
                body: String,
                cookiesToSend: Map<String, String>,
                originUrl: String,
                accessToken: String
            ): CirkleApiClient.RawHttpResult {
                return when {
                    urlString.endsWith("/en") && body.contains("\"otp\"") ->
                        CirkleApiClient.RawHttpResult.Success(
                            code = 200,
                            body = """1:{"success":true,"message":"Verified"}""",
                            rawCookies = listOf("next-auth.session-token=initial_1; Path=/")
                        )
                    urlString.endsWith("/en") ->
                        CirkleApiClient.RawHttpResult.Success(
                            code = 200,
                            body = """1:{"success":true,"ref":"otp_ref_1","message":"OTP sent"}""",
                            rawCookies = emptyList()
                        )
                    urlString.endsWith("/en/dashboard") -> {
                        dashboardAuthHeader = accessToken
                        CirkleApiClient.RawHttpResult.Success(
                            code = 200,
                            body = """1:{"success":true,"data":{"mainBalance":99.5,"balanceUnit":"৳"}}""",
                            rawCookies = emptyList()
                        )
                    }
                    else -> error("Unexpected POST: $urlString")
                }
            }
        }

        val sendRes = CirkleApiClient.sendOtp("01612345678")
        assertTrue(sendRes is CirkleApiResult.Success)

        val verifyRes = CirkleApiClient.verifyOtpAndFetchDashboard("01612345678", "123456")
        assertTrue(verifyRes is CirkleApiResult.Success)
        val ok = verifyRes as CirkleApiResult.Success
        assertTrue(sessionCalled)
        assertEquals("tok_a", dashboardAuthHeader)
        assertEquals("tok_a", ok.data.accessToken)
        assertEquals("tok_r", ok.data.refreshToken)
        assertEquals("tok_a", ok.updatedAccessToken)
        assertEquals("tok_r", ok.updatedRefreshToken)
        assertTrue(ok.updatedSessionCookie.contains("next-auth.session-token=rotated_1"))
        assertEquals(rollingExpiryMs, ok.sessionExpiresAtMs)
        assertEquals(99.5, ok.data.summary?.mainBalance ?: -1.0, 0.01)
    }

    @Test
    fun fetchDashboard_refreshesSessionOn401AndRetriesReturningUpdatedTokens() = runBlocking {
        var dashboardCalls = 0
        var sessionCalls = 0
        val rollingExpiryIso = "2027-02-01T12:00:00.000Z"
        val rollingExpiryMs = java.time.Instant.parse(rollingExpiryIso).toEpochMilli()
        val futureJwtPayload = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"exp":${(System.currentTimeMillis() / 1000L) + 7200L}}""".toByteArray())
        val validExistingToken = "hdr.$futureJwtPayload.sig"

        CirkleApiClient.transport = object : CirkleApiClient.CirkleHttpTransport {
            override fun get(urlString: String, cookiesToSend: Map<String, String>): CirkleApiClient.RawHttpResult =
                error("Unexpected GET: $urlString")

            override fun getSession(
                urlString: String,
                cookiesToSend: Map<String, String>,
                refererUrl: String
            ): CirkleApiClient.RawHttpResult {
                sessionCalls++
                return CirkleApiClient.RawHttpResult.Success(
                    code = 200,
                    body = """{"user":{"accessToken":"fresh_tok","refreshToken":"fresh_ref"},"expires":"$rollingExpiryIso"}""",
                    rawCookies = listOf("next-auth.session-token=fresh_cookie; Path=/")
                )
            }

            override fun post(
                urlString: String,
                actionId: String,
                routerState: String,
                body: String,
                cookiesToSend: Map<String, String>,
                originUrl: String,
                accessToken: String
            ): CirkleApiClient.RawHttpResult {
                dashboardCalls++
                return if (dashboardCalls == 1) {
                    assertEquals(validExistingToken, accessToken)
                    CirkleApiClient.RawHttpResult.HttpError(401, """{"error":"Unauthorized"}""", emptyList())
                } else {
                    assertEquals("fresh_tok", accessToken)
                    assertEquals("fresh_cookie", cookiesToSend["next-auth.session-token"])
                    CirkleApiClient.RawHttpResult.Success(
                        code = 200,
                        body = """1:{"success":true,"data":{"mainBalance":42.0,"balanceUnit":"৳"}}""",
                        rawCookies = emptyList()
                    )
                }
            }
        }

        val line = CirkleLineAccount(
            id = "01612345678",
            msisdn = "01612345678",
            accessToken = validExistingToken,
            refreshToken = "old_ref",
            sessionCookie = "next-auth.session-token=old_cookie"
        )
        val res = CirkleApiClient.fetchDashboard(line)
        assertTrue(res is CirkleApiResult.Success)
        val ok = res as CirkleApiResult.Success
        assertEquals(1, sessionCalls)
        assertEquals(2, dashboardCalls)
        assertEquals("fresh_tok", ok.updatedAccessToken)
        assertEquals("fresh_ref", ok.updatedRefreshToken)
        assertTrue(ok.updatedSessionCookie.contains("next-auth.session-token=fresh_cookie"))
        assertEquals(rollingExpiryMs, ok.sessionExpiresAtMs)
        assertEquals(42.0, ok.data.mainBalance ?: -1.0, 0.01)
    }

    @Test
    fun fetchDashboard_discoversBalanceActionFromChunkWhileIgnoringLayoutAction() = runBlocking {
        val layoutAction = "6051fafb02c7496ae0de2298b0dee6df02666be1fe"
        val newBalanceAction = "7faabbccddeeff00112233445566778899aabbccdd"
        val postedActions = mutableListOf<String>()
        val futureJwtPayload = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"exp":${(System.currentTimeMillis() / 1000L) + 7200L}}""".toByteArray())
        val validToken = "hdr.$futureJwtPayload.sig"

        CirkleApiClient.transport = object : CirkleApiClient.CirkleHttpTransport {
            override fun get(urlString: String, cookiesToSend: Map<String, String>): CirkleApiClient.RawHttpResult {
                return when (urlString) {
                    "https://cirkle.digital/en/dashboard" -> CirkleApiClient.RawHttpResult.Success(
                        code = 200,
                        body = """<html><script src="/_next/static/chunks/app/en/dashboard/page-999.js"></script></html>""",
                        rawCookies = emptyList()
                    )
                    "https://cirkle.digital/_next/static/chunks/app/en/dashboard/page-999.js" ->
                        CirkleApiClient.RawHttpResult.Success(
                            code = 200,
                            body = """
                                const l=(0,r.createServerReference)("$layoutAction",r.callServer,void 0,r.findSourceMapURL,"getDashboardLayout");
                                const b=(0,r.createServerReference)("$newBalanceAction",r.callServer,void 0,r.findSourceMapURL,"getBalance");
                            """.trimIndent(),
                            rawCookies = emptyList()
                        )
                    else -> error("Unexpected GET: $urlString")
                }
            }

            override fun post(
                urlString: String,
                actionId: String,
                routerState: String,
                body: String,
                cookiesToSend: Map<String, String>,
                originUrl: String,
                accessToken: String
            ): CirkleApiClient.RawHttpResult {
                postedActions.add(actionId)
                return if (actionId != newBalanceAction) {
                    CirkleApiClient.RawHttpResult.HttpError(
                        code = 409,
                        body = """Server Action "$actionId" was not found.""",
                        rawCookies = emptyList()
                    )
                } else {
                    CirkleApiClient.RawHttpResult.Success(
                        code = 200,
                        body = """1:{"success":true,"data":{"mainBalance":150.25,"balanceUnit":"৳"}}""",
                        rawCookies = emptyList()
                    )
                }
            }
        }

        val line = CirkleLineAccount(
            id = "01612345678",
            msisdn = "01612345678",
            accessToken = validToken,
            sessionCookie = "sid=abc"
        )
        val res = CirkleApiClient.fetchDashboard(line)
        assertTrue(res is CirkleApiResult.Success)
        assertEquals(2, postedActions.size)
        assertEquals(newBalanceAction, postedActions[1])
        assertEquals(150.25, (res as CirkleApiResult.Success).data.mainBalance ?: -1.0, 0.01)
    }

    @Test
    fun verifyOtp_serverActionUnavailableDiscoversNestedLazyChunkOnRedirectedOrigin() = runBlocking {
        val unrelatedAction1 = "601111111111111111111111111111111111111111"
        val unrelatedAction2 = "602222222222222222222222222222222222222222"
        val realVerifyAction = "609999999999999999999999999999999999999999"
        val verifyPosts = mutableListOf<Triple<String, String, String>>()

        CirkleApiClient.transport = object : CirkleApiClient.CirkleHttpTransport {
            override fun get(urlString: String, cookiesToSend: Map<String, String>): CirkleApiClient.RawHttpResult {
                return when (urlString) {
                    "https://cirkle.digital/en",
                    "https://www.cirkle.digital/en" -> CirkleApiClient.RawHttpResult.Success(
                        code = 200,
                        body = """<html><link rel="preload" as="script" href="/_next/static/chunks/app/en/page-main.js" /></html>""",
                        rawCookies = listOf("sid=s1; Path=/"),
                        finalUrl = "https://www.cirkle.digital/en"
                    )
                    "https://www.cirkle.digital/_next/static/chunks/app/en/page-main.js" ->
                        CirkleApiClient.RawHttpResult.Success(
                            code = 200,
                            body = """
                                const x=(0,r.createServerReference)("$unrelatedAction1",r.callServer);
                                const y=(0,r.createServerReference)("$unrelatedAction2",r.callServer);
                                const lazy="static/chunks/auth-verify-modal-777.js";
                            """.trimIndent(),
                            rawCookies = emptyList()
                        )
                    "https://www.cirkle.digital/_next/static/chunks/auth-verify-modal-777.js" ->
                        CirkleApiClient.RawHttpResult.Success(
                            code = 200,
                            body = """const v=(0,r.createServerReference)("$realVerifyAction",r.callServer,void 0,r.findSourceMapURL,"confirmOtp");""",
                            rawCookies = emptyList()
                        )
                    else -> error("Unexpected GET: $urlString")
                }
            }

            override fun getSession(
                urlString: String,
                cookiesToSend: Map<String, String>,
                refererUrl: String
            ): CirkleApiClient.RawHttpResult = CirkleApiClient.RawHttpResult.Success(
                code = 200,
                body = """{"user":{"msisdn":"01612345678","accessToken":"tok_v","refreshToken":"ref_v"},"expires":"2027-02-15T00:00:00.000Z"}""",
                rawCookies = emptyList()
            )

            override fun post(
                urlString: String,
                actionId: String,
                routerState: String,
                body: String,
                cookiesToSend: Map<String, String>,
                originUrl: String,
                accessToken: String
            ): CirkleApiClient.RawHttpResult {
                return when {
                    body.contains("\"otp\"") -> {
                        verifyPosts.add(Triple(urlString, originUrl, actionId))
                        if (actionId == realVerifyAction) {
                            CirkleApiClient.RawHttpResult.Success(
                                code = 200,
                                body = """1:{"success":true,"message":"OTP verified"}""",
                                rawCookies = listOf("next-auth.session-token=ok; Path=/")
                            )
                        } else {
                            CirkleApiClient.RawHttpResult.Success(
                                code = 200,
                                body = """1:{"success":false,"message":"Server action unavailable"}""",
                                rawCookies = emptyList()
                            )
                        }
                    }
                    urlString.endsWith("/en/dashboard") -> CirkleApiClient.RawHttpResult.Success(
                        code = 200,
                        body = """1:{"success":true,"data":{"mainBalance":12.5,"balanceUnit":"৳"}}""",
                        rawCookies = emptyList()
                    )
                    else -> CirkleApiClient.RawHttpResult.Success(
                        code = 200,
                        body = """1:{"success":true,"ref":"ref_123","message":"OTP sent"}""",
                        rawCookies = emptyList()
                    )
                }
            }
        }

        val sendRes = CirkleApiClient.sendOtp("01612345678")
        assertTrue(sendRes is CirkleApiResult.Success)

        val verifyRes = CirkleApiClient.verifyOtpAndFetchDashboard("01612345678", "654321")
        assertTrue(verifyRes is CirkleApiResult.Success)
        assertEquals(2, verifyPosts.size)
        assertEquals("https://www.cirkle.digital/en", verifyPosts[0].first)
        assertEquals("https://www.cirkle.digital", verifyPosts[0].second)
        assertEquals(realVerifyAction, verifyPosts[1].third)
    }

    @Test
    fun extractNextScriptUrls_findsPreloadLinksAndEscapedRscChunkPaths() {
        val html = """
            <html>
              <link rel="preload" as="script" href="/_next/static/chunks/polyfills-000.js">
              <script>self.__next_f.push([1,"/_next\/static\/chunks\/verify-otp-111.js"])</script>
              <script src="https://evil.example.com/_next/static/chunks/auth-bad.js"></script>
            </html>
        """.trimIndent()
        val urls = OperatorCookieHelper.extractNextScriptUrls(html, "https://cirkle.digital")
        assertEquals(2, urls.size)
        assertEquals("https://cirkle.digital/_next/static/chunks/verify-otp-111.js", urls[0])
        assertEquals("https://cirkle.digital/_next/static/chunks/polyfills-000.js", urls[1])
    }
}
