package com.ipdial.service

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.ipdial.data.repository.AccountRepository
import com.ipdial.data.scheduler.CallSchedulerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in listOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                "android.intent.action.QUICKBOOT_POWERON"
            )
        ) {
            val appContext = context.applicationContext
            SipService.startFromBackgroundTrigger(appContext)

            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    CallSchedulerManager.rescheduleAllPending(appContext)
                    com.ipdial.data.sms.ScheduledSmsManager.rescheduleAllPending(appContext)
                    val hasMic = ContextCompat.checkSelfPermission(
                        appContext,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    val enabledAccounts = AccountRepository(appContext).accounts.first().filter { it.isEnabled }
                    val shouldSchedule = SipKeepAlivePolicy.shouldScheduleBackgroundKeepAlive(
                        hasEnabledAccounts = enabledAccounts.isNotEmpty(),
                        isExplicitStop = SipKeepAliveScheduler.isExplicitlyStopped(appContext),
                        hasRecordAudioPermission = hasMic
                    )
                    SipKeepAliveScheduler.sync(appContext, enabled = shouldSchedule)
                } catch (e: Exception) {
                    Log.e("BootReceiver", "Failed to reschedule after boot/update", e)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}
