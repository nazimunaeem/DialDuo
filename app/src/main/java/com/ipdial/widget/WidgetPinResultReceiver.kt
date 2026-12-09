package com.ipdial.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class WidgetPinResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WidgetContract.ACTION_WIDGET_PIN_RESULT) return
        val appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return

        when (intent.getStringExtra(WidgetContract.EXTRA_PENDING_WIDGET_KIND)) {
            WidgetContract.KIND_CUSTOM_CONTACT -> {
                val number = intent.getStringExtra(WidgetContract.EXTRA_PENDING_CUSTOM_NUMBER).orEmpty()
                if (number.isNotBlank()) {
                    WidgetConfigStore.saveCustomContactConfig(
                        context,
                        CustomContactWidgetConfig(
                            appWidgetId = appWidgetId,
                            name = intent.getStringExtra(WidgetContract.EXTRA_PENDING_CUSTOM_NAME).orEmpty(),
                            phoneNumber = number,
                            photoUri = intent.getStringExtra(WidgetContract.EXTRA_PENDING_CUSTOM_PHOTO_URI).orEmpty(),
                            lineId = intent.getStringExtra(WidgetContract.EXTRA_PENDING_CUSTOM_LINE_ID).orEmpty(),
                            lineLabel = intent.getStringExtra(WidgetContract.EXTRA_PENDING_CUSTOM_LINE_LABEL).orEmpty()
                        )
                    )
                    AppWidgetUpdater.refreshCustomContactWidget(context, appWidgetId)
                }
            }
            WidgetContract.KIND_BALANCE -> {
                val keys = intent.getStringArrayListExtra(WidgetContract.EXTRA_PENDING_BALANCE_KEYS)
                    ?.toSet()
                    ?: emptySet()
                val useAll = intent.getBooleanExtra(WidgetContract.EXTRA_PENDING_BALANCE_USE_ALL, true)
                WidgetConfigStore.saveBalanceConfig(
                    context,
                    BalanceWidgetConfig(
                        appWidgetId = appWidgetId,
                        selectedKeys = keys,
                        useAllSources = useAll
                    )
                )
                AppWidgetUpdater.refreshBalanceWidget(context, appWidgetId)
            }
        }
    }
}
