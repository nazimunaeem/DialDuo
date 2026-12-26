package com.ipdial.service.sms

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.telephony.SubscriptionManager
import com.ipdial.data.sms.SmsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Required respond-via-message service for Android ROLE_SMS (Default SMS App) eligibility.
 */
class HeadlessSmsSendService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == "android.intent.action.RESPOND_VIA_MESSAGE") {
            val number = intent.data?.schemeSpecificPart?.substringBefore('?')?.trim().orEmpty()
            val message = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
            if (number.isNotBlank() && message.isNotBlank()) {
                val appCtx = applicationContext
                scope.launch {
                    try {
                        SmsRepository.sendSms(
                            context = appCtx,
                            address = number,
                            body = message,
                            subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID
                        )
                    } catch (t: Throwable) {
                        android.util.Log.w("HeadlessSmsSendService", "Failed to send respond-via-message SMS: ${t.message}")
                    } finally {
                        stopSelf(startId)
                    }
                }
                return START_NOT_STICKY
            }
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        super.onDestroy()
    }
}
