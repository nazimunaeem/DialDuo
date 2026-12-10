package com.ipdial.service.sim

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.telecom.TelecomManager

object DefaultDialerHelper {

    private val trustedStoreInstallers = setOf(
        "com.android.vending",
        "com.amazon.venezia",
        "com.sec.android.app.samsungapps"
    )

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

    fun getInstallerPackageName(context: Context): String? {
        return try {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(context.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(context.packageName)
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Android 13+ blocks sensitive roles such as ROLE_DIALER for sideloaded APKs
     * ("Restricted setting — For your security, this setting is currently unavailable")
     * until the user opens App Info -> ⋮ -> "Allow restricted settings".
     */
    fun isRestrictedSettingsLikely(context: Context): Boolean =
        isRestrictedSettingsLikelyForInstaller(
            sdkInt = Build.VERSION.SDK_INT,
            isDefaultDialer = isDefaultDialer(context),
            installerPackageName = getInstallerPackageName(context)
        )

    fun isRestrictedSettingsLikelyForInstaller(
        sdkInt: Int,
        isDefaultDialer: Boolean,
        installerPackageName: String?
    ): Boolean {
        if (isDefaultDialer || sdkInt < Build.VERSION_CODES.TIRAMISU) return false
        val normalized = installerPackageName?.trim()?.lowercase()
        return normalized.isNullOrBlank() || normalized !in trustedStoreInstallers
    }

    fun createAppDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }

    fun createDefaultAppsSettingsIntent(context: Context): Intent? {
        val intent = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
        return if (intent.resolveActivity(context.packageManager) != null) intent else null
    }

    enum class StartupOnboardingStep {
        ASK_DEFAULT_DIALER,
        ASK_REQUIRED_PERMISSIONS,
        SYNC_ONLY
    }

    fun resolveStartupOnboardingStep(
        alreadyRanThisLaunch: Boolean,
        isCallOrAlertLaunch: Boolean,
        isDefaultDialer: Boolean,
        hasStartupPromptIntent: Boolean
    ): StartupOnboardingStep {
        if (alreadyRanThisLaunch || isCallOrAlertLaunch) return StartupOnboardingStep.SYNC_ONLY
        return if (!isDefaultDialer && hasStartupPromptIntent) {
            StartupOnboardingStep.ASK_DEFAULT_DIALER
        } else {
            StartupOnboardingStep.ASK_REQUIRED_PERMISSIONS
        }
    }

    fun createRequestDefaultDialerIntent(
        context: Context,
        allowSettingsFallback: Boolean = true
    ): Intent? {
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

        if (!allowSettingsFallback) return null

        val defaultAppsIntent = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
        return if (defaultAppsIntent.resolveActivity(pm) != null) {
            defaultAppsIntent
        } else {
            null
        }
    }
}

