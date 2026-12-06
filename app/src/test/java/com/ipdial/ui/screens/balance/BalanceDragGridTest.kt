package com.ipdial.ui.screens.balance

import org.junit.Assert.assertEquals
import org.junit.Test

class BalanceDragGridTest {

    @Test
    fun mergeBalanceCardOrder_preservesSavedOrderAndAppendsNewKeys() {
        val current = listOf("cirkle:01600000001", "banglalink", "teletalk:01500000001", "cirkle:01600000002")
        val saved = listOf("teletalk:01500000001", "cirkle:01600000001")

        val merged = mergeBalanceCardOrder(current, saved)
        assertEquals(
            listOf("teletalk:01500000001", "cirkle:01600000001", "banglalink", "cirkle:01600000002"),
            merged
        )
    }

    @Test
    fun mergeBalanceCardOrder_dropsRemovedKeysCleanly() {
        val current = listOf("banglalink", "teletalk:01500000001")
        val saved = listOf("cirkle:01600000001", "teletalk:01500000001", "banglalink")

        val merged = mergeBalanceCardOrder(current, saved)
        assertEquals(listOf("teletalk:01500000001", "banglalink"), merged)
    }

    @Test
    fun moveCardKey_reordersAcrossGridRowsAndColumns() {
        val initial = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), moveCardKey(initial, fromKey = "a", toKey = "c"))
        assertEquals(listOf("d", "a", "b", "c"), moveCardKey(initial, fromKey = "d", toKey = "a"))
        assertEquals(initial, moveCardKey(initial, fromKey = "missing", toKey = "a"))
    }

    @Test
    fun mergeAndMove_supportsUnifiedSimAndSipCardsWithoutSeparation() {
        val current = listOf("cirkle:01700000001", "banglalink", "sip:acc1", "sip:acc2")
        val saved = listOf("sip:acc2", "banglalink", "cirkle:01700000001")
        val merged = mergeBalanceCardOrder(current, saved)
        assertEquals(listOf("sip:acc2", "banglalink", "cirkle:01700000001", "sip:acc1"), merged)
        assertEquals(
            listOf("banglalink", "sip:acc2", "cirkle:01700000001", "sip:acc1"),
            moveCardKey(merged, fromKey = "sip:acc2", toKey = "banglalink")
        )
    }
}
