package com.ipdial.data.session

import com.google.gson.JsonParser
import java.net.HttpURLConnection
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale

internal object OperatorCookieHelper {

    const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val CONTROL_CHAR_REGEX = Regex("[\\r\\n\\u0000]")

    private val NEXT_ACTION_HASH_REGEX = Regex("""\b([0-9a-f]{40,42})\b""")

    private val AUTH_COOKIE_NAMES = setOf(
        "session",
        "connect.sid",
        "auth",
        "token",
        "access_token",
        "gp_web_token",
        "laravel_session",
        "xsrf-token",
        "next-auth.session-token",
        "__secure-next-auth.session-token"
    )

    data class CookieApplyResult(
        val earliestExpiryMs: Long = 0L
    )

    fun sanitizeHeaderValue(raw: String): String =
        CONTROL_CHAR_REGEX.replace(raw.trim(), "")

    fun extractSetCookieHeaders(conn: HttpURLConnection): List<String> {
        val result = ArrayList<String>()
        val headerFields = conn.headerFields ?: return result
        for ((name, values) in headerFields) {
            if (name != null && name.equals("Set-Cookie", ignoreCase = true)) {
                result.addAll(values)
            }
        }
        return result
    }

    /**
     * Applies raw `Set-Cookie` headers into [target] and returns the earliest
     * future expiry timestamp (ms) found among non-deleted auth/session cookies.
     */
    fun applySetCookieHeaders(
        rawHeaders: List<String>,
        target: MutableMap<String, String>,
        nowMs: Long = System.currentTimeMillis()
    ): CookieApplyResult {
        var earliestAuthExpiryMs = 0L
        var earliestAnyExpiryMs = 0L

        for (rawCookie in rawHeaders) {
            val segments = rawCookie.split(";")
            val pair = segments.firstOrNull()?.trim().orEmpty()
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) continue

            val key = sanitizeHeaderValue(pair.substring(0, eqIdx).trim())
            val value = sanitizeHeaderValue(pair.substring(eqIdx + 1).trim())
            if (key.isEmpty()) continue

            var expired = value.equals("deleted", ignoreCase = true) || value.isEmpty()
            var expiryMs = 0L

            for (attr in segments.drop(1)) {
                val trimmed = attr.trim()
                if (trimmed.startsWith("Max-Age=", ignoreCase = true)) {
                    val maxAgeSec = trimmed.substringAfter("=", "").trim().toLongOrNull()
                    if (maxAgeSec == null || maxAgeSec <= 0L) {
                        expired = true
                    } else {
                        expiryMs = nowMs + maxAgeSec * 1_000L
                    }
                } else if (trimmed.startsWith("Expires=", ignoreCase = true)) {
                    val parsed = parseHttpDateMs(trimmed.substringAfter("=", "").trim())
                    if (parsed != null) {
                        if (parsed <= nowMs) {
                            expired = true
                        } else if (expiryMs == 0L) {
                            // Per RFC 6265, Max-Age takes precedence over Expires
                            expiryMs = parsed
                        }
                    } else if (trimmed.contains("1970")) {
                        expired = true
                    }
                }
            }

            if (expired) {
                target.remove(key)
            } else {
                target[key] = value
                if (expiryMs > nowMs) {
                    val lowerKey = key.lowercase(Locale.US)
                    val isAuthCookie = AUTH_COOKIE_NAMES.any { lowerKey == it || lowerKey.contains(it) }
                    if (isAuthCookie) {
                        if (earliestAuthExpiryMs == 0L || expiryMs < earliestAuthExpiryMs) {
                            earliestAuthExpiryMs = expiryMs
                        }
                    } else if (earliestAnyExpiryMs == 0L || expiryMs < earliestAnyExpiryMs) {
                        earliestAnyExpiryMs = expiryMs
                    }
                }
            }
        }

