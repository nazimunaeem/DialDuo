package com.ipdial.service

import android.telecom.*
import android.util.Log
import kotlinx.coroutines.*

class SipConnectionService : ConnectionService() {

    private val serviceExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Uncaught SipConnectionService coroutine error: ${throwable.message}", throwable)
    }
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob() + serviceExceptionHandler)

    internal enum class IncomingConnectionDecision {
        ATTACH_NEW,
        CANCEL_DUPLICATE,
        CANCEL_INACTIVE
    }

    companion object {
        private const val TAG = "SipConnectionService"
        private const val OUTGOING_HANDOFF_WINDOW_MS = 3_500L
        private val activeConnections = java.util.concurrent.ConcurrentHashMap<Int, SipConnection>()
        @Volatile
        private var outgoingHandoffActiveUntilMs: Long = 0L

        fun markOutgoingTelecomRequested(nowMs: Long = System.currentTimeMillis()) {
            outgoingHandoffActiveUntilMs = nowMs + OUTGOING_HANDOFF_WINDOW_MS
        }

        fun clearOutgoingTelecomPending() {
            outgoingHandoffActiveUntilMs = 0L
        }

        fun isOutgoingTelecomInFlight(nowMs: Long = System.currentTimeMillis()): Boolean =
            nowMs < outgoingHandoffActiveUntilMs

        fun getConnection(callId: Int): SipConnection? = activeConnections[callId]
        
        fun registerConnection(callId: Int, connection: SipConnection) {
            activeConnections[callId] = connection
        }
        
        fun removeConnection(callId: Int) {
            activeConnections.remove(callId)
        }

        private fun runOnMain(block: () -> Unit) {
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                block()
            } else {
                android.os.Handler(android.os.Looper.getMainLooper()).post(block)
            }
        }

        internal fun evaluateIncomingConnectionRequest(
            callId: Int,
            hasActiveCall: Boolean,
            hasExistingConnection: Boolean
        ): IncomingConnectionDecision = when {
            callId < 0 || !hasActiveCall -> IncomingConnectionDecision.CANCEL_INACTIVE
            hasExistingConnection -> IncomingConnectionDecision.CANCEL_DUPLICATE
            else -> IncomingConnectionDecision.ATTACH_NEW
        }

        internal fun shouldAttachOutgoingSession(
            session: com.ipdial.data.model.CallSession?,
            hasActiveCall: Boolean
        ): Boolean =
            session != null &&
                session.callId >= 0 &&
                session.state != com.ipdial.data.model.CallState.DISCONNECTED &&
                hasActiveCall

        fun updateCallState(
            callId: Int,
            newState: com.ipdial.data.model.CallState,
            direction: com.ipdial.data.model.CallDirection?
        ) {
            if (callId < 0) return
            val conn = activeConnections[callId] ?: return
            if (conn.isDestroyed) return
            runOnMain {
                if (conn.isDestroyed || !SipEngine.hasActiveCall(callId)) return@runOnMain
                try {
                    when (newState) {
                        com.ipdial.data.model.CallState.CONFIRMED -> conn.setActive()
                        com.ipdial.data.model.CallState.EARLY -> if (direction == com.ipdial.data.model.CallDirection.OUTGOING) {
                            conn.setRinging()
                        }
                        com.ipdial.data.model.CallState.CONNECTING -> conn.setDialing()
                        else -> {}
                    }
                    Log.d(TAG, "updateCallState: callId=$callId telecom connection updated to $newState")
                } catch (e: Throwable) {
                    Log.w(TAG, "updateCallState($callId, $newState) failed: ${e.message}")
                }
            }
        }

        fun syncHoldState(callId: Int, onHold: Boolean) {
            val conn = activeConnections[callId] ?: return
            if (conn.isDestroyed) return
            runOnMain {
                if (conn.isDestroyed) return@runOnMain
                try {
                    if (onHold && conn.state != Connection.STATE_HOLDING) {
                        conn.setOnHold()
                    } else if (!onHold && conn.state == Connection.STATE_HOLDING) {
                        conn.setActive()
                    }
                } catch (e: Throwable) {
                    Log.w(TAG, "syncHoldState($callId, $onHold) failed: ${e.message}")
                }
            }
        }

        fun setAudioRoute(callId: Int, route: Int) {
            if (callId < 0) return
            val conn = activeConnections[callId]?.takeUnless { it.isDestroyed } ?: return
            runOnMain {
                if (conn.isDestroyed) return@runOnMain
                try {
                    @Suppress("DEPRECATION")
                    conn.setAudioRoute(route)
                } catch (e: Throwable) {
                    Log.w(TAG, "setAudioRoute($callId, $route) failed: ${e.message}")
                }
            }
        }

        /**
         * Idempotent teardown: setDisconnected + destroy + remove, but only once per callId.
         * Safe against Telecom framework re-delivering the connection lifecycle after
         * destroy() on a self-managed Connection.
         *
         * Thread-safe: CAS on [SipConnection.isDestroyed] prevents races between
         * onCallState (PJSIP thread) calling this and the ViewModel watchdog (coroutine
         * thread) also calling this.
         */
        fun disconnectCall(callId: Int, causeCode: Int = DisconnectCause.REMOTE) {
            val conn = activeConnections[callId] ?: return
            Log.d(TAG, "disconnectCall: callId=$callId cause=$causeCode activeConnections=${activeConnections.keys}")
            // Atomic CAS on the destroyed flag to ensure only one thread wins the
            // race to tear down this connection.
            synchronized(conn) {
                if (conn.isDestroyed) {
                    Log.d(TAG, "disconnectCall: connection for callId=$callId already marked destroyed")
                    return
                }
                conn.isDestroyed = true
            }
            activeConnections.remove(callId)
            // Connection.setDisconnected() and destroy() must run on the Main thread.
            runOnMain {
                try {
                    conn.setDisconnected(DisconnectCause(causeCode))
                } catch (e: Throwable) {
                    Log.e(TAG, "disconnectCall: setDisconnected failed for callId=$callId: ${e.message}")
                }
                try {
                    conn.destroy()
                    Log.d(TAG, "disconnectCall: tore down callId=$callId (cause=$causeCode)")
                } catch (e: Throwable) {
                    Log.e(TAG, "disconnectCall: destroy failed for callId=$callId: ${e.message}")
                }
                conn.cancelScope()
            }
        }

        fun destroyAll() {
            Log.d(TAG, "destroyAll: tearing down ${activeConnections.size} active connection(s)")
            val snapshot = activeConnections.toMap()
            activeConnections.clear()
            for ((callId, conn) in snapshot) {
                val shouldTeardown = synchronized(conn) {
                    if (conn.isDestroyed) false
                    else {
                        conn.isDestroyed = true
                        true
                    }
                }
                if (shouldTeardown) {
                    runOnMain {
                        try {
                            conn.setDisconnected(DisconnectCause(DisconnectCause.REMOTE))
                        } catch (e: Throwable) {
                            Log.e(TAG, "destroyAll: setDisconnected failed for callId=$callId: ${e.message}")
                        }
                        try {
                            conn.destroy()
                        } catch (e: Throwable) {
                            Log.e(TAG, "destroyAll: destroy failed for callId=$callId: ${e.message}")
                        }
                        conn.cancelScope()
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        try {
            super.onDestroy()
        } catch (t: Throwable) {
            Log.w(TAG, "super.onDestroy failed: ${t.message}")
        }
        try {
            serviceScope.cancel()
        } catch (_: Throwable) {}
    }

    override fun onCreateOutgoingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ): Connection {
        return try {
            Log.d(TAG, "onCreateOutgoingConnection")
            com.ipdial.util.SipLogger.log(TAG, "onCreateOutgoingConnection called by Telecom framework")
            val address = try { request?.address } catch (_: Throwable) { null }
            val extras = try { request?.extras } catch (_: Throwable) { null }
            val outgoingBundle = try {
                extras?.getBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed reading EXTRA_OUTGOING_CALL_EXTRAS: ${t.message}")
                null
            }
            val accountId = runCatching {
                extras?.getString(TelecomHelper.EXTRA_ACCOUNT_ID)
                    ?: outgoingBundle?.getString(TelecomHelper.EXTRA_ACCOUNT_ID)
            }.getOrNull()
            val callerName = runCatching {
                extras?.getString(TelecomHelper.EXTRA_CALLER_NAME)
                    ?: outgoingBundle?.getString(TelecomHelper.EXTRA_CALLER_NAME)
            }.getOrNull().orEmpty()
            val number = runCatching {
                extras?.getString(TelecomHelper.EXTRA_DIAL_URI)
                    ?: outgoingBundle?.getString(TelecomHelper.EXTRA_DIAL_URI)
            }.getOrNull() ?: address?.schemeSpecificPart
            Log.d(TAG, "Attempting outgoing call: accountId=$accountId, number=$number")
            com.ipdial.util.SipLogger.log(TAG, "Attempting outgoing call via ConnectionService: accountId=$accountId, number=$number")

            if (accountId.isNullOrBlank() || number.isNullOrBlank()) {
                clearOutgoingTelecomPending()
                Log.e(TAG, "Cannot start call: accountId or number is null/blank")
                com.ipdial.util.SipLogger.log(TAG, "Cannot start call: accountId or number is null/blank (accountId=$accountId, number=$number)")
                return Connection.createFailedConnection(DisconnectCause(DisconnectCause.ERROR))
            }

            val connection = SipConnection(applicationContext)
            try {
                address?.let { connection.setAddress(it, TelecomManager.PRESENTATION_ALLOWED) }
                connection.connectionCapabilities = Connection.CAPABILITY_MUTE or Connection.CAPABILITY_SUPPORT_HOLD
                connection.connectionProperties = Connection.PROPERTY_SELF_MANAGED
                if (callerName.isNotBlank()) {
                    connection.setCallerDisplayName(callerName, TelecomManager.PRESENTATION_ALLOWED)
                }
                connection.setInitializing()
            } catch (t: Throwable) {
                Log.w(TAG, "onCreateOutgoingConnection: initial connection setup warning: ${t.message}")
            }

            // GUARD: If an active call session already exists (placed via direct
            // SipEngine.makeCall when the Telecom fallback fired), do NOT place a
            // duplicate INVITE. Register this Telecom connection to the existing session
            // so the system keeps the VoIP connection alive across background/screen-off.
            val existingSession = SipEngine.callSession.value
            if (existingSession != null && existingSession.state != com.ipdial.data.model.CallState.DISCONNECTED) {
                clearOutgoingTelecomPending()
                Log.d(TAG, "onCreateOutgoingConnection: reusing existing session (callId=${existingSession.callId}, state=${existingSession.state})")
                com.ipdial.util.SipLogger.log(TAG, "onCreateOutgoingConnection: reusing existing connection for active call callId=${existingSession.callId}")
                if (existingSession.callId >= 0) {
                    connection.callId = existingSession.callId
                    registerConnection(existingSession.callId, connection)
                    try {
                        when (existingSession.state) {
                            com.ipdial.data.model.CallState.CONFIRMED -> connection.setActive()
                            com.ipdial.data.model.CallState.CONNECTING,
                            com.ipdial.data.model.CallState.CALLING -> connection.setDialing()
                            com.ipdial.data.model.CallState.EARLY -> connection.setRinging()
                            else -> {}
                        }
                    } catch (e: Throwable) {
                        Log.w(TAG, "onCreateOutgoingConnection: state sync failed: ${e.message}")
                    }
                } else {
                    // callId still -1 (INVITE in flight from direct fallback): wait briefly for
                    // the real callId rather than discarding the Telecom Connection.
                    attachToInFlightOutgoingSession(connection)
                }
                return connection
            }

            markOutgoingTelecomRequested()
            serviceScope.launch {
                val success = try {
                    SipEngine.makeCall(accountId, number, callerName)
                } catch (e: Throwable) {
                    Log.e(TAG, "SipEngine.makeCall threw in ConnectionService: ${e.message}", e)
                    false
                } finally {
                    clearOutgoingTelecomPending()
                }
                withContext(Dispatchers.Main) {
                    if (connection.isDestroyed) return@withContext
                    if (success) {
                        val activeSession = SipEngine.callSession.value
                        if (activeSession != null && shouldAttachOutgoingSession(activeSession, SipEngine.hasActiveCall(activeSession.callId))) {
                            connection.callId = activeSession.callId
                            registerConnection(activeSession.callId, connection)
                            try {
                                when (activeSession.state) {
                                    com.ipdial.data.model.CallState.CONFIRMED -> connection.setActive()
                                    com.ipdial.data.model.CallState.EARLY -> connection.setRinging()
                                    else -> connection.setDialing()
                                }
                            } catch (e: Throwable) {
                                Log.w(TAG, "onCreateOutgoingConnection: setDialing/state failed: ${e.message}")
                            }
                            com.ipdial.util.SipLogger.log(TAG, "Connection registered successfully with callId=${activeSession.callId}")
                        } else {
                            Log.e(TAG, "SipEngine.makeCall succeeded but callSession unavailable (callId=${activeSession?.callId})")
                            com.ipdial.util.SipLogger.log(TAG, "SipEngine.makeCall succeeded but callSession unavailable (callId=${activeSession?.callId})")
                            safelyDestroyConnection(connection, DisconnectCause.ERROR)
                        }
                    } else {
                        val activeNow = SipEngine.callSession.value
                        if (activeNow != null && shouldAttachOutgoingSession(activeNow, SipEngine.hasActiveCall(activeNow.callId))) {
                            Log.d(TAG, "makeCall blocked by active session, linking connection to existing callId=${activeNow.callId}")
                            com.ipdial.util.SipLogger.log(TAG, "makeCall blocked by active session, linking connection to existing callId=${activeNow.callId}")
                            connection.callId = activeNow.callId
                            registerConnection(activeNow.callId, connection)
                            try {
                                when (activeNow.state) {
                                    com.ipdial.data.model.CallState.CONFIRMED -> connection.setActive()
                                    com.ipdial.data.model.CallState.EARLY -> connection.setRinging()
                                    else -> connection.setDialing()
                                }
                            } catch (e: Throwable) {
                                Log.w(TAG, "onCreateOutgoingConnection: link state sync failed: ${e.message}")
                            }
                        } else if (activeNow != null && activeNow.callId < 0 &&
                            activeNow.state != com.ipdial.data.model.CallState.DISCONNECTED &&
                            activeNow.state != com.ipdial.data.model.CallState.IDLE
                        ) {
                            Log.d(TAG, "makeCall blocked by in-flight outgoing session (callId=${activeNow.callId}), waiting to attach Telecom connection")
                            attachToInFlightOutgoingSession(connection)
                        } else {
                            Log.e(TAG, "SipEngine.makeCall failed")
                            com.ipdial.util.SipLogger.log(TAG, "SipEngine.makeCall failed")
                            try {
                                android.widget.Toast.makeText(
                                    applicationContext,
                                    "Unable to place call — account not ready",
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            } catch (_: Throwable) {}
                            safelyDestroyConnection(connection, DisconnectCause.ERROR)
                        }
                    }
                }
            }

            connection
        } catch (t: Throwable) {
            clearOutgoingTelecomPending()
            Log.e(TAG, "onCreateOutgoingConnection failed: ${t.message}", t)
            com.ipdial.util.SipLogger.log(TAG, "onCreateOutgoingConnection failed: ${t.message}")
            Connection.createFailedConnection(DisconnectCause(DisconnectCause.ERROR))
        }
    }

    private fun attachToInFlightOutgoingSession(connection: SipConnection) {
        serviceScope.launch {
            var attached = false
            repeat(60) {
                val cur = SipEngine.callSession.value
                if (cur == null ||
                    cur.state == com.ipdial.data.model.CallState.DISCONNECTED ||
                    cur.state == com.ipdial.data.model.CallState.IDLE
                ) {
                    return@repeat
                }
                if (cur.callId >= 0) {
                    withContext(Dispatchers.Main) {
                        if (!connection.isDestroyed) {
                            connection.callId = cur.callId
                            registerConnection(cur.callId, connection)
                            try {
                                when (cur.state) {
                                    com.ipdial.data.model.CallState.CONFIRMED -> connection.setActive()
                                    com.ipdial.data.model.CallState.EARLY -> connection.setRinging()
                                    else -> connection.setDialing()
                                }
                            } catch (e: Throwable) {
                                Log.w(TAG, "attachToInFlightOutgoingSession: async state sync failed: ${e.message}")
                            }
                        }
                    }
                    attached = true
                    return@launch
                }
                delay(50)
            }
            if (!attached) {
                withContext(Dispatchers.Main) {
                    safelyDestroyConnection(connection, DisconnectCause.CANCELED)
                }
            }
        }
    }

    private fun safelyDestroyConnection(connection: SipConnection, causeCode: Int) {
        synchronized(connection) {
            if (connection.isDestroyed) return
            connection.isDestroyed = true
        }
        runOnMain {
            try {
                connection.setDisconnected(DisconnectCause(causeCode))
            } catch (_: Throwable) {}
            try {
                connection.destroy()
            } catch (_: Throwable) {}
            connection.cancelScope()
        }
    }

    override fun onCreateIncomingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ): Connection {
        return try {
            Log.d(TAG, "onCreateIncomingConnection from Telecom framework")
            com.ipdial.util.SipLogger.log(TAG, "onCreateIncomingConnection called by Telecom framework")
            val incomingExtras = try {
                request?.extras?.getBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed reading EXTRA_INCOMING_CALL_EXTRAS: ${t.message}")
                null
            }
            val requestedCallId = runCatching {
                incomingExtras?.getInt(TelecomHelper.EXTRA_CALL_ID, -1) ?: -1
            }.getOrDefault(-1)
            val resolvedCallId = if (requestedCallId != -1) {
                requestedCallId
            } else {
                SipEngine.callSession.value
                    ?.takeIf { it.callId >= 0 && SipEngine.hasActiveCall(it.callId) }
                    ?.callId
                    ?: -1
            }

            val hasActive = resolvedCallId >= 0 && SipEngine.hasActiveCall(resolvedCallId)
            val existing = if (resolvedCallId >= 0) activeConnections[resolvedCallId] else null
            when (evaluateIncomingConnectionRequest(
                callId = resolvedCallId,
                hasActiveCall = hasActive,
                hasExistingConnection = existing != null && !existing.isDestroyed
            )) {
                IncomingConnectionDecision.CANCEL_INACTIVE -> {
                    Log.w(TAG, "onCreateIncomingConnection: REJECTING ghost/ended incoming callId=$requestedCallId")
                    com.ipdial.util.SipLogger.log(TAG, "onCreateIncomingConnection: rejecting ghost incoming callId=$requestedCallId")
                    return Connection.createCanceledConnection()
                }
                IncomingConnectionDecision.CANCEL_DUPLICATE -> {
                    Log.d(TAG, "onCreateIncomingConnection: ignoring duplicate Telecom request for already-tracked callId=$resolvedCallId")
                    return Connection.createCanceledConnection()
                }
                IncomingConnectionDecision.ATTACH_NEW -> Unit
            }

            val connection = SipConnection(applicationContext)
            runCatching { request?.address }.getOrNull()?.let {
                try { connection.setAddress(it, TelecomManager.PRESENTATION_ALLOWED) } catch (_: Throwable) {}
            }

            val name = runCatching { incomingExtras?.getString(TelecomHelper.EXTRA_CALLER_NAME) }.getOrNull()
            if (!name.isNullOrBlank()) {
                try { connection.setCallerDisplayName(name, TelecomManager.PRESENTATION_ALLOWED) } catch (_: Throwable) {}
            }

            try {
                connection.connectionCapabilities = Connection.CAPABILITY_MUTE or Connection.CAPABILITY_SUPPORT_HOLD
                connection.connectionProperties = Connection.PROPERTY_SELF_MANAGED
                connection.setInitializing()
                connection.setRinging()
            } catch (t: Throwable) {
                Log.w(TAG, "onCreateIncomingConnection: connection state setup warning: ${t.message}")
            }
            connection.callId = resolvedCallId
            registerConnection(resolvedCallId, connection)
            Log.d(TAG, "Incoming Connection registered with callId=$resolvedCallId")
            com.ipdial.util.SipLogger.log(TAG, "Incoming Connection registered with callId=$resolvedCallId")
            connection
        } catch (t: Throwable) {
            Log.e(TAG, "onCreateIncomingConnection failed: ${t.message}", t)
            com.ipdial.util.SipLogger.log(TAG, "onCreateIncomingConnection failed: ${t.message}")
            Connection.createFailedConnection(DisconnectCause(DisconnectCause.ERROR))
        }
    }
}

class SipConnection(private val appContext: android.content.Context) : Connection() {
    var callId: Int = -1
    @Volatile var isDestroyed: Boolean = false
    private val connectionExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("SipConnection", "Uncaught SipConnection coroutine error: ${throwable.message}", throwable)
    }
    private val connectionScope = CoroutineScope(Dispatchers.IO + SupervisorJob() + connectionExceptionHandler)

    internal fun cancelScope() {
        try {
            connectionScope.cancel()
        } catch (_: Throwable) {}
    }

    init {
        // Without this declaration some Android/OEM Telecom implementations enter
        // MODE_IN_CALL for a self-managed SIP connection and take ownership of the
        // microphone, leaving DTMF working but live voice silent.
        try {
            setAudioModeIsVoip(true)
        } catch (t: Throwable) {
            Log.w("SipConnection", "setAudioModeIsVoip(true) failed: ${t.message}")
        }
    }

    override fun onShowIncomingCallUi() {
        try {
            Log.d("SipConnection", "onShowIncomingCallUi(id=$callId)")
            com.ipdial.util.SipLogger.log("SipConnection", "onShowIncomingCallUi called for callId=$callId")
            if (isDestroyed || callId == -1 || !SipEngine.hasActiveCall(callId)) return
            val session = SipEngine.sipLegs[callId]
                ?: SipEngine.callSession.value?.takeIf { it.callId == callId }
                ?: return
            if (session.state == com.ipdial.data.model.CallState.DISCONNECTED) return
            if (IncomingCallPresentationHelper.shouldPresentIncomingOverLockScreen(com.ipdial.AppState.isForeground, appContext)) {
                showIncomingCallNotificationStatic(appContext, session.remoteDisplayName, callId)
            }
            IncomingCallPresentationHelper.launchCallActivityIfPolicyAllows(appContext, session)
        } catch (t: Throwable) {
            Log.e("SipConnection", "onShowIncomingCallUi failed for callId=$callId: ${t.message}", t)
        }
    }

    override fun onSilence() {
        Log.d("SipConnection", "onSilence(id=$callId)")
        try {
            SipService.silenceRinger(appContext)
        } catch (t: Throwable) {
            Log.w("SipConnection", "onSilence failed: ${t.message}")
        }
    }

    override fun onAnswer() {
        try {
            Log.d("SipConnection", "onAnswer(id=$callId)")
            com.ipdial.util.SipLogger.log("SipConnection", "onAnswer called for callId=$callId")
            if (!isDestroyed) setActive()
            connectionScope.launch {
                SipEngine.answerCall(callId)
            }
        } catch (t: Throwable) {
            Log.w("SipConnection", "onAnswer failed: ${t.message}")
        }
    }

    override fun onDisconnect() {
        try {
            Log.d("SipConnection", "onDisconnect(id=$callId)")
            com.ipdial.util.SipLogger.log("SipConnection", "onDisconnect called for callId=$callId")
            synchronized(this) {
                if (isDestroyed) return
                isDestroyed = true
            }
            // Resolve the correct cause based on current session state so Telecom can
            // display the right reason (e.g. "Call Ended" for confirmed, "Declined" for ringing).
            val session = SipEngine.callSession.value
            val causeCode = com.ipdial.service.CallHangupResolver.resolveDisconnectCause(session)
            Log.d("SipConnection", "onDisconnect: resolvedCause=$causeCode for callId=$callId (state=${session?.state}, direction=${session?.direction})")
            try {
                setDisconnected(DisconnectCause(causeCode))
            } catch (t: Throwable) {
                Log.w("SipConnection", "onDisconnect setDisconnected failed: ${t.message}")
            }
            connectionScope.launch {
                SipEngine.hangupCall(callId)
                withContext(Dispatchers.Main) {
                    SipConnectionService.removeConnection(callId)
                    try { destroy() } catch (_: Throwable) {}
                    try { connectionScope.cancel() } catch (_: Throwable) {}
                }
            }
        } catch (t: Throwable) {
            Log.e("SipConnection", "onDisconnect failed for callId=$callId: ${t.message}", t)
        }
    }

    override fun onAbort() {
        try {
            Log.d("SipConnection", "onAbort(id=$callId)")
            com.ipdial.util.SipLogger.log("SipConnection", "onAbort called for callId=$callId")
            synchronized(this) {
                if (isDestroyed) return
                isDestroyed = true
            }
            try {
                setDisconnected(DisconnectCause(DisconnectCause.CANCELED))
            } catch (t: Throwable) {
                Log.w("SipConnection", "onAbort setDisconnected failed: ${t.message}")
            }
            connectionScope.launch {
                SipEngine.hangupCall(callId)
                withContext(Dispatchers.Main) {
                    SipConnectionService.removeConnection(callId)
                    try { destroy() } catch (_: Throwable) {}
                    try { connectionScope.cancel() } catch (_: Throwable) {}
                }
            }
        } catch (t: Throwable) {
            Log.e("SipConnection", "onAbort failed for callId=$callId: ${t.message}", t)
        }
    }

    override fun onHold() {
        try {
            Log.d("SipConnection", "onHold(id=$callId)")
            com.ipdial.util.SipLogger.log("SipConnection", "onHold called for callId=$callId")
            if (!isDestroyed) {
                try { setOnHold() } catch (t: Throwable) {
                    Log.w("SipConnection", "onHold setOnHold failed: ${t.message}")
                }
            }
            val alreadyOnHold = callId >= 0 && SipEngine.sipLegs[callId]?.isOnHold == true
            if (!alreadyOnHold) {
                connectionScope.launch {
                    SipAudioController.holdCall(true)
                }
            }
        } catch (t: Throwable) {
            Log.e("SipConnection", "onHold failed for callId=$callId: ${t.message}", t)
        }
    }

    override fun onUnhold() {
        try {
            Log.d("SipConnection", "onUnhold(id=$callId)")
            com.ipdial.util.SipLogger.log("SipConnection", "onUnhold called for callId=$callId")
            if (!isDestroyed) {
                try { setActive() } catch (t: Throwable) {
                    Log.w("SipConnection", "onUnhold setActive failed: ${t.message}")
                }
            }
            val alreadyActive = callId >= 0 && SipEngine.sipLegs[callId]?.isOnHold == false
            if (!alreadyActive) {
                connectionScope.launch {
                    SipAudioController.holdCall(false)
                }
            }
        } catch (t: Throwable) {
            Log.e("SipConnection", "onUnhold failed for callId=$callId: ${t.message}", t)
        }
    }

    override fun onReject() {
        try {
            Log.d("SipConnection", "onReject(id=$callId)")
            com.ipdial.util.SipLogger.log("SipConnection", "onReject called for callId=$callId")
            synchronized(this) {
                if (isDestroyed) return
                isDestroyed = true
            }
            try {
                setDisconnected(DisconnectCause(DisconnectCause.REJECTED))
            } catch (t: Throwable) {
                Log.w("SipConnection", "onReject setDisconnected failed: ${t.message}")
            }
            connectionScope.launch {
                SipEngine.hangupCall(callId)
                withContext(Dispatchers.Main) {
                    SipConnectionService.removeConnection(callId)
                    try { destroy() } catch (_: Throwable) {}
                    try { connectionScope.cancel() } catch (_: Throwable) {}
                }
            }
        } catch (t: Throwable) {
            Log.e("SipConnection", "onReject failed for callId=$callId: ${t.message}", t)
        }
    }

    @Deprecated("Deprecated in Java", ReplaceWith("onCallAudioStateChanged(state)"))
    override fun onCallAudioStateChanged(state: CallAudioState?) {
        Log.d("SipConnection", "onCallAudioStateChanged: $state")
        // A2: this fires only when Telecom has actually switched the audio route
        // (e.g. the BT SCO link is established), so reflect the confirmed route
        // in the UI instead of assuming Bluetooth works just because a headset is
        // paired. The ViewModel collects confirmedAudioRoute to sync its mode.
        if (state == null) return
        try {
            val route = state.route
            val mode = when {
                route and CallAudioState.ROUTE_BLUETOOTH != 0 -> com.ipdial.data.model.AudioDeviceMode.BLUETOOTH
                route and CallAudioState.ROUTE_SPEAKER != 0 -> com.ipdial.data.model.AudioDeviceMode.SPEAKER
                else -> com.ipdial.data.model.AudioDeviceMode.EARPIECE
            }
            Log.d("SipConnection", "onCallAudioStateChanged: confirmed route -> $mode")
            SipEngine.setConfirmedAudioRoute(mode)
        } catch (t: Throwable) {
            Log.w("SipConnection", "onCallAudioStateChanged failed: ${t.message}")
        }
    }
}
