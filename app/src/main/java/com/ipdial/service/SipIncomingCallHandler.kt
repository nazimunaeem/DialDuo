package com.ipdial.service

import android.content.Context
import android.util.Log
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallSession
import com.ipdial.data.model.CallState
import com.ipdial.data.repository.AccountRepository
import com.ipdial.data.repository.ContactsRepository
import com.ipdial.data.truename.TrueNameRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

class SipIncomingCallHandler(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repo: AccountRepository,
    private val contactsRepo: ContactsRepository,
    private val wakeLockManager: SipWakeLockManager? = null
) {
    private val TAG = "SipService"

    fun handle(session: CallSession) {
        try {
            Log.d(TAG, "onIncomingCall lambda triggered for callId=${session.callId}")
            val isActive = SipEngine.callSession.value != null && SipEngine.hasActiveCall(session.callId)
            if (!isActive) {
                Log.d(TAG, "onIncomingCall: ignoring ghost delivery for callId=${session.callId} (session=${SipEngine.callSession.value?.state}, hasActive=${SipEngine.hasActiveCall(session.callId)})")
                return
            }
            // Wake up CPU and screen immediately so the incoming call appears over the lock screen
            wakeLockManager?.acquireWakeLockForIncoming()
            val hostInMain = SipForegroundPolicy.shouldHostCallInMainActivity(
                direction = session.direction,
                isMainActivityForeground = com.ipdial.AppState.isMainActivityForeground,
                isMainActivityActive = com.ipdial.AppState.isMainActivityActive,
                isDeviceLockedOrScreenOff = IncomingCallPresentationHelper.isDeviceLockedOrScreenOff(context)
            )
            CallPresentationTracker.onCallStarted(session, hostInMain)
            com.ipdial.util.SipLogger.log("SipService", "Incoming call received: ${session.remoteUri}")
        } catch (t: Throwable) {
            Log.e(TAG, "Unhandled error initializing incoming call ${session.callId}: ${t.message}", t)
            return
        }
        scope.launch {
                try {
                    val accountsNow = runCatching { repo.accounts.first() }.getOrNull()
                    if (accountsNow != null && accountsNow.isNotEmpty()) {
                        val callAccount = accountsNow.firstOrNull { it.id == session.accountId }
                        if (callAccount == null || !callAccount.isEnabled) {
                            Log.d(TAG, "Rejecting incoming call for disabled account ${session.accountId}")
                            SipEngine.hangupCall(session.callId)
                            return@launch
                        }
                    }

                    val isDnd = runCatching { repo.dndEnabled.first() }.getOrDefault(false)
                    Log.d(TAG, "DND=$isDnd for callId=${session.callId}")
                    if (isDnd && SipEngine.callSession.value?.callId == session.callId) {
                        SipEngine.setDndActive(true)
                    }

                    val presentOverLock = runCatching {
                        IncomingCallPresentationHelper.shouldPresentIncomingOverLockScreen(
                            com.ipdial.AppState.isForeground,
                            context
                        )
                    }.getOrDefault(false)
                    if (presentOverLock) {
                        // Post the actionable call notification (with fullScreenIntent) as soon as
                        // DND is known, and directly launch CallActivity if locked/screen-off.
                        try {
                            showIncomingCallNotificationStatic(context, session.remoteDisplayName, session.callId)
                        } catch (t: Throwable) {
                            Log.w(TAG, "Early incoming call notification failed: ${t.message}")
                        }
                    }
                    try {
                        IncomingCallPresentationHelper.launchCallActivityIfPolicyAllows(context, session)
                    } catch (t: Throwable) {
                        Log.w(TAG, "Failed to launch incoming CallActivity: ${t.message}")
                    }

                    val displayName = session.remoteDisplayName
                    val cleanNum = com.ipdial.ui.screens.cleanUri(session.remoteUri)

                    Log.d(TAG, "Processing incoming call from $cleanNum")

                    val cleanedSessionDigits = cleanNum.filter { it.isDigit() }

                    var matchedContact: com.ipdial.data.model.Contact? = null
                    if (cleanedSessionDigits.length >= 3) {
                        matchedContact = runCatching { contactsRepo.findContactByNumber(cleanNum) }.getOrNull()
                            ?: runCatching { contactsRepo.lookupDeviceContactByNumber(cleanNum) }.getOrNull()
                    }

                    val cachedTrueName = if (matchedContact == null && cleanedSessionDigits.length >= 3) {
                        runCatching { TrueNameRepository.getInstance(context).findCachedSync(cleanNum)?.callerName }.getOrNull()
                            ?.takeIf { it.isNotBlank() && !CallerNameResolver.isPhoneLikeLabel(it, cleanNum) }
                    } else {
                        null
                    }

                    val finalDisplayName = matchedContact?.name ?: cachedTrueName ?: cleanNum.ifBlank { displayName }
                    Log.d(TAG, "Final display name: $finalDisplayName (contact=${matchedContact != null}, cachedTrueName=${cachedTrueName != null})")

                    SipEngine.updateCallSessionName(finalDisplayName, session.callId)

                    if (!SipEngine.hasActiveCall(session.callId)) {
                        Log.d(TAG, "onIncomingCall: call ${session.callId} ended during contact lookup, skipping Telecom")
                        return@launch
                    }

                    val shouldRefreshNotif = runCatching {
                        IncomingCallPresentationHelper.shouldPresentIncomingOverLockScreen(
                            com.ipdial.AppState.isForeground,
                            context
                        )
                    }.getOrDefault(false)
                    if (shouldRefreshNotif) {
                        // Refresh the already visible notification with the resolved
                        // contact or cached TrueName. setOnlyAlertOnce prevents another ring/vibrate.
                        try {
                            showIncomingCallNotificationStatic(context, finalDisplayName, session.callId)
                        } catch (t: Throwable) {
                            Log.w(TAG, "Refresh incoming call notification failed: ${t.message}")
                        }
                    }

                    if (matchedContact == null && cachedTrueName == null && cleanedSessionDigits.length >= 3) {
                        scope.launch {
                            val fetchedName = runCatching {
                                TrueNameRepository.getInstance(context).lookupIfUnknownForCall(cleanNum)?.callerName
                            }.getOrNull()
                                ?.takeIf { it.isNotBlank() && !CallerNameResolver.isPhoneLikeLabel(it, cleanNum) }
                            if (!fetchedName.isNullOrBlank() && SipEngine.hasActiveCall(session.callId)) {
                                SipEngine.updateCallSessionName(fetchedName, session.callId)
                                val current = SipEngine.callSession.value
                                val isRinging = current?.direction == CallDirection.INCOMING &&
                                    (current.state == CallState.INCOMING || current.state == CallState.EARLY)
                                val allowRingingRefresh = !isRinging || runCatching {
                                    IncomingCallPresentationHelper.shouldPresentIncomingOverLockScreen(
                                        com.ipdial.AppState.isForeground,
                                        context
                                    )
                                }.getOrDefault(false)
                                if (allowRingingRefresh) {
                                    try {
                                        showCallNotificationStatic(context, fetchedName, session.callId)
                                    } catch (t: Throwable) {
                                        Log.w(TAG, "TrueName refresh notification failed: ${t.message}")
                                    }
                                }
                            }
                        }
                    }

                    withContext(Dispatchers.Main) {
                        if (!SipEngine.hasActiveCall(session.callId)) {
                            Log.d(TAG, "onIncomingCall: call ${session.callId} ended before Telecom reporting, skipping")
                            return@withContext
                        }
                        Log.d(TAG, "Reporting incoming call to Telecom")
                        try {
                            TelecomHelper.reportIncomingCall(context, session.remoteUri, finalDisplayName, session.callId)
                        } catch (t: Throwable) {
                            Log.w(TAG, "Telecom reportIncomingCall failed: ${t.message}")
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.e(TAG, "Unhandled error handling incoming call ${session.callId}: ${t.message}", t)
                }
            }
    }

    fun handleCallWaiting(session: CallSession, onResolved: () -> Unit = {}) {
        Log.d(TAG, "onCallWaitingReceived for callId=${session.callId}")
        scope.launch {
            try {
                val accountsNow = runCatching { repo.accounts.first() }.getOrNull()
                if (accountsNow != null && accountsNow.isNotEmpty()) {
                    val callAccount = accountsNow.firstOrNull { it.id == session.accountId }
                    if (callAccount == null || !callAccount.isEnabled) {
                        SipEngine.hangupCall(session.callId)
                        return@launch
                    }
                }
                val displayName = session.remoteDisplayName
                val cleanNum = com.ipdial.ui.screens.cleanUri(session.remoteUri)
                val cleanedDigits = cleanNum.filter { it.isDigit() }
                var matchedContact: com.ipdial.data.model.Contact? = null
                if (cleanedDigits.length >= 3) {
                    matchedContact = runCatching { contactsRepo.findContactByNumber(cleanNum) }.getOrNull()
                        ?: runCatching { contactsRepo.lookupDeviceContactByNumber(cleanNum) }.getOrNull()
                }
                val cachedTrueName = if (matchedContact == null && cleanedDigits.length >= 3) {
                    runCatching { TrueNameRepository.getInstance(context).findCachedSync(cleanNum)?.callerName }.getOrNull()
                        ?.takeIf { it.isNotBlank() && !CallerNameResolver.isPhoneLikeLabel(it, cleanNum) }
                } else {
                    null
                }
                val finalDisplayName = matchedContact?.name ?: cachedTrueName ?: cleanNum.ifBlank { displayName }
                SipEngine.updateCallSessionName(finalDisplayName, session.callId)
                try {
                    onResolved()
                } catch (t: Throwable) {
                    Log.w(TAG, "Call waiting onResolved callback failed: ${t.message}")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.e(TAG, "Unhandled error handling call waiting ${session.callId}: ${t.message}", t)
            }
        }
    }
}
