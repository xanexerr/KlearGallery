package com.kleargallery.core.ui.components

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Long-press and drag range multi-selection for [LazyVerticalGrid] with edge auto-scroll.
 *
 * Starts by selecting only the long-pressed item; range dragging activates once the pointer
 * moves past the deadzone so a stationary long-press does not pick up neighbors.
 */
@Composable
fun <T> Modifier.photoGridDragSelect(
    gridState: LazyGridState,
    items: List<T>,
    selectedIds: Set<Long>,
    idOf: (T) -> Long?,
    onSelectionChange: (Set<Long>) -> Unit,
): Modifier {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val edgeThresholdPx = with(density) { 72.dp.toPx() }
    val maxScrollSpeedPx = with(density) { 20.dp.toPx() }
    val dragDeadzonePx = with(density) { 16.dp.toPx() }

    val currentItems by rememberUpdatedState(items)
    val currentSelectedIds by rememberUpdatedState(selectedIds)
    val currentOnSelectionChange by rememberUpdatedState(onSelectionChange)

    var isDragging by remember { mutableStateOf(false) }
    var hasMovedPastDeadzone by remember { mutableStateOf(false) }
    var anchorIndex by remember { mutableStateOf(-1) }
    var selectMode by remember { mutableStateOf(true) }
    var initialSelection by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var dragStartPointer by remember { mutableStateOf(Offset.Zero) }
    var lastPointer by remember { mutableStateOf(Offset.Zero) }
    var autoScrollSpeed by remember { mutableFloatStateOf(0f) }

    fun applyRangeTo(targetIndex: Int) {
        val list = currentItems
        if (anchorIndex !in list.indices || targetIndex !in list.indices) return
        val start = min(anchorIndex, targetIndex)
        val end = max(anchorIndex, targetIndex)
        val rangeIds = buildList(end - start + 1) {
            for (i in start..end) {
                idOf(list[i])?.let { add(it) }
            }
        }
        val updated = if (selectMode) {
            initialSelection + rangeIds
        } else {
            initialSelection - rangeIds.toSet()
        }
        currentOnSelectionChange(updated)
    }

    LaunchedEffect(isDragging, hasMovedPastDeadzone, autoScrollSpeed) {
        while (isDragging && hasMovedPastDeadzone && autoScrollSpeed != 0f) {
            gridState.scrollBy(autoScrollSpeed)
            hitTestItemIndex(gridState, lastPointer, allowNearestFallback = true)?.let { idx ->
                applyRangeTo(idx)
            }
            delay(16L)
        }
    }

    return this.pointerInput(gridState) {
        detectDragGesturesAfterLongPress(
            onDragStart = { offset ->
                // Direct hit only on long-press start so pressing gutters/headers never triggers a random item.
                val hitIndex = hitTestItemIndex(gridState, offset, allowNearestFallback = false)
                    ?: return@detectDragGesturesAfterLongPress
                val list = currentItems
                if (hitIndex !in list.indices) return@detectDragGesturesAfterLongPress
                val anchorId = idOf(list[hitIndex]) ?: return@detectDragGesturesAfterLongPress

                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                isDragging = true
                hasMovedPastDeadzone = false
                anchorIndex = hitIndex
                dragStartPointer = offset
                lastPointer = offset
                initialSelection = currentSelectedIds
                selectMode = anchorId !in initialSelection
                applyRangeTo(hitIndex)
            },
            onDrag = { change, _ ->
                if (!isDragging) return@detectDragGesturesAfterLongPress
                change.consume()
                val pos = change.position
                lastPointer = pos

                if (!hasMovedPastDeadzone) {
                    val movedDist = hypot(pos.x - dragStartPointer.x, pos.y - dragStartPointer.y)
                    if (movedDist < dragDeadzonePx) {
                        return@detectDragGesturesAfterLongPress
                    }
                    hasMovedPastDeadzone = true
                }

                hitTestItemIndex(gridState, pos, allowNearestFallback = true)?.let { idx ->
                    applyRangeTo(idx)
                }

                val viewportHeight = gridState.layoutInfo.viewportSize.height.toFloat()
                autoScrollSpeed = when {
                    pos.y < edgeThresholdPx -> {
                        val factor = ((edgeThresholdPx - pos.y) / edgeThresholdPx).coerceIn(0f, 1f)
                        -maxScrollSpeedPx * factor
                    }
                    viewportHeight > 0f && pos.y > viewportHeight - edgeThresholdPx -> {
                        val factor = ((pos.y - (viewportHeight - edgeThresholdPx)) / edgeThresholdPx).coerceIn(0f, 1f)
                        maxScrollSpeedPx * factor
                    }
                    else -> 0f
                }
            },
            onDragEnd = {
                isDragging = false
                hasMovedPastDeadzone = false
                autoScrollSpeed = 0f
                anchorIndex = -1
            },
            onDragCancel = {
                isDragging = false
                hasMovedPastDeadzone = false
                autoScrollSpeed = 0f
                anchorIndex = -1
            },
        )
    }
}

private fun hitTestItemIndex(
    gridState: LazyGridState,
    pointer: Offset,
    allowNearestFallback: Boolean,
): Int? {
    val layoutInfo = gridState.layoutInfo
    val visible = layoutInfo.visibleItemsInfo
    if (visible.isEmpty()) return null

    val topPad = layoutInfo.beforeContentPadding

    // Direct hit check
    visible.firstOrNull { item ->
        val top = item.offset.y + topPad
        pointer.x >= item.offset.x &&
            pointer.x <= item.offset.x + item.size.width &&
            pointer.y >= top &&
            pointer.y <= top + item.size.height
    }?.let { return it.index }

    if (!allowNearestFallback) return null

    // Fallback to nearest tile center while actively dragging across gutters.
    var bestItem: LazyGridItemInfo? = null
    var bestDist = Float.MAX_VALUE
    for (item in visible) {
        val cx = item.offset.x + item.size.width / 2f
        val cy = item.offset.y + topPad + item.size.height / 2f
        val dist = hypot(pointer.x - cx, pointer.y - cy)
        if (dist < bestDist) {
            bestDist = dist
            bestItem = item
        }
    }
    return bestItem?.index
}
