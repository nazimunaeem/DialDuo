package com.ipdial.service

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.ipdial.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure-Kotlin RIFF/WAV normalizer ensuring any Android TTS output is converted
 * into canonical 16 kHz, 16-bit, mono PCM (`audioFormat = 1`, 44-byte header)
 * matching PJSIP's conference bridge clock rate.
 */
object WavNormalizer {
    const val TARGET_SAMPLE_RATE = 16000
    private const val MAX_WAV_BYTES = 16 * 1024 * 1024

    fun isValidPcm16Mono16kWav(file: File): Boolean {
        if (!file.exists() || !file.isFile) return false
        val len = file.length()
        if (len < 64L || len > MAX_WAV_BYTES) return false
        return try {
            val header = ByteArray(44)
            file.inputStream().use { ins ->
                var read = 0
                while (read < 44) {
                    val r = ins.read(header, read, 44 - read)
                    if (r <= 0) return false
                    read += r
                }
            }
            isCanonicalPcm16Mono16kHeader(header)
        } catch (_: Throwable) {
            false
        }
    }

    internal fun isCanonicalPcm16Mono16kHeader(header: ByteArray): Boolean {
        if (header.size < 44) return false
        if (ascii(header, 0, 4) != "RIFF") return false
        if (ascii(header, 8, 4) != "WAVE") return false
        if (ascii(header, 12, 4) != "fmt ") return false
        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val fmtSize = bb.getInt(16)
        val audioFormat = bb.getShort(20).toInt() and 0xFFFF
        val channels = bb.getShort(22).toInt() and 0xFFFF
        val sampleRate = bb.getInt(24)
        val bitsPerSample = bb.getShort(34).toInt() and 0xFFFF
        val dataTag = ascii(header, 36, 4)
        val dataSize = bb.getInt(40)
        return fmtSize == 16 &&
            audioFormat == 1 &&
            channels == 1 &&
            sampleRate == TARGET_SAMPLE_RATE &&
            bitsPerSample == 16 &&
            dataTag == "data" &&
            dataSize > 0
    }

    fun estimateDurationMs(file: File): Long {
        if (!file.exists()) return 2500L
        val payloadBytes = (file.length() - 44L).coerceAtLeast(0L)
        val bytesPerSecond = TARGET_SAMPLE_RATE * 2L
        return if (bytesPerSecond > 0L) (payloadBytes * 1000L / bytesPerSecond).coerceAtLeast(300L) else 2500L
    }

    fun parseAndNormalizeToPcm16Mono16k(wavBytes: ByteArray): ByteArray? {
        if (wavBytes.size < 44 || wavBytes.size > MAX_WAV_BYTES) return null
        if (ascii(wavBytes, 0, 4) != "RIFF" || ascii(wavBytes, 8, 4) != "WAVE") return null

        val bb = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN)
        var offset = 12
        var formatCode = 0
        var channels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var dataOffset = -1
        var dataLength = 0

        while (offset + 8 <= wavBytes.size) {
            val chunkId = ascii(wavBytes, offset, 4)
            val chunkSizeLong = bb.getInt(offset + 4).toLong() and 0xFFFFFFFFL
            val chunkStart = offset + 8
            if (chunkStart + chunkSizeLong > wavBytes.size) break
            val chunkSize = chunkSizeLong.toInt()

            when (chunkId) {
                "fmt " -> {
                    if (chunkSize < 16) return null
                    val rawFormat = bb.getShort(chunkStart).toInt() and 0xFFFF
                    channels = bb.getShort(chunkStart + 2).toInt() and 0xFFFF
                    sampleRate = bb.getInt(chunkStart + 4)
                    bitsPerSample = bb.getShort(chunkStart + 14).toInt() and 0xFFFF
                    formatCode = if (rawFormat == 0xFFFE && chunkSize >= 40) {
                        // SubFormat GUID first 2 bytes (little-endian) identify PCM (1) or IEEE float (3)
                        bb.getShort(chunkStart + 24).toInt() and 0xFFFF
                    } else {
                        rawFormat
                    }
                }
                "data" -> {
                    dataOffset = chunkStart
                    dataLength = chunkSize
                }
            }
            val paddedSize = chunkSize + (chunkSize and 1)
            offset = chunkStart + paddedSize
        }

