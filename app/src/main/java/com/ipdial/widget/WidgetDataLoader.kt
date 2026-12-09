package com.ipdial.widget

import android.content.Context
import com.ipdial.data.cirkle.CirkleBalanceParser
import com.ipdial.data.cirkle.CirkleLineUiState
import com.ipdial.data.gp.GpDashboardParser
import com.ipdial.data.gp.GpLineUiState
import com.ipdial.data.local.AppDatabase
import com.ipdial.data.model.Contact
import com.ipdial.data.model.HeaderBalanceOptionItem
import com.ipdial.data.model.HeaderBalanceResolver
import com.ipdial.data.model.HeaderBalanceSourceGroup
import com.ipdial.data.mybl.MyBlBalanceParser
import com.ipdial.data.mybl.SipAccountBalanceState
import com.ipdial.data.repository.AccountRepository
import com.ipdial.data.scheduler.ScheduledCallRepository
import com.ipdial.data.scheduler.ScheduledCallStatus
import com.ipdial.data.teletalk.TeletalkHtmlParser
import com.ipdial.data.teletalk.TeletalkLineUiState
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BalanceWidgetSnapshot(
    val groups: List<HeaderBalanceSourceGroup>,
    val items: List<HeaderBalanceOptionItem>,
    val lastUpdatedMs: Long,
    val formattedUpdatedAt: String
)

data class QuickActionsSummary(
    val lastDialedNumber: String?,
    val upcomingScheduledCount: Int
)

object WidgetDataLoader {

    suspend fun loadBalanceSnapshot(
        context: Context,
        config: BalanceWidgetConfig? = null
    ): BalanceWidgetSnapshot {
        val repo = AccountRepository(context.applicationContext)
        val accounts = repo.accounts.first()
        val sipBalanceCache = repo.sipBalanceCache.first()
        val myBlSession = repo.myBlSession.first()
        val gpLines = repo.gpLines.first()
        val cirkleLines = repo.cirkleLines.first()
        val teletalkLines = repo.teletalkLines.first()

        val sipStates = sipBalanceCache.mapValues { (accId, text) ->
            SipAccountBalanceState(
                accountId = accId,
                balanceText = text
            )
        }

        val myBlSummary = if (myBlSession.isSignedIn && myBlSession.lastBalanceJson.isNotBlank()) {
            MyBlBalanceParser.parseBalanceDetails(
                jsonBody = myBlSession.lastBalanceJson,
                fetchedAtMs = myBlSession.lastFetchedAtMs
            )
        } else null

        val gpStates = gpLines.mapNotNull { line ->
            val summary = line.lastSummaryJson.takeIf { it.isNotBlank() }?.let {
                GpDashboardParser.summaryFromJson(it, line.lastFetchedAtMs)
            }
            line.id to GpLineUiState(
                lineId = line.id,
                summary = summary,
                requiresReauth = line.requiresReauth
            )
        }.toMap()

        val cirkleStates = cirkleLines.mapNotNull { line ->
            val summary = line.lastDashboardJson.takeIf { it.isNotBlank() }?.let {
                CirkleBalanceParser.parseDashboard(it, line.lastFetchedAtMs)
            }
            line.id to CirkleLineUiState(
                lineId = line.id,
                summary = summary,
                requiresReauth = line.requiresReauth
            )
        }.toMap()

        val teletalkStates = teletalkLines.mapNotNull { line ->
            val summary = line.lastSummaryJson.takeIf { it.isNotBlank() }?.let {
                TeletalkHtmlParser.summaryFromJson(it, line.lastFetchedAtMs)
            }
            line.id to TeletalkLineUiState(
                lineId = line.id,
                summary = summary
            )
        }.toMap()

        val groups = HeaderBalanceResolver.buildSourceGroups(
            accounts = accounts,
            balances = sipBalanceCache,
            sipBalanceStates = sipStates,
            myBlSession = myBlSession,
            myBlBalance = myBlSummary,
            gpLines = gpLines,
            gpStates = gpStates,
            robiLines = emptyList(),
            robiStates = emptyMap(),
            cirkleLines = cirkleLines,
            cirkleStates = cirkleStates,
            teletalkLines = teletalkLines,
            teletalkStates = teletalkStates
        )

        val timestamps = buildList {
            if (myBlSession.lastFetchedAtMs > 0L) add(myBlSession.lastFetchedAtMs)
            gpLines.forEach { if (it.lastFetchedAtMs > 0L) add(it.lastFetchedAtMs) }
            cirkleLines.forEach { if (it.lastFetchedAtMs > 0L) add(it.lastFetchedAtMs) }
            teletalkLines.forEach { if (it.lastFetchedAtMs > 0L) add(it.lastFetchedAtMs) }
        }
        val latestTs = timestamps.maxOrNull() ?: 0L
        val formattedTime = formatUpdatedTimestamp(latestTs)
        val filteredItems = WidgetConfigStore.filterBalanceItemsForWidget(groups, config)
        return BalanceWidgetSnapshot(
            groups = groups,
            items = filteredItems,
            lastUpdatedMs = latestTs,
            formattedUpdatedAt = formattedTime
        )
    }

    suspend fun loadFavoriteContacts(context: Context): List<Contact> {
        val dao = AppDatabase.getDatabase(context.applicationContext).contactDao()
        return dao.getFavoriteContacts().first()
            .map { it.toContact() }
            .filter { it.numbers.isNotEmpty() }
    }

    suspend fun loadAllContactsForPicker(context: Context): List<Contact> {
        val dao = AppDatabase.getDatabase(context.applicationContext).contactDao()
        return dao.getContactsOnce()
            .map { it.toContact() }
            .filter { it.numbers.isNotEmpty() }
            .sortedBy { it.name.lowercase() }
    }

    suspend fun loadQuickActionsSummary(context: Context): QuickActionsSummary {
        val appCtx = context.applicationContext
        val repo = AccountRepository(appCtx)
        val scheduledRepo = ScheduledCallRepository(appCtx)
        val lastDialed = repo.lastDialedNumber.first()?.takeIf { it.isNotBlank() }
        val scheduled = scheduledRepo.scheduledCalls.first()
        val upcoming = scheduled.count {
            it.status == ScheduledCallStatus.PENDING || it.status == ScheduledCallStatus.TRIGGERED
        }
        return QuickActionsSummary(
            lastDialedNumber = lastDialed,
            upcomingScheduledCount = upcoming
        )
    }

    internal fun formatUpdatedTimestamp(timestampMs: Long): String {
        if (timestampMs <= 0L) return "Cached"
        val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        return "Updated ${fmt.format(Date(timestampMs))}"
    }
}
