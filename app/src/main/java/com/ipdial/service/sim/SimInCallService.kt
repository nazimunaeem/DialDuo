package com.ipdial.service.sim

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.IBinder
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import androidx.core.content.ContextCompat

/**
 * Telecom InCallService handling cellular SIM calls when IPDial is set as the Default Phone App.
 * Self-managed IPDial SIP calls are explicitly filtered out so they continue to be driven by SipEngine.
 */
class SimInCallService : InCallService() {

    private var screenReceiverRegistered = false

    private val screenOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_ON) {
                SimCallManager.onScreenTurnedOn(context.applicationContext)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
        try {
            SimCallManager.onServiceBound(this)
        } catch (t: Throwable) {
            android.util.Log.e("SimInCallService", "onServiceBound failed: ${t.message}", t)
        }
        return super.onBind(intent)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        unregisterScreenReceiver()
        try {
            SimCallManager.onServiceUnbound(this)
        } catch (_: Throwable) {}
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        unregisterScreenReceiver()
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        try {
            if (call.details?.accountHandle?.componentName?.packageName == packageName) {
                return
            }
            registerScreenReceiverIfNeeded()
            SimCallManager.onCallAdded(this, call)
        } catch (t: Throwable) {
            android.util.Log.e("SimInCallService", "onCallAdded failed: ${t.message}", t)
        }
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        try {
            if (call.details?.accountHandle?.componentName?.packageName == packageName) {
                return
            }
            val hasRemainingSimCalls = calls.any {
                it !== call && it.details?.accountHandle?.componentName?.packageName != packageName
            }
            if (!hasRemainingSimCalls) {
                unregisterScreenReceiver()
            }
            SimCallManager.onCallRemoved(this, call)
        } catch (t: Throwable) {
            android.util.Log.e("SimInCallService", "onCallRemoved failed: ${t.message}", t)
        }
    }

    override fun onBringToForeground(showDialpad: Boolean) {
        super.onBringToForeground(showDialpad)
        try {
            SimCallManager.onBringToForeground(this, showDialpad)
        } catch (t: Throwable) {
            android.util.Log.e("SimInCallService", "onBringToForeground failed: ${t.message}", t)
        }
    }

    override fun onCallEndpointChanged(callEndpoint: android.telecom.CallEndpoint) {
        super.onCallEndpointChanged(callEndpoint)
        try {
            SimCallManager.onCallEndpointChanged(callEndpoint)
        } catch (_: Throwable) {}
    }

    override fun onAvailableCallEndpointsChanged(availableEndpoints: MutableList<android.telecom.CallEndpoint>) {
        super.onAvailableCallEndpointsChanged(availableEndpoints)
        try {
            SimCallManager.onAvailableCallEndpointsChanged(availableEndpoints)
        } catch (_: Throwable) {}
    }

    override fun onMuteStateChanged(isMuted: Boolean) {
        super.onMuteStateChanged(isMuted)
        try {
            SimCallManager.onMuteStateChanged(isMuted)
        } catch (_: Throwable) {}
    }

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        @Suppress("DEPRECATION")
        super.onCallAudioStateChanged(audioState)
        try {
            SimCallManager.onCallAudioStateChanged(audioState)
        } catch (_: Throwable) {}
    }

    private fun registerScreenReceiverIfNeeded() {
        if (screenReceiverRegistered) return
        try {
            ContextCompat.registerReceiver(
                this,
                screenOnReceiver,
                IntentFilter(Intent.ACTION_SCREEN_ON),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            screenReceiverRegistered = true
        } catch (_: Throwable) {}
    }

    private fun unregisterScreenReceiver() {
        if (!screenReceiverRegistered) return
        try {
            unregisterReceiver(screenOnReceiver)
        } catch (_: Throwable) {}
        screenReceiverRegistered = false
    }
}
