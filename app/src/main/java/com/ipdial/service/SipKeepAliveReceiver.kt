package com.ipdial.service

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.ipdial.data.repository.AccountRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SipKeepAliveReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_KEEPALIVE_TICK) return
        val appContext = context.applicationContext

        if (SipKeepAliveScheduler.isExplicitlyStopped(appContext)) {
            SipKeepAliveScheduler.sync(appContext, enabled = false)
            return
        }

        val hasMic = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            SipKeepAliveScheduler.sync(appContext, enabled = false)
            return
        }

        val receiverWakeLock = try {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "IPDial:keepalive_receiver")?.apply {
                setReferenceCounted(false)
                acquire(15_000L)
            }
        } catch (_: Throwable) {
            null
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val enabledAccounts = AccountRepository(appContext).accounts.first().filter { it.isEnabled }
                if (enabledAccounts.isEmpty()) {
                    SipKeepAliveScheduler.sync(appContext, enabled = false)
                    return@launch
                }

                val hasRegistered = enabledAccounts.any { it.regStatus == com.ipdial.data.model.RegStatus.REGISTERED }
                val hasActiveCall = SipEngine.callSession.value != null &&
                    SipEngine.callSession.value?.state != com.ipdial.data.model.CallState.DISCONNECTED
                val nextInterval = SipKeepAlivePolicy.computeWakeIntervalMs(
                    hasActiveCall = hasActiveCall,
                    hasRegisteredAccount = hasRegistered,
                    isConnected = true
                )
                SipKeepAliveScheduler.scheduleNextAlarm(appContext, nextInterval)

                // Nudge running SipService (or start/promote safely when allowed) so SIP sockets
                // and NAT bindings refresh cleanly during Doze maintenance ticks.
                SipService.pokeKeepAlive(appContext, fromAllowlistedTrigger = true)
            } catch (t: Throwable) {
                Log.w("SipKeepAliveReceiver", "Keep-alive tick failed: ${t.message}")
            } finally {
                try {
                    if (receiverWakeLock?.isHeld == true) receiverWakeLock.release()
                } catch (_: Throwable) {}
                pendingResult.finish()
            }
        }
    }
}
