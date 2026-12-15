package com.ipdial.service

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import com.ipdial.AppState
import com.ipdial.CallActivity
import com.ipdial.R
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState

/**
 * Coordinates standard Android calling-app behavior when an incoming or active call
 * arrives while in the dialer, in another app, or while the device is locked/screen-off.
 */
object IncomingCallPresentationHelper {

    private const val TAG = "IncomingCallPresent"

    const val ACTION_INCOMING_CALL = "com.ipdial.ACTION_INCOMING_CALL"
    const val ACTION_SHOW_CALL = "com.ipdial.ACTION_SHOW_CALL"

    fun isCallLaunchAction(action: String?): Boolean =
        action == ACTION_INCOMING_CALL || action == ACTION_SHOW_CALL

    fun shouldPresentIncomingOverLockScreen(
        isAppForeground: Boolean,
        isKeyguardLocked: Boolean,
        isScreenInteractive: Boolean
    ): Boolean = !isAppForeground || isKeyguardLocked || !isScreenInteractive

    fun shouldDirectlyStartIncomingActivity(
        isKeyguardLocked: Boolean,
        isScreenInteractive: Boolean
    ): Boolean = isKeyguardLocked || !isScreenInteractive

    fun isKeyguardLocked(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return try {
            km?.isKeyguardLocked == true
        } catch (_: Throwable) {
            false
        }
    }

    fun isScreenInteractive(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return try {
            pm?.isInteractive ?: true
        } catch (_: Throwable) {
            true
        }
    }

    fun isDeviceLockedOrScreenOff(context: Context): Boolean =
        shouldDirectlyStartIncomingActivity(isKeyguardLocked(context), isScreenInteractive(context))

