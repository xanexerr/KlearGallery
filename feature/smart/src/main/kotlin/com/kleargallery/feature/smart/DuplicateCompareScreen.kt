package com.kleargallery.feature.smart

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.kleargallery.core.model.MediaItem
import com.kleargallery.core.ui.components.MediaGridTile
import com.kleargallery.core.ui.util.formatDateTime
import com.kleargallery.core.ui.util.formatFileSize
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicateCompareScreen(
    groupId: Long,
    initialMediaId: Long,
    viewModel: SmartCleanViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val group = remember(state.duplicateGroups, groupId) {
        state.duplicateGroups.firstOrNull { it.groupId == groupId }
    }

    if (group == null || group.items.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("No photos in this group", color = Color.White)
                Spacer(modifier = Modifier.height(12.dp))
                Button(onClick = onBack) { Text("Back") }
            }
        }
        return
    }

    val items = group.items
    val initialIndex = remember(groupId, initialMediaId, items) {
        items.indexOfFirst { it.mediaId == initialMediaId }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialIndex, pageCount = { items.size })
    val filmstripState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Default selection: mark all non-best photos for trash, keep best photo.
    var markedForTrash by remember(groupId) {
        mutableStateOf(
            items.filter { it.mediaId != group.bestMediaId }.map { it.mediaId }.toSet(),
        )
    }

    var currentZoomScale by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(pagerState.currentPage) {
        currentZoomScale = 1f
        filmstripState.animateScrollToItem(pagerState.currentPage)
    }

    val currentItem = items[pagerState.currentPage.coerceIn(0, items.lastIndex)]
    val isCurrentBest = currentItem.mediaId == group.bestMediaId
    val isCurrentMarkedTrash = currentItem.mediaId in markedForTrash
    val trashBytes = items.filter { it.mediaId in markedForTrash }.sumOf { it.sizeBytes }

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = 0.75f),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Compare ${pagerState.currentPage + 1} / ${items.size}",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (isCurrentBest) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .background(Color(0xFF00897B), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Star,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "BEST",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF101414).copy(alpha = 0.95f))
                    .navigationBarsPadding()
                    .padding(top = 10.dp, bottom = 12.dp),
            ) {
                // Current photo metadata & Keep/Trash toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${currentItem.width}×${currentItem.height} • ${formatFileSize(currentItem.sizeBytes)}" +
                                (currentItem.blurScore?.let { " • Sharp ${it.toInt()}" } ?: ""),
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = "${currentItem.displayName} • ${formatDateTime(currentItem.dateTakenMs)}",
                            color = Color.White.copy(alpha = 0.7f),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = {
                            markedForTrash = if (isCurrentMarkedTrash) {
                                markedForTrash - currentItem.mediaId
                            } else {
                                markedForTrash + currentItem.mediaId
                            }
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (isCurrentMarkedTrash) {
                                Color(0xFFD32F2F)
                            } else {
                                Color(0xFF2E7D32)
                            },
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(
                            imageVector = if (isCurrentMarkedTrash) Icons.Filled.Delete else Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isCurrentMarkedTrash) "Trash" else "Keep")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Thumbnail filmstrip for instant jumping
                LazyRow(
                    state = filmstripState,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(items, key = { _, item -> item.mediaId }) { index, item ->
                        val isSelected = index == pagerState.currentPage
                        val isTrashed = item.mediaId in markedForTrash
                        val isBest = item.mediaId == group.bestMediaId
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) Color.White else Color.White.copy(alpha = 0.25f),
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .clickable {
                                    scope.launch { pagerState.animateScrollToPage(index) }
                                },
                        ) {
                            MediaGridTile(
                                item = item,
                                badgeText = if (isBest) "BEST" else null,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(3.dp)
                                    .size(18.dp)
                                    .background(
                                        color = if (isTrashed) Color(0xFFD32F2F) else Color(0xFF2E7D32),
                                        shape = CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (isTrashed) Icons.Filled.Delete else Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(11.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Apply button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (markedForTrash.isEmpty()) {
                            "Keep all ${items.size} photos"
                        } else {
                            "Queue ${markedForTrash.size} for trash • Save ${formatFileSize(trashBytes)}"
                        },
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        onClick = {
                            val keepIds = items.filter { it.mediaId !in markedForTrash }.map { it.mediaId }
                            val trashIds = items.filter { it.mediaId in markedForTrash }.map { it.mediaId }
                            viewModel.applyDuplicateSelection(keepIds = keepIds, trashIds = trashIds)
                            onBack()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (markedForTrash.isNotEmpty()) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        ),
                    ) {
                        Text(if (markedForTrash.isNotEmpty()) "Apply (${markedForTrash.size})" else "Keep All")
                    }
                }
            }
        },
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = currentZoomScale <= 1.05f,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) { page ->
            val media = items[page]
            ZoomableComparePage(
                item = media,
                isActivePage = page == pagerState.currentPage,
                onScaleChanged = { newScale ->
                    if (page == pagerState.currentPage) {
                        currentZoomScale = newScale
                    }
                },
            )
        }
    }
}

@Composable
private fun ZoomableComparePage(
    item: MediaItem,
    isActivePage: Boolean,
    onScaleChanged: (Float) -> Unit,
) {
    val context = LocalContext.current
    var scale by remember(item.mediaId) { mutableFloatStateOf(1f) }
    var offset by remember(item.mediaId) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(isActivePage) {
        if (!isActivePage && scale != 1f) {
            scale = 1f
            offset = Offset.Zero
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(item.mediaId) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                        onScaleChanged(scale)
                    },
                )
            }
            .pointerInput(item.mediaId) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        if (pointerCount >= 2 || scale > 1.05f) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val newScale = (scale * zoom).coerceIn(1f, 5f)
                            scale = newScale
                            offset = if (newScale > 1.05f) offset + pan else Offset.Zero
                            onScaleChanged(newScale)
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(item.contentUri)
                .build(),
            contentDescription = item.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}
