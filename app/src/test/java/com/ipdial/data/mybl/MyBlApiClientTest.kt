package com.ipdial.data.mybl

import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MyBlApiClientTest {

    @After
    fun tearDown() {
        MyBlApiClient.resetTransportForTests()
    }

    @Test
    fun fetchAllBalanceDetails_401TriggersRefreshAndRetriesWithNewTokenAndPersistsRotatedTokens() = runBlocking {
        val requests = mutableListOf<String>()
        var refreshedSaved: MyBlAuthTokens? = null

        MyBlApiClient.transport = object : MyBlApiClient.MyBlHttpTransport {
            override fun get(
                urlString: String,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult {
                val auth = extraHeaders["Authorization"]
                requests.add("GET $urlString auth=$auth")
                return when {
                    urlString == MyBlApiClient.BALANCE_DETAILS_URL && auth == "Bearer old_access" ->
                        MyBlApiClient.HttpRawResult.Error(401, """{"message":"Unauthenticated"}""")
                    urlString == MyBlApiClient.BALANCE_DETAILS_URL && auth == "Bearer new_access" ->
                        MyBlApiClient.HttpRawResult.Success(
                            200,
                            """{"data":{"main_balance":45.5,"internet":{"remaining":"1.5","unit":"GB"}}}"""
                        )
                    else -> error("Unexpected GET: $urlString auth=$auth")
                }
            }

            override fun post(
                urlString: String,
                payload: JsonObject,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult {
                requests.add("POST $urlString body=$payload auth=${extraHeaders["Authorization"]}")
                assertEquals(MyBlApiClient.REFRESH_TOKEN_URL, urlString)
                assertEquals("old_refresh", payload.get("refresh_token").asString)
                assertEquals("Bearer old_access", extraHeaders["Authorization"])
                return MyBlApiClient.HttpRawResult.Success(
                    200,
                    """{"data":{"access_token":"new_access","refresh_token":"new_refresh","message":"Token refreshed"}}"""
                )
            }
        }

        val result = MyBlApiClient.fetchAllBalanceDetails(
            accessToken = "old_access",
            refreshToken = "old_refresh",
            fallbackMsisdn = "01912345678",
            onTokensRefreshed = { refreshedSaved = it }
        )

        assertTrue(result is MyBlApiResult.Success)
        assertEquals("new_access", refreshedSaved?.accessToken)
        assertEquals("new_refresh", refreshedSaved?.refreshToken)
        assertEquals("01912345678", refreshedSaved?.normalizedMsisdn)
        assertEquals(3, requests.size)
        assertTrue(requests[0].startsWith("GET ${MyBlApiClient.BALANCE_DETAILS_URL}"))
        assertTrue(requests[1].startsWith("POST ${MyBlApiClient.REFRESH_TOKEN_URL}"))
        assertTrue(requests[2].startsWith("GET ${MyBlApiClient.BALANCE_DETAILS_URL}"))
    }

    @Test
    fun fetchAllBalanceDetails_401RefreshWithoutRotatedRefreshTokenPreservesExistingRefreshToken() = runBlocking {
        var refreshedSaved: MyBlAuthTokens? = null

        MyBlApiClient.transport = object : MyBlApiClient.MyBlHttpTransport {
            override fun get(
                urlString: String,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult {
                return if (extraHeaders["Authorization"] == "Bearer expired_token") {
                    MyBlApiClient.HttpRawResult.Error(401, """{"message":"Expired"}""")
                } else {
                    MyBlApiClient.HttpRawResult.Success(
                        200,
                        """{"data":{"main_balance":10.0,"internet":{"remaining":"500","unit":"MB"}}}"""
                    )
                }
            }

            override fun post(
                urlString: String,
                payload: JsonObject,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult {
                return MyBlApiClient.HttpRawResult.Success(
                    200,
                    """{"access_token":"fresh_token"}"""
                )
            }
        }

        val result = MyBlApiClient.fetchAllBalanceDetails(
            accessToken = "expired_token",
            refreshToken = "keep_this_refresh",
            onTokensRefreshed = { refreshedSaved = it }
        )

        assertTrue(result is MyBlApiResult.Success)
        assertEquals("fresh_token", refreshedSaved?.accessToken)
        assertEquals("keep_this_refresh", refreshedSaved?.refreshToken)
    }

    @Test
    fun fetchAllBalanceDetails_401WithBlankRefreshTokenDoesNotCallRefresh() = runBlocking {
        var postCalls = 0
        MyBlApiClient.transport = object : MyBlApiClient.MyBlHttpTransport {
            override fun get(
                urlString: String,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult =
                MyBlApiClient.HttpRawResult.Error(401, """{"message":"Unauthorized"}""")

            override fun post(
                urlString: String,
                payload: JsonObject,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult {
                postCalls++
                error("Refresh endpoint should not be called without a refresh token")
            }
        }

        val result = MyBlApiClient.fetchAllBalanceDetails(accessToken = "stale", refreshToken = "")
        assertTrue(result is MyBlApiResult.Failure)
        val failure = result as MyBlApiResult.Failure
        assertTrue(failure.isUnauthorized)
        assertEquals(401, failure.httpCode)
        assertEquals(0, postCalls)
    }

    @Test
    fun fetchAllBalanceDetails_refresh401StopsWithoutLooping() = runBlocking {
        var refreshAttempts = 0
        MyBlApiClient.transport = object : MyBlApiClient.MyBlHttpTransport {
            override fun get(
                urlString: String,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult =
                MyBlApiClient.HttpRawResult.Error(401, """{"message":"Token expired"}""")

            override fun post(
                urlString: String,
                payload: JsonObject,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult {
                refreshAttempts++
                return MyBlApiClient.HttpRawResult.Error(401, """{"message":"Refresh token invalid"}""")
            }
        }

        val result = MyBlApiClient.fetchAllBalanceDetails(accessToken = "old", refreshToken = "bad_refresh")
        assertTrue(result is MyBlApiResult.Failure)
        val failure = result as MyBlApiResult.Failure
        assertTrue(failure.isUnauthorized)
        assertEquals(401, failure.httpCode)
        assertEquals("Refresh token invalid", failure.message)
        assertEquals(1, refreshAttempts)
    }

    @Test
    fun fetchAllBalanceDetails_refreshNetworkErrorDoesNotMarkUnauthorized() = runBlocking {
        MyBlApiClient.transport = object : MyBlApiClient.MyBlHttpTransport {
            override fun get(
                urlString: String,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult =
                MyBlApiClient.HttpRawResult.Error(401, """{"message":"Token expired"}""")

            override fun post(
                urlString: String,
                payload: JsonObject,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult =
                MyBlApiClient.HttpRawResult.NetworkError("Network unavailable")
        }

        val result = MyBlApiClient.fetchAllBalanceDetails(accessToken = "old", refreshToken = "good_refresh")
        assertTrue(result is MyBlApiResult.Failure)
        val failure = result as MyBlApiResult.Failure
        assertFalse(failure.isUnauthorized)
        assertEquals("Network unavailable", failure.message)
    }

    @Test
    fun fetchAllBalanceDetails_retryStill401StopsAfterOneRefreshAttempt() = runBlocking {
        var getCalls = 0
        var postCalls = 0

        MyBlApiClient.transport = object : MyBlApiClient.MyBlHttpTransport {
            override fun get(
                urlString: String,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult {
                getCalls++
                return MyBlApiClient.HttpRawResult.Error(401, """{"message":"Still unauthorized"}""")
            }

            override fun post(
                urlString: String,
                payload: JsonObject,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult {
                postCalls++
                return MyBlApiClient.HttpRawResult.Success(200, """{"access_token":"new_but_rejected"}""")
            }
        }

        val result = MyBlApiClient.fetchAllBalanceDetails(accessToken = "old", refreshToken = "refresh_tok")
        assertTrue(result is MyBlApiResult.Failure)
        assertTrue((result as MyBlApiResult.Failure).isUnauthorized)
        assertEquals(2, getCalls)
        assertEquals(1, postCalls)
    }

    @Test
    fun fetchAllBalanceDetails_internetFallbackUsesRefreshedAccessToken() = runBlocking {
        var internetAuthHeader: String? = null

        MyBlApiClient.transport = object : MyBlApiClient.MyBlHttpTransport {
            override fun get(
                urlString: String,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult {
                val auth = extraHeaders["Authorization"]
                return when {
                    urlString == MyBlApiClient.BALANCE_DETAILS_URL && auth == "Bearer old_access" ->
                        MyBlApiClient.HttpRawResult.Error(401, """{"message":"Expired"}""")
                    urlString == MyBlApiClient.BALANCE_DETAILS_URL && auth == "Bearer regenerated_access" ->
                        MyBlApiClient.HttpRawResult.Success(
                            200,
                            """{"data":{"main_balance":25.0}}"""
                        )
                    urlString == MyBlApiClient.BALANCE_INTERNET_URL -> {
                        internetAuthHeader = auth
                        MyBlApiClient.HttpRawResult.Success(
                            200,
                            """{"data":{"internet":{"remaining":"2.0","unit":"GB"}}}"""
                        )
                    }
                    else -> error("Unexpected GET: $urlString auth=$auth")
                }
            }

            override fun post(
                urlString: String,
                payload: JsonObject,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult =
                MyBlApiClient.HttpRawResult.Success(200, """{"access_token":"regenerated_access"}""")
        }

        val result = MyBlApiClient.fetchAllBalanceDetails(accessToken = "old_access", refreshToken = "r1")
        assertTrue(result is MyBlApiResult.Success)
        assertEquals("Bearer regenerated_access", internetAuthHeader)
        assertTrue((result as MyBlApiResult.Success).data.internetTotalText.isNotBlank())
    }

    @Test
    fun fetchAllBalanceDetails_blankAccessTokenWithRefreshTokenRefreshesFirst() = runBlocking {
        var refreshedSaved: MyBlAuthTokens? = null

        MyBlApiClient.transport = object : MyBlApiClient.MyBlHttpTransport {
            override fun get(
                urlString: String,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult {
                assertEquals("Bearer minted_token", extraHeaders["Authorization"])
                return MyBlApiClient.HttpRawResult.Success(
                    200,
                    """{"data":{"main_balance":12.5,"internet":{"remaining":"1","unit":"GB"}}}"""
                )
            }

            override fun post(
                urlString: String,
                payload: JsonObject,
                cookies: MutableMap<String, String>?,
                extraHeaders: Map<String, String>
            ): MyBlApiClient.HttpRawResult {
                assertEquals(MyBlApiClient.REFRESH_TOKEN_URL, urlString)
                assertFalse(extraHeaders.containsKey("Authorization"))
                return MyBlApiClient.HttpRawResult.Success(200, """{"access_token":"minted_token"}""")
            }
        }

        val result = MyBlApiClient.fetchAllBalanceDetails(
            accessToken = "",
            refreshToken = "stored_refresh",
            onTokensRefreshed = { refreshedSaved = it }
        )
        assertTrue(result is MyBlApiResult.Success)
        assertEquals("minted_token", refreshedSaved?.accessToken)
        assertEquals("stored_refresh", refreshedSaved?.refreshToken)
    }
}
