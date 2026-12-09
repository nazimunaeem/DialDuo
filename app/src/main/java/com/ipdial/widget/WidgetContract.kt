package com.ipdial.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.ipdial.MainActivity

object WidgetContract {
    const val ACTION_WIDGET_CALL = "com.ipdial.widget.ACTION_CALL"
    const val ACTION_WIDGET_OPEN_BALANCE = "com.ipdial.widget.ACTION_OPEN_BALANCE"
    const val ACTION_WIDGET_OPEN_DIALPAD = "com.ipdial.widget.ACTION_OPEN_DIALPAD"
    const val ACTION_WIDGET_OPEN_SCHEDULER = "com.ipdial.widget.ACTION_OPEN_SCHEDULER"
    const val ACTION_WIDGET_OPEN_CONTACTS = "com.ipdial.widget.ACTION_OPEN_CONTACTS"
    const val ACTION_WIDGET_OPEN_HOME = "com.ipdial.widget.ACTION_OPEN_HOME"
    const val ACTION_WIDGET_REFRESH_BALANCES = "com.ipdial.widget.ACTION_REFRESH_BALANCES"
    const val ACTION_WIDGET_PIN_RESULT = "com.ipdial.widget.ACTION_PIN_RESULT"

    const val EXTRA_WIDGET_CALL_NUMBER = "extra_widget_call_number"
    const val EXTRA_WIDGET_CALL_NAME = "extra_widget_call_name"
    const val EXTRA_WIDGET_CALL_LINE_ID = "extra_widget_call_line_id"
    const val EXTRA_WIDGET_CALL_LINE_LABEL = "extra_widget_call_line_label"

    const val EXTRA_PENDING_WIDGET_KIND = "extra_pending_widget_kind"
    const val KIND_CUSTOM_CONTACT = "custom_contact"
    const val KIND_BALANCE = "balance"

    const val EXTRA_PENDING_CUSTOM_NAME = "extra_pending_custom_name"
    const val EXTRA_PENDING_CUSTOM_NUMBER = "extra_pending_custom_number"
    const val EXTRA_PENDING_CUSTOM_PHOTO_URI = "extra_pending_custom_photo_uri"
    const val EXTRA_PENDING_CUSTOM_LINE_ID = "extra_pending_custom_line_id"
    const val EXTRA_PENDING_CUSTOM_LINE_LABEL = "extra_pending_custom_line_label"

    const val EXTRA_PENDING_BALANCE_KEYS = "extra_pending_balance_keys"
    const val EXTRA_PENDING_BALANCE_USE_ALL = "extra_pending_balance_use_all"

    fun isWidgetAction(action: String?): Boolean = when (action) {
        ACTION_WIDGET_CALL,
        ACTION_WIDGET_OPEN_BALANCE,
        ACTION_WIDGET_OPEN_DIALPAD,
        ACTION_WIDGET_OPEN_SCHEDULER,
        ACTION_WIDGET_OPEN_CONTACTS,
        ACTION_WIDGET_OPEN_HOME -> true
        else -> false
    }

    fun buildOpenAppIntent(context: Context, action: String): Intent =
        Intent(context, MainActivity::class.java).apply {
            this.action = action
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

    fun buildOpenAppPendingIntent(
        context: Context,
        action: String,
        requestCode: Int
    ): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        buildOpenAppIntent(context, action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun buildDialIntent(
        context: Context,
        number: String,
        name: String = "",
        lineId: String = "",
        lineLabel: String = ""
    ): Intent = Intent(context, MainActivity::class.java).apply {
        action = ACTION_WIDGET_CALL
        putExtra(EXTRA_WIDGET_CALL_NUMBER, number)
        putExtra(EXTRA_WIDGET_CALL_NAME, name)
        putExtra(EXTRA_WIDGET_CALL_LINE_ID, lineId)
        putExtra(EXTRA_WIDGET_CALL_LINE_LABEL, lineLabel)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP
    }

    fun buildDialPendingIntent(
        context: Context,
        requestCode: Int,
        number: String,
        name: String = "",
        lineId: String = "",
        lineLabel: String = ""
    ): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        buildDialIntent(context, number, name, lineId, lineLabel),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun buildListCallTemplatePendingIntent(
        context: Context,
        requestCode: Int
    ): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        Intent(context, MainActivity::class.java).apply {
            action = ACTION_WIDGET_CALL
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
    )
}
