package com.ipdial.service

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.util.Log

class SipWakeLockManager(private val context: Context) {
    private val TAG = "SipService"

    companion object {
        const val DEFAULT_CALL_WAKELOCK_TIMEOUT_MS = 30 * 60 * 1000L
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var cpuWakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var proximityWakeLock: PowerManager.WakeLock? = null
    private var incomingWakeLock: PowerManager.WakeLock? = null
    private var incomingScreenWakeLock: PowerManager.WakeLock? = null

    private var regWakeLock: PowerManager.WakeLock? = null

    @Synchronized
    fun acquireWakeLock() {
        acquireCallWakeLocks(acquireWifi = false)
    }

    /**
     * Unconditionally acquires/renews the partial CPU wake lock (and optionally the
     * low-latency Wi-Fi lock for SIP calls) so pressing the power button or switching
     * apps never suspends CPU execution or Wi-Fi packet delivery mid-call.
     */
    @Synchronized
    fun acquireCallWakeLocks(
        acquireWifi: Boolean = true,
        timeoutMs: Long = DEFAULT_CALL_WAKELOCK_TIMEOUT_MS
    ) {
        try {
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = cpuWakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "IPDial:cpu_call"
            ).apply {
                setReferenceCounted(false)
            }.also { cpuWakeLock = it }
            // Always re-acquire with a fresh timeout so a long call or previously stale lock never expires.
            wl.acquire(timeoutMs)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to acquire call CPU wake lock", e)
        }

        if (acquireWifi) {
            try {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                if (wm != null) {
                    val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        @Suppress("DEPRECATION")
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    }
                    val wfl = wifiLock ?: wm.createWifiLock(lockMode, "IPDial:wifi_call").apply {
                        setReferenceCounted(false)
                    }.also { wifiLock = it }
                    if (!wfl.isHeld) {
                        wfl.acquire()
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to acquire call Wi-Fi lock", e)
            }
        }
    }

    @Synchronized
    fun acquireRegistrationWakeLock(timeoutMs: Long = 20_000L) {
        try {
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = regWakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "IPDial:sip_reg"
            ).apply {
                setReferenceCounted(false)
            }.also { regWakeLock = it }
            wl.acquire(timeoutMs)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to acquire registration wake lock", e)
        }
    }

    @Synchronized
    fun releaseRegistrationWakeLock() {
        try {
            regWakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        regWakeLock = null
    }

    @Synchronized
    fun acquireWakeLockForIncoming() {
        try {
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            val inWl = incomingWakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "IPDial:cpu_incoming"
            ).apply {
                setReferenceCounted(false)
            }.also { incomingWakeLock = it }
            inWl.acquire(20000L)

            if (!pm.isInteractive && incomingScreenWakeLock?.isHeld != true) {
                @Suppress("DEPRECATION")
                incomingScreenWakeLock = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                        PowerManager.ACQUIRE_CAUSES_WAKEUP or
                        PowerManager.ON_AFTER_RELEASE,
                    "IPDial:incoming_call_wake"
                ).apply {
                    setReferenceCounted(false)
                    acquire(10000L)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to acquire incoming wake lock", e)
        }
    }

    @Synchronized
    fun acquireProximityWakeLock() {
        if (proximityWakeLock?.isHeld == true) return
        try {
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            proximityWakeLock = pm.newWakeLock(
                PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                "IPDial:proximity_dialing"
            ).apply {
                setReferenceCounted(false)
                acquire(60 * 60 * 1000L)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to acquire proximity wake lock", e)
        }
    }

    @Synchronized
    fun releaseProximityWakeLock() {
        try {
            proximityWakeLock?.let { if (it.isHeld) it.release() }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to release proximity wake lock", e)
        }
        proximityWakeLock = null
    }

    @Synchronized
    fun releaseCallWakeLocks() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        wakeLock = null

        try {
            cpuWakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        cpuWakeLock = null

        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        wifiLock = null

        try {
            incomingWakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        incomingWakeLock = null

        try {
            incomingScreenWakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        incomingScreenWakeLock = null

        releaseProximityWakeLock()
    }

    @Synchronized
    fun releaseWakeLock() {
        releaseCallWakeLocks()
        try {
            regWakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        regWakeLock = null
    }
}
