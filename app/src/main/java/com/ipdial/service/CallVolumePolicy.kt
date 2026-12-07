package com.ipdial.service

import android.media.AudioManager
import android.os.Build
import com.ipdial.data.model.AudioDeviceMode
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState

/**
 * Pure, JVM-testable rules for mapping active call state and audio output route
 * to the Android hardware volume stream (`volumeControlStream`).
 */
object CallVolumePolicy {

    fun isCallSessionLive(session: CallSession?): Boolean =
        session != null && session.state != CallState.DISCONNECTED && session.state != CallState.IDLE

    fun isIncomingRinging(session: CallSession?): Boolean =
        session != null &&
            session.direction == CallDirection.INCOMING &&
            (session.state == CallState.INCOMING || session.state == CallState.EARLY)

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
}
