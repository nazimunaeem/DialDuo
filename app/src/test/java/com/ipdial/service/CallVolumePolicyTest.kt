package com.ipdial.service

import android.media.AudioManager
import android.os.Build
import com.ipdial.data.model.AudioDeviceMode
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import org.junit.Assert.assertEquals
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
}
