package com.ipdial.widget

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.ipdial.data.model.HeaderBalanceMetric
import com.ipdial.data.model.HeaderBalanceOptionItem
import com.ipdial.data.model.HeaderBalanceSourceGroup

data class CustomContactWidgetConfig(
    val appWidgetId: Int,
    val name: String,
    val phoneNumber: String,
    val photoUri: String = "",
    val lineId: String = "",
    val lineLabel: String = ""
)

data class BalanceWidgetConfig(
    val appWidgetId: Int,
    val selectedKeys: Set<String> = emptySet(),
    val useAllSources: Boolean = true
)

object WidgetConfigStore {
    private const val PREFS_NAME = "ipdial_widget_configs"
    private const val KEY_CUSTOM_PREFIX = "custom_contact_"
    private const val KEY_BALANCE_PREFIX = "balance_cfg_"
    private val gson = Gson()

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveCustomContactConfig(context: Context, config: CustomContactWidgetConfig) {
        prefs(context).edit()
            .putString("$KEY_CUSTOM_PREFIX${config.appWidgetId}", encodeCustomContactConfig(config))
            .apply()
    }

    fun getCustomContactConfig(context: Context, appWidgetId: Int): CustomContactWidgetConfig? {
        val raw = prefs(context).getString("$KEY_CUSTOM_PREFIX$appWidgetId", null) ?: return null
        return decodeCustomContactConfig(raw, appWidgetId)
    }

    fun deleteCustomContactConfigs(context: Context, appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        val editor = prefs(context).edit()
        appWidgetIds.forEach { editor.remove("$KEY_CUSTOM_PREFIX$it") }
        editor.apply()
    }

    fun saveBalanceConfig(context: Context, config: BalanceWidgetConfig) {
        prefs(context).edit()
            .putString("$KEY_BALANCE_PREFIX${config.appWidgetId}", encodeBalanceConfig(config))
            .apply()
    }

    fun getBalanceConfig(context: Context, appWidgetId: Int): BalanceWidgetConfig? {
        val raw = prefs(context).getString("$KEY_BALANCE_PREFIX$appWidgetId", null) ?: return null
        return decodeBalanceConfig(raw, appWidgetId)
    }

    fun deleteBalanceConfigs(context: Context, appWidgetIds: IntArray) {
        if (appWidgetIds.isEmpty()) return
        val editor = prefs(context).edit()
        appWidgetIds.forEach { editor.remove("$KEY_BALANCE_PREFIX$it") }
        editor.apply()
    }

    internal fun encodeCustomContactConfig(config: CustomContactWidgetConfig): String =
        gson.toJson(config)

    internal fun decodeCustomContactConfig(raw: String, fallbackId: Int): CustomContactWidgetConfig? {
        return runCatching {
            val parsed = gson.fromJson(raw, CustomContactWidgetConfig::class.java) ?: return null
            if (parsed.phoneNumber.isBlank()) return null
            if (parsed.appWidgetId == 0) parsed.copy(appWidgetId = fallbackId) else parsed
        }.getOrNull()
    }

    private data class BalanceConfigDto(
        val appWidgetId: Int = 0,
        val selectedKeys: List<String> = emptyList(),
        val useAllSources: Boolean = true
    )

    internal fun encodeBalanceConfig(config: BalanceWidgetConfig): String =
        gson.toJson(
            BalanceConfigDto(
                appWidgetId = config.appWidgetId,
                selectedKeys = config.selectedKeys.toList().sorted(),
                useAllSources = config.useAllSources
            )
        )

    internal fun decodeBalanceConfig(raw: String, fallbackId: Int): BalanceWidgetConfig? {
        return runCatching {
            val dto = gson.fromJson(raw, BalanceConfigDto::class.java) ?: return null
            BalanceWidgetConfig(
                appWidgetId = if (dto.appWidgetId == 0) fallbackId else dto.appWidgetId,
                selectedKeys = dto.selectedKeys.map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
                useAllSources = dto.useAllSources
            )
        }.getOrNull()
    }

    internal fun filterBalanceItemsForWidget(
        groups: List<HeaderBalanceSourceGroup>,
        config: BalanceWidgetConfig?
    ): List<HeaderBalanceOptionItem> {
        val allItems = groups.flatMap { it.items }
        if (allItems.isEmpty()) return emptyList()
        if (config == null || config.useAllSources || config.selectedKeys.isEmpty()) {
            return groups.flatMap { group ->
                val meaningful = group.items.filter { item ->
                    item.metric == HeaderBalanceMetric.MAIN ||
                        (item.fullValue.isNotBlank() && item.fullValue != "—")
                }
                meaningful.ifEmpty { group.items.take(1) }
            }
        }
        val selected = allItems.filter { it.key in config.selectedKeys }
        return if (selected.isNotEmpty()) selected else allItems.filter { it.metric == HeaderBalanceMetric.MAIN }
    }
}
