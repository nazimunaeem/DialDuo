package com.ipdial.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.ipdial.R
import com.ipdial.data.model.HeaderBalanceOptionItem
import kotlinx.coroutines.runBlocking

class BalanceWidgetRemoteViewsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        return BalanceWidgetRemoteViewsFactory(applicationContext, appWidgetId)
    }
}

private class BalanceWidgetRemoteViewsFactory(
    private val context: Context,
    private val appWidgetId: Int
) : RemoteViewsService.RemoteViewsFactory {

    private var items: List<HeaderBalanceOptionItem> = emptyList()

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        val token = Binder.clearCallingIdentity()
        try {
            val config = WidgetConfigStore.getBalanceConfig(context, appWidgetId)
            val snapshot = runBlocking { WidgetDataLoader.loadBalanceSnapshot(context, config) }
            items = snapshot.items
        } catch (_: Throwable) {
            items = emptyList()
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    override fun onDestroy() {
        items = emptyList()
    }

    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_balance_item)
        val item = items.getOrNull(position) ?: return views

        views.setTextViewText(R.id.widget_balance_item_tag, item.shortTag)
        views.setTextViewText(R.id.widget_balance_item_title, item.sourceTitle)
        views.setTextViewText(R.id.widget_balance_item_subtitle, item.metric.label)
        views.setTextViewText(R.id.widget_balance_item_metric, item.metric.suffix)
        views.setTextViewText(R.id.widget_balance_item_value, item.fullValue)

        val fillInIntent = Intent().apply {
            action = WidgetContract.ACTION_WIDGET_OPEN_BALANCE
            putExtra("extra_balance_key", item.key)
        }
        views.setOnClickFillInIntent(R.id.widget_balance_item_root, fillInIntent)
        return views
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = items.getOrNull(position)?.key?.hashCode()?.toLong() ?: position.toLong()
    override fun hasStableIds(): Boolean = true
}
