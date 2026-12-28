package com.ipdial.service.sms

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
import androidx.core.content.ContextCompat

/**
 * Helpers for checking and requesting Android's Default SMS App role (ROLE_SMS).
 * Never invoked on startup; only triggered from Settings when the user enables
 * the Messages tab (which is OFF by default) or explicitly taps "Set Default SMS".
 */
object DefaultSmsHelper {

    val SMS_RUNTIME_PERMISSIONS: Array<String> = arrayOf(
        Manifest.permission.READ_SMS,
        Manifest.permission.SEND_SMS,
        Manifest.permission.RECEIVE_SMS
    )

    fun isDefaultSmsApp(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java)
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_SMS)) {
                roleManager.isRoleHeld(RoleManager.ROLE_SMS)
            } else {
                runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull() == context.packageName
            }
        } else {
            runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull() == context.packageName
        }
    }

    fun hasReadSmsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun hasSendSmsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun missingRuntimePermissions(context: Context): List<String> =
        SMS_RUNTIME_PERMISSIONS.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }

    fun createRequestDefaultSmsIntent(
        context: Context,
        allowSettingsFallback: Boolean = true
    ): Intent? {
        if (isDefaultSmsApp(context)) return null
        val pm = context.packageManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java)
            if (roleManager != null &&
                roleManager.isRoleAvailable(RoleManager.ROLE_SMS) &&
                !roleManager.isRoleHeld(RoleManager.ROLE_SMS)
            ) {
                val roleIntent = roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS)
                if (roleIntent.resolveActivity(pm) != null) {
                    return roleIntent
                }
            }
        }

        val changeSmsIntent = Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).apply {
            putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
        }
        if (changeSmsIntent.resolveActivity(pm) != null) {
            return changeSmsIntent
        }

        if (!allowSettingsFallback) return null

        val defaultAppsIntent = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
        return if (defaultAppsIntent.resolveActivity(pm) != null) {
            defaultAppsIntent
        } else {
            null
        }
    }

    fun shouldPromptDefaultSmsOnToggle(
        newEnabled: Boolean,
        alreadyDefaultSms: Boolean
    ): Boolean = newEnabled && !alreadyDefaultSms
}
