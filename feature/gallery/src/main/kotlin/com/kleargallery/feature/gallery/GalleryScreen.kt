package com.kleargallery.feature.gallery

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.kleargallery.core.model.AlbumSummary
import com.kleargallery.core.model.MediaItem
import com.kleargallery.core.ui.components.AlbumPickerBottomSheet
import com.kleargallery.core.ui.components.EmptyStateView
import com.kleargallery.core.ui.components.GridFastScroller
import com.kleargallery.core.ui.components.MediaGridTile
import com.kleargallery.core.ui.components.TagPickerBottomSheet
import com.kleargallery.core.ui.components.photoGridDragSelect
import com.kleargallery.core.ui.util.formatDateDayKey
import com.kleargallery.core.ui.util.formatDayHeader
import com.kleargallery.core.ui.util.formatFileSize
import com.kleargallery.core.ui.util.formatMonthYear

private sealed interface GalleryGridEntry {
    val stableKey: String
    val monthLabel: String

    data class DateHeader(
        override val stableKey: String,
        val label: String,
        override val monthLabel: String,
        val count: Int,
    ) : GalleryGridEntry

    data class MediaTile(
        val item: MediaItem,
        override val monthLabel: String,
    ) : GalleryGridEntry {
        override val stableKey: String get() = "m_${item.mediaId}"
    }
}

