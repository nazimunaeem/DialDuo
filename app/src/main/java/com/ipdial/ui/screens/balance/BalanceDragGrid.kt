package com.ipdial.ui.screens.balance

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * Orders [currentKeys] according to [savedOrder], keeping any newly added keys
 * appended at the end in their original order.
 */
fun mergeBalanceCardOrder(
    currentKeys: List<String>,
    savedOrder: List<String>
): List<String> {
    if (currentKeys.isEmpty()) return emptyList()
    if (savedOrder.isEmpty()) return currentKeys
    val currentSet = currentKeys.toHashSet()
    val ordered = ArrayList<String>(currentKeys.size)
    val seen = HashSet<String>(currentKeys.size)
    for (key in savedOrder) {
        if (key in currentSet && seen.add(key)) {
            ordered.add(key)
        }
    }
    for (key in currentKeys) {
        if (seen.add(key)) {
            ordered.add(key)
        }
    }
    return ordered
}

/**
 * Moves [fromKey] to the position currently occupied by [toKey] in [order].
 */
fun moveCardKey(
    order: List<String>,
    fromKey: String,
    toKey: String
): List<String> {
    if (fromKey == toKey) return order
    val fromIdx = order.indexOf(fromKey)
    val toIdx = order.indexOf(toKey)
    if (fromIdx < 0 || toIdx < 0) return order
    val next = order.toMutableList()
    val moved = next.removeAt(fromIdx)
    next.add(toIdx, moved)
    return next
}

@Composable
fun <T> BalanceTwoColumnDragGrid(
    items: List<T>,
    keyOf: (T) -> String,
    onOrderCommitted: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    horizontalSpacing: Dp = 10.dp,
    verticalSpacing: Dp = 10.dp,
    itemContent: @Composable (item: T, isDragging: Boolean, modifier: Modifier) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val itemByKey = remember(items) { items.associateBy(keyOf) }
    val incomingKeys = remember(items) { items.map(keyOf) }

    var localOrder by remember { mutableStateOf(incomingKeys) }
    var draggedKey by remember { mutableStateOf<String?>(null) }
    var pointerInGrid by remember { mutableStateOf(Offset.Zero) }
    var touchOffsetInCard by remember { mutableStateOf(Offset.Zero) }
    var lastSwapTargetKey by remember { mutableStateOf<String?>(null) }
    var lastSwapPointer by remember { mutableStateOf(Offset.Zero) }

    var gridCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val slotBounds = remember { mutableStateMapOf<String, Rect>() }

    val latestOnOrderCommitted by rememberUpdatedState(onOrderCommitted)
    val latestLocalOrder by rememberUpdatedState(localOrder)

    LaunchedEffect(incomingKeys) {
        if (draggedKey == null) {
            localOrder = incomingKeys
            slotBounds.keys.retainAll(incomingKeys.toHashSet())
        }
    }

    val orderedItems = remember(localOrder, itemByKey) {
        localOrder.mapNotNull { itemByKey[it] }
    }
    val rows = remember(orderedItems) { orderedItems.chunked(2) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { gridCoords = it },
        verticalArrangement = Arrangement.spacedBy(verticalSpacing)
    ) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(horizontalSpacing)
            ) {
                rowItems.forEach { item ->
                    val key = keyOf(item)
                    val isDragging = draggedKey == key
                    val currentSlotTopLeft = slotBounds[key]?.topLeft
                    val translation = if (isDragging && currentSlotTopLeft != null) {
                        (pointerInGrid - touchOffsetInCard) - currentSlotTopLeft
                    } else {
                        Offset.Zero
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .zIndex(if (isDragging) 10f else 0f)
                            .onGloballyPositioned { coords ->
                                val root = gridCoords
                                if (root != null && root.isAttached && coords.isAttached) {
                                    slotBounds[key] = root.localBoundingBoxOf(coords, clipBounds = false)
                                }
                            }
                            .graphicsLayer {
                                translationX = translation.x
                                translationY = translation.y
                                scaleX = if (isDragging) 1.04f else 1f
                                scaleY = if (isDragging) 1.04f else 1f
                                alpha = if (draggedKey != null && !isDragging) 0.92f else 1f
                            }
                            .pointerInput(key) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { localOffset ->
                                        val startRect = slotBounds[key] ?: return@detectDragGesturesAfterLongPress
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        draggedKey = key
                                        touchOffsetInCard = localOffset
                                        pointerInGrid = startRect.topLeft + localOffset
                                        lastSwapTargetKey = null
                                        lastSwapPointer = pointerInGrid
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        if (draggedKey != key) return@detectDragGesturesAfterLongPress
                                        pointerInGrid += dragAmount

                                        val currentOrder = latestLocalOrder
                                        val hovered = slotBounds.entries.firstOrNull { (otherKey, rect) ->
                                            otherKey != key &&
                                                otherKey in currentOrder &&
                                                rect.contains(pointerInGrid)
                                        }?.key

                                        if (hovered != null) {
                                            val movedEnoughSinceLastSwap =
                                                hovered != lastSwapTargetKey ||
                                                    (pointerInGrid - lastSwapPointer).getDistance() > 28f
                                            if (movedEnoughSinceLastSwap) {
                                                val updated = moveCardKey(currentOrder, key, hovered)
                                                if (updated != currentOrder) {
                                                    localOrder = updated
                                                    lastSwapTargetKey = hovered
                                                    lastSwapPointer = pointerInGrid
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        if (draggedKey == key) {
                                            draggedKey = null
                                            lastSwapTargetKey = null
                                            latestOnOrderCommitted(latestLocalOrder)
                                        }
                                    },
                                    onDragCancel = {
                                        if (draggedKey == key) {
                                            draggedKey = null
                                            lastSwapTargetKey = null
                                            latestOnOrderCommitted(latestLocalOrder)
                                        }
                                    }
                                )
                            }
                    ) {
                        itemContent(item, isDragging, Modifier.fillMaxHeight())
                    }
                }

                if (rowItems.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
