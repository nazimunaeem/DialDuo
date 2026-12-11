package com.ipdial.service

import android.content.Context
import com.ipdial.data.model.CallSession
import java.io.File

/**
 * Shared helper for call recording so the UI (SipViewModel) and the foreground
 * service (SipService auto-record) produce recordings in the same place/format.
 */
object RecordingManager {

    private val ILLEGAL_FILENAME_CHARS = Regex("[/\\\\:*?\"<>|\\x00-\\x1F]+")
    private val NON_SAFE_FILENAME_CHARS = Regex("[^\\p{L}\\p{N}+._-]+")
    private val MULTI_UNDERSCORE = Regex("_+")
    private val MULTI_DOTS = Regex("\\.{2,}")

    fun recordingsFolder(context: Context): File {
        val baseDir = context.getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC)
            ?: context.filesDir
        return File(baseDir, "IPDialRecordings").apply {
            if (!exists()) mkdirs()
        }
    }

    internal fun sanitizeFilenameComponent(raw: String, maxLen: Int = 24): String {
        val stripped = raw.trim()
            .replace(ILLEGAL_FILENAME_CHARS, "_")
            .replace(NON_SAFE_FILENAME_CHARS, "_")
            .replace(MULTI_DOTS, ".")
            .replace(MULTI_UNDERSCORE, "_")
            .trim('_', '.')
        if (stripped.isBlank() || stripped == "." || stripped == "..") return ""
        return if (stripped.length > maxLen) {
            stripped.take(maxLen).trim('_', '.')
        } else {
            stripped
        }
    }

    internal fun extractPhoneNumberForFilename(session: CallSession): String {
        val fromUri = com.ipdial.ui.screens.cleanUri(session.remoteUri)
        if (fromUri.isNotBlank()) return fromUri
        val fromDisplay = com.ipdial.ui.screens.cleanUri(session.remoteDisplayName)
        if (fromDisplay.isNotBlank()) return fromDisplay
        return session.remoteDisplayName.trim()
    }

    fun buildRecordingFileName(
        session: CallSession,
        lineLabelOverride: String = "",
        timestampMs: Long = System.currentTimeMillis(),
        uniqueSuffix: String = java.util.UUID.randomUUID().toString().take(4)
    ): String {
        val rawLine = lineLabelOverride.ifBlank {
            session.lineLabel.ifBlank {
                if (session.accountId.isNotBlank()) {
                    runCatching { SipEngine.getAccountDisplayName(session.accountId) }.getOrDefault("")
                } else {
                    ""
                }
            }
        }
        val safeLine = sanitizeFilenameComponent(rawLine, maxLen = 24)
        val safeNumber = sanitizeFilenameComponent(extractPhoneNumberForFilename(session), maxLen = 24)
        val timeStamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
            .format(java.util.Date(timestampMs))
        val safeSuffix = sanitizeFilenameComponent(uniqueSuffix, maxLen = 8).ifBlank { "0000" }

        val prefixParts = listOf(safeLine, safeNumber).filter { it.isNotBlank() }
        val prefix = if (prefixParts.isNotEmpty()) {
            prefixParts.joinToString("_")
        } else {
            "IPDial"
        }
        return "${prefix}_${timeStamp}_${safeSuffix}.wav"
    }

    fun nextRecordingFile(
        context: Context,
        session: CallSession,
        lineLabelOverride: String = ""
    ): File {
        val folder = recordingsFolder(context)
        val name = buildRecordingFileName(
            session = session,
            lineLabelOverride = lineLabelOverride
        )
        return File(folder, name)
    }

    fun startRecording(
        context: Context,
        session: CallSession,
        lineLabelOverride: String = ""
    ) {
        try {
            val recFile = nextRecordingFile(context, session, lineLabelOverride)
            SipAudioController.startRecording(recFile.absolutePath)
        } catch (e: Exception) {
            android.util.Log.e("RecordingManager", "Failed to start recording: ${e.message}", e)
        }
    }

    fun stopRecording() {
        try {
            SipAudioController.stopRecording()
        } catch (e: Exception) {
            android.util.Log.e("RecordingManager", "Failed to stop recording: ${e.message}", e)
        }
    }
}
