package com.ipdial.service.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Required BroadcastReceiver stub for Android ROLE_SMS (Default SMS App) eligibility.
 */
class MmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Minimal compliant handler required by RoleManager for ROLE_SMS.
    }
}
