package com.ipdial.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.util.Log
import com.ipdial.R
import com.ipdial.data.cirkle.CirkleApiClient
import com.ipdial.data.cirkle.CirkleApiResult
import com.ipdial.data.gp.GpApiClient
import com.ipdial.data.gp.GpApiResult
import com.ipdial.data.gp.GpDashboardParser
import com.ipdial.data.mybl.MyBlApiClient
import com.ipdial.data.mybl.MyBlApiResult
import com.ipdial.data.repository.AccountRepository
import com.ipdial.data.teletalk.TeletalkApiClient
import com.ipdial.data.teletalk.TeletalkApiResult
import com.ipdial.data.teletalk.TeletalkHtmlParser
import com.ipdial.service.SipEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object AppWidgetUpdater {

    private const val TAG = "AppWidgetUpdater"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun refreshAllWidgets(context: Context) {
        val appCtx = context.applicationContext
        val mgr = AppWidgetManager.getInstance(appCtx) ?: return
        scope.launch {
            runCatching {
                refreshBalanceWidgetsInternal(appCtx, mgr)
                refreshFavoritesWidgetsInternal(appCtx, mgr)
                refreshCustomContactWidgetsInternal(appCtx, mgr)
                refreshQuickActionsWidgetsInternal(appCtx, mgr)
            }.onFailure { t ->
                Log.w(TAG, "Failed refreshing widgets: ${t.message}")
            }
        }
    }

    fun refreshFavoritesWidgets(context: Context) {
        val appCtx = context.applicationContext
        val mgr = AppWidgetManager.getInstance(appCtx) ?: return
        scope.launch {
            runCatching { refreshFavoritesWidgetsInternal(appCtx, mgr) }
        }
    }

    fun refreshBalanceWidgets(context: Context) {
        val appCtx = context.applicationContext
        val mgr = AppWidgetManager.getInstance(appCtx) ?: return
        scope.launch {
            runCatching { refreshBalanceWidgetsInternal(appCtx, mgr) }
        }
    }

    fun refreshQuickActionsWidgets(context: Context) {
        val appCtx = context.applicationContext
        val mgr = AppWidgetManager.getInstance(appCtx) ?: return
        scope.launch {
            runCatching { refreshQuickActionsWidgetsInternal(appCtx, mgr) }
        }
    }

    fun refreshCustomContactWidget(context: Context, appWidgetId: Int) {
        val appCtx = context.applicationContext
        val mgr = AppWidgetManager.getInstance(appCtx) ?: return
        scope.launch {
            runCatching {
                CustomContactAppWidgetProvider.updateWidget(appCtx, mgr, appWidgetId)
            }
        }
    }

    fun refreshBalanceWidget(context: Context, appWidgetId: Int) {
        val appCtx = context.applicationContext
        val mgr = AppWidgetManager.getInstance(appCtx) ?: return
        scope.launch {
            runCatching {
                BalanceAppWidgetProvider.updateWidget(appCtx, mgr, appWidgetId)
                mgr.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_balance_list)
            }
        }
    }

    fun triggerBackgroundBalanceRefresh(
        context: Context,
        onComplete: (() -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        scope.launch {
            try {
                val repo = AccountRepository(appCtx)
                val myBl = repo.myBlSession.first()
                val gpLines = repo.gpLines.first()
                val cirkleLines = repo.cirkleLines.first()
                val teletalkLines = repo.teletalkLines.first()
                val sipAccounts = repo.accounts.first().filter { it.isEnabled }

                val jobs = buildList {
                    if (myBl.accessToken.isNotBlank() || myBl.refreshToken.isNotBlank()) {
                        add(async {
                            when (
                                val res = MyBlApiClient.fetchAllBalanceDetails(
                                    accessToken = myBl.accessToken,
                                    refreshToken = myBl.refreshToken,
                                    fallbackMsisdn = myBl.msisdn,
                                    onTokensRefreshed = { refreshed ->
                                        repo.updateMyBlTokens(
                                            accessToken = refreshed.accessToken,
                                            refreshToken = refreshed.refreshToken
                                        )
                                    }
                                )
                            ) {
                                is MyBlApiResult.Success -> {
                                    repo.saveMyBlBalanceSnapshot(res.data.rawJson, res.data.fetchedAtMs)
                                }
                                is MyBlApiResult.Failure -> {
                                    if (res.isUnauthorized) {
                                        repo.updateMyBlRequiresReauth(true)
                                    }
                                }
                            }
                        })
                    }
                    gpLines.filter { it.accessToken.isNotBlank() && !it.requiresReauth }.forEach { line ->
                        add(async {
                            when (val res = GpApiClient.refreshLine(line, allowTimeoutRetry = true)) {
                                is GpApiResult.Success -> {
                                    val auth = res.data
                                    repo.updateGpBalanceSnapshot(
                                        lineId = line.id,
                                        summaryJson = GpDashboardParser.summaryToJson(auth.summary),
                                        sessionCookie = auth.sessionCookie,
                                        fetchedAtMs = auth.summary.fetchedAtMs,
                                        sessionExpiresAtMs = auth.sessionExpiresAtMs,
                                        cachedAccountTitle = auth.summary.accountTitle,
                                        cachedConnectionType = auth.summary.connectionType
                                    )
                                }
                                is GpApiResult.Failure -> Unit
                            }
                        })
                    }
                    cirkleLines.filter {
                        (it.accessToken.isNotBlank() || it.refreshToken.isNotBlank() || it.sessionCookie.isNotBlank()) &&
                            !it.requiresReauth
                    }.forEach { line ->
                        add(async {
                            when (val res = CirkleApiClient.fetchDashboard(line, allowTimeoutRetry = true)) {
                                is CirkleApiResult.Success -> {
                                    repo.updateCirkleBalanceSnapshot(
                                        lineId = line.id,
                                        rawJson = res.data.rawJson,
                                        fetchedAtMs = res.data.fetchedAtMs,
                                        updatedSessionCookie = res.updatedSessionCookie,
                                        updatedAccessToken = res.updatedAccessToken,
                                        updatedRefreshToken = res.updatedRefreshToken,
                                        sessionExpiresAtMs = res.sessionExpiresAtMs
                                    )
                                }
                                is CirkleApiResult.Failure -> Unit
                            }
                        })
                    }
                    teletalkLines.filter { it.sessionCookie.isNotBlank() || it.password.isNotBlank() }.forEach { line ->
                        add(async {
                            when (val res = TeletalkApiClient.refreshLine(line)) {
                                is TeletalkApiResult.Success -> {
                                    repo.updateTeletalkBalanceSnapshot(
                                        lineId = line.id,
                                        summaryJson = TeletalkHtmlParser.summaryToJson(res.data.summary),
                                        sessionCookie = res.data.sessionCookie,
                                        fetchedAtMs = res.data.summary.fetchedAtMs
                                    )
                                }
                                is TeletalkApiResult.Failure -> Unit
                            }
                        })
                    }
                }
                sipAccounts.forEach { acc ->
                    runCatching { SipEngine.probeAccountBalance(acc.id) }
                }
                jobs.awaitAll()
            } catch (t: Throwable) {
                Log.w(TAG, "Background balance refresh failed: ${t.message}")
            } finally {
                val mgr = AppWidgetManager.getInstance(appCtx)
                if (mgr != null) {
                    runCatching { refreshBalanceWidgetsInternal(appCtx, mgr) }
                }
                onComplete?.invoke()
            }
        }
    }

    private suspend fun refreshBalanceWidgetsInternal(context: Context, mgr: AppWidgetManager) {
        val ids = mgr.getAppWidgetIds(ComponentName(context, BalanceAppWidgetProvider::class.java))
        if (ids.isEmpty()) return
        ids.forEach { id ->
            BalanceAppWidgetProvider.updateWidget(context, mgr, id)
        }
        mgr.notifyAppWidgetViewDataChanged(ids, R.id.widget_balance_list)
    }

    private suspend fun refreshFavoritesWidgetsInternal(context: Context, mgr: AppWidgetManager) {
        val ids = mgr.getAppWidgetIds(ComponentName(context, FavoritesAppWidgetProvider::class.java))
        if (ids.isEmpty()) return
        ids.forEach { id ->
            FavoritesAppWidgetProvider.updateWidget(context, mgr, id)
        }
        mgr.notifyAppWidgetViewDataChanged(ids, R.id.widget_favorites_list)
    }

    private suspend fun refreshCustomContactWidgetsInternal(context: Context, mgr: AppWidgetManager) {
        val ids = mgr.getAppWidgetIds(ComponentName(context, CustomContactAppWidgetProvider::class.java))
        if (ids.isEmpty()) return
        ids.forEach { id ->
            CustomContactAppWidgetProvider.updateWidget(context, mgr, id)
        }
    }

    private suspend fun refreshQuickActionsWidgetsInternal(context: Context, mgr: AppWidgetManager) {
        val ids = mgr.getAppWidgetIds(ComponentName(context, QuickActionsAppWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val summary = WidgetDataLoader.loadQuickActionsSummary(context)
        ids.forEach { id ->
            QuickActionsAppWidgetProvider.updateWidgetWithSummary(context, mgr, id, summary)
        }
    }
}
