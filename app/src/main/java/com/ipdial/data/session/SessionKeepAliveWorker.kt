package com.ipdial.data.session

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ipdial.data.cirkle.CirkleApiClient
import com.ipdial.data.cirkle.CirkleApiResult
import com.ipdial.data.gp.GpApiClient
import com.ipdial.data.gp.GpApiResult
import com.ipdial.data.gp.GpDashboardParser
import com.ipdial.data.repository.AccountRepository
import com.ipdial.data.robi.RobiApiClient
import com.ipdial.data.robi.RobiApiResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first

class SessionKeepAliveWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = AccountRepository(applicationContext)
        val nowMs = System.currentTimeMillis()

        val gpLines = repo.gpLines.first()
        val robiLines = repo.robiLines.first()
        val cirkleLines = repo.cirkleLines.first()

        val dueGp = gpLines.filter { line ->
            SessionKeepAlivePolicy.shouldRefreshInBackground(
                hasCredentials = line.accessToken.isNotBlank(),
                requiresReauth = line.requiresReauth,
                lastFetchedAtMs = line.lastFetchedAtMs,
                sessionExpiresAtMs = line.sessionExpiresAtMs,
                nowMs = nowMs
            )
        }
        val dueRobi = robiLines.filter { line ->
            SessionKeepAlivePolicy.shouldRefreshInBackground(
                hasCredentials = line.sessionCookie.isNotBlank() || line.accessToken.isNotBlank(),
                requiresReauth = line.requiresReauth,
                lastFetchedAtMs = line.lastFetchedAtMs,
                sessionExpiresAtMs = line.sessionExpiresAtMs,
                nowMs = nowMs
            )
        }
        val dueCirkle = cirkleLines.filter { line ->
            SessionKeepAlivePolicy.shouldRefreshInBackground(
                hasCredentials = line.sessionCookie.isNotBlank() || line.accessToken.isNotBlank(),
                requiresReauth = line.requiresReauth,
                lastFetchedAtMs = line.lastFetchedAtMs,
                sessionExpiresAtMs = line.sessionExpiresAtMs,
                nowMs = nowMs
            )
        }

        if (dueGp.isEmpty() && dueRobi.isEmpty() && dueCirkle.isEmpty()) {
            SessionKeepAliveScheduler.syncSchedule(
                applicationContext,
                SessionKeepAliveScheduler.hasEligibleLines(gpLines, robiLines, cirkleLines)
            )
            return Result.success()
        }

        // Batch all due refreshes in one concurrent burst so the modem wakes once and sleeps immediately.
        coroutineScope {
            val gpJobs = dueGp.map { line ->
                async {
                    when (
                        val res = GpApiClient.refreshLine(
                            line = line,
                            allowTimeoutRetry = false,
                            skipAccountLookupIfCached = true
                        )
                    ) {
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
                        is GpApiResult.Failure -> {
                            repo.updateGpSessionStatus(
                                lineId = line.id,
                                updatedSessionCookie = res.updatedSessionCookie,
                                sessionExpiresAtMs = res.sessionExpiresAtMs,
                                requiresReauth = res.isUnauthorized
                            )
                        }
                    }
                }
            }

            val robiJobs = dueRobi.map { line ->
                async {
                    when (
                        val res = RobiApiClient.fetchDashboard(
                            line = line,
                            allowTimeoutRetry = false
                        )
                    ) {
                        is RobiApiResult.Success -> {
                            repo.updateRobiBalanceSnapshot(
                                lineId = line.id,
                                rawJson = res.data.rawJson,
                                fetchedAtMs = res.data.fetchedAtMs,
                                updatedSessionCookie = res.updatedSessionCookie,
                                sessionExpiresAtMs = res.sessionExpiresAtMs
                            )
                        }
                        is RobiApiResult.Failure -> {
                            repo.updateRobiSessionStatus(
                                lineId = line.id,
                                updatedSessionCookie = res.updatedSessionCookie,
                                sessionExpiresAtMs = res.sessionExpiresAtMs,
                                requiresReauth = res.isUnauthorized
                            )
                        }
                    }
                }
            }

            val cirkleJobs = dueCirkle.map { line ->
                async {
                    when (
                        val res = CirkleApiClient.fetchDashboard(
                            line = line,
                            allowTimeoutRetry = false
                        )
                    ) {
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
                        is CirkleApiResult.Failure -> {
                            repo.updateCirkleSessionStatus(
                                lineId = line.id,
                                updatedSessionCookie = res.updatedSessionCookie,
                                updatedAccessToken = res.updatedAccessToken,
                                updatedRefreshToken = res.updatedRefreshToken,
                                sessionExpiresAtMs = res.sessionExpiresAtMs,
                                requiresReauth = res.isUnauthorized
                            )
                        }
                    }
                }
            }

            (gpJobs + robiJobs + cirkleJobs).awaitAll()
        }

        // Re-evaluate schedule in case all lines are now requiresReauth
        val latestGp = repo.gpLines.first()
        val latestRobi = repo.robiLines.first()
        val latestCirkle = repo.cirkleLines.first()
        SessionKeepAliveScheduler.syncSchedule(
            applicationContext,
            SessionKeepAliveScheduler.hasEligibleLines(latestGp, latestRobi, latestCirkle)
        )

        return Result.success()
    }
}
