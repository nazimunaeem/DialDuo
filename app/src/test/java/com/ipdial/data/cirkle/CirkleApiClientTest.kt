package com.ipdial.data.cirkle

import com.ipdial.data.session.OperatorCookieHelper
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
}
