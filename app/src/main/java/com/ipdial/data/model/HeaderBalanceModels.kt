package com.ipdial.data.model

import com.ipdial.data.cirkle.CirkleBalanceParser
import com.ipdial.data.cirkle.CirkleLineAccount
import com.ipdial.data.cirkle.CirkleLineUiState
import com.ipdial.data.gp.GpDashboardParser
import com.ipdial.data.gp.GpLineAccount
import com.ipdial.data.gp.GpLineUiState
import com.ipdial.data.mybl.MyBlBalanceParser
import com.ipdial.data.mybl.MyBlBalanceSummary
import com.ipdial.data.mybl.MyBlSession
import com.ipdial.data.mybl.SipAccountBalanceState
import com.ipdial.data.robi.RobiLineAccount
import com.ipdial.data.robi.RobiLineUiState
import com.ipdial.data.sip.MizuBalanceEngine
import com.ipdial.data.sip.MizuBalanceSource
import com.ipdial.data.sip.MizuBalanceTone
import com.ipdial.data.teletalk.TeletalkHtmlParser
import com.ipdial.data.teletalk.TeletalkLineAccount
import com.ipdial.data.teletalk.TeletalkLineUiState

enum class HeaderBalanceMetric(
    val suffix: String,
    val label: String
) {
    MAIN("MAIN", "Main"),
    DATA("DATA", "Data"),
    MIN("MIN", "Minutes"),
    SMS("SMS", "SMS");

    companion object {
        fun fromKey(key: String): HeaderBalanceMetric? {
            val part = key.substringAfterLast(':', "")
            return entries.firstOrNull { it.suffix == part }
        }
    }
}

data class HeaderBalanceOptionItem(
    val key: String,
    val sourceId: String,
    val sourceTitle: String,
    val shortTag: String,
    val metric: HeaderBalanceMetric,
    val fullValue: String,
    val compactValue: String,
    val accentHex: Long,
    val isSim: Boolean,
    val requiresReauth: Boolean = false
)

data class HeaderBalanceSourceGroup(
    val sourceId: String,
    val title: String,
    val shortTag: String,
    val subtitle: String,
    val accentHex: Long,
    val isSim: Boolean,
    val items: List<HeaderBalanceOptionItem>,
    val requiresReauth: Boolean = false,
    val rawMsisdn: String = ""
)

object HeaderBalanceResolver {

    const val ACCENT_SIP = 0xFF0E9F6E
    const val ACCENT_BANGLALINK = 0xFFEA580C
    const val ACCENT_GP = 0xFF0078D4
    const val ACCENT_ROBI = 0xFFD92D20
    const val ACCENT_TELETALK = 0xFF15803D
    const val ACCENT_CIRKLE = 0xFFE11D48

    fun sipMainKey(accountId: String): String = "sip:$accountId:MAIN"

