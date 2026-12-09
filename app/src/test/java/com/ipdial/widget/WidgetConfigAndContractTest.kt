package com.ipdial.widget

import com.ipdial.data.model.HeaderBalanceMetric
import com.ipdial.data.model.HeaderBalanceOptionItem
import com.ipdial.data.model.HeaderBalanceSourceGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetConfigAndContractTest {

    @Test
    fun customContactConfig_roundTripsThroughJson() {
        val cfg = CustomContactWidgetConfig(
            appWidgetId = 42,
            name = "Mom",
            phoneNumber = "+8801711223344",
            photoUri = "content://contacts/photo/7",
            lineId = "sim_1",
            lineLabel = "SIM 1"
        )
        val encoded = WidgetConfigStore.encodeCustomContactConfig(cfg)
        val decoded = WidgetConfigStore.decodeCustomContactConfig(encoded, fallbackId = 99)
        assertEquals(cfg, decoded)

        val invalid = WidgetConfigStore.encodeCustomContactConfig(cfg.copy(phoneNumber = "  "))
        assertNull(WidgetConfigStore.decodeCustomContactConfig(invalid, fallbackId = 99))
    }

    @Test
    fun balanceConfig_roundTripsAndFiltersSourcesProperly() {
        val cfg = BalanceWidgetConfig(
            appWidgetId = 15,
            selectedKeys = setOf("gp:017:MAIN", "sip:acc1:MAIN"),
            useAllSources = false
        )
        val encoded = WidgetConfigStore.encodeBalanceConfig(cfg)
        val decoded = WidgetConfigStore.decodeBalanceConfig(encoded, fallbackId = 0)!!
        assertEquals(15, decoded.appWidgetId)
        assertFalse(decoded.useAllSources)
        assertEquals(setOf("gp:017:MAIN", "sip:acc1:MAIN"), decoded.selectedKeys)

        val groups = listOf(
            HeaderBalanceSourceGroup(
                sourceId = "gp:017",
                title = "Grameenphone",
                shortTag = "GP",
                subtitle = "01711000000",
                accentHex = 0xFF0078D4,
                isSim = true,
                items = listOf(
                    HeaderBalanceOptionItem("gp:017:MAIN", "gp:017", "Grameenphone", "GP", HeaderBalanceMetric.MAIN, "৳120.00", "৳120", 0xFF0078D4, true),
                    HeaderBalanceOptionItem("gp:017:DATA", "gp:017", "Grameenphone", "GP", HeaderBalanceMetric.DATA, "2.5 GB", "2.5G", 0xFF0078D4, true),
                    HeaderBalanceOptionItem("gp:017:SMS", "gp:017", "Grameenphone", "GP", HeaderBalanceMetric.SMS, "—", "—", 0xFF0078D4, true)
                )
            ),
            HeaderBalanceSourceGroup(
                sourceId = "sip:acc1",
                title = "Office SIP",
                shortTag = "OFF",
                subtitle = "100@pbx",
                accentHex = 0xFF0E9F6E,
                isSim = false,
                items = listOf(
                    HeaderBalanceOptionItem("sip:acc1:MAIN", "sip:acc1", "Office SIP", "OFF", HeaderBalanceMetric.MAIN, "$12.50", "$12.5", 0xFF0E9F6E, false)
                )
            )
        )

        val selectedOnly = WidgetConfigStore.filterBalanceItemsForWidget(groups, decoded)
        assertEquals(listOf("gp:017:MAIN", "sip:acc1:MAIN"), selectedOnly.map { it.key })

        // useAllSources keeps MAIN and populated metrics while skipping blank "—" non-MAIN placeholders
        val allMeaningful = WidgetConfigStore.filterBalanceItemsForWidget(groups, null)
        assertEquals(listOf("gp:017:MAIN", "gp:017:DATA", "sip:acc1:MAIN"), allMeaningful.map { it.key })
    }

    @Test
    fun avatarInitials_contractActions_andTimestampFormattingWork() {
        assertEquals("AM", WidgetAvatarRenderer.extractInitials("Alice Morgan"))
        assertEquals("JO", WidgetAvatarRenderer.extractInitials("John"))
        assertEquals("?", WidgetAvatarRenderer.extractInitials("   "))

        assertTrue(WidgetContract.isWidgetAction(WidgetContract.ACTION_WIDGET_CALL))
        assertTrue(WidgetContract.isWidgetAction(WidgetContract.ACTION_WIDGET_OPEN_SCHEDULER))
        assertTrue(WidgetContract.isWidgetAction(WidgetContract.ACTION_WIDGET_OPEN_BALANCE))
        assertFalse(WidgetContract.isWidgetAction(WidgetContract.ACTION_WIDGET_REFRESH_BALANCES))
        assertFalse(WidgetContract.isWidgetAction(null))

        assertEquals("Cached", WidgetDataLoader.formatUpdatedTimestamp(0L))
        val formatted = WidgetDataLoader.formatUpdatedTimestamp(1_700_000_000_000L)
        assertNotNull(formatted)
        assertTrue(formatted.startsWith("Updated "))
    }
}
