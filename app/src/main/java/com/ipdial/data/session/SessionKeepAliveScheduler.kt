package com.ipdial.data.session

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.ipdial.data.cirkle.CirkleLineAccount
import com.ipdial.data.gp.GpLineAccount
import com.ipdial.data.robi.RobiLineAccount
import java.util.concurrent.TimeUnit

object SessionKeepAliveScheduler {

    private const val UNIQUE_KEEP_ALIVE_WORK = "ipdial_operator_session_keepalive"

    fun hasEligibleLines(
        gpLines: List<GpLineAccount>,
        robiLines: List<RobiLineAccount>,
        cirkleLines: List<CirkleLineAccount>
    ): Boolean {
        val hasGp = gpLines.any {
            !it.requiresReauth && it.accessToken.isNotBlank()
        }
        val hasRobi = robiLines.any {
            !it.requiresReauth && (it.sessionCookie.isNotBlank() || it.accessToken.isNotBlank())
        }
        val hasCirkle = cirkleLines.any {
            !it.requiresReauth && (it.sessionCookie.isNotBlank() || it.accessToken.isNotBlank())
        }
        return hasGp || hasRobi || hasCirkle
    }

    fun syncSchedule(context: Context, hasEligibleSessions: Boolean) {
        runCatching {
            val workManager = WorkManager.getInstance(context.applicationContext)
            if (!hasEligibleSessions) {
                workManager.cancelUniqueWork(UNIQUE_KEEP_ALIVE_WORK)
                return
            }

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

            val request = PeriodicWorkRequestBuilder<SessionKeepAliveWorker>(
                repeatInterval = SessionKeepAlivePolicy.WORK_REPEAT_HOURS,
                repeatIntervalTimeUnit = TimeUnit.HOURS,
                flexTimeInterval = SessionKeepAlivePolicy.WORK_FLEX_HOURS,
                flexTimeIntervalUnit = TimeUnit.HOURS
            )
                .setConstraints(constraints)
                .build()

            // KEEP preserves the OS-aligned schedule instead of resetting the flex timer on every cookie update.
            workManager.enqueueUniquePeriodicWork(
                UNIQUE_KEEP_ALIVE_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
