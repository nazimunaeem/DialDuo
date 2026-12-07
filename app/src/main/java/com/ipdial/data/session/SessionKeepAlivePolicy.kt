package com.ipdial.data.session

object SessionKeepAlivePolicy {

    const val WORK_REPEAT_HOURS = 8L
    const val WORK_FLEX_HOURS = 2L
    const val MIN_BACKGROUND_REFRESH_INTERVAL_MS = 4 * 3_600_000L
    const val MAX_FRESH_SKIP_WINDOW_MS = 12 * 3_600_000L
    const val TTL_REFRESH_BUFFER_MS = 6 * 3_600_000L
    const val FOREGROUND_STALE_MS = 2 * 3_600_000L

    fun shouldRefreshInBackground(
        hasCredentials: Boolean,
        requiresReauth: Boolean,
        lastFetchedAtMs: Long,
        sessionExpiresAtMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!hasCredentials || requiresReauth) return false
        if (lastFetchedAtMs <= 0L) return true
        val ageMs = nowMs - lastFetchedAtMs
        if (ageMs < MIN_BACKGROUND_REFRESH_INTERVAL_MS) return false

        if (sessionExpiresAtMs > 0L) {
            if (sessionExpiresAtMs <= nowMs + TTL_REFRESH_BUFFER_MS) {
                return true
            }
            return ageMs >= MAX_FRESH_SKIP_WINDOW_MS
        }
        return true
    }

    fun shouldRefreshOnResume(
        hasCredentials: Boolean,
        requiresReauth: Boolean,
        lastFetchedAtMs: Long,
        sessionExpiresAtMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!hasCredentials || requiresReauth) return false
        if (lastFetchedAtMs <= 0L) return true
        if (sessionExpiresAtMs in 1..nowMs) return true
        return (nowMs - lastFetchedAtMs) >= FOREGROUND_STALE_MS
    }
}