    fun shouldPresentIncomingOverLockScreen(isAppForeground: Boolean, context: Context): Boolean =
        shouldPresentIncomingOverLockScreen(
            isAppForeground = isAppForeground,
            isKeyguardLocked = isKeyguardLocked(context),
            isScreenInteractive = isScreenInteractive(context)
        )

    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return true
        return try {
            nm.canUseFullScreenIntent()
        } catch (_: Throwable) {
            true
        }
    }

    fun createManageFullScreenIntentSettingsIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        return Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }
    }

    fun buildIncomingCallActivityIntent(
        context: Context,
        isIncomingRinging: Boolean,
        callId: Int,
        showDialpad: Boolean = false
    ): Intent {
        return Intent(context, CallActivity::class.java).apply {
            action = if (isIncomingRinging) ACTION_INCOMING_CALL else ACTION_SHOW_CALL
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION
            putExtra("callId", callId)
            if (showDialpad) {
                putExtra(CallPresentationPolicy.EXTRA_SHOW_DIALPAD, true)
            }
        }
    }

    fun buildActiveCallUiIntent(
        context: Context,
        isIncomingRinging: Boolean,
        callId: Int,
        showDialpad: Boolean = false,
        hostInMainActivity: Boolean = false
    ): Intent {
        if (!hostInMainActivity) {
            return buildIncomingCallActivityIntent(context, isIncomingRinging, callId, showDialpad)
        }
        return Intent(context, com.ipdial.MainActivity::class.java).apply {
            action = if (isIncomingRinging) ACTION_INCOMING_CALL else ACTION_SHOW_CALL
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("callId", callId)
            if (showDialpad) {
                putExtra(CallPresentationPolicy.EXTRA_SHOW_DIALPAD, true)
            }
        }
    }

    fun launchCallActivity(
        context: Context,
        callId: Int,
        isIncomingRinging: Boolean = false,
        showDialpad: Boolean = false
    ): Boolean {
        CallPresentationTracker.markLaunchRequested()
        val intent = buildIncomingCallActivityIntent(
            context = context,
            isIncomingRinging = isIncomingRinging,
            callId = callId,
            showDialpad = showDialpad
        )
        val foregroundActivity = AppState.currentActivityRef?.get()?.takeIf {
            !it.isFinishing && !it.isDestroyed
        }
        if (foregroundActivity != null) {
            val activityIntent = Intent(intent).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                try {
                    val animOpts = android.app.ActivityOptions.makeCustomAnimation(
                        foregroundActivity,
                        R.anim.call_fade_in,
                        R.anim.call_fade_out
                    ).toBundle()
                    foregroundActivity.startActivity(activityIntent, animOpts)
                    Log.d(TAG, "Started CallActivity from foreground Activity with fade (callId=$callId, incoming=$isIncomingRinging)")
                    return true
                } catch (e: Throwable) {
                    Log.w(TAG, "Foreground Activity launch of CallActivity failed, falling back: ${e.message}")
                }
            } else {
                try {
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        try {
                            if (!foregroundActivity.isFinishing && !foregroundActivity.isDestroyed) {
                                val animOpts = android.app.ActivityOptions.makeCustomAnimation(
                                    foregroundActivity,
                                    R.anim.call_fade_in,
                                    R.anim.call_fade_out
                                ).toBundle()
                                foregroundActivity.startActivity(activityIntent, animOpts)
                            } else {
                                context.startActivity(intent)
                            }
                        } catch (e: Throwable) {
                            Log.w(TAG, "Deferred main-thread launch of CallActivity failed: ${e.message}")
                            try {
                                context.startActivity(intent)
                            } catch (_: Throwable) {}
                        }
                    }
                    Log.d(TAG, "Dispatched CallActivity start onto main looper (callId=$callId, incoming=$isIncomingRinging)")
                    return true
                } catch (e: Throwable) {
                    Log.w(TAG, "Failed to post foreground CallActivity launch: ${e.message}")
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                val requestCode = ((callId and 0xFFFF) + (if (isIncomingRinging) 31000 else 41000))
                val pi = android.app.PendingIntent.getActivity(
                    context,
                    requestCode,
                    intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                )
                val opts = android.app.ActivityOptions.makeBasic().apply {
                    setPendingIntentBackgroundActivityStartMode(
                        android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                }.toBundle()
                pi.send(context, 0, null, null, null, null, opts)
                Log.d(TAG, "Started CallActivity via BAL-allowed PendingIntent (callId=$callId, incoming=$isIncomingRinging)")
                return true
            } catch (e: Throwable) {
                Log.w(TAG, "PendingIntent BAL launch of CallActivity failed, falling back: ${e.message}")
            }
        }

        return try {
            context.startActivity(intent)
            Log.d(TAG, "Started CallActivity directly (callId=$callId, incoming=$isIncomingRinging, dialpad=$showDialpad)")
            true
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to start CallActivity directly: ${e.message}")
            false
        }
    }

    fun launchActiveCallUi(
        context: Context,
        session: CallSession,
        showDialpad: Boolean = false
    ): Boolean {
        val isIncomingRinging = session.direction == CallDirection.INCOMING &&
            (session.state == CallState.INCOMING || session.state == CallState.EARLY)
        if (!CallPresentationTracker.isCallHostedInMainActivity(session)) {
            val started = launchCallActivity(
                context = context,
                callId = session.callId,
                isIncomingRinging = isIncomingRinging,
                showDialpad = showDialpad
            )
            if (started) {
                CallPresentationTracker.markUiLaunchedForCall(session)
            }
            return started
        }
        CallPresentationTracker.markLaunchRequested()
        val intent = buildActiveCallUiIntent(
            context = context,
            isIncomingRinging = isIncomingRinging,
            callId = session.callId,
            showDialpad = showDialpad,
            hostInMainActivity = true
        )
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = android.app.PendingIntent.getActivity(
                    context,
                    ((session.callId and 0xFFFF) + 51000),
                    intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                )
                val opts = android.app.ActivityOptions.makeBasic().apply {
                    setPendingIntentBackgroundActivityStartMode(
                        android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                }.toBundle()
                pi.send(context, 0, null, null, null, null, opts)
            } else {
                context.startActivity(intent)
            }
            true
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to bring MainActivity forward for active call, falling back to CallActivity: ${e.message}")
            launchCallActivity(context, session.callId, isIncomingRinging, showDialpad)
        }
    }

    fun launchCallActivityIfPolicyAllows(
        context: Context,
        session: CallSession,
        showDialpad: Boolean = false
    ): Boolean {
        val allowed = CallPresentationPolicy.shouldAutoLaunchCallActivity(
            session = session,
            alreadyLaunchedForCall = CallPresentationTracker.hasLaunchedUiForCall(session),
            isCallActivityForeground = AppState.isCallActivityForeground,
            isMainActivityForeground = AppState.isMainActivityForeground,
            isKeyguardLocked = isKeyguardLocked(context),
            isScreenInteractive = isScreenInteractive(context),
            startedFromAppUi = CallPresentationTracker.startedFromAppUi,
            hostedInMainActivity = CallPresentationTracker.isCallHostedInMainActivity(session)
        )
        if (!allowed) return false
        val isIncomingRinging = session.direction == CallDirection.INCOMING &&
            (session.state == CallState.INCOMING || session.state == CallState.EARLY)
        val started = launchCallActivity(
            context = context,
            callId = session.callId,
            isIncomingRinging = isIncomingRinging,
            showDialpad = showDialpad
        )
        if (started) {
            CallPresentationTracker.markUiLaunchedForCall(session)
        }
        return started
    }

    fun launchIncomingCallUiIfLocked(
        context: Context,
        callId: Int,
        isIncomingRinging: Boolean = true
    ): Boolean {
        if (!isDeviceLockedOrScreenOff(context)) return false
        return launchCallActivity(
            context = context,
            callId = callId,
            isIncomingRinging = isIncomingRinging
        )
    }
}