    fun buildSourceGroups(
        accounts: List<SipAccount>,
        balances: Map<String, String>,
        sipBalanceStates: Map<String, SipAccountBalanceState>,
        myBlSession: MyBlSession,
        myBlBalance: MyBlBalanceSummary?,
        gpLines: List<GpLineAccount>,
        gpStates: Map<String, GpLineUiState>,
        robiLines: List<RobiLineAccount>,
        robiStates: Map<String, RobiLineUiState>,
        cirkleLines: List<CirkleLineAccount>,
        cirkleStates: Map<String, CirkleLineUiState>,
        teletalkLines: List<TeletalkLineAccount>,
        teletalkStates: Map<String, TeletalkLineUiState>
    ): List<HeaderBalanceSourceGroup> = buildList {
        if (myBlSession.isSignedIn) {
            val number = if (myBlSession.msisdn.isNotBlank()) {
                MyBlBalanceParser.formatMsisdnDisplay(myBlSession.msisdn)
            } else "MyBL"
            val sourceId = "banglalink"
            val blExpired = myBlSession.requiresReauth
            val mainVal = myBlBalance?.mainBalanceText?.takeIf { it.isNotBlank() } ?: "—"
            val dataVal = myBlBalance?.internetTotalText?.takeIf { it.isNotBlank() } ?: "—"
            val minVal = myBlBalance?.voiceTotalText?.takeIf { it.isNotBlank() } ?: "—"
            val smsVal = myBlBalance?.smsTotalText?.takeIf { it.isNotBlank() } ?: "—"
            add(
                HeaderBalanceSourceGroup(
                    sourceId = sourceId,
                    title = "Banglalink",
                    shortTag = "BL",
                    subtitle = number,
                    accentHex = ACCENT_BANGLALINK,
                    isSim = true,
                    requiresReauth = blExpired,
                    rawMsisdn = myBlSession.msisdn,
                    items = listOf(
                        option(sourceId, "Banglalink", "BL", HeaderBalanceMetric.MAIN, mainVal, ACCENT_BANGLALINK, isSim = true, requiresReauth = blExpired),
                        option(sourceId, "Banglalink", "BL", HeaderBalanceMetric.DATA, dataVal, ACCENT_BANGLALINK, isSim = true, requiresReauth = blExpired),
                        option(sourceId, "Banglalink", "BL", HeaderBalanceMetric.MIN, minVal, ACCENT_BANGLALINK, isSim = true, requiresReauth = blExpired),
                        option(sourceId, "Banglalink", "BL", HeaderBalanceMetric.SMS, smsVal, ACCENT_BANGLALINK, isSim = true, requiresReauth = blExpired),
                    )
                )
            )
        }

        gpLines.forEach { line ->
            val state = gpStates[line.id]
            val summary = state?.summary
            val gpExpired = (state?.requiresReauth == true) || line.requiresReauth
            val number = GpDashboardParser.formatMsisdnDisplay(line.msisdn)
            val sourceId = "gp:${line.id}"
            add(
                HeaderBalanceSourceGroup(
                    sourceId = sourceId,
                    title = "Grameenphone",
                    shortTag = "GP",
                    subtitle = number,
                    accentHex = ACCENT_GP,
                    isSim = true,
                    requiresReauth = gpExpired,
                    rawMsisdn = line.msisdn,
                    items = listOf(
                        option(sourceId, "Grameenphone", "GP", HeaderBalanceMetric.MAIN, summary?.mainBalanceText?.ifBlank { "—" } ?: "—", ACCENT_GP, isSim = true, requiresReauth = gpExpired),
                        option(sourceId, "Grameenphone", "GP", HeaderBalanceMetric.DATA, summary?.internetAvailable?.ifBlank { "—" } ?: "—", ACCENT_GP, isSim = true, requiresReauth = gpExpired),
                        option(sourceId, "Grameenphone", "GP", HeaderBalanceMetric.MIN, summary?.voiceDisplay?.ifBlank { "—" } ?: "—", ACCENT_GP, isSim = true, requiresReauth = gpExpired),
                        option(sourceId, "Grameenphone", "GP", HeaderBalanceMetric.SMS, summary?.smsDisplay?.ifBlank { "—" } ?: "—", ACCENT_GP, isSim = true, requiresReauth = gpExpired),
                    )
                )
            )
        }

        // Robi balance temporarily unavailable (OTP verification disabled; codebase preserved)

        cirkleLines.forEach { line ->
            val state = cirkleStates[line.id]
            val summary = state?.summary
            val ckExpired = (state?.requiresReauth == true) || line.requiresReauth
            val number = CirkleBalanceParser.formatMsisdnDisplay(line.msisdn)
            val sourceId = "cirkle:${line.id}"
            add(
                HeaderBalanceSourceGroup(
                    sourceId = sourceId,
                    title = "Cirkle",
                    shortTag = "CK",
                    subtitle = number,
                    accentHex = ACCENT_CIRKLE,
                    isSim = true,
                    requiresReauth = ckExpired,
                    rawMsisdn = line.msisdn,
                    items = listOf(
                        option(sourceId, "Cirkle", "CK", HeaderBalanceMetric.MAIN, summary?.mainBalanceDisplay ?: "—", ACCENT_CIRKLE, isSim = true, requiresReauth = ckExpired),
                        option(sourceId, "Cirkle", "CK", HeaderBalanceMetric.DATA, summary?.internetBalanceDisplay ?: "—", ACCENT_CIRKLE, isSim = true, requiresReauth = ckExpired),
                        option(sourceId, "Cirkle", "CK", HeaderBalanceMetric.MIN, summary?.voiceBalanceDisplay ?: "—", ACCENT_CIRKLE, isSim = true, requiresReauth = ckExpired),
                        option(sourceId, "Cirkle", "CK", HeaderBalanceMetric.SMS, summary?.smsBalanceDisplay ?: "—", ACCENT_CIRKLE, isSim = true, requiresReauth = ckExpired),
                    )
                )
            )
        }

        teletalkLines.forEach { line ->
            val state = teletalkStates[line.id]
            val summary = state?.summary
            val ttExpired = state?.requiresReauth == true
            val number = TeletalkHtmlParser.formatMsisdnDisplay(line.msisdn)
            val sourceId = "teletalk:${line.id}"
            val mainVal = summary?.mainBalance?.takeIf { it.isNotBlank() && !it.equals("N/A", ignoreCase = true) } ?: "—"
            val dataVal = summary?.remainingData?.takeIf { it.isNotBlank() && !it.equals("N/A", ignoreCase = true) } ?: "—"
            add(
                HeaderBalanceSourceGroup(
                    sourceId = sourceId,
                    title = "Teletalk",
                    shortTag = "TT",
                    subtitle = number,
                    accentHex = ACCENT_TELETALK,
                    isSim = true,
                    requiresReauth = ttExpired,
                    rawMsisdn = line.msisdn,
                    items = listOf(
                        option(sourceId, "Teletalk", "TT", HeaderBalanceMetric.MAIN, mainVal, ACCENT_TELETALK, isSim = true, requiresReauth = ttExpired),
                        option(sourceId, "Teletalk", "TT", HeaderBalanceMetric.DATA, dataVal, ACCENT_TELETALK, isSim = true, requiresReauth = ttExpired),
                    )
                )
            )
        }

        accounts.forEach { acc ->
            val state = sipBalanceStates[acc.id]
            val raw = state?.balanceText
                ?: balances[acc.id]
                ?: balances[acc.username.trim()]
            val fullVal = when {
                state?.amount != null -> MizuBalanceEngine.formatBalanceDisplay(state.amount, state.currency, compact = false)
                !raw.isNullOrBlank() -> MizuBalanceEngine.formatDisplayStringOrRaw(
                    rawText = raw,
                    source = MizuBalanceSource.SIP_RAW_LOG,
                    fallbackCurrency = if (MizuBalanceEngine.isBillingRestProvider(acc.domain)) "BDT" else "",
                    compact = false
                )
                else -> "—"
            }
            val sipAccent = when (MizuBalanceEngine.classifyTone(state?.amount)) {
                MizuBalanceTone.CRITICAL -> 0xFFDC2626
                MizuBalanceTone.LOW -> 0xFFD97706
                else -> ACCENT_SIP
            }
            val label = acc.displayName
            val tag = label.filter { it.isLetterOrDigit() }.take(3).uppercase().ifBlank { "SIP" }
            val sourceId = "sip:${acc.id}"
            add(
                HeaderBalanceSourceGroup(
                    sourceId = sourceId,
                    title = label,
                    shortTag = tag,
                    subtitle = "${acc.username}@${acc.domain}",
                    accentHex = sipAccent,
                    isSim = false,
                    items = listOf(
                        option(sourceId, label, tag, HeaderBalanceMetric.MAIN, fullVal, sipAccent, isSim = false)
                    )
                )
            )
        }
    }

