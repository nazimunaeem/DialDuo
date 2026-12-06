package com.ipdial.util

import org.junit.Assert.assertTrue
import org.junit.Test

class AppShareHelperTest {

    @Test
    fun buildShareMessage_includesAppNameVersionAndReleaseUrl() {
        val message = AppShareHelper.buildShareMessage("v2.0.4")
        assertTrue(message.contains("DialDuo"))
        assertTrue(message.contains("v2.0.4"))
        assertTrue(message.contains(AppShareHelper.RELEASES_URL))
    }

    @Test
    fun buildShareMessage_handlesBlankVersionGracefully() {
        val message = AppShareHelper.buildShareMessage("   ")
        assertTrue(message.contains("vlatest"))
        assertTrue(message.contains(AppShareHelper.RELEASES_URL))
    }
}