        if (dataOffset < 0 || dataLength <= 0 || channels <= 0 || sampleRate <= 0) return null
        if (formatCode != 1 && formatCode != 3) return null
        val bytesPerSample = bitsPerSample / 8
        if (bytesPerSample <= 0) return null
        val frameSize = channels * bytesPerSample
        val frameCount = dataLength / frameSize
        if (frameCount <= 0) return null

        // Decode frames to normalized mono float samples in [-1f, 1f]
        val mono = FloatArray(frameCount)
        var pos = dataOffset
        for (i in 0 until frameCount) {
            var sum = 0f
            for (ch in 0 until channels) {
                val sampleFloat = when {
                    formatCode == 3 && bitsPerSample == 32 -> {
                        bb.getFloat(pos).coerceIn(-1f, 1f)
                    }
                    formatCode == 1 && bitsPerSample == 8 -> {
                        val u = wavBytes[pos].toInt() and 0xFF
                        (u - 128) / 128f
                    }
                    formatCode == 1 && bitsPerSample == 16 -> {
                        bb.getShort(pos) / 32768f
                    }
                    formatCode == 1 && bitsPerSample == 24 -> {
                        val b0 = wavBytes[pos].toInt() and 0xFF
                        val b1 = wavBytes[pos + 1].toInt() and 0xFF
                        val b2 = wavBytes[pos + 2].toInt() // sign-extended
                        val v = (b2 shl 16) or (b1 shl 8) or b0
                        v / 8388608f
                    }
                    formatCode == 1 && bitsPerSample == 32 -> {
                        bb.getInt(pos) / 2147483648f
                    }
                    else -> return null
                }
                sum += sampleFloat
                pos += bytesPerSample
            }
            mono[i] = (sum / channels).coerceIn(-1f, 1f)
        }

        // Resample linearly to TARGET_SAMPLE_RATE (16 kHz)
        val resampled: ShortArray = if (sampleRate == TARGET_SAMPLE_RATE) {
            ShortArray(mono.size) { i ->
                (mono[i] * 32767f).roundToInt().coerceIn(-32767, 32767).toShort()
            }
        } else {
            val outLen = ((mono.size.toLong() * TARGET_SAMPLE_RATE) / sampleRate).toInt().coerceAtLeast(1)
            val step = (mono.size - 1).toDouble() / (outLen - 1).coerceAtLeast(1)
            ShortArray(outLen) { outIdx ->
                val srcPos = outIdx * step
                val i0 = srcPos.toInt().coerceIn(0, mono.size - 1)
                val i1 = (i0 + 1).coerceIn(0, mono.size - 1)
                val frac = (srcPos - i0).toFloat()
                val v = mono[i0] + (mono[i1] - mono[i0]) * frac
                (v * 32767f).roundToInt().coerceIn(-32767, 32767).toShort()
            }
        }

        val trimmed = trimOuterSilence(resampled, sampleRate = TARGET_SAMPLE_RATE)
        if (trimmed.isEmpty()) return null

