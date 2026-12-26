package com.ipdial.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ipdial.data.model.CallState
import com.ipdial.data.model.RegStatus
import com.ipdial.data.model.Transport
import com.ipdial.data.repository.AccountRepository
import kotlinx.coroutines.flow.first

/**
 * Periodic WorkManager watchdog that verifies SipService keep-alive alarms and SIP
 * registrations remain active after OEM task kills or long Doze stretches.
 */
class SipKeepAliveWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val appContext = applicationContext
        if (SipKeepAliveScheduler.isExplicitlyStopped(appContext)) {
            SipKeepAliveScheduler.sync(appContext, enabled = false)
            return Result.success()
        }

        val hasMic = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            SipKeepAliveScheduler.sync(appContext, enabled = false)
            return Result.success()
        }

        return try {
            val enabledAccounts = AccountRepository(appContext).accounts.first().filter { it.isEnabled }
            if (enabledAccounts.isEmpty()) {
                SipKeepAliveScheduler.sync(appContext, enabled = false)
                return Result.success()
            }

            val networkKind = SipKeepAliveScheduler.detectNetworkKind(appContext)
            val isConnected = networkKind != SipRegistrationPolicy.NetworkKind.OFFLINE
            val registeredAccounts = enabledAccounts.filter { it.regStatus == RegStatus.REGISTERED }
            val hasRegistered = registeredAccounts.isNotEmpty()
            val allRegisteredUseTcpOrTls = hasRegistered && registeredAccounts.all {
                it.transport == Transport.TCP || it.transport == Transport.TLS
            }
            val hasActiveCall = SipEngine.callSession.value != null &&
                SipEngine.callSession.value?.state != CallState.DISCONNECTED
            val interval = SipKeepAlivePolicy.computeWakeIntervalMs(
                hasActiveCall = hasActiveCall,
                hasRegisteredAccount = hasRegistered,
                isConnected = isConnected,
                networkKind = networkKind,
                allRegisteredUseTcpOrTls = allRegisteredUseTcpOrTls
            )
            val useExact = SipKeepAlivePolicy.shouldUseExactAlarm(
                hasActiveCall = hasActiveCall,
                hasRegisteredAccount = hasRegistered,
                isConnected = isConnected
            )
            SipKeepAliveScheduler.scheduleNextAlarm(appContext, interval, exact = useExact)

            val allHealthyAndFresh = isConnected && SipService.areEnabledAccountsHealthyAndFresh(
                enabledAccounts = enabledAccounts,
                networkKind = networkKind
            )
            if (!SipKeepAlivePolicy.shouldSkipKeepAliveWake(
                    isConnected = isConnected,
                    isServiceRunning = SipService.isForegroundRunning,
                    allEnabledHealthyAndFresh = allHealthyAndFresh
                )
            ) {
                SipService.pokeKeepAlive(appContext, fromAllowlistedTrigger = false)
            }
            Result.success()
        } catch (t: Throwable) {
            Log.w("SipKeepAliveWorker", "Watchdog tick error: ${t.message}")
            Result.retry()
        }
    }
}
