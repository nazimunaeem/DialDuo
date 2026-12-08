package com.ipdial.ui.screens.call

import com.ipdial.data.model.AudioDeviceMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallControlsAudioTargetTest {

    @Test
    fun withoutBluetooth_alwaysDisplaysSpeakerAndReflectsActiveState() {
        val earpieceSpec = resolveAudioButtonSpec(
            currentMode = AudioDeviceMode.EARPIECE,
            hasBluetoothDevice = false
        )
        assertEquals("Speaker", earpieceSpec.label)
        assertFalse(earpieceSpec.isActive)
        assertFalse(earpieceSpec.showRouteSelectorHint)
        assertEquals(AudioDeviceMode.SPEAKER, earpieceSpec.displayMode)

        val speakerSpec = resolveAudioButtonSpec(
            currentMode = AudioDeviceMode.SPEAKER,
            hasBluetoothDevice = false
        )
        assertEquals("Speaker", speakerSpec.label)
        assertTrue(speakerSpec.isActive)
        assertFalse(speakerSpec.showRouteSelectorHint)
        assertEquals(AudioDeviceMode.SPEAKER, speakerSpec.displayMode)
    }

    @Test
    fun withBluetooth_displaysCurrentActiveRouteAndSelectorHint() {
        val btSpec = resolveAudioButtonSpec(
            currentMode = AudioDeviceMode.BLUETOOTH,
            hasBluetoothDevice = true
        )
        assertEquals("Bluetooth", btSpec.label)
        assertTrue(btSpec.isActive)
        assertTrue(btSpec.isBluetoothActive)
        assertTrue(btSpec.showRouteSelectorHint)
        assertEquals(AudioDeviceMode.BLUETOOTH, btSpec.displayMode)

        val speakerSpec = resolveAudioButtonSpec(
            currentMode = AudioDeviceMode.SPEAKER,
            hasBluetoothDevice = true
        )
        assertEquals("Speaker", speakerSpec.label)
        assertTrue(speakerSpec.isActive)
        assertFalse(speakerSpec.isBluetoothActive)
        assertTrue(speakerSpec.showRouteSelectorHint)
        assertEquals(AudioDeviceMode.SPEAKER, speakerSpec.displayMode)

        val earpieceSpec = resolveAudioButtonSpec(
            currentMode = AudioDeviceMode.EARPIECE,
            hasBluetoothDevice = true,
            hasWiredHeadset = false
        )
        assertEquals("Earpiece", earpieceSpec.label)
        assertFalse(earpieceSpec.isActive)
        assertTrue(earpieceSpec.showRouteSelectorHint)
        assertEquals(AudioDeviceMode.EARPIECE, earpieceSpec.displayMode)

        val wiredSpec = resolveAudioButtonSpec(
            currentMode = AudioDeviceMode.EARPIECE,
            hasBluetoothDevice = true,
            hasWiredHeadset = true
        )
        assertEquals("Headset", wiredSpec.label)
        assertFalse(wiredSpec.isActive)
        assertTrue(wiredSpec.showRouteSelectorHint)
        assertEquals(AudioDeviceMode.EARPIECE, wiredSpec.displayMode)
    }
}
