package com.ipdial.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object SipLogger {
    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private val timeFormat = ThreadLocal.withInitial {
        SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())
    }

    fun log(tag: String, message: String) {
        try {
            val timestamp = timeFormat.get()?.format(Date()) ?: ""
            val logLine = "[$timestamp] [$tag] $message"
            // Keep last 2000 lines of logs so full INVITE/183/488 exchanges stay intact
            _logs.update { current ->
                if (current.size >= 2000) {
                    current.drop(current.size - 1999) + logLine
                } else {
                    current + logLine
                }
            }
        } catch (_: Throwable) {
        }
    }

    fun clear() {
        _logs.value = emptyList()
    }
}