        return encodeCanonicalPcm16Mono16k(trimmed)
    }

    private fun trimOuterSilence(samples: ShortArray, sampleRate: Int): ShortArray {
        val threshold = 150
        val firstNonSilent = samples.indexOfFirst { abs(it.toInt()) > threshold }
        if (firstNonSilent < 0) return samples
        val lastNonSilent = samples.indexOfLast { abs(it.toInt()) > threshold }
        val padSamples = (sampleRate * 60) / 1000 // keep 60 ms gentle lead/trail padding
        val start = (firstNonSilent - padSamples).coerceAtLeast(0)
        val end = (lastNonSilent + padSamples).coerceAtMost(samples.size - 1)
        if (start == 0 && end == samples.size - 1) return samples
        return samples.copyOfRange(start, end + 1)
    }

    internal fun encodeCanonicalPcm16Mono16k(samples: ShortArray): ByteArray {
        val dataSize = samples.size * 2
        val totalSize = 44 + dataSize
        val out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray(Charsets.US_ASCII))
        out.putInt(36 + dataSize)
        out.put("WAVE".toByteArray(Charsets.US_ASCII))
        out.put("fmt ".toByteArray(Charsets.US_ASCII))
        out.putInt(16) // PCM fmt chunk size
        out.putShort(1) // PCM
        out.putShort(1) // mono
        out.putInt(TARGET_SAMPLE_RATE)
        out.putInt(TARGET_SAMPLE_RATE * 2) // byte rate
        out.putShort(2) // block align
        out.putShort(16) // bits per sample
        out.put("data".toByteArray(Charsets.US_ASCII))
        out.putInt(dataSize)
        for (s in samples) {
            out.putShort(s)
        }
        return out.array()
    }

    private fun ascii(bytes: ByteArray, offset: Int, len: Int): String {
        if (offset < 0 || offset + len > bytes.size) return ""
        return String(bytes, offset, len, Charsets.US_ASCII)
    }
}

/**
 * Prepares and provides the audible voice announcement WAV ("This call is now being recorded.")
 * played on PJSIP's conference bridge so every participant on the call hears it when
 * recording begins.
 */
object RecordingAnnouncementManager {

    private const val TAG = "RecordingAnnouncement"
    private const val ANNOUNCEMENT_TEXT = "This call is now being recorded."
    private const val VOICE_FILE_NAME = "recording_started_v2.wav"
    private const val FALLBACK_TONE_FILE_NAME = "recording_start_tone.wav"

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val isPreparing = AtomicBoolean(false)

    private fun announcementsDir(context: Context): File {
        return File(context.applicationContext.filesDir, "announcements").apply {
            if (!exists()) mkdirs()
        }
    }

    /**
     * Pre-synthesizes the TTS voice prompt in the background if not already cached
     * and extracts the bundled recording cue tone as an instant fallback.
     */
    fun prepareAsync(context: Context) {
        val appCtx = context.applicationContext
        if (!isPreparing.compareAndSet(false, true)) return
        scope.launch {
            try {
                ensureFallbackToneFile(appCtx)
                val voiceFile = File(announcementsDir(appCtx), VOICE_FILE_NAME)
                if (!WavNormalizer.isValidPcm16Mono16kWav(voiceFile)) {
                    synthesizeVoiceFile(appCtx, voiceFile)
                }
            } catch (e: Throwable) {
                Log.w(TAG, "prepareAsync failed: ${e.message}")
            } finally {
                isPreparing.set(false)
            }
        }
    }

    /**
     * Returns an existing canonical 16 kHz mono 16-bit PCM WAV file immediately for PJSIP playback:
     * prefers the synthesized voice prompt ("This call is now being recorded."), falling back to
     * the bundled dual-tone cue if TTS has not finished or is unavailable on the device.
     */
    fun getReadyAnnouncementFile(context: Context): File? {
        val appCtx = context.applicationContext
        val dir = announcementsDir(appCtx)
        val voiceFile = File(dir, VOICE_FILE_NAME)
        if (WavNormalizer.isValidPcm16Mono16kWav(voiceFile)) {
            return voiceFile
        }
        prepareAsync(appCtx)
        val fallbackFile = ensureFallbackToneFile(appCtx)
        return fallbackFile?.takeIf { WavNormalizer.isValidPcm16Mono16kWav(it) }
    }

