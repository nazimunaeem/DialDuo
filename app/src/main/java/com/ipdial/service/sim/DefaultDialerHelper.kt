package com.ipdial.service.sim

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.telecom.TelecomManager

object DefaultDialerHelper {

    fun isDefaultDialer(context: Context): Boolean {
        val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        val isTelecomDefault = tm?.defaultDialerPackage == context.packageName
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java)
            roleManager?.isRoleHeld(RoleManager.ROLE_DIALER) == true || isTelecomDefault
        } else {
            isTelecomDefault
        }
    }

    fun createRequestDefaultDialerIntent(context: Context): Intent? {
        if (isDefaultDialer(context)) return null
        val pm = context.packageManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java)
            if (roleManager != null &&
                roleManager.isRoleAvailable(RoleManager.ROLE_DIALER) &&
                !roleManager.isRoleHeld(RoleManager.ROLE_DIALER)
            ) {
                val roleIntent = roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER)
                if (roleIntent.resolveActivity(pm) != null) {
                    return roleIntent
                }
            }
        }

        val changeDialerIntent = Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).apply {
            putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, context.packageName)
        }
        if (changeDialerIntent.resolveActivity(pm) != null) {
            return changeDialerIntent
        }

        val defaultAppsIntent = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
        return if (defaultAppsIntent.resolveActivity(pm) != null) {
            defaultAppsIntent
        } else {
            null
        }
    }
}
