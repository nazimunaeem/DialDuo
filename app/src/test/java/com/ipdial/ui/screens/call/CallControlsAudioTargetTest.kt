package com.ipdial.ui.screens.call

import com.ipdial.data.model.AudioDeviceMode
import org.junit.Assert.assertEquals
import org.junit.Test

class CallControlsAudioTargetTest {

    @Test
    fun twoStateToggle_withoutBluetooth_showsNextTargetLabel() {
        val fromEarpiece = resolveNextAudioButtonTarget(
            currentMode = AudioDeviceMode.EARPIECE,
            hasBluetoothDevice = false
        )
        assertEquals(AudioDeviceMode.SPEAKER, fromEarpiece.nextMode)
        assertEquals("Speaker", fromEarpiece.label)

        val fromSpeaker = resolveNextAudioButtonTarget(
            currentMode = AudioDeviceMode.SPEAKER,
            hasBluetoothDevice = false
        )
        assertEquals(AudioDeviceMode.EARPIECE, fromSpeaker.nextMode)
        assertEquals("Earpiece", fromSpeaker.label)
    }

    @Test
    fun threeStateCycle_withBluetooth_showsNextTargetLabelAtEachStep() {
        val step1 = resolveNextAudioButtonTarget(
            currentMode = AudioDeviceMode.EARPIECE,
            hasBluetoothDevice = true
        )
        assertEquals(AudioDeviceMode.SPEAKER, step1.nextMode)
        assertEquals("Speaker", step1.label)

        val step2 = resolveNextAudioButtonTarget(
            currentMode = AudioDeviceMode.SPEAKER,
            hasBluetoothDevice = true
        )
        assertEquals(AudioDeviceMode.BLUETOOTH, step2.nextMode)
        assertEquals("Bluetooth", step2.label)

        val step3 = resolveNextAudioButtonTarget(
            currentMode = AudioDeviceMode.BLUETOOTH,
            hasBluetoothDevice = true
        )
        assertEquals(AudioDeviceMode.EARPIECE, step3.nextMode)
        assertEquals("Earpiece", step3.label)
    }
}
