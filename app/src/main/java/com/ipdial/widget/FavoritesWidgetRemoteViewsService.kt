package com.ipdial.widget

import android.content.Context
import android.content.Intent
import android.os.Binder
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.ipdial.R
import com.ipdial.data.model.Contact
import kotlinx.coroutines.runBlocking

class FavoritesWidgetRemoteViewsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        FavoritesWidgetRemoteViewsFactory(applicationContext)
}

private class FavoritesWidgetRemoteViewsFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {

    private var contacts: List<Contact> = emptyList()

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        val token = Binder.clearCallingIdentity()
        try {
            contacts = runBlocking { WidgetDataLoader.loadFavoriteContacts(context) }
        } catch (_: Throwable) {
            contacts = emptyList()
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    override fun onDestroy() {
        contacts = emptyList()
    }

    override fun getCount(): Int = contacts.size

    override fun getViewAt(position: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_favorites_item)
        val contact = contacts.getOrNull(position) ?: return views
        val primaryNumber = contact.numbers.firstOrNull().orEmpty()
        val displayName = contact.name.ifBlank { primaryNumber }

        views.setTextViewText(R.id.widget_fav_name, displayName)
        views.setTextViewText(R.id.widget_fav_number, primaryNumber)
        views.setImageViewBitmap(
            R.id.widget_fav_avatar,
            WidgetAvatarRenderer.renderContactAvatarBitmap(
                context = context,
                name = displayName,
                photoUriString = contact.photoUri?.toString().orEmpty(),
                sizePx = 96
            )
        )

        val fillInIntent = Intent().apply {
            action = WidgetContract.ACTION_WIDGET_CALL
            putExtra(WidgetContract.EXTRA_WIDGET_CALL_NUMBER, primaryNumber)
            putExtra(WidgetContract.EXTRA_WIDGET_CALL_NAME, displayName)
        }
        views.setOnClickFillInIntent(R.id.widget_fav_item_root, fillInIntent)
        return views
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = contacts.getOrNull(position)?.id?.hashCode()?.toLong() ?: position.toLong()
    override fun hasStableIds(): Boolean = true
}