        val resolved = if (earliestAuthExpiryMs > 0L) earliestAuthExpiryMs else earliestAnyExpiryMs
        return CookieApplyResult(earliestExpiryMs = resolved)
    }

    fun parseHttpDateMs(raw: String): Long? {
        val clean = raw.trim()
        if (clean.isEmpty()) return null
        return runCatching {
            ZonedDateTime.parse(clean, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant()
                .toEpochMilli()
        }.getOrNull()
    }

    /**
     * Extracts the `exp` claim (epoch millis) from a JWT if [token] is a valid JWT.
     */
    fun decodeJwtExpiryMs(token: String): Long {
        val clean = token.trim()
            .removePrefix("Bearer ")
            .removePrefix("bearer ")
            .trim()
        val parts = clean.split('.')
        if (parts.size < 2) return 0L
        return runCatching {
            val payloadBytes = Base64.getUrlDecoder().decode(parts[1])
            val obj = JsonParser.parseString(String(payloadBytes, Charsets.UTF_8)).asJsonObject
            val expSec = obj.get("exp")?.asLong ?: return 0L
            if (expSec > 0L) expSec * 1_000L else 0L
        }.getOrDefault(0L)
    }

    fun combineEarliestExpiry(vararg candidates: Long): Long =
        candidates.filter { it > 0L }.minOrNull() ?: 0L

    /**
     * Reads response body cleanly without disconnecting pooled keep-alive sockets on normal reads.
     */
    fun readResponseBody(conn: HttpURLConnection, code: Int): String {
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        return stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
    }

    private val NEXT_SCRIPT_SRC_REGEX = Regex(
        """<script[^>]+src=["']([^"']*/_next/static/chunks/[^"']+\.js(?:\?[^"']*)?)["']""",
        RegexOption.IGNORE_CASE
    )
    private val CREATE_SERVER_REF_REGEX = Regex(
        """createServerReference\)?\(\s*["']([0-9a-f]{40,42})["'][^;)\n]{0,200}?["']([A-Za-z0-9_$]+)["']"""
    )

    /**
     * Looks for a newer Next.js server action ID inside `/en/dashboard` HTML or serialized RSC scripts
     * when a hardcoded action hash returns a stale-action failure.
     */
    fun discoverActionIdFromHtml(html: String, fallbackActionId: String): String {
        return discoverActionIdFromSource(
            source = html,
            fallbackActionId = fallbackActionId,
            keywords = listOf("balance", "dashboard", "getBalance", "subscriber")
        ) ?: fallbackActionId
    }

    /**
     * Extracts same-origin Next.js static chunk URLs referenced by an HTML page,
     * prioritizing chunks likely to contain auth/OTP/dashboard server actions.
     */
    fun extractNextScriptUrls(html: String, pageBaseUrl: String, maxUrls: Int = 6): List<String> {
        if (html.isBlank() || maxUrls <= 0) return emptyList()
        val cleanBase = pageBaseUrl.trim().trimEnd('/')
        val resolved = NEXT_SCRIPT_SRC_REGEX.findAll(html)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .map { raw ->
                when {
                    raw.startsWith("http://") || raw.startsWith("https://") -> raw
                    raw.startsWith("//") -> "https:$raw"
                    raw.startsWith("/") -> "$cleanBase$raw"
                    else -> "$cleanBase/$raw"
                }
            }
            .distinct()
            .toList()

        val priorityTerms = listOf("page", "otp", "auth", "login", "signin", "dashboard", "app", "layout")
        return resolved
            .sortedByDescending { url ->
                val lower = url.lowercase(Locale.US)
                var score = 0
                priorityTerms.forEachIndexed { idx, term ->
                    if (lower.contains(term)) score += (priorityTerms.size - idx)
                }
                score
            }
            .take(maxUrls)
    }

    /**
     * Searches HTML or JS bundle text for a Next.js Server Action hash matching [keywords],
     * preferring explicit `createServerReference("<hash>", ..., "<exportName>")` bindings.
     */
    fun discoverActionIdFromSource(
        source: String,
        fallbackActionId: String,
        keywords: List<String>,
        excludeIds: Set<String> = emptySet()
    ): String? {
        if (source.isBlank()) return null
        val excluded = excludeIds + fallbackActionId
        val lowerKeywords = keywords.map { it.lowercase(Locale.US) }

        // 1. Prefer explicit createServerReference bindings where the action name matches a keyword.
        for (match in CREATE_SERVER_REF_REGEX.findAll(source)) {
            val hash = match.groupValues[1]
            val name = match.groupValues[2].lowercase(Locale.US)
            if (hash !in excluded && lowerKeywords.any { name.contains(it) }) {
                return hash
            }
        }

        // 2. Fallback: find the action hash closest to any keyword.
        for (kw in keywords) {
            var idx = source.indexOf(kw, ignoreCase = true)
            while (idx >= 0) {
                val windowStart = (idx - 350).coerceAtLeast(0)
                val windowEnd = (idx + 350).coerceAtMost(source.length)
                val slice = source.substring(windowStart, windowEnd)
                val relIdx = idx - windowStart
                val nearest = NEXT_ACTION_HASH_REGEX.findAll(slice)
                    .filter { it.groupValues[1] !in excluded }
                    .minByOrNull { kotlin.math.abs(it.range.first - relIdx) }
                    ?.groupValues
                    ?.getOrNull(1)
                if (!nearest.isNullOrBlank()) return nearest
                idx = source.indexOf(kw, startIndex = idx + kw.length, ignoreCase = true)
            }
        }

        // 3. Only return an unmatched hash when explicitly requested for balance fallback compatibility.
        val allMatches = NEXT_ACTION_HASH_REGEX.findAll(source)
            .map { it.groupValues[1] }
            .distinct()
            .filter { it !in excluded }
            .toList()
        return if (allMatches.size == 1) allMatches.first() else null
    }
}
