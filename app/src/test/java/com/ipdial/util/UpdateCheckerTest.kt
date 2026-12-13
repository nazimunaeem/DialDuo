package com.ipdial.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UpdateCheckerTest {

    @Test
    fun isNewerVersion_handlesSemanticPrefixedAndZeroPaddedVersions() {
        assertTrue(UpdateChecker.isNewerVersion("2.0.0", "v2.0.1"))
        assertTrue(UpdateChecker.isNewerVersion("1.9.9", "2.0.0"))
        assertFalse(UpdateChecker.isNewerVersion("2.0.0", "v2.0.0"))
        assertFalse(UpdateChecker.isNewerVersion("2.1.0", "v2.0.9"))
        assertTrue(UpdateChecker.isNewerVersion("2.0", "2.0.1"))
        assertFalse(UpdateChecker.isNewerVersion("2.0.4", "2.0.4.0"))
        assertFalse(UpdateChecker.isNewerVersion("2.0", "2.0.0"))
        assertTrue(UpdateChecker.isNewerVersion("2.0.4+38", "v2.0.5"))
        assertFalse(UpdateChecker.isNewerVersion("2.0.4-debug", "v2.0.4"))
        assertFalse(UpdateChecker.isNewerVersion("2.0.4", ""))
    }

    @Test
    fun findApkAsset_prefersDialDuoApkOverOtherAssets() {
        val release = UpdateChecker.GitHubRelease(
            tagName = "v2.0.1",
            htmlUrl = "https://github.com/nazimunaeem/IPDial/releases/tag/v2.0.1",
            assets = listOf(
                UpdateChecker.GitHubAsset(
                    name = "SHA256SUMS.txt",
                    size = 256L,
                    browserDownloadUrl = "https://example.com/SHA256SUMS.txt"
                ),
                UpdateChecker.GitHubAsset(
                    name = "DialDuo-v2.0.1.aab",
                    size = 12_000_000L,
                    browserDownloadUrl = "https://example.com/DialDuo-v2.0.1.aab"
                ),
                UpdateChecker.GitHubAsset(
                    name = "DialDuo-v2.0.1-no-gms.apk",
                    size = 12_500_000L,
                    browserDownloadUrl = "https://example.com/DialDuo-v2.0.1-no-gms.apk"
                ),
                UpdateChecker.GitHubAsset(
                    name = "DialDuo-v2.0.1.apk",
                    size = 14_000_000L,
                    browserDownloadUrl = "https://example.com/DialDuo-v2.0.1.apk"
                )
            )
        )

        assertEquals("DialDuo-v2.0.1.apk", release.findApkAsset(preferNoGms = false)?.name)
        assertEquals("DialDuo-v2.0.1-no-gms.apk", release.findApkAsset(preferNoGms = true)?.name)
    }

    @Test
    fun findApkAsset_rejectsNonHttpsUrlsAndReturnsNullWhenNoApkAttached() {
        val insecureRelease = UpdateChecker.GitHubRelease(
            tagName = "v2.0.5",
            htmlUrl = "https://github.com/nazimunaeem/IPDial/releases/tag/v2.0.5",
            assets = listOf(
                UpdateChecker.GitHubAsset(
                    name = "DialDuo-v2.0.5.apk",
                    size = 14_000_000L,
                    browserDownloadUrl = "http://insecure.example.com/DialDuo-v2.0.5.apk"
                )
            )
        )
        assertNull(insecureRelease.findApkAsset())

        val noApkRelease = UpdateChecker.GitHubRelease(
            tagName = "v2.0.1",
            htmlUrl = "https://github.com/nazimunaeem/IPDial/releases/tag/v2.0.1",
            assets = listOf(
                UpdateChecker.GitHubAsset(
                    name = "SHA256SUMS.txt",
                    size = 128L,
                    browserDownloadUrl = "https://example.com/SHA256SUMS.txt"
                )
            )
        )
        assertNull(noApkRelease.findApkAsset())
    }

    @Test
    fun parseReleaseResponse_distinguishesUpdateAvailableUpToDateAndError() {
        val json = """
            {
              "tag_name": "v2.1.0",
              "html_url": "https://github.com/nazimunaeem/IPDial/releases/tag/v2.1.0",
              "body": "Bug fixes",
              "draft": false,
              "assets": [
                {
                  "name": "DialDuo-v2.1.0.apk",
                  "size": 1234567,
                  "browser_download_url": "https://github.com/nazimunaeem/IPDial/releases/download/v2.1.0/DialDuo-v2.1.0.apk"
                }
              ]
            }
        """.trimIndent()

        val available = UpdateChecker.parseReleaseResponse(json, "2.0.4")
        assertTrue(available is UpdateChecker.UpdateCheckResult.UpdateAvailable)
        assertEquals("v2.1.0", (available as UpdateChecker.UpdateCheckResult.UpdateAvailable).release.tagName)

        val upToDate = UpdateChecker.parseReleaseResponse(json, "2.1.0")
        assertTrue(upToDate is UpdateChecker.UpdateCheckResult.UpToDate)
        assertEquals("v2.1.0", (upToDate as UpdateChecker.UpdateCheckResult.UpToDate).latestVersion)

        val invalid = UpdateChecker.parseReleaseResponse("{bad json", "2.0.4")
        assertTrue(invalid is UpdateChecker.UpdateCheckResult.Error)

        val draftJson = """{"tag_name": "v2.2.0", "draft": true}"""
        val draft = UpdateChecker.parseReleaseResponse(draftJson, "2.0.4")
        assertTrue(draft is UpdateChecker.UpdateCheckResult.Error)
    }

    @Test
    fun isValidZipHeader_rejectsHtmlAndAcceptsPkSignature() {
        val htmlFile = File.createTempFile("captive", ".apk")
        val zipFile = File.createTempFile("valid", ".apk")
        try {
            htmlFile.writeText("<html><body>Sign in</body></html>")
            zipFile.writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00))

            assertFalse(UpdateChecker.isValidZipHeader(htmlFile))
            assertTrue(UpdateChecker.isValidZipHeader(zipFile))
        } finally {
            htmlFile.delete()
            zipFile.delete()
        }
    }
}
