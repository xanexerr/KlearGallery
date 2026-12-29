package com.kleargallery.feature.clean

import android.app.Activity
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.kleargallery.core.model.MediaItem
import com.kleargallery.core.model.MediaType
import com.kleargallery.core.ui.components.AlbumPickerBottomSheet
import com.kleargallery.core.ui.components.MediaGridTile
import com.kleargallery.core.ui.components.photoGridDragSelect
import com.kleargallery.core.ui.util.formatDateTime
import com.kleargallery.core.ui.util.formatDuration
import com.kleargallery.core.ui.util.formatFileSize
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.media3.common.MediaItem as Media3Item

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeCleanScreen(
    viewModel: CleanViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showTrashSheet by remember { mutableStateOf(false) }
    var albumTargetItem by remember { mutableStateOf<MediaItem?>(null) }
    var pendingIdsForIntent by remember { mutableStateOf<List<Long>>(emptyList()) }
    var pendingMoveDelete by remember { mutableStateOf<Pair<List<Long>, String>?>(null) }

    val trashLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val approved = result.resultCode == Activity.RESULT_OK
        viewModel.onTrashRequestResult(approved, pendingIdsForIntent)
        pendingIdsForIntent = emptyList()
    }

    val moveDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val approved = result.resultCode == Activity.RESULT_OK
        val pending = pendingMoveDelete
        if (pending != null) {
            viewModel.onMoveDeleteResult(approved, pending.first, pending.second)
            pendingMoveDelete = null
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is CleanEvent.LaunchTrashIntent -> {
                    pendingIdsForIntent = event.mediaIds
                    trashLauncher.launch(IntentSenderRequest.Builder(event.intentSender).build())
                }
                is CleanEvent.LaunchMoveDeleteIntent -> {
                    pendingMoveDelete = event.mediaIds to event.albumName
                    moveDeleteLauncher.launch(IntentSenderRequest.Builder(event.intentSender).build())
                }
                is CleanEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
            }
        }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Swipe Clean") },
                actions = {
                    if (state.pendingTrash.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = { showTrashSheet = true },
                            modifier = Modifier.padding(end = 12.dp),
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("${state.pendingTrash.size} • ${formatFileSize(state.pendingTrashBytes)}")
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Scope mode selector: All / Month / Album
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = state.scopeMode == CleanScopeMode.ALL,
                    onClick = { viewModel.setScopeMode(CleanScopeMode.ALL) },
                    shape = SegmentedButtonDefaults.itemShape(0, 3),
                ) { Text("All") }
                SegmentedButton(
                    selected = state.scopeMode == CleanScopeMode.BY_MONTH,
                    onClick = { viewModel.setScopeMode(CleanScopeMode.BY_MONTH) },
                    shape = SegmentedButtonDefaults.itemShape(1, 3),
                ) { Text("Month") }
                SegmentedButton(
                    selected = state.scopeMode == CleanScopeMode.BY_ALBUM,
                    onClick = { viewModel.setScopeMode(CleanScopeMode.BY_ALBUM) },
                    shape = SegmentedButtonDefaults.itemShape(2, 3),
                ) { Text("Album") }
            }

            if (state.buckets.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(state.buckets, key = { it.key }) { bucket ->
                        FilterChip(
                            selected = bucket.key == state.selectedBucketKey,
                            onClick = { viewModel.selectBucket(bucket.key) },
                            label = { Text("${bucket.label} (${bucket.unreviewedCount})") },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            val progress = if (state.scopeTotalCount > 0) {
                state.reviewedInScopeCount.toFloat() / state.scopeTotalCount.toFloat()
            } else {
                1f
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${state.unreviewedQueue.size} left • ← Trash • ↑ Album • → Keep",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "${state.reviewedInScopeCount}/${state.scopeTotalCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp)),
            )

            Spacer(modifier = Modifier.height(10.dp))

            val currentItem = state.unreviewedQueue.firstOrNull()
            if (currentItem == null) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(56.dp),
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("All caught up!", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            if (state.sessionKeptCount + state.sessionTrashedCount > 0) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "This session: Kept ${state.sessionKeptCount} • Queued ${state.sessionTrashedCount} • Saved ${formatFileSize(state.sessionReclaimedBytes)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            if (state.pendingTrash.isNotEmpty()) {
                                Button(onClick = { viewModel.requestClearTrashItems() }) {
                                    Text(
                                        "Clear Recycle Bin (${state.pendingTrash.size} • ${formatFileSize(state.pendingTrashBytes)})",
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                SwipeablePhotoCard(
                    item = currentItem,
                    onSwipeLeft = { viewModel.queueTrash(currentItem) },
                    onSwipeRight = { viewModel.keep(currentItem) },
                    onSwipeUp = { albumTargetItem = currentItem },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledIconButton(
                        onClick = { viewModel.queueTrash(currentItem) },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        modifier = Modifier.size(60.dp),
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = "Trash", modifier = Modifier.size(26.dp))
                    }

                    FilledIconButton(
                        onClick = viewModel::undoLast,
                        enabled = state.canUndo,
                        modifier = Modifier.size(46.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                    }

                    FilledIconButton(
                        onClick = { albumTargetItem = currentItem },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                        modifier = Modifier.size(46.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = "Move to album")
                    }

                    FilledIconButton(
                        onClick = { viewModel.keep(currentItem) },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        modifier = Modifier.size(60.dp),
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = "Keep", modifier = Modifier.size(26.dp))
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    albumTargetItem?.let { item ->
        AlbumPickerBottomSheet(
            itemCount = 1,
            albums = state.albums,
            onConfirm = { albumName, move ->
                viewModel.moveOrCopyToAlbumAndKeep(item, albumName, move)
                albumTargetItem = null
            },
            onDismiss = { albumTargetItem = null },
        )
    }

    if (showTrashSheet) {
        var selectedTrashIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
        val isSelectingTrash = selectedTrashIds.isNotEmpty()
        val selectedTrashItems = remember(state.pendingTrash, selectedTrashIds) {
            state.pendingTrash.filter { it.mediaId in selectedTrashIds }
        }
        val selectedTrashBytes = remember(selectedTrashItems) {
            selectedTrashItems.sumOf { it.sizeBytes }
        }
        val trashGridState = rememberLazyGridState()

        ModalBottomSheet(
            onDismissRequest = {
                selectedTrashIds = emptySet()
                showTrashSheet = false
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    contentAlignment = Alignment.Center,
                ) {
                if (isSelectingTrash) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { selectedTrashIds = emptySet() }) {
                                Icon(Icons.Filled.Close, contentDescription = "Cancel selection")
                            }
                            Column {
                                Text(
                                    "${selectedTrashIds.size} selected",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    formatFileSize(selectedTrashBytes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = {
                                    val allIds = state.pendingTrash.map { it.mediaId }.toSet()
                                    selectedTrashIds = if (selectedTrashIds.size == allIds.size) emptySet() else allIds
                                },
                            ) {
                                Icon(Icons.Filled.SelectAll, contentDescription = "Select all")
                            }
                            FilledTonalButton(
                                onClick = {
                                    val ids = selectedTrashIds.toList()
                                    selectedTrashIds = emptySet()
                                    viewModel.restoreBulkFromTrashQueue(ids)
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text("Restore")
                            }
                            Button(
                                onClick = {
                                    val toClear = selectedTrashItems
                                    selectedTrashIds = emptySet()
                                    showTrashSheet = false
                                    viewModel.requestClearTrashItems(toClear)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text("Clear")
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Recycle Bin (${state.pendingTrash.size})", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Reclaim ${formatFileSize(state.pendingTrashBytes)} • Tap to restore, hold & drag",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                showTrashSheet = false
                                viewModel.requestClearTrashItems()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        ) {
                            Text("Clear")
                        }
                    }
                }
                }
                Spacer(modifier = Modifier.height(12.dp))
                LazyVerticalGrid(
                    state = trashGridState,
                    columns = GridCells.Fixed(4),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .height(340.dp)
                        .photoGridDragSelect(
                            gridState = trashGridState,
                            items = state.pendingTrash,
                            selectedIds = selectedTrashIds,
                            idOf = { it.mediaId },
                            onSelectionChange = { selectedTrashIds = it },
                        ),
                ) {
                    items(state.pendingTrash, key = { it.mediaId }) { item ->
                        val isSelected = item.mediaId in selectedTrashIds
                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    if (isSelectingTrash) {
                                        selectedTrashIds = if (isSelected) {
                                            selectedTrashIds - item.mediaId
                                        } else {
                                            selectedTrashIds + item.mediaId
                                        }
                                    } else {
                                        viewModel.restoreFromTrashQueue(item.mediaId)
                                    }
                                },
                        ) {
                            MediaGridTile(
                                item = item,
                                selectionMode = isSelectingTrash,
                                isSelected = isSelected,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (!isSelectingTrash) {
                                Icon(
                                    imageVector = Icons.Filled.RestoreFromTrash,
                                    contentDescription = "Restore",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                        .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                                        .padding(3.dp)
                                        .size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwipeablePhotoCard(
    item: MediaItem,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
    onSwipeUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val offsetX = remember(item.mediaId) { Animatable(0f) }
    val offsetY = remember(item.mediaId) { Animatable(0f) }
    val swipeThresholdX = 240f
    val swipeThresholdY = 200f

    Card(
        shape = RoundedCornerShape(24.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        modifier = modifier
            .graphicsLayer {
                translationX = offsetX.value
                translationY = offsetY.value.coerceAtMost(40f)
                rotationZ = (offsetX.value / 35f).coerceIn(-14f, 14f)
            }
            .pointerInput(item.mediaId) {
                detectDragGestures(
                    onDragEnd = {
                        scope.launch {
                            when {
                                offsetY.value <= -swipeThresholdY && abs(offsetY.value) > abs(offsetX.value) -> {
                                    offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                    offsetY.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                                    onSwipeUp()
                                }
                                offsetX.value <= -swipeThresholdX -> {
                                    offsetX.animateTo(-1200f)
                                    onSwipeLeft()
                                }
                                offsetX.value >= swipeThresholdX -> {
                                    offsetX.animateTo(1200f)
                                    onSwipeRight()
                                }
                                else -> {
                                    launch { offsetX.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                    launch { offsetY.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                }
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            launch { offsetX.animateTo(0f) }
                            launch { offsetY.animateTo(0f) }
                        }
                    },
                ) { change, dragAmount ->
                    change.consume()
                    scope.launch {
                        offsetX.snapTo(offsetX.value + dragAmount.x)
                        offsetY.snapTo((offsetY.value + dragAmount.y).coerceAtMost(40f))
                    }
                }
            },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (item.mediaType == MediaType.VIDEO) {
                SwipeCardVideoSurface(
                    item = item,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(item.contentUri)
                        .size(1080)
                        .build(),
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            val isUpDominant = offsetY.value < -30f && abs(offsetY.value) > abs(offsetX.value)
            if (isUpDominant) {
                val upAlpha = (abs(offsetY.value) / swipeThresholdY).coerceIn(0f, 0.85f)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF00897B).copy(alpha = upAlpha * 0.35f)),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Text(
                        text = "ALBUM",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier
                            .padding(24.dp)
                            .background(Color(0xFF00897B).copy(alpha = upAlpha), RoundedCornerShape(10.dp))
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            } else {
                val alpha = (abs(offsetX.value) / swipeThresholdX).coerceIn(0f, 0.85f)
                if (offsetX.value < -20f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFFD32F2F).copy(alpha = alpha * 0.35f)),
                        contentAlignment = Alignment.TopEnd,
                    ) {
                        Text(
                            text = "TRASH",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier
                                .padding(24.dp)
                                .background(Color(0xFFD32F2F).copy(alpha = alpha), RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                } else if (offsetX.value > 20f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF2E7D32).copy(alpha = alpha * 0.35f)),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        Text(
                            text = "KEEP",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier
                                .padding(24.dp)
                                .background(Color(0xFF2E7D32).copy(alpha = alpha), RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    text = item.displayName,
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                )
                Text(
                    text = "${formatDateTime(item.dateTakenMs)} • ${formatFileSize(item.sizeBytes)} • ${item.bucketName}",
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                )
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun SwipeCardVideoSurface(
    item: MediaItem,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isMuted by remember(item.mediaId) { mutableStateOf(true) }
    var isPlaying by remember(item.mediaId) { mutableStateOf(true) }

    val exoPlayer = remember(item.mediaId) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(Media3Item.fromUri(Uri.parse(item.contentUri)))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            prepare()
            playWhenReady = true
        }
    }

    LaunchedEffect(isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(isPlaying) {
        if (isPlaying) exoPlayer.play() else exoPlayer.pause()
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                exoPlayer.pause()
                isPlaying = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer.release()
        }
    }

    Box(modifier = modifier.background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            update = { view ->
                view.player = exoPlayer
            },
            modifier = Modifier.fillMaxSize(),
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = formatDuration(item.durationMs),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                )
            }

            IconButton(
                onClick = { isPlaying = !isPlaying },
                modifier = Modifier
                    .size(36.dp)
                    .background(Color.Black.copy(alpha = 0.6f), CircleShape),
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }

            IconButton(
                onClick = { isMuted = !isMuted },
                modifier = Modifier
                    .size(36.dp)
                    .background(Color.Black.copy(alpha = 0.6f), CircleShape),
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = if (isMuted) "Unmute" else "Mute",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
