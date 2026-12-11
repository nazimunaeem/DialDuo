package com.ipdial.service

import com.ipdial.data.backup.BackupManager
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingManagerTest {

    @Test
    fun buildRecordingFileName_includesLineNameAndPhoneNumberFromSipUri() {
        val session = CallSession(
            callId = 1,
            accountId = "acc-1",
            remoteUri = "\"John Doe\" <sip:+8801711223344@sip.example.com;transport=tcp>",
            remoteDisplayName = "John Doe",
            direction = CallDirection.OUTGOING,
            state = CallState.CONFIRMED,
            lineLabel = "Office SIP"
        )

        val filename = RecordingManager.buildRecordingFileName(
            session = session,
            timestampMs = 1_765_432_100_000L,
            uniqueSuffix = "ab12"
        )

        assertTrue(filename.startsWith("Office_SIP_+8801711223344_"))
        assertTrue(filename.endsWith("_ab12.wav"))
        assertTrue(BackupManager.isRecordingFileName(filename))
        assertNotNull(BackupManager.sanitizeRecordingName(filename))
    }

    @Test
    fun buildRecordingFileName_usesOverrideWhenSessionLineLabelBlank() {
        val session = CallSession(
            callId = 2,
            accountId = "acc-2",
            remoteUri = "sips:1001@pbx.company.com:5061",
            direction = CallDirection.INCOMING,
            state = CallState.CONFIRMED,
            lineLabel = ""
        )

        val filename = RecordingManager.buildRecordingFileName(
            session = session,
            lineLabelOverride = "AmarIP",
            timestampMs = 1_765_432_100_000L,
            uniqueSuffix = "cd34"
        )

        assertTrue(filename.startsWith("AmarIP_1001_"))
        assertTrue(filename.endsWith("_cd34.wav"))
    }

    @Test
    fun buildRecordingFileName_sanitizesIllegalCharsAndPreventsDoubleDots() {
        val session = CallSession(
            callId = 3,
            remoteUri = "sip:../../evil:number*@sip.example.com",
            lineLabel = "Line/One:Test?*..",
            state = CallState.CONFIRMED
        )

        val filename = RecordingManager.buildRecordingFileName(
            session = session,
            timestampMs = 1_765_432_100_000L,
            uniqueSuffix = "ef56"
        )

        assertFalse(filename.contains(".."))
        assertFalse(filename.contains("/"))
        assertFalse(filename.contains("\\"))
        assertFalse(filename.contains(":"))
        assertFalse(filename.contains("*"))
        assertFalse(filename.contains("?"))
        assertEquals(filename, BackupManager.sanitizeRecordingName(filename))
        assertTrue(filename.endsWith("_ef56.wav"))
    }

    @Test
    fun buildRecordingFileName_fallsBackGracefullyWhenLineAndNumberBlank() {
        val session = CallSession(
            callId = 4,
            remoteUri = "",
            remoteDisplayName = "",
            lineLabel = ""
        )

        val filename = RecordingManager.buildRecordingFileName(
            session = session,
            timestampMs = 1_765_432_100_000L,
            uniqueSuffix = "9999"
        )

        assertTrue(filename.startsWith("IPDial_"))
        assertTrue(filename.endsWith("_9999.wav"))
    }
}