    private fun option(
        sourceId: String,
        sourceTitle: String,
        shortTag: String,
        metric: HeaderBalanceMetric,
        fullValue: String,
        accentHex: Long,
        isSim: Boolean,
        requiresReauth: Boolean = false
    ): HeaderBalanceOptionItem {
        val normalizedFull = fullValue.trim().ifBlank { "—" }
        return HeaderBalanceOptionItem(
            key = "$sourceId:${metric.suffix}",
            sourceId = sourceId,
            sourceTitle = sourceTitle,
            shortTag = shortTag,
            metric = metric,
            fullValue = normalizedFull,
            compactValue = condenseForHeader(normalizedFull, metric),
            accentHex = accentHex,
            isSim = isSim,
            requiresReauth = requiresReauth
        )
    }

    fun expiredSimGroups(groups: List<HeaderBalanceSourceGroup>): List<HeaderBalanceSourceGroup> =
        groups.filter { it.isSim && it.requiresReauth }

    fun operatorIdForSource(sourceId: String): String = when {
        sourceId == "banglalink" -> "banglalink"
        sourceId.startsWith("gp:") -> "grameenphone"
        sourceId.startsWith("cirkle:") -> "cirkle"
        sourceId.startsWith("teletalk:") -> "teletalk"
        sourceId.startsWith("robi:") -> "robi"
        else -> ""
    }

