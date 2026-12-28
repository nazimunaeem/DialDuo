package com.ipdial.service

import android.media.AudioManager
import android.os.Build
import android.view.KeyEvent
import com.ipdial.data.model.AudioDeviceMode
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState

/**
 * Pure, JVM-testable rules for mapping active call state and audio output route
 * to the Android hardware volume stream (`volumeControlStream`) and volume-button
 * ringer silencing.
 */
object CallVolumePolicy {

    const val ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
    const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"

    private val SILENCE_TRIGGER_STREAMS = setOf(
        AudioManager.STREAM_RING,
        AudioManager.STREAM_NOTIFICATION,
        AudioManager.STREAM_VOICE_CALL,
        AudioManager.STREAM_MUSIC
    )

    fun isCallSessionLive(session: CallSession?): Boolean =
        session != null && session.state != CallState.DISCONNECTED && session.state != CallState.IDLE

    fun isIncomingRinging(session: CallSession?): Boolean =
        session != null &&
            session.direction == CallDirection.INCOMING &&
            (session.state == CallState.INCOMING || session.state == CallState.EARLY)

    fun isVolumeKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_VOLUME_MUTE

    fun shouldSilenceRingerOnVolumeKey(
        primarySession: CallSession?,
        candidateSessions: List<CallSession?> = listOf(primarySession),
        isRingerPlaying: Boolean = false
    ): Boolean {
        if (isIncomingRinging(primarySession)) return true
        if (isRingerPlaying) return true
        val hasConfirmed = candidateSessions.any { it != null && it.state == CallState.CONFIRMED }
        return !hasConfirmed && candidateSessions.any { isIncomingRinging(it) }
    }

    /**
     * Returns true when a system volume or ringer-mode broadcast received while the
     * ringer is actively playing/vibrating indicates the user pressed a hardware volume button.
     */
    fun shouldSilenceOnSystemBroadcast(
        action: String?,
        streamType: Int = -1,
        newRingerMode: Int = -1,
        initialRingerMode: Int = -1
    ): Boolean {
        return when (action) {
            ACTION_VOLUME_CHANGED -> streamType in SILENCE_TRIGGER_STREAMS
            AudioManager.RINGER_MODE_CHANGED_ACTION ->
                newRingerMode >= 0 && newRingerMode != initialRingerMode
            else -> false
        }
    }

    fun resolveVolumeControlStream(
        session: CallSession?,
        audioDeviceMode: AudioDeviceMode = AudioDeviceMode.EARPIECE,
        isBluetoothScoOn: Boolean = false,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Int {
        if (!isCallSessionLive(session)) {
            return AudioManager.STREAM_MUSIC
        }
        if (isIncomingRinging(session)) {
            return AudioManager.STREAM_RING
        }
        val bluetoothActive = audioDeviceMode == AudioDeviceMode.BLUETOOTH || isBluetoothScoOn
        if (bluetoothActive && sdkInt < Build.VERSION_CODES.S) {
            return AudioManager.USE_DEFAULT_STREAM_TYPE
        }
        return AudioManager.STREAM_VOICE_CALL
    }

    const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
    const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
    const val EXTRA_VOLUME_STREAM_VALUE = "android.media.EXTRA_VOLUME_STREAM_VALUE"
    const val EXTRA_PREV_VOLUME_STREAM_VALUE = "android.media.EXTRA_PREV_VOLUME_STREAM_VALUE"

    fun shouldSilenceFromVolumeChange(
        streamType: Int,
        oldIndex: Int,
        newIndex: Int,
        initialVolume: Int,
        isRingerPlaying: Boolean,
        isInitialSticky: Boolean
    ): Boolean {
        if (isInitialSticky || !isRingerPlaying) return false
        if (streamType != AudioManager.STREAM_RING) return false
        if (oldIndex >= 0 && newIndex >= 0) {
            return oldIndex != newIndex
        }
        return initialVolume >= 0 && newIndex >= 0 && newIndex != initialVolume
    }

    fun shouldSilenceFromRingerModeChange(
        newMode: Int,
        initialMode: Int,
        isRingerPlaying: Boolean,
        isInitialSticky: Boolean
    ): Boolean {
        if (isInitialSticky || !isRingerPlaying) return false
        if (newMode < 0 || initialMode < 0) return false
        return newMode != initialMode
    }
}
