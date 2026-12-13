package com.ipdial.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.util.Log

class SipAudioRouter(
    private val context: Context,
    private val audioManager: AudioManager
) {
    private val TAG = "SipService"

    private var audioFocusRequest: AudioFocusRequest? = null

    /**
     * Returns true if a full-duplex voice-capable Bluetooth audio device
     * (SCO, BLE Headset, or Hearing Aid) is currently available for calls.
     * A2DP is a one-way music profile with no mic path and must NOT be used for VoIP.
     */
    fun isBluetoothConnected(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val commMatch = audioManager.availableCommunicationDevices.any { isVoiceBluetoothDevice(it.type) }
                if (commMatch) return true
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { isVoiceBluetoothDevice(it.type) }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoAvailableOffCall || audioManager.isBluetoothScoOn
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun isVoiceBluetoothDevice(type: Int): Boolean {
        if (type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET
        ) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            type == android.media.AudioDeviceInfo.TYPE_HEARING_AID
        ) return true
        return false
    }

    fun getBluetoothDeviceName(): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val commName = audioManager.availableCommunicationDevices
                    .firstOrNull { isVoiceBluetoothDevice(it.type) }
                    ?.productName
                    ?.toString()
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                if (commName != null) return commName
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    .firstOrNull { isVoiceBluetoothDevice(it.type) }
                    ?.productName
                    ?.toString()
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
            } else null
        } catch (_: Throwable) {
            null
        }
    }

    fun isWiredHeadsetConnected(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val commMatch = audioManager.availableCommunicationDevices.any {
                    it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
                }
                if (commMatch) return true
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                    it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
                }
            } else false
        } catch (_: Throwable) {
            false
        }
    }

    private fun stopBluetoothScoIfNeeded() {
        try {
            @Suppress("DEPRECATION")
            if (audioManager.isBluetoothScoOn) {
                @Suppress("DEPRECATION")
                audioManager.stopBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = false
            }
        } catch (e: Throwable) {
            Log.w(TAG, "stopBluetoothScoIfNeeded failed: ${e.message}")
        }
    }

    fun routeAudioToDefault() {
        try {
            requestAudioFocus()
            val session = SipEngine.callSession.value ?: return
            val preferred = SipEngine.preferredAudioRoute
            when {
                preferred == com.ipdial.data.model.AudioDeviceMode.SPEAKER -> routeAudioToSpeaker(true)
                preferred == com.ipdial.data.model.AudioDeviceMode.EARPIECE -> routeAudioToEarpiece()
                preferred == com.ipdial.data.model.AudioDeviceMode.BLUETOOTH && isBluetoothConnected() -> {
                    if (!routeAudioToBluetooth()) routeAudioToEarpiece()
                }
                session.isSpeaker -> routeAudioToSpeaker(true)
                isBluetoothConnected() -> {
                    if (!routeAudioToBluetooth()) routeAudioToEarpiece()
                }
                else -> routeAudioToEarpiece()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "routeAudioToDefault failed: ${t.message}", t)
        }
    }

    private fun shouldKeepMicMuted(): Boolean =
        SipEngine.callSession.value?.isMuted == true ||
            SipEngine.sipConferenceState.value.primaryLeg?.isMuted == true

    fun routeAudioToEarpiece(): Boolean {
        val session = SipEngine.callSession.value
        if (session != null && session.callId >= 0) {
            try {
                val connection = SipConnectionService.getConnection(session.callId)
                @Suppress("DEPRECATION")
                connection?.setAudioRoute(android.telecom.CallAudioState.ROUTE_WIRED_OR_EARPIECE)
            } catch (t: Throwable) {
                Log.w(TAG, "Connection earpiece route failed: ${t.message}")
            }
        }
        stopBluetoothScoIfNeeded()
        try {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isMicrophoneMute = shouldKeepMicMuted()
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = false
        } catch (t: Throwable) {
            Log.w(TAG, "AudioManager earpiece setup failed: ${t.message}")
        }
        var routed = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val devices = audioManager.availableCommunicationDevices
                val preferredDevice =
                    devices.find { it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET }
                        ?: devices.find { it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET }
                        ?: devices.find { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                if (preferredDevice != null) {
                    routed = audioManager.setCommunicationDevice(preferredDevice)
                    Log.d(TAG, "setCommunicationDevice (${preferredDevice.type}): $routed")
                } else {
                    audioManager.clearCommunicationDevice()
                    Log.d(TAG, "Earpiece/headset device not found, clearCommunicationDevice")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "setCommunicationDevice earpiece failed: ${t.message}")
                routed = false
            }
        }
        SipEngine.setConfirmedAudioRoute(com.ipdial.data.model.AudioDeviceMode.EARPIECE)
        return routed
    }

    fun routeAudioToSpeaker(on: Boolean): Boolean {
        if (!on) {
            return routeAudioToEarpiece()
        }
        val session = SipEngine.callSession.value
        if (session != null && session.callId >= 0) {
            try {
                val connection = SipConnectionService.getConnection(session.callId)
                if (connection != null) {
                    @Suppress("DEPRECATION")
                    connection.setAudioRoute(android.telecom.CallAudioState.ROUTE_SPEAKER)
                    Log.d(TAG, "Routed audio via Telecom Connection to speaker=true")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Connection speaker route failed: ${t.message}")
            }
        }

        stopBluetoothScoIfNeeded()
        try {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isMicrophoneMute = shouldKeepMicMuted()
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = true
        } catch (t: Throwable) {
            Log.w(TAG, "AudioManager speaker setup failed: ${t.message}")
        }

        // Extend EC tail on speakerphone: the acoustic echo path from speaker to mic
        // is much longer on speakerphone (especially on low-end / Chinese OEM devices
        // with large chassis).
        // Only apply if hardware AEC is NOT available to avoid double-processing.
        val hasHwAec = try { android.media.audiofx.AcousticEchoCanceler.isAvailable() } catch (_: Throwable) { false }
        val isEmulator = com.ipdial.util.DeviceUtil.isEmulator()

        if (!hasHwAec || isEmulator) {
            SipEngine.runOnPjsipThread {
                SipEngine.registerCurrentThreadEx()
                synchronized(SipEngine.pjsipLock) {
                    try {
                        val adm = SipEngine.endpoint?.audDevManager()
                        if (adm != null) {
                            adm.setEcOptions(0, 0)
                            Log.d(TAG, "Software EC kept off; relying on device HAL AEC (speaker=true)")
                        }
                    } catch (e: Throwable) {
                        Log.w(TAG, "Failed to confirm EC options for speaker=true: ${e.message}")
                    }
                }
            }
        } else {
            Log.d(TAG, "Hardware AEC active, skipping software EC adjustment for speaker.")
        }

        var routed = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val devices = audioManager.availableCommunicationDevices
                val speakerDevice = devices.find { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (speakerDevice != null) {
                    routed = audioManager.setCommunicationDevice(speakerDevice)
                    Log.d(TAG, "setCommunicationDevice speaker: $routed")
                } else {
                    Log.e(TAG, "Built-in speaker device not found")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "setCommunicationDevice speaker failed: ${t.message}")
                routed = false
            }
        }
        SipEngine.setConfirmedAudioRoute(com.ipdial.data.model.AudioDeviceMode.SPEAKER)
        return routed
    }

    fun routeAudioToBluetooth(): Boolean {
        val session = SipEngine.callSession.value
        if (session != null && session.callId >= 0) {
            try {
                val connection = SipConnectionService.getConnection(session.callId)
                @Suppress("DEPRECATION")
                connection?.setAudioRoute(android.telecom.CallAudioState.ROUTE_BLUETOOTH)
                Log.d(TAG, "Routed audio via Telecom Connection to Bluetooth")
            } catch (t: Throwable) {
                Log.w(TAG, "Connection Bluetooth route failed: ${t.message}")
            }
        }
        try {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isMicrophoneMute = shouldKeepMicMuted()
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = false
        } catch (t: Throwable) {
            Log.w(TAG, "AudioManager Bluetooth setup failed: ${t.message}")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return try {
                val devices = audioManager.availableCommunicationDevices
                // Only SCO / BLE Headset / Hearing Aid support voice call audio.
                val btDevice = devices.find { isVoiceBluetoothDevice(it.type) }
                if (btDevice != null) {
                    val res = audioManager.setCommunicationDevice(btDevice)
                    Log.d(TAG, "setCommunicationDevice Bluetooth (${btDevice.type}): $res")
                    if (res) {
                        SipEngine.setConfirmedAudioRoute(com.ipdial.data.model.AudioDeviceMode.BLUETOOTH)
                    }
                    res
                } else {
                    Log.e(TAG, "Bluetooth SCO/BLE/HearingAid device not found in availableCommunicationDevices")
                    false
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Bluetooth communication device routing failed: ${t.message}")
                false
            }
        } else {
            return try {
                if (!isBluetoothConnected()) {
                    Log.e(TAG, "Bluetooth SCO unavailable off-call / disconnected")
                    return false
                }
                @Suppress("DEPRECATION")
                audioManager.startBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = true
                SipEngine.setConfirmedAudioRoute(com.ipdial.data.model.AudioDeviceMode.BLUETOOTH)
                true
            } catch (t: Throwable) {
                Log.w(TAG, "Bluetooth SCO start failed: ${t.message}")
                false
            }
        }
    }


    fun requestAudioFocus() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (audioFocusRequest == null) {
                    audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        // TRANSIENT_EXCLUSIVE: fully silences competing audio (music, podcasts, etc.)
                        // for the duration of the call. TRANSIENT would only duck them, which
                        // bleeds audible background media into the microphone on low-end devices.
                        .setOnAudioFocusChangeListener { }
                        .build()
                }
                audioManager.requestAudioFocus(audioFocusRequest!!)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "requestAudioFocus failed: ${t.message}")
        }
    }


    fun restoreAudio() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(null)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "abandonAudioFocus failed: ${t.message}")
        }

        try {
            if (audioManager.isMicrophoneMute) {
                audioManager.isMicrophoneMute = false
            }
            if (audioManager.mode != AudioManager.MODE_NORMAL) {
                audioManager.mode = AudioManager.MODE_NORMAL
            }
            @Suppress("DEPRECATION")
            if (audioManager.isSpeakerphoneOn) {
                audioManager.isSpeakerphoneOn = false
            }
        } catch (t: Throwable) {
            Log.w(TAG, "restoreAudio AudioManager reset failed: ${t.message}")
        }
        try {
            @Suppress("DEPRECATION")
            if (audioManager.isBluetoothScoOn) {
                @Suppress("DEPRECATION")
                audioManager.stopBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = false
            }
        } catch (t: Throwable) {
            Log.w(TAG, "restoreAudio Bluetooth SCO reset failed: ${t.message}")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                audioManager.clearCommunicationDevice()
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to clear communication device", e)
            }
        }
    }
}
