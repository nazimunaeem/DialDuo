package com.ipdial.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import com.ipdial.MainActivity
import com.ipdial.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BalanceAppWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        scope.launch {
            try {
                appWidgetIds.forEach { id ->
                    updateWidget(context, appWidgetManager, id)
                }
                appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_balance_list)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == WidgetContract.ACTION_WIDGET_REFRESH_BALANCES) {
            val pendingResult = goAsync()
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr?.getAppWidgetIds(
                android.content.ComponentName(context, BalanceAppWidgetProvider::class.java)
            ) ?: intArrayOf()
            ids.forEach { id ->
                val views = RemoteViews(context.packageName, R.layout.widget_balance)
                views.setTextViewText(R.id.widget_balance_updated, "Refreshing…")
                mgr?.partiallyUpdateAppWidget(id, views)
            }
            AppWidgetUpdater.triggerBackgroundBalanceRefresh(context) {
                pendingResult.finish()
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetConfigStore.deleteBalanceConfigs(context, appWidgetIds)
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        suspend fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val config = WidgetConfigStore.getBalanceConfig(context, appWidgetId)
            val snapshot = WidgetDataLoader.loadBalanceSnapshot(context, config)
            val views = RemoteViews(context.packageName, R.layout.widget_balance)

            views.setTextViewText(R.id.widget_balance_updated, snapshot.formattedUpdatedAt)

            val serviceIntent = Intent(context, BalanceWidgetRemoteViewsService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.widget_balance_list, serviceIntent)
            views.setEmptyView(R.id.widget_balance_list, R.id.widget_balance_empty)

            val openBalancePending = WidgetContract.buildOpenAppPendingIntent(
                context = context,
                action = WidgetContract.ACTION_WIDGET_OPEN_BALANCE,
                requestCode = 2000 + appWidgetId
            )
            views.setOnClickPendingIntent(R.id.widget_balance_header, openBalancePending)
            views.setOnClickPendingIntent(R.id.widget_balance_empty, openBalancePending)

            val configIntent = Intent(context, BalanceWidgetConfigActivity::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val configPending = PendingIntent.getActivity(
                context,
                3000 + appWidgetId,
                configIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_balance_config_btn, configPending)

            val refreshIntent = Intent(context, BalanceAppWidgetProvider::class.java).apply {
                action = WidgetContract.ACTION_WIDGET_REFRESH_BALANCES
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            val refreshPending = PendingIntent.getBroadcast(
                context,
                4000 + appWidgetId,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_refresh_button, refreshPending)

            val rowTemplatePending = PendingIntent.getActivity(
                context,
                5000 + appWidgetId,
                Intent(context, MainActivity::class.java).apply {
                    action = WidgetContract.ACTION_WIDGET_OPEN_BALANCE
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            views.setPendingIntentTemplate(R.id.widget_balance_list, rowTemplatePending)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