private fun buildDateGroupedEntries(items: List<MediaItem>): List<GalleryGridEntry> {
    if (items.isEmpty()) return emptyList()
    val nowMs = System.currentTimeMillis()
    val result = ArrayList<GalleryGridEntry>(items.size + 32)
    var index = 0
    while (index < items.size) {
        val first = items[index]
        val dayKey = formatDateDayKey(first.dateTakenMs)
        val monthLabel = formatMonthYear(first.dateTakenMs)
        val start = index
        while (index < items.size && formatDateDayKey(items[index].dateTakenMs) == dayKey) {
            index++
        }
        val count = index - start
        result.add(
            GalleryGridEntry.DateHeader(
                stableKey = "h_${dayKey}_$start",
                label = formatDayHeader(first.dateTakenMs, nowMs),
                monthLabel = monthLabel,
                count = count,
            ),
        )
        for (i in start until index) {
            result.add(GalleryGridEntry.MediaTile(item = items[i], monthLabel = monthLabel))
        }
    }
    return result
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    viewModel: GalleryViewModel,
    onMediaClick: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingIdsForTrash by remember { mutableStateOf<List<Long>>(emptyList()) }
    var pendingMoveDelete by remember { mutableStateOf<Pair<List<Long>, String>?>(null) }
    var pendingVaultDelete by remember { mutableStateOf<List<Long>>(emptyList()) }
    var showMultiShareSheet by remember { mutableStateOf(false) }
    var showMultiTagSheet by remember { mutableStateOf(false) }
    var showMultiAlbumSheet by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    val trashLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val approved = result.resultCode == Activity.RESULT_OK
        viewModel.onTrashRequestResult(approved, pendingIdsForTrash)
        pendingIdsForTrash = emptyList()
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

    val vaultDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val approved = result.resultCode == Activity.RESULT_OK
        viewModel.onVaultDeleteResult(approved, pendingVaultDelete)
        pendingVaultDelete = emptyList()
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is GalleryEvent.LaunchTrashIntent -> {
                    pendingIdsForTrash = event.mediaIds
                    trashLauncher.launch(IntentSenderRequest.Builder(event.intentSender).build())
                }
                is GalleryEvent.LaunchMoveDeleteIntent -> {
                    pendingMoveDelete = event.mediaIds to event.albumName
                    moveDeleteLauncher.launch(IntentSenderRequest.Builder(event.intentSender).build())
                }
                is GalleryEvent.LaunchVaultDeleteIntent -> {
                    pendingVaultDelete = event.mediaIds
                    vaultDeleteLauncher.launch(IntentSenderRequest.Builder(event.intentSender).build())
                }
                is GalleryEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
            }
        }
    }

    BackHandler(enabled = state.isSelectionMode) {
        viewModel.clearSelection()
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (state.isSelectionMode) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        navigationIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        actionIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                    navigationIcon = {
                        IconButton(onClick = viewModel::clearSelection) {
                            Icon(Icons.Filled.Close, contentDescription = "Cancel selection")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = "${state.selectedIds.size} selected",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = formatFileSize(state.selectedTotalBytes),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = viewModel::selectAllVisible) {
                            Icon(Icons.Filled.SelectAll, contentDescription = "Select all")
                        }
                        IconButton(onClick = { showMultiTagSheet = true }) {
                            Icon(Icons.AutoMirrored.Filled.Label, contentDescription = "Tag selected")
                        }
                        IconButton(onClick = { showMultiAlbumSheet = true }) {
                            Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = "Move or copy to album")
                        }
                        IconButton(onClick = viewModel::hideSelectedToVault) {
                            Icon(Icons.Filled.Lock, contentDescription = "Hide in Private Vault")
                        }
                        IconButton(
                            onClick = {
                                if (state.selectedItems.isNotEmpty()) {
                                    showMultiShareSheet = true
                                }
                            },
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = "Share selected")
                        }
                        IconButton(onClick = viewModel::requestTrashSelected) {
                            Icon(Icons.Filled.Delete, contentDescription = "Move selected to trash")
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        val album = state.selectedAlbum
                        if (album != null) {
                            Text(album.bucketName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else {
                            Text("KlearGallery")
                        }
                    },
                    navigationIcon = {
                        if (state.selectedAlbum != null) {
                            IconButton(onClick = viewModel::clearSelectedAlbum) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    actions = {
                        if (state.mode == GalleryTabMode.PHOTOS) {
                            Box {
                                IconButton(onClick = { showSortMenu = true }) {
                                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort")
                                }
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                ) {
                                    GallerySortOrder.entries.forEach { order ->
                                        DropdownMenuItem(
                                            text = { Text(order.label) },
                                            trailingIcon = if (state.sortOrder == order) {
                                                { Icon(Icons.Filled.Check, contentDescription = null) }
                                            } else {
                                                null
                                            },
                                            onClick = {
                                                viewModel.setSortOrder(order)
                                                showSortMenu = false
                                            },
                                        )
                                    }
                                }
                            }
                            IconButton(onClick = viewModel::cycleColumnCount) {
                                Icon(Icons.Filled.GridView, contentDescription = "Grid columns (${state.columnCount})")
                            }
                        }
                        if (state.isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .height(20.dp)
                                    .width(20.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            IconButton(onClick = viewModel::syncNow) {
                                Icon(Icons.Filled.Refresh, contentDescription = "Sync MediaStore")
                            }
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Filled.Settings, contentDescription = "Settings")
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (state.selectedAlbum == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = state.mode == GalleryTabMode.PHOTOS,
                            enabled = !state.isSelectionMode,
                            onClick = { viewModel.setMode(GalleryTabMode.PHOTOS) },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        ) {
                            Text("Photos (${state.mediaItems.size})")
                        }
                        SegmentedButton(
                            selected = state.mode == GalleryTabMode.ALBUMS,
                            enabled = !state.isSelectionMode,
                            onClick = { viewModel.setMode(GalleryTabMode.ALBUMS) },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        ) {
                            Text("Albums (${state.albums.size})")
                        }
                    }
                }
            }

            if (state.mode == GalleryTabMode.PHOTOS) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::onSearchQueryChanged,
                    enabled = !state.isSelectionMode,
                    placeholder = { Text("Search filename, album, or #tag...") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty() && !state.isSelectionMode) {
                            IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterChip(
                            selected = state.filter == GalleryFilter.ALL && state.selectedTagId == null,
                            enabled = !state.isSelectionMode,
                            onClick = {
                                viewModel.setFilter(GalleryFilter.ALL)
                                viewModel.selectTagFilter(null)
                            },
                            label = { Text("All") },
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.filter == GalleryFilter.FAVORITES,
                            enabled = !state.isSelectionMode,
                            onClick = { viewModel.setFilter(GalleryFilter.FAVORITES) },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.Favorite,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text("Favorites") },
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.filter == GalleryFilter.VIDEOS,
                            enabled = !state.isSelectionMode,
                            onClick = { viewModel.setFilter(GalleryFilter.VIDEOS) },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.Videocam,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text("Videos") },
                        )
                    }
                    items(state.tags.size) { index ->
                        val tag = state.tags[index]
                        FilterChip(
                            selected = state.selectedTagId == tag.tagId,
                            enabled = !state.isSelectionMode,
                            onClick = { viewModel.selectTagFilter(tag.tagId) },
                            label = { Text("#${tag.name} (${tag.itemCount})") },
                        )
                    }
                }

                if (state.mediaItems.isEmpty()) {
                    EmptyStateView(
                        icon = Icons.Filled.PhotoLibrary,
                        title = if (state.isSyncing) "Indexing gallery..." else "No matching media",
                        subtitle = if (state.searchQuery.isNotBlank() || state.selectedTagId != null) {
                            "Try clearing your search or filter chips."
                        } else {
                            "Photos and videos on your device will appear here."
                        },
                    )
                } else {
                    val entries = remember(state.mediaItems) { buildDateGroupedEntries(state.mediaItems) }
                    val gridState = rememberLazyGridState()
                    val currentColumns by rememberUpdatedState(state.columnCount)

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                // Two-finger pinch changes grid density (2..5 columns) without blocking scroll/drag-select.
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    var cumulativeZoom = 1f
                                    var triggered = false
                                    do {
                                        val event = awaitPointerEvent()
                                        val pressedCount = event.changes.count { it.pressed }
                                        if (pressedCount >= 2) {
                                            val zoom = event.calculateZoom()
                                            cumulativeZoom *= zoom
                                            if (!triggered && cumulativeZoom > 1.25f) {
                                                viewModel.setColumnCount(currentColumns - 1)
                                                triggered = true
                                            } else if (!triggered && cumulativeZoom < 0.78f) {
                                                viewModel.setColumnCount(currentColumns + 1)
                                                triggered = true
                                            }
                                            event.changes.forEach { it.consume() }
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            },
                    ) {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(state.columnCount),
                            contentPadding = PaddingValues(start = 2.dp, end = 2.dp, top = 4.dp, bottom = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .photoGridDragSelect(
                                    gridState = gridState,
                                    items = entries,
                                    selectedIds = state.selectedIds,
                                    idOf = { entry -> (entry as? GalleryGridEntry.MediaTile)?.item?.mediaId },
                                    onSelectionChange = viewModel::updateSelection,
                                ),
                        ) {
                            items(
                                items = entries,
                                key = { it.stableKey },
                                span = { entry ->
                                    when (entry) {
                                        is GalleryGridEntry.DateHeader -> GridItemSpan(maxLineSpan)
                                        is GalleryGridEntry.MediaTile -> GridItemSpan(1)
                                    }
                                },
                                contentType = { entry ->
                                    when (entry) {
                                        is GalleryGridEntry.DateHeader -> "date_header"
                                        is GalleryGridEntry.MediaTile -> entry.item.mediaType
                                    }
                                },
                            ) { entry ->
                                when (entry) {
                                    is GalleryGridEntry.DateHeader -> {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = entry.label,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = "${entry.count}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    is GalleryGridEntry.MediaTile -> {
                                        val item = entry.item
                                        val isSelected = item.mediaId in state.selectedIds
                                        MediaGridTile(
                                            item = item,
                                            selectionMode = state.isSelectionMode,
                                            isSelected = isSelected,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(1f)
                                                .clickable {
                                                    if (state.isSelectionMode) {
                                                        viewModel.toggleSelection(item.mediaId)
                                                    } else {
                                                        onMediaClick(item.mediaId)
                                                    }
                                                },
                                        )
                                    }
                                }
                            }
                        }

                        GridFastScroller(
                            gridState = gridState,
                            itemCount = entries.size,
                            labelForIndex = { idx ->
                                entries.getOrNull(idx)?.monthLabel ?: ""
                            },
                        )
                    }
                }
            } else {
                AlbumGrid(
                    albums = state.albums,
                    onAlbumClick = viewModel::selectAlbum,
                )
            }
        }
    }

    if (showMultiShareSheet && state.selectedItems.isNotEmpty()) {
        ShareOptionsBottomSheet(
            items = state.selectedItems,
            onDismiss = { showMultiShareSheet = false },
        )
    }

    if (showMultiTagSheet && state.selectedIds.isNotEmpty()) {
        val ids = state.selectedIds.toList()
        TagPickerBottomSheet(
            title = "Tag ${ids.size} items",
            allTags = state.tags,
            attachedTagIds = emptySet(),
            onToggleTag = { tag, attached ->
                viewModel.toggleTagForMedia(tag, ids, attached)
                showMultiTagSheet = false
            },
            onCreateTag = { name ->
                viewModel.createTagForMedia(name, ids)
                showMultiTagSheet = false
            },
            onDismiss = { showMultiTagSheet = false },
        )
    }

    if (showMultiAlbumSheet && state.selectedItems.isNotEmpty()) {
        AlbumPickerBottomSheet(
            itemCount = state.selectedItems.size,
            albums = state.albums,
            onConfirm = { albumName, move ->
                viewModel.copyOrMoveItemsToAlbum(state.selectedItems, albumName, move)
            },
            onDismiss = { showMultiAlbumSheet = false },
        )
    }
}

@Composable
private fun AlbumGrid(
    albums: List<AlbumSummary>,
    onAlbumClick: (AlbumSummary) -> Unit,
) {
    val context = LocalContext.current
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(albums, key = { it.bucketId }) { album ->
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onAlbumClick(album) },
            ) {
                Column {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(album.coverUri)
                            .size(400)
                            .build(),
                        contentDescription = album.bucketName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.1f)
                            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)),
                    )
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = album.bucketName,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${album.itemCount} items • ${formatFileSize(album.totalSizeBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
