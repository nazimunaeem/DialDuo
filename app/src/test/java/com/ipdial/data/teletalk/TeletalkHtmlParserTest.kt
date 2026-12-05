package com.ipdial.data.teletalk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TeletalkHtmlParserTest {

    @Test
    fun normalizeMsisdn_acceptsLocalAndInternationalFormats() {
        assertEquals("01500000000", TeletalkHtmlParser.normalizeMsisdn("01500000000"))
        assertEquals("01500000000", TeletalkHtmlParser.normalizeMsisdn("+8801500000000"))
        assertEquals("01500000000", TeletalkHtmlParser.normalizeMsisdn("88015-0000-0000"))
        assertEquals("01500000000", TeletalkHtmlParser.normalizeMsisdn("1500000000"))
        assertNull(TeletalkHtmlParser.normalizeMsisdn("12345"))
    }

    @Test
    fun extractLoginForm_parsesActionHiddenInputsAndCsrfToken() {
        val html = """
            <html>
              <body>
                <form id="login-form" method="POST" action="/en/login">
                  <input type="hidden" name="_token" value="csrf_abc_123" />
                  <input type="hidden" name="_handler" value="onHandleLogin" />
                  <input type="text" name="mobile" value="" />
                  <input type="password" name="password" value="" />
                </form>
              </body>
            </html>
        """.trimIndent()

        val form = TeletalkHtmlParser.extractLoginForm(html, "https://teletalk.com.bd/en/login")
        assertNotNull(form)
        assertEquals("https://teletalk.com.bd/en/login", form!!.actionUrl)
        assertEquals("csrf_abc_123", form.inputs["_token"])
        assertEquals("onHandleLogin", form.inputs["_handler"])
        assertTrue(TeletalkHtmlParser.hasLoginForm(html))
    }

    @Test
    fun extractErrorText_readsAlertDangerAndDivResult() {
        val alertHtml = """<div class="alert alert-danger"><strong>Error:</strong> Invalid credentials</div>"""
        assertEquals("Error: Invalid credentials", TeletalkHtmlParser.extractErrorText(alertHtml))

        val divResultHtml = """<div id="divResult">Account locked temporarily</div>"""
        assertEquals("Account locked temporarily", TeletalkHtmlParser.extractErrorText(divResultHtml))
    }

    @Test
    fun parseDashboard_extractsProfileMainAndInternetDetails() {
        val dashboardHtml = """
            <html>
              <head><title>Teletalk e-Selfcare</title></head>
              <body>
                <div class="topusersecton">
                  <h3 class="m-b-0 text-white">Test Subscriber</h3>
                </div>
                <div id="balance-main" class="tab-pane">
                  <h3 id="user-balance" class="m-b-0 font-light">TK</h3>
                  <h3 class="m-b-0 font-light">20261231235959</h3>
                </div>
                <div id="balance-internet" class="tab-pane">
                  <h5 class="m-b-0 font-light">5GB Monthly Pack</h5>
                  <h5 class="m-b-0 font-light">3,072 MB</h5>
                  <h5 class="m-b-0 font-light">20261215103000</h5>
                </div>
              </body>
            </html>
        """.trimIndent()

        assertTrue(TeletalkHtmlParser.hasDashboardTabs(dashboardHtml))
        assertFalse(TeletalkHtmlParser.hasLoginForm(dashboardHtml))

        val parsed = TeletalkHtmlParser.parseDashboard(dashboardHtml, fetchedAtMs = 1_700_000_000_000L)
        assertEquals("Test Subscriber", parsed.subscriberName)
        assertEquals("N/A", parsed.mainBalance) // "TK" placeholder ignored until /get-balance updates it
        assertEquals("31 Dec 2026, 23:59:59", parsed.mainValidTill)
        assertEquals("5GB Monthly Pack", parsed.dataPackage)
        assertEquals("3.00 GB", parsed.remainingData)
        assertEquals("15 Dec 2026, 10:30:00", parsed.dataValidTill)

        val apiBalance = TeletalkHtmlParser.parseApiBalanceText("<span>BDT 42.50</span>")
        assertEquals("BDT 42.50", apiBalance)

        val json = TeletalkHtmlParser.summaryToJson(parsed.copy(mainBalance = apiBalance))
        val restored = TeletalkHtmlParser.summaryFromJson(json)
        assertNotNull(restored)
        assertEquals("BDT 42.50", restored!!.mainBalance)
        assertEquals("3.00 GB", restored.remainingData)
    }

    @Test
    fun toGigabytes_and_formatValidity_handleNonMatchingInputsGracefully() {
        assertEquals("Unlimited", TeletalkHtmlParser.toGigabytes("Unlimited"))
        assertEquals("1.50 GB", TeletalkHtmlParser.toGigabytes("1536 MB"))
        assertEquals("N/A", TeletalkHtmlParser.formatValidity("N/A"))
    }
}
