package com.ipdial.service

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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

                // Nudge running SipService (or trigger delayed/safe startup) so SIP sockets and
                // NAT bindings refresh cleanly during Doze maintenance ticks.
                SipService.pokeKeepAlive(appContext)
            } catch (t: Throwable) {
                Log.w("SipKeepAliveReceiver", "Keep-alive tick failed: ${t.message}")
            } finally {
                pendingResult.finish()
            }
        }
    }
}
