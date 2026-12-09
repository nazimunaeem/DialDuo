package com.ipdial.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import com.ipdial.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class FavoritesAppWidgetProvider : AppWidgetProvider() {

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
                appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_favorites_list)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_favorites)

            val serviceIntent = Intent(context, FavoritesWidgetRemoteViewsService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.widget_favorites_list, serviceIntent)
            views.setEmptyView(R.id.widget_favorites_list, R.id.widget_favorites_empty)

            val openContactsPending = WidgetContract.buildOpenAppPendingIntent(
                context = context,
                action = WidgetContract.ACTION_WIDGET_OPEN_CONTACTS,
                requestCode = 6000 + appWidgetId
            )
            views.setOnClickPendingIntent(R.id.widget_favorites_header, openContactsPending)
            views.setOnClickPendingIntent(R.id.widget_favorites_empty, openContactsPending)

            val dialpadPending = WidgetContract.buildOpenAppPendingIntent(
                context = context,
                action = WidgetContract.ACTION_WIDGET_OPEN_DIALPAD,
                requestCode = 7000 + appWidgetId
            )
            views.setOnClickPendingIntent(R.id.widget_favorites_dialpad_btn, dialpadPending)

            val callTemplatePending = WidgetContract.buildListCallTemplatePendingIntent(
                context = context,
                requestCode = 8000 + appWidgetId
            )
            views.setPendingIntentTemplate(R.id.widget_favorites_list, callTemplatePending)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
