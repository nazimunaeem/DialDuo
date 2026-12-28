package com.ipdial.service

import android.media.AudioManager
import android.os.Build
import android.view.KeyEvent
import com.ipdial.data.model.AudioDeviceMode
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallVolumePolicyTest {

    @Test
    fun idleOrDisconnectedUsesMusicStream() {
        assertEquals(AudioManager.STREAM_MUSIC, CallVolumePolicy.resolveVolumeControlStream(null))
        assertEquals(
            AudioManager.STREAM_MUSIC,
            CallVolumePolicy.resolveVolumeControlStream(CallSession(state = CallState.DISCONNECTED))
        )
        assertEquals(
            AudioManager.STREAM_MUSIC,
            CallVolumePolicy.resolveVolumeControlStream(CallSession(state = CallState.IDLE))
        )
    }

    @Test
    fun incomingRingingUsesRingStream() {
        val incoming = CallSession(direction = CallDirection.INCOMING, state = CallState.INCOMING)
        val earlyIncoming = CallSession(direction = CallDirection.INCOMING, state = CallState.EARLY)

        assertEquals(AudioManager.STREAM_RING, CallVolumePolicy.resolveVolumeControlStream(incoming))
        assertEquals(AudioManager.STREAM_RING, CallVolumePolicy.resolveVolumeControlStream(earlyIncoming))
    }

    @Test
    fun outgoingEarlyAndActiveCallsUseVoiceCallStream() {
        val calling = CallSession(direction = CallDirection.OUTGOING, state = CallState.CALLING)
        val outgoingEarly = CallSession(direction = CallDirection.OUTGOING, state = CallState.EARLY)
        val confirmed = CallSession(direction = CallDirection.INCOMING, state = CallState.CONFIRMED)

        assertEquals(AudioManager.STREAM_VOICE_CALL, CallVolumePolicy.resolveVolumeControlStream(calling))
        assertEquals(AudioManager.STREAM_VOICE_CALL, CallVolumePolicy.resolveVolumeControlStream(outgoingEarly))
        assertEquals(
            AudioManager.STREAM_VOICE_CALL,
            CallVolumePolicy.resolveVolumeControlStream(confirmed, audioDeviceMode = AudioDeviceMode.SPEAKER)
        )
    }

    @Test
    fun bluetoothRouteUsesDefaultStreamBeforeAndroidSAndVoiceCallOnSPlus() {
        val confirmed = CallSession(direction = CallDirection.OUTGOING, state = CallState.CONFIRMED)

        assertEquals(
            AudioManager.USE_DEFAULT_STREAM_TYPE,
            CallVolumePolicy.resolveVolumeControlStream(
                session = confirmed,
                audioDeviceMode = AudioDeviceMode.BLUETOOTH,
                sdkInt = Build.VERSION_CODES.R
            )
        )
        assertEquals(
            AudioManager.STREAM_VOICE_CALL,
            CallVolumePolicy.resolveVolumeControlStream(
                session = confirmed,
                audioDeviceMode = AudioDeviceMode.BLUETOOTH,
                sdkInt = Build.VERSION_CODES.S
            )
        )
    }

    @Test
    fun volumeKeysSilenceIncomingRingingCallsWithoutHijackingActiveVoiceVolume() {
        assertTrue(CallVolumePolicy.isVolumeKey(KeyEvent.KEYCODE_VOLUME_UP))
        assertTrue(CallVolumePolicy.isVolumeKey(KeyEvent.KEYCODE_VOLUME_DOWN))
        assertTrue(CallVolumePolicy.isVolumeKey(KeyEvent.KEYCODE_VOLUME_MUTE))
        assertFalse(CallVolumePolicy.isVolumeKey(KeyEvent.KEYCODE_BACK))

        val incoming = CallSession(direction = CallDirection.INCOMING, state = CallState.INCOMING)
        val active = CallSession(direction = CallDirection.INCOMING, state = CallState.CONFIRMED)

        assertTrue(
            CallVolumePolicy.shouldSilenceRingerOnVolumeKey(
                primarySession = incoming,
                candidateSessions = listOf(incoming),
                isRingerPlaying = true
            )
        )
        assertTrue(
            CallVolumePolicy.shouldSilenceRingerOnVolumeKey(
                primarySession = incoming,
                candidateSessions = listOf(incoming),
                isRingerPlaying = false
            )
        )
        assertFalse(
            CallVolumePolicy.shouldSilenceRingerOnVolumeKey(
                primarySession = active,
                candidateSessions = listOf(active, incoming),
                isRingerPlaying = false
            )
        )
        assertTrue(
            CallVolumePolicy.shouldSilenceRingerOnVolumeKey(
                primarySession = active,
                candidateSessions = listOf(active),
                isRingerPlaying = true
            )
        )
    }

    @Test
    fun systemVolumeAndRingerModeBroadcastsSilenceActiveRinger() {
        assertTrue(
            CallVolumePolicy.shouldSilenceOnSystemBroadcast(
                action = CallVolumePolicy.ACTION_VOLUME_CHANGED,
                streamType = AudioManager.STREAM_RING
            )
        )
        assertTrue(
            CallVolumePolicy.shouldSilenceOnSystemBroadcast(
                action = CallVolumePolicy.ACTION_VOLUME_CHANGED,
                streamType = AudioManager.STREAM_MUSIC
            )
        )
        assertTrue(
            CallVolumePolicy.shouldSilenceOnSystemBroadcast(
                action = CallVolumePolicy.ACTION_VOLUME_CHANGED,
                streamType = AudioManager.STREAM_VOICE_CALL
            )
        )
        assertFalse(
            CallVolumePolicy.shouldSilenceOnSystemBroadcast(
                action = CallVolumePolicy.ACTION_VOLUME_CHANGED,
                streamType = AudioManager.STREAM_SYSTEM
            )
        )
        assertTrue(
            CallVolumePolicy.shouldSilenceOnSystemBroadcast(
                action = AudioManager.RINGER_MODE_CHANGED_ACTION,
                newRingerMode = AudioManager.RINGER_MODE_VIBRATE,
                initialRingerMode = AudioManager.RINGER_MODE_NORMAL
            )
        )
        assertFalse(
            CallVolumePolicy.shouldSilenceOnSystemBroadcast(
                action = AudioManager.RINGER_MODE_CHANGED_ACTION,
                newRingerMode = AudioManager.RINGER_MODE_NORMAL,
                initialRingerMode = AudioManager.RINGER_MODE_NORMAL
            )
        )
        assertFalse(
            CallVolumePolicy.shouldSilenceOnSystemBroadcast(
                action = "android.intent.action.OTHER",
                streamType = AudioManager.STREAM_RING
            )
        )
    }
}
