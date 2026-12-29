package com.kleargallery.core.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Right-edge draggable fast-scroller with a floating month/year bubble for large photo grids.
 */
@Composable
fun BoxScope.GridFastScroller(
    gridState: LazyGridState,
    itemCount: Int,
    labelForIndex: (Int) -> String,
    modifier: Modifier = Modifier,
) {
    if (itemCount < 30) return

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val thumbHeightPx = with(density) { 44.dp.toPx() }
    var trackHeightPx by remember { mutableIntStateOf(1) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var showHandle by remember { mutableStateOf(false) }

    val isScrolling = gridState.isScrollInProgress

    LaunchedEffect(isScrolling, isDragging) {
        if (isScrolling || isDragging) {
            showHandle = true
        } else {
            delay(1400L)
            showHandle = false
        }
    }

    val scrollFraction = if (isDragging) {
        dragFraction
    } else {
        val visibleCount = gridState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
        val maxFirst = (itemCount - visibleCount).coerceAtLeast(1)
        (gridState.firstVisibleItemIndex.toFloat() / maxFirst.toFloat()).coerceIn(0f, 1f)
    }

    val usableHeight = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
    val thumbOffsetY = (scrollFraction * usableHeight).roundToInt()

    val currentIndex = if (isDragging) {
        (dragFraction * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
    } else {
        gridState.firstVisibleItemIndex.coerceIn(0, itemCount - 1)
    }
    val bubbleLabel = labelForIndex(currentIndex)

    Box(
        modifier = modifier
            .align(Alignment.CenterEnd)
            .fillMaxHeight()
            .width(36.dp)
            .onSizeChanged { trackHeightPx = it.height.coerceAtLeast(1) }
            .pointerInput(itemCount) {
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        dragFraction = ((offset.y - thumbHeightPx / 2f) / usableHeight).coerceIn(0f, 1f)
                        val target = (dragFraction * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
                        scope.launch { gridState.scrollToItem(target) }
                    },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        dragFraction = ((change.position.y - thumbHeightPx / 2f) / usableHeight).coerceIn(0f, 1f)
                        val target = (dragFraction * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
                        scope.launch { gridState.scrollToItem(target) }
                    },
                )
            },
    ) {
        AnimatedVisibility(
            visible = showHandle || isDragging,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(x = 0, y = thumbOffsetY) },
        ) {
            Box(
                modifier = Modifier
                    .padding(end = 4.dp)
                    .size(width = if (isDragging) 14.dp else 8.dp, height = 44.dp)
                    .background(
                        color = if (isDragging) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                        },
                        shape = RoundedCornerShape(999.dp),
                    ),
            )
        }
    }

    AnimatedVisibility(
        visible = isDragging && bubbleLabel.isNotBlank(),
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .align(Alignment.TopEnd)
            .offset { IntOffset(x = -with(density) { 48.dp.roundToPx() }, y = thumbOffsetY) },
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = RoundedCornerShape(14.dp),
            shadowElevation = 4.dp,
        ) {
            Text(
                text = bubbleLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}
