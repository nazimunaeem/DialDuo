package com.ipdial.service

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import com.ipdial.R

object TelecomHelper {

    private const val ACCOUNT_ID = "IPDIAL_SIP_ACCOUNT"
    const val EXTRA_ACCOUNT_ID = "com.ipdial.EXTRA_ACCOUNT_ID"
    const val EXTRA_CALLER_NAME = "com.ipdial.EXTRA_CALLER_NAME"
    const val EXTRA_DIAL_URI = "com.ipdial.EXTRA_DIAL_URI"
    const val EXTRA_CALL_ID = "com.ipdial.EXTRA_CALL_ID"

    fun getPhoneAccountHandle(context: Context): PhoneAccountHandle {
        val componentName = ComponentName(context, SipConnectionService::class.java)
        return PhoneAccountHandle(componentName, ACCOUNT_ID)
    }

    fun ensurePhoneAccountRegistered(context: Context) {
        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return
        val handle = getPhoneAccountHandle(context)
        val existing = try {
            telecomManager.getPhoneAccount(handle)
        } catch (_: Throwable) {
            null
        }
        if (existing == null) {
            registerPhoneAccount(context)
        }
    }

    fun registerPhoneAccount(context: Context) {
        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return
        val handle = getPhoneAccountHandle(context)

        val extras = Bundle().apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                putBoolean(PhoneAccount.EXTRA_LOG_SELF_MANAGED_CALLS, false)
            }
            putBoolean("android.telecom.extra.SKIP_CALL_LOGGING", true)
        }
        @Suppress("DEPRECATION")
        val phoneAccountBuilder = PhoneAccount.builder(handle, context.getString(R.string.app_name))
            .setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED)
            .setShortDescription("SIP Calls via ${context.getString(R.string.app_name)}")
            .addSupportedUriScheme("ipdial")
            .setExtras(extras)

        try {
            telecomManager.registerPhoneAccount(phoneAccountBuilder.build())
        } catch (e: Throwable) {
            android.util.Log.e("TelecomHelper", "Failed to register phone account (may not have permission on this user profile)", e)
        }
    }

    fun reportIncomingCall(context: Context, number: String, name: String, callId: Int = -1) {
        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return
        try {
            ensurePhoneAccountRegistered(context)
            val handle = getPhoneAccountHandle(context)

            val cleanNumber = number
                .removePrefix("sip:")
                .removePrefix("sips:")
                .trim()
                .ifBlank { "Unknown" }
            val safeUri = runCatching { Uri.fromParts("ipdial", cleanNumber, null) }
                .getOrElse { Uri.fromParts("ipdial", "Unknown", null) }
            val safeName = name.trim().ifBlank { cleanNumber }
            val extras = Bundle().apply {
                putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, safeUri)
                putBoolean("android.telecom.extra.SKIP_CALL_LOGGING", true)
                val incomingExtras = Bundle().apply {
                    putString(EXTRA_CALLER_NAME, safeName)
                    putInt(EXTRA_CALL_ID, callId)
                    putBoolean("android.telecom.extra.SKIP_CALL_LOGGING", true)
                }
                putBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS, incomingExtras)
            }
            telecomManager.addNewIncomingCall(handle, extras)
        } catch (e: Throwable) {
            android.util.Log.e("TelecomHelper", "Error reporting incoming call", e)
        }
    }

    fun placeOutgoingCall(
        context: Context,
        number: String,
        accountId: String,
        callerName: String = ""
    ): Boolean {
        // Self-managed ConnectionService is often buggy on Android 8.0/8.1 (API 26/27)
        // on certain devices (like Vivo, Oppo). Bypassing to direct SipEngine for better reliability.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            android.util.Log.i("TelecomHelper", "Android version < Pie detected, bypassing TelecomManager for outgoing call")
            return false
        }

        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return false
        ensurePhoneAccountRegistered(context)
        val handle = getPhoneAccountHandle(context)

        val cleanNumber = number.removePrefix("sip:").removePrefix("sips:").trim()
        if (cleanNumber.isBlank()) return false

        return try {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                val uri = Uri.fromParts("ipdial", cleanNumber, null)
                val extras = Bundle().apply {
                    putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                    putBoolean("android.telecom.extra.SKIP_CALL_LOGGING", true)
                    putString(EXTRA_ACCOUNT_ID, accountId)
                    putString(EXTRA_CALLER_NAME, callerName)
                    putString(EXTRA_DIAL_URI, number)
                    val subExtras = Bundle().apply {
                        putString(EXTRA_ACCOUNT_ID, accountId)
                        putString(EXTRA_CALLER_NAME, callerName)
                        putString(EXTRA_DIAL_URI, number)
                        putBoolean("android.telecom.extra.SKIP_CALL_LOGGING", true)
                    }
                    putBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS, subExtras)
                }
                SipConnectionService.markOutgoingTelecomRequested()
                telecomManager.placeCall(uri, extras)
                true
            } else {
                android.util.Log.e("TelecomHelper", "CALL_PHONE permission not granted")
                false
            }
        } catch (e: Throwable) {
            SipConnectionService.clearOutgoingTelecomPending()
            android.util.Log.e("TelecomHelper", "Error placing call via Telecom", e)
            false
        }
    }
}
