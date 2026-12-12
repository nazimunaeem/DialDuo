package com.ipdial

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class IPDialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        android.util.Log.d("IPDialApp", "Application.onCreate")

        // Ensure notification channels exist early for push call & back-online alerts
        try {
            com.ipdial.service.createNotificationChannels(this)
        } catch (e: Throwable) {
            android.util.Log.w("IPDialApp", "Notification channel setup skipped", e)
        }

        // Start SIP foreground service when allowed (foreground launch or battery unrestricted),
        // deferring safely if Android wakes the process in restricted background.
        try {
            if (androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                com.ipdial.service.SipService.startIfAllowed(this)
            }
        } catch (e: Throwable) {
            android.util.Log.e("IPDialApp", "SipService early start failed", e)
        }

        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            // Register phone account for Telecom integration off the critical main-thread launch path
            try {
                com.ipdial.service.TelecomHelper.ensurePhoneAccountRegistered(this@IPDialApplication)
            } catch (e: Throwable) {
                android.util.Log.e("IPDialApp", "Failed to register phone account: ${e.message}", e)
            }

            // Emergency check for disabled launcher activity
            try {
                com.ipdial.util.AppIconHelper.forceEnableMainActivity(this@IPDialApplication)
            } catch (e: Throwable) {
                android.util.Log.e("IPDialApp", "Failed to force enable MainActivity: ${e.message}", e)
            }

            // Fetch/sync device FCM push token automatically without waiting for permissions or user action
            try {
                com.ipdial.service.SipPushTokenManager.syncTokenAsync(this@IPDialApplication)
            } catch (e: Throwable) {
                android.util.Log.w("IPDialApp", "FCM token startup sync skipped: ${e.message}")
            }

            // Sync icon alias and background schedules on startup
            try {
                val repo = com.ipdial.data.repository.AccountRepository(this@IPDialApplication)
                val currentAlias = repo.appIconAlias.first()
                if (currentAlias != "Default") {
                    com.ipdial.util.AppIconHelper.setAppIcon(this@IPDialApplication, currentAlias)
                }
                val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                    this@IPDialApplication,
                    android.Manifest.permission.RECORD_AUDIO
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                val enabledSip = repo.accounts.first().any { it.isEnabled }
                val shouldKeepAlive = com.ipdial.service.SipKeepAlivePolicy.shouldScheduleBackgroundKeepAlive(
                    hasEnabledAccounts = enabledSip,
                    isExplicitStop = com.ipdial.service.SipKeepAliveScheduler.isExplicitlyStopped(this@IPDialApplication),
                    hasRecordAudioPermission = hasMic
                )
                com.ipdial.service.SipKeepAliveScheduler.sync(this@IPDialApplication, enabled = shouldKeepAlive)

                val backupSettings = repo.backupSettings.first()
                com.ipdial.data.backup.BackupScheduler.syncSchedule(this@IPDialApplication, backupSettings)
                com.ipdial.data.scheduler.CallSchedulerManager.rescheduleAllPending(this@IPDialApplication)
                val gp = repo.gpLines.first()
                val robi = repo.robiLines.first()
                val cirkle = repo.cirkleLines.first()
                com.ipdial.data.session.SessionKeepAliveScheduler.syncSchedule(
                    this@IPDialApplication,
                    com.ipdial.data.session.SessionKeepAliveScheduler.hasEligibleLines(gp, robi, cirkle)
                )
            } catch (e: Throwable) {
                android.util.Log.w("IPDialApp", "Failed to sync startup state: ${e.message}")
            }
        }
    }
}
