package com.ipdial.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast

object AppShareHelper {
    const val RELEASES_URL = "https://github.com/nazimunaeem/IPDial/releases/latest"

    fun buildShareSubject(): String = "Try DialDuo for Android"

    fun buildShareMessage(versionName: String): String {
        val cleanVersion = versionName.trim().trimStart('v', 'V').ifBlank { "latest" }
        return "Check out DialDuo (v$cleanVersion) — dual SIP & SIM dialer for Android with call recording, stats & carrier balance:\n$RELEASES_URL"
    }

    fun shareApp(context: Context) {
        val versionName = UpdateChecker.getCurrentVersionName(context)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, buildShareSubject())
            putExtra(Intent.EXTRA_TEXT, buildShareMessage(versionName))
        }
        val chooser = Intent.createChooser(sendIntent, "Share DialDuo").apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        try {
            context.startActivity(chooser)
        } catch (_: Exception) {
            Toast.makeText(context, "No app available to share DialDuo", Toast.LENGTH_SHORT).show()
        }
    }
}