    private fun ensureFallbackToneFile(context: Context): File? {
        val outFile = File(announcementsDir(context), FALLBACK_TONE_FILE_NAME)
        if (WavNormalizer.isValidPcm16Mono16kWav(outFile)) return outFile
        return try {
            val bytes = context.resources.openRawResource(R.raw.recording_start_tone).use { ins ->
                val buffer = ByteArrayOutputStream()
                ins.copyTo(buffer)
                buffer.toByteArray()
            }
            val tmp = File(outFile.parentFile, "$FALLBACK_TONE_FILE_NAME.tmp")
            tmp.writeBytes(bytes)
            if (tmp.renameTo(outFile) || (outFile.exists() && outFile.delete() && tmp.renameTo(outFile))) {
                outFile
            } else {
                outFile.writeBytes(bytes)
                tmp.delete()
                outFile
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to extract fallback recording tone: ${e.message}")
            null
        }
    }

    private fun synthesizeVoiceFile(context: Context, targetFile: File): Boolean {
        val mainHandler = Handler(Looper.getMainLooper())
        val initLatch = CountDownLatch(1)
        var initStatus = TextToSpeech.ERROR
        var tts: TextToSpeech? = null
        val utteranceId = "rec_voice_${UUID.randomUUID()}"
        val synthLatch = CountDownLatch(1)
        var synthSuccess = false
        val rawTempFile = File(context.cacheDir, "tts_raw_${System.currentTimeMillis()}.wav")

        try {
            mainHandler.post {
                try {
                    tts = TextToSpeech(context) { status ->
                        initStatus = status
                        initLatch.countDown()
                    }
                } catch (e: Throwable) {
                    Log.w(TAG, "TextToSpeech creation failed: ${e.message}")
                    initLatch.countDown()
                }
            }

            if (!initLatch.await(4500, TimeUnit.MILLISECONDS) || initStatus != TextToSpeech.SUCCESS) {
                Log.w(TAG, "TTS init timed out or failed (status=$initStatus)")
                return false
            }
            val engine = tts ?: return false

            val langResult = try {
                val res = engine.setLanguage(Locale.US)
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine.setLanguage(Locale.ENGLISH)
                } else {
                    res
                }
            } catch (_: Throwable) {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.w(TAG, "English TTS voice unavailable ($langResult)")
                return false
            }

            try {
                engine.setSpeechRate(0.95f)
                engine.setPitch(1.0f)
            } catch (_: Throwable) {}

            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(uid: String?) {}
                override fun onDone(uid: String?) {
                    if (uid == utteranceId) {
                        synthSuccess = true
                        synthLatch.countDown()
                    }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(uid: String?) {
                    if (uid == utteranceId) {
                        synthLatch.countDown()
                    }
                }
                override fun onError(uid: String?, errorCode: Int) {
                    if (uid == utteranceId) {
                        synthLatch.countDown()
                    }
                }
            })

            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
            }
            val enqueueStatus = engine.synthesizeToFile(ANNOUNCEMENT_TEXT, params, rawTempFile, utteranceId)
            if (enqueueStatus != TextToSpeech.SUCCESS) {
                Log.w(TAG, "synthesizeToFile failed with status=$enqueueStatus")
                return false
            }

            if (!synthLatch.await(7000, TimeUnit.MILLISECONDS) || !synthSuccess || !rawTempFile.exists()) {
                Log.w(TAG, "synthesizeToFile did not complete in time")
                return false
            }

            val normalizedBytes = WavNormalizer.parseAndNormalizeToPcm16Mono16k(rawTempFile.readBytes())
            if (normalizedBytes == null || normalizedBytes.size < 1024) {
                Log.w(TAG, "Normalized WAV output invalid")
                return false
            }

            val tmpTarget = File(targetFile.parentFile, "${targetFile.name}.tmp")
            tmpTarget.writeBytes(normalizedBytes)
            if (!tmpTarget.renameTo(targetFile)) {
                targetFile.writeBytes(normalizedBytes)
                tmpTarget.delete()
            }
            Log.d(TAG, "Prepared TTS recording announcement WAV (${normalizedBytes.size} bytes)")
            return true
        } catch (e: Throwable) {
            Log.w(TAG, "synthesizeVoiceFile error: ${e.message}")
            return false
        } finally {
            rawTempFile.delete()
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Throwable) {}
        }
    }
}