    fun defaultFallbackKeys(
        groups: List<HeaderBalanceSourceGroup>,
        activeSipAccountId: String?
    ): Set<String> {
        if (groups.isEmpty()) return emptySet()
        if (!activeSipAccountId.isNullOrBlank()) {
            val sipKey = sipMainKey(activeSipAccountId)
            if (groups.any { g -> g.items.any { it.key == sipKey } }) {
                return setOf(sipKey)
            }
        }
        val firstMain = groups.firstNotNullOfOrNull { g ->
            g.items.firstOrNull { it.metric == HeaderBalanceMetric.MAIN }?.key
        } ?: groups.firstNotNullOfOrNull { it.items.firstOrNull()?.key }
        return if (firstMain != null) setOf(firstMain) else emptySet()
    }

    fun resolveSelectedItems(
        groups: List<HeaderBalanceSourceGroup>,
        selectedKeys: Set<String>,
        isCustomized: Boolean,
        activeSipAccountId: String?
    ): List<HeaderBalanceOptionItem> {
        val effectiveKeys = if (isCustomized) {
            selectedKeys
        } else {
            defaultFallbackKeys(groups, activeSipAccountId)
        }
        if (effectiveKeys.isEmpty()) return emptyList()
        return groups.flatMap { it.items }.filter { it.key in effectiveKeys }
    }

    fun condenseForHeader(raw: String, metric: HeaderBalanceMetric): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "—" || trimmed.equals("N/A", ignoreCase = true)) {
            return "—"
        }
        return when (metric) {
            HeaderBalanceMetric.MAIN -> {
                val parsed = MizuBalanceEngine.parseRawBalancePayload(trimmed, MizuBalanceSource.HTTPS_URL)
                if (parsed != null) {
                    MizuBalanceEngine.formatBalanceDisplay(parsed.amount, parsed.currency, compact = true)
                } else {
                    val cleaned = trimmed
                        .replace("BDT", "", ignoreCase = true)
                        .replace("Tk.", "", ignoreCase = true)
                        .replace("TK", "", ignoreCase = true)
                        .replace("৳", "")
                        .trim()
                    if (cleaned.isEmpty()) "—" else "৳$cleaned"
                }
            }
            HeaderBalanceMetric.DATA -> {
                if (trimmed.contains("unlimited", ignoreCase = true)) return "Unl"
                val match = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*(GB|MB|TB|KB)", RegexOption.IGNORE_CASE).find(trimmed)
                if (match != null) {
                    val num = match.groupValues[1].toDoubleOrNull()
                    val unit = match.groupValues[2].uppercase()
                    val shortUnit = when (unit) {
                        "GB" -> "G"
                        "MB" -> "M"
                        "TB" -> "T"
                        else -> "K"
                    }
                    if (num != null) {
                        val numStr = when {
                            num >= 100.0 || num % 1.0 == 0.0 -> kotlin.math.round(num).toInt().toString()
                            else -> String.format(java.util.Locale.US, "%.1f", num).removeSuffix(".0")
                        }
                        "$numStr$shortUnit"
                    } else trimmed.replace(" ", "")
                } else trimmed.replace(" ", "")
            }
            HeaderBalanceMetric.MIN -> {
                val match = Regex("([0-9]+(?:\\.[0-9]+)?)").find(trimmed)
                if (match != null) {
                    val num = match.groupValues[1].toDoubleOrNull()
                    if (num != null) {
                        val numStr = when {
                            num >= 100.0 || num % 1.0 == 0.0 -> kotlin.math.round(num).toInt().toString()
                            else -> String.format(java.util.Locale.US, "%.1f", num).removeSuffix(".0")
                        }
                        "${numStr}m"
                    } else trimmed
                } else trimmed
            }
            HeaderBalanceMetric.SMS -> {
                val match = Regex("([0-9]+(?:\\.[0-9]+)?)").find(trimmed)
                if (match != null) {
                    val num = match.groupValues[1].toDoubleOrNull()
                    if (num != null) "${kotlin.math.round(num).toInt()}sms" else trimmed
                } else trimmed
            }
        }
    }
}
