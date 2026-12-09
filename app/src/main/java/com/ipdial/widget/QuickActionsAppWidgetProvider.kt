package com.ipdial.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.view.View
import android.widget.RemoteViews
import com.ipdial.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class QuickActionsAppWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        scope.launch {
            try {
                val summary = WidgetDataLoader.loadQuickActionsSummary(context)
                appWidgetIds.forEach { id ->
                    updateWidgetWithSummary(context, appWidgetManager, id, summary)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun updateWidgetWithSummary(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            summary: QuickActionsSummary
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_quick_actions)

            views.setOnClickPendingIntent(
                R.id.widget_action_keypad,
                WidgetContract.buildOpenAppPendingIntent(
                    context = context,
                    action = WidgetContract.ACTION_WIDGET_OPEN_DIALPAD,
                    requestCode = 11000 + appWidgetId
                )
            )

            val lastNumber = summary.lastDialedNumber?.takeIf { it.isNotBlank() }
            if (lastNumber != null) {
                views.setTextViewText(R.id.widget_redial_subtitle, lastNumber)
                views.setOnClickPendingIntent(
                    R.id.widget_action_redial,
                    WidgetContract.buildDialPendingIntent(
                        context = context,
                        requestCode = 12000 + appWidgetId,
                        number = lastNumber
                    )
                )
            } else {
                views.setTextViewText(R.id.widget_redial_subtitle, "Recents")
                views.setOnClickPendingIntent(
                    R.id.widget_action_redial,
                    WidgetContract.buildOpenAppPendingIntent(
                        context = context,
                        action = WidgetContract.ACTION_WIDGET_OPEN_HOME,
                        requestCode = 12000 + appWidgetId
                    )
                )
            }

            if (summary.upcomingScheduledCount > 0) {
                views.setViewVisibility(R.id.widget_scheduler_badge, View.VISIBLE)
                views.setTextViewText(
                    R.id.widget_scheduler_badge,
                    summary.upcomingScheduledCount.coerceAtMost(99).toString()
                )
            } else {
                views.setViewVisibility(R.id.widget_scheduler_badge, View.GONE)
            }
            views.setOnClickPendingIntent(
                R.id.widget_action_scheduler,
                WidgetContract.buildOpenAppPendingIntent(
                    context = context,
                    action = WidgetContract.ACTION_WIDGET_OPEN_SCHEDULER,
                    requestCode = 13000 + appWidgetId
                )
            )

            views.setOnClickPendingIntent(
                R.id.widget_action_balance,
                WidgetContract.buildOpenAppPendingIntent(
                    context = context,
                    action = WidgetContract.ACTION_WIDGET_OPEN_BALANCE,
                    requestCode = 14000 + appWidgetId
                )
            )

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
