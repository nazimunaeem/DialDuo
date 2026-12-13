package com.ipdial.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.ipdial.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object UpdateChecker {
    private const val GITHUB_API_URL = "https://api.github.com/repos/nazimunaeem/IPDial/releases/latest"
    private const val TAG = "UpdateChecker"
    private const val UPDATES_DIR = "updates"
    private const val MAX_REDIRECTS = 5

    data class GitHubAsset(
        @SerializedName("name") val name: String = "",
        @SerializedName("size") val size: Long = 0L,
        @SerializedName("browser_download_url") val browserDownloadUrl: String = ""
    )

    data class GitHubRelease(
        @SerializedName("tag_name") val tagName: String = "",
        @SerializedName("html_url") val htmlUrl: String = "",
        @SerializedName("body") val body: String? = null,
        @SerializedName("draft") val draft: Boolean = false,
        @SerializedName("prerelease") val prerelease: Boolean = false,
        @SerializedName("assets") val assets: List<GitHubAsset> = emptyList()
    ) {
        fun findApkAsset(preferNoGms: Boolean = !BuildConfig.FCM_ENABLED): GitHubAsset? {
            val apkAssets = assets.filter {
                it.name.endsWith(".apk", ignoreCase = true) &&
                    it.browserDownloadUrl.startsWith("https://", ignoreCase = true)
            }
            fun isNoGmsAsset(asset: GitHubAsset): Boolean =
                asset.name.contains("no-gms", ignoreCase = true) ||
                    asset.name.contains("nogms", ignoreCase = true)

            return if (preferNoGms) {
                apkAssets.firstOrNull { isNoGmsAsset(it) && it.name.contains("DialDuo", ignoreCase = true) }
                    ?: apkAssets.firstOrNull { isNoGmsAsset(it) }
                    ?: apkAssets.firstOrNull { it.name.contains("DialDuo", ignoreCase = true) }
                    ?: apkAssets.firstOrNull()
            } else {
                apkAssets.firstOrNull { !isNoGmsAsset(it) && it.name.contains("DialDuo", ignoreCase = true) }
                    ?: apkAssets.firstOrNull { !isNoGmsAsset(it) }
                    ?: apkAssets.firstOrNull { it.name.contains("DialDuo", ignoreCase = true) }
                    ?: apkAssets.firstOrNull()
            }
        }
    }

    sealed interface UpdateCheckResult {
        data class UpdateAvailable(val release: GitHubRelease) : UpdateCheckResult
        data class UpToDate(val latestVersion: String) : UpdateCheckResult
        data class Error(val message: String) : UpdateCheckResult
    }

    sealed interface DownloadState {
        data object Idle : DownloadState
        data class Downloading(val bytesDownloaded: Long, val totalBytes: Long) : DownloadState
        data class ReadyToInstall(val apkFile: File) : DownloadState
        data class Failed(val message: String) : DownloadState
    }

    fun getCurrentVersionName(context: Context): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0)
                ?.versionName
                ?.takeIf { it.isNotBlank() }
                ?: BuildConfig.VERSION_NAME
        } catch (_: Exception) {
            BuildConfig.VERSION_NAME
        }
    }

    suspend fun checkForUpdates(currentVersion: String): GitHubRelease? {
        return when (val result = checkForUpdateStatus(currentVersion)) {
            is UpdateCheckResult.UpdateAvailable -> result.release
            else -> null
        }
    }

    suspend fun checkForUpdateStatus(currentVersion: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = openFollowingRedirects(
                initialUrl = GITHUB_API_URL,
                acceptHeader = "application/vnd.github+json"
            )
            val code = conn.responseCode
            when (code) {
                in 200..299 -> {
                    val json = conn.inputStream.bufferedReader().use { it.readText() }
                    parseReleaseResponse(json, currentVersion)
                }
                403, 429 -> UpdateCheckResult.Error("GitHub rate limit reached. Try again later.")
                404 -> UpdateCheckResult.Error("No published releases found.")
                else -> UpdateCheckResult.Error("Update server returned HTTP $code.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            safeLogWarn("Network error checking updates: ${e.message}")
            UpdateCheckResult.Error("Network error. Check your internet connection.")
        } catch (e: Exception) {
            safeLogError("Failed to check for updates: ${e.message}", e)
            UpdateCheckResult.Error(e.message?.takeIf { it.isNotBlank() } ?: "Failed to check for updates.")
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    internal fun parseReleaseResponse(json: String, currentVersion: String): UpdateCheckResult {
        val release = try {
            Gson().fromJson(json, GitHubRelease::class.java)
        } catch (e: Exception) {
            safeLogError("Malformed release JSON: ${e.message}", e)
            return UpdateCheckResult.Error("Invalid update response from server.")
        } ?: return UpdateCheckResult.Error("Empty update response from server.")

        if (release.draft || release.tagName.isBlank()) {
            return UpdateCheckResult.Error("Invalid release metadata received.")
        }

        return if (isNewerVersion(currentVersion, release.tagName)) {
            UpdateCheckResult.UpdateAvailable(release)
        } else {
            UpdateCheckResult.UpToDate(release.tagName)
        }
    }

    fun cleanupCachedUpdates(context: Context) {
        try {
            val dir = File(context.cacheDir, UPDATES_DIR)
            if (dir.exists()) {
                dir.listFiles()?.forEach { it.delete() }
            }
        } catch (_: Exception) {
        }
    }

    suspend fun downloadApk(
        context: Context,
        asset: GitHubAsset,
        onProgress: suspend (bytesDownloaded: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val urlString = asset.browserDownloadUrl.trim()
        if (!urlString.startsWith("https://", ignoreCase = true)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid or insecure APK download URL"))
        }

        val updatesDir = File(context.cacheDir, UPDATES_DIR).apply { mkdirs() }
        // Clear previous update files so stale APKs do not consume storage
        updatesDir.listFiles()?.forEach { it.delete() }

        val safeName = asset.name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "DialDuo-update.apk" }
        val partFile = File(updatesDir, "$safeName.part")
        val targetFile = File(updatesDir, safeName)

        var connection: HttpURLConnection? = null
        try {
            connection = openFollowingRedirects(urlString)
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                return@withContext Result.failure(IllegalStateException("Download failed (HTTP $responseCode)"))
            }

            val contentLength = connection.contentLengthLong
            val totalBytes = contentLength.takeIf { it > 0L } ?: asset.size
            if (totalBytes > 0L) {
                onProgress(0L, totalBytes)
            }

            var downloaded = 0L
            val buffer = ByteArray(16 * 1024)
            var lastReportMs = 0L

            connection.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastReportMs >= 100L || (totalBytes > 0 && downloaded >= totalBytes)) {
                            lastReportMs = now
                            onProgress(downloaded, totalBytes)
                        }
                    }
                    output.flush()
                }
            }

            if (partFile.length() <= 0L) {
                partFile.delete()
                return@withContext Result.failure(IllegalStateException("Downloaded APK is empty"))
            }

            if (contentLength > 0L && partFile.length() != contentLength) {
                partFile.delete()
                return@withContext Result.failure(
                    IllegalStateException("Download incomplete (${downloaded} of $contentLength bytes)")
                )
            }

            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            if (!isValidApkFile(context, targetFile)) {
                targetFile.delete()
                return@withContext Result.failure(
                    IllegalStateException("Downloaded file is not a valid DialDuo APK package")
                )
            }

            onProgress(targetFile.length(), totalBytes.coerceAtLeast(targetFile.length()))
            Result.success(targetFile)
        } catch (e: CancellationException) {
            partFile.delete()
            throw e
        } catch (e: Exception) {
            partFile.delete()
            safeLogError("APK download error: ${e.message}", e)
            Result.failure(e)
        } finally {
            try {
                connection?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    internal fun isValidZipHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 4L) return false
        return try {
            FileInputStream(file).use { input ->
                val header = ByteArray(2)
                input.read(header) == 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun isValidApkFile(context: Context, apkFile: File): Boolean {
        if (!isValidZipHeader(apkFile)) return false
        return try {
            val info = context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
            info != null && info.packageName == context.packageName
        } catch (_: Exception) {
            false
        }
    }

    private fun safeLogWarn(message: String) {
        try {
            Log.w(TAG, message)
        } catch (_: Throwable) {
        }
    }

    private fun safeLogError(message: String, throwable: Throwable? = null) {
        try {
            if (throwable != null) Log.e(TAG, message, throwable) else Log.e(TAG, message)
        } catch (_: Throwable) {
        }
    }

    private fun openFollowingRedirects(
        initialUrl: String,
        acceptHeader: String? = null
    ): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS + 1) {
            val parsed = URL(currentUrl)
            if (!parsed.protocol.equals("https", ignoreCase = true)) {
                throw SecurityException("Only HTTPS update URLs are allowed")
            }
            var conn: HttpURLConnection? = null
            try {
                conn = (parsed.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "DialDuo-Android")
                    if (!acceptHeader.isNullOrBlank()) {
                        setRequestProperty("Accept", acceptHeader)
                    }
                }
                val code = conn.responseCode
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    conn = null
                    if (location.isNullOrBlank()) {
                        throw IllegalStateException("Redirect missing Location header")
                    }
                    val resolved = URL(parsed, location)
                    if (!resolved.protocol.equals("https", ignoreCase = true)) {
                        throw SecurityException("Blocked non-HTTPS redirect")
                    }
                    currentUrl = resolved.toString()
                } else {
                    val ready = conn
                    conn = null
                    return ready
                }
            } finally {
                try {
                    conn?.disconnect()
                } catch (_: Exception) {
                }
            }
        }
        throw IllegalStateException("Too many redirects while contacting update server")
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openUnknownSourcesSettings(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            } catch (_: Exception) {
                try {
                    val fallback = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(fallback)
                    true
                } catch (_: Exception) {
                    false
                }
            }
        } else {
            true
        }
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists() || apkFile.length() <= 0L) return false
        return try {
            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            safeLogError("Failed to launch APK installer: ${e.message}", e)
            false
        }
    }

    internal fun isNewerVersion(current: String, latest: String): Boolean {
        val currParts = parseVersionParts(current)
        val lateParts = parseVersionParts(latest)
        if (currParts.isEmpty() || lateParts.isEmpty()) return false

        val maxLen = maxOf(currParts.size, lateParts.size)
        for (i in 0 until maxLen) {
            val curr = currParts.getOrElse(i) { 0 }
            val late = lateParts.getOrElse(i) { 0 }
            if (late > curr) return true
            if (late < curr) return false
        }
        return false
    }

    private fun parseVersionParts(raw: String): List<Int> {
        return raw.trim()
            .trimStart('v', 'V')
            .substringBefore('-')
            .substringBefore('+')
            .split(".")
            .mapNotNull { it.trim().toIntOrNull() }
    }
}
