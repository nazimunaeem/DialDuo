package com.ipdial.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.ipdial.R

class CustomContactAppWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        appWidgetIds.forEach { id ->
            updateWidget(context, appWidgetManager, id)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetConfigStore.deleteCustomContactConfigs(context, appWidgetIds)
    }

    companion object {
        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val config = WidgetConfigStore.getCustomContactConfig(context, appWidgetId)
            val views = RemoteViews(context.packageName, R.layout.widget_custom_contact)

            if (config == null || config.phoneNumber.isBlank()) {
                views.setTextViewText(R.id.widget_custom_name, "Tap to pick contact")
                views.setTextViewText(R.id.widget_custom_number, "Quick call shortcut")
                views.setViewVisibility(R.id.widget_custom_line, View.GONE)
                views.setImageViewResource(R.id.widget_custom_avatar, R.drawable.ic_widget_person_call)

                val configIntent = Intent(context, CustomContactWidgetConfigActivity::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val configPending = PendingIntent.getActivity(
                    context,
                    9000 + appWidgetId,
                    configIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_custom_contact_root, configPending)
                views.setOnClickPendingIntent(R.id.widget_custom_call_btn, configPending)
            } else {
                val displayName = config.name.ifBlank { config.phoneNumber }
                views.setTextViewText(R.id.widget_custom_name, displayName)
                views.setTextViewText(R.id.widget_custom_number, config.phoneNumber)

                if (config.lineLabel.isNotBlank()) {
                    views.setViewVisibility(R.id.widget_custom_line, View.VISIBLE)
                    views.setTextViewText(R.id.widget_custom_line, config.lineLabel)
                } else {
                    views.setViewVisibility(R.id.widget_custom_line, View.GONE)
                }

                views.setImageViewBitmap(
                    R.id.widget_custom_avatar,
                    WidgetAvatarRenderer.renderContactAvatarBitmap(
                        context = context,
                        name = displayName,
                        photoUriString = config.photoUri,
                        sizePx = 96
                    )
                )

                val callPending = WidgetContract.buildDialPendingIntent(
                    context = context,
                    requestCode = 10000 + appWidgetId,
                    number = config.phoneNumber,
                    name = displayName,
                    lineId = config.lineId,
                    lineLabel = config.lineLabel
                )
                views.setOnClickPendingIntent(R.id.widget_custom_contact_root, callPending)
                views.setOnClickPendingIntent(R.id.widget_custom_call_btn, callPending)
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
