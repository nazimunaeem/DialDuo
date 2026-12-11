package com.ipdial.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin

class WavNormalizerTest {

    @Test
    fun encodeCanonicalPcm16Mono16k_producesValidHeader() {
        val samples = ShortArray(1600) { i ->
            (sin(2.0 * Math.PI * 440.0 * i / 16000.0) * 16000.0).toInt().toShort()
        }
        val wav = WavNormalizer.encodeCanonicalPcm16Mono16k(samples)
        assertTrue(WavNormalizer.isCanonicalPcm16Mono16kHeader(wav.copyOfRange(0, 44)))
        assertNotNull(WavNormalizer.parseAndNormalizeToPcm16Mono16k(wav))
    }

    @Test
    fun parseAndNormalize_handles48kStereoWithExtraChunks() {
        val sampleRate = 48000
        val channels = 2
        val frames = sampleRate / 4 // 250ms
        val pcmPayload = ByteBuffer.allocate(frames * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val s = (sin(2.0 * Math.PI * 660.0 * i / sampleRate) * 20000.0).toInt().toShort()
            pcmPayload.putShort(s)
            pcmPayload.putShort((s / 2).toShort())
        }
        val dataBytes = pcmPayload.array()

        val factChunk = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("fact".toByteArray(Charsets.US_ASCII))
            putInt(4)
            putInt(frames)
        }.array()

        val fmtChunk = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(sampleRate * channels * 2)
            putShort((channels * 2).toShort())
            putShort(16)
        }.array()

        val dataChunkHeader = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes.size)
        }.array()

        val body = ByteArrayOutputStream().apply {
            write("WAVE".toByteArray(Charsets.US_ASCII))
            write(factChunk)
            write(fmtChunk)
            write(dataChunkHeader)
            write(dataBytes)
        }.toByteArray()

        val riff = ByteBuffer.allocate(8 + body.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(body.size)
            put(body)
        }.array()

        val normalized = WavNormalizer.parseAndNormalizeToPcm16Mono16k(riff)
        assertNotNull(normalized)
        assertTrue(WavNormalizer.isCanonicalPcm16Mono16kHeader(normalized!!.copyOfRange(0, 44)))
        // 250ms at 16kHz 16-bit mono = ~8000 bytes + 44 header
        assertTrue(normalized.size in 7500..8500)
    }

    @Test
    fun parseAndNormalize_handlesIeeeFloatAndExtensiblePcm() {
        val sampleRate = 24000
        val frames = sampleRate / 5 // 200ms
        val floatPayload = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            floatPayload.putFloat((sin(2.0 * Math.PI * 520.0 * i / sampleRate) * 0.6).toFloat())
        }
        val floatData = floatPayload.array()

        // Extensible fmt chunk (40 bytes payload) with IEEE float SubFormat = 0x0003
        val fmtExt = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(40)
            putShort(0xFFFE.toShort())
            putShort(1)
            putInt(sampleRate)
            putInt(sampleRate * 4)
            putShort(4)
            putShort(32)
            putShort(22) // cbSize
            putShort(32) // validBitsPerSample
            putInt(4) // channelMask
            putShort(3) // SubFormat IEEE float
            put(ByteArray(14))
        }.array()

        val dataHeader = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(floatData.size)
        }.array()

        val bodySize = 4 + fmtExt.size + dataHeader.size + floatData.size
        val wav = ByteBuffer.allocate(8 + bodySize).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(bodySize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put(fmtExt)
            put(dataHeader)
            put(floatData)
        }.array()

        val normalized = WavNormalizer.parseAndNormalizeToPcm16Mono16k(wav)
        assertNotNull(normalized)
        assertTrue(WavNormalizer.isCanonicalPcm16Mono16kHeader(normalized!!.copyOfRange(0, 44)))
    }

    @Test
    fun parseAndNormalize_rejectsInvalidDataSafely() {
        assertNull(WavNormalizer.parseAndNormalizeToPcm16Mono16k(ByteArray(10)))
        assertNull(WavNormalizer.parseAndNormalizeToPcm16Mono16k("NOT_A_WAV_FILE_PAYLOAD_TEST_1234567890".toByteArray()))
        assertFalse(WavNormalizer.isCanonicalPcm16Mono16kHeader(ByteArray(44)))
    }
}
