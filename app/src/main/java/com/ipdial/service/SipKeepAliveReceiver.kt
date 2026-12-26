package com.ipdial.service

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.ipdial.data.model.CallState
import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.Transport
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

        val networkKind = SipKeepAliveScheduler.detectNetworkKind(appContext)
        val isConnected = networkKind != SipRegistrationPolicy.NetworkKind.OFFLINE
        if (!isConnected) {
            SipKeepAliveScheduler.scheduleNextAlarm(
                appContext,
                SipKeepAlivePolicy.OFFLINE_WAKE_INTERVAL_MS,
                exact = false
            )
            return
        }

        val receiverWakeLock = try {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "IPDial:keepalive_receiver")?.apply {
                setReferenceCounted(false)
                acquire(5_000L)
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

                val registeredAccounts = enabledAccounts.filter { it.regStatus == RegStatus.REGISTERED }
                val hasRegistered = registeredAccounts.isNotEmpty()
                val allRegisteredUseTcpOrTls = hasRegistered && registeredAccounts.all {
                    it.transport == Transport.TCP || it.transport == Transport.TLS
                }
                val hasActiveCall = SipEngine.callSession.value != null &&
                    SipEngine.callSession.value?.state != CallState.DISCONNECTED
                val nextInterval = SipKeepAlivePolicy.computeWakeIntervalMs(
                    hasActiveCall = hasActiveCall,
                    hasRegisteredAccount = hasRegistered,
                    isConnected = true,
                    networkKind = networkKind,
                    allRegisteredUseTcpOrTls = allRegisteredUseTcpOrTls
                )
                val useExact = SipKeepAlivePolicy.shouldUseExactAlarm(
                    hasActiveCall = hasActiveCall,
                    hasRegisteredAccount = hasRegistered,
                    isConnected = true
                )
                SipKeepAliveScheduler.scheduleNextAlarm(appContext, nextInterval, exact = useExact)

                val allHealthyAndFresh = SipService.areEnabledAccountsHealthyAndFresh(
                    enabledAccounts = enabledAccounts,
                    networkKind = networkKind
                )
                val shouldSkip = SipKeepAlivePolicy.shouldSkipKeepAliveWake(
                    isConnected = true,
                    isServiceRunning = SipService.isForegroundRunning,
                    allEnabledHealthyAndFresh = allHealthyAndFresh
                )
                if (!shouldSkip) {
                    SipService.pokeKeepAlive(appContext, fromAllowlistedTrigger = true)
                }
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
