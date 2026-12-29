package com.kleargallery.feature.smart

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kleargallery.core.model.DuplicateGroup
import com.kleargallery.core.model.MediaItem
import com.kleargallery.core.ui.components.MediaGridTile
import com.kleargallery.core.ui.components.photoGridDragSelect
import com.kleargallery.core.ui.util.formatFileSize

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartCleanScreen(
    viewModel: SmartCleanViewModel,
    onMediaClick: (Long) -> Unit,
    onDuplicateGroupClick: (groupId: Long, initialMediaId: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingIdsForTrash by remember { mutableStateOf<List<Long>>(emptyList()) }

    val trashLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val approved = result.resultCode == Activity.RESULT_OK
        viewModel.onTrashRequestResult(approved, pendingIdsForTrash)
        pendingIdsForTrash = emptyList()
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is SmartEvent.LaunchTrashIntent -> {
                    pendingIdsForTrash = event.mediaIds
                    trashLauncher.launch(IntentSenderRequest.Builder(event.intentSender).build())
                }
                is SmartEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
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
                            Text("${state.selectedIds.size} selected", style = MaterialTheme.typography.titleMedium)
                            Text(formatFileSize(state.selectedTotalBytes), style = MaterialTheme.typography.labelSmall)
                        }
                    },
                    actions = {
                        IconButton(onClick = viewModel::selectAllInCurrentCategory) {
                            Icon(Icons.Filled.SelectAll, contentDescription = "Select all")
                        }
                        IconButton(onClick = viewModel::requestTrashSelected) {
                            Icon(Icons.Filled.Delete, contentDescription = "Move selected to trash")
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text("Smart Clean") },
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {

        // Engine scan card
        Card(
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "On-Device Visual Analysis",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Indexed ${state.stats.analyzedItems} / ${state.stats.totalItems} items",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(
                        onClick = viewModel::startSmartScan,
                        enabled = !state.progress.isRunning,
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (state.progress.isRunning) "Scanning..." else "Scan")
                    }
                }
                if (state.progress.isRunning) {
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Auto-scan in background while charging",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Switch(
                        checked = state.autoScanEnabled,
                        onCheckedChange = viewModel::setAutoScanEnabled,
                    )
                }
            }
        }

        // Category selector chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                FilterChip(
                    selected = state.selectedCategory == SmartCategory.DUPLICATES,
                    onClick = { viewModel.selectCategory(SmartCategory.DUPLICATES) },
                    label = { Text("Duplicates (${state.duplicateGroups.size})") },
                )
            }
            item {
                FilterChip(
                    selected = state.selectedCategory == SmartCategory.BLURRY,
                    onClick = { viewModel.selectCategory(SmartCategory.BLURRY) },
                    label = { Text("Blurry (${state.blurryPhotos.size})") },
                )
            }
            item {
                FilterChip(
                    selected = state.selectedCategory == SmartCategory.SCREENSHOTS,
                    onClick = { viewModel.selectCategory(SmartCategory.SCREENSHOTS) },
                    label = { Text("Screenshots (${state.screenshots.size})") },
                )
            }
            item {
                FilterChip(
                    selected = state.selectedCategory == SmartCategory.LARGE_VIDEOS,
                    onClick = { viewModel.selectCategory(SmartCategory.LARGE_VIDEOS) },
                    label = { Text("Large Videos (${state.largeVideos.size})") },
                )
            }
        }

        when (state.selectedCategory) {
            SmartCategory.DUPLICATES -> Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Similarity",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                        SegmentedButton(
                            selected = state.duplicateMaxHamming <= 4,
                            onClick = { viewModel.setDuplicateSensitivity(4) },
                            shape = SegmentedButtonDefaults.itemShape(0, 3),
                        ) { Text("Strict") }
                        SegmentedButton(
                            selected = state.duplicateMaxHamming in 5..9,
                            onClick = { viewModel.setDuplicateSensitivity(7) },
                            shape = SegmentedButtonDefaults.itemShape(1, 3),
                        ) { Text("Balanced") }
                        SegmentedButton(
                            selected = state.duplicateMaxHamming >= 10,
                            onClick = { viewModel.setDuplicateSensitivity(11) },
                            shape = SegmentedButtonDefaults.itemShape(2, 3),
                        ) { Text("Loose") }
                    }
                }
                DuplicateList(
                    groups = state.duplicateGroups,
                    onKeepBest = viewModel::keepBestAndTrashDuplicates,
                    onCompareClick = onDuplicateGroupClick,
                )
            }
            SmartCategory.BLURRY -> QuickTrashGrid(
                items = state.blurryPhotos,
                selectedIds = state.selectedIds,
                emptyText = "No blurry photos detected. Tap Scan to analyze.",
                badgeProvider = { it.blurScore?.let { score -> "Blur ${score.toInt()}" } },
                onMediaClick = onMediaClick,
                onTrashClick = viewModel::queueForTrash,
                onSelectionChange = viewModel::updateSelection,
                onToggleSelection = viewModel::toggleSelection,
            )
            SmartCategory.SCREENSHOTS -> QuickTrashGrid(
                items = state.screenshots,
                selectedIds = state.selectedIds,
                emptyText = "No screenshots found.",
                badgeProvider = { formatFileSize(it.sizeBytes) },
                onMediaClick = onMediaClick,
                onTrashClick = viewModel::queueForTrash,
                onSelectionChange = viewModel::updateSelection,
                onToggleSelection = viewModel::toggleSelection,
            )
            SmartCategory.LARGE_VIDEOS -> QuickTrashGrid(
                items = state.largeVideos,
                selectedIds = state.selectedIds,
                emptyText = "No large videos (>20 MB) found.",
                badgeProvider = { formatFileSize(it.sizeBytes) },
                onMediaClick = onMediaClick,
                onTrashClick = viewModel::queueForTrash,
                onSelectionChange = viewModel::updateSelection,
                onToggleSelection = viewModel::toggleSelection,
            )
        }
        }
    }
}

@Composable
private fun DuplicateList(
    groups: List<DuplicateGroup>,
    onKeepBest: (DuplicateGroup) -> Unit,
    onCompareClick: (groupId: Long, initialMediaId: Long) -> Unit,
) {
    if (groups.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "No similar photos clustered yet. Tap Scan above.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(groups, key = { it.groupId }) { group ->
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.clickable {
                    onCompareClick(group.groupId, group.bestMediaId)
                },
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("${group.items.size} similar photos", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Save ${formatFileSize(group.reclaimableBytes)} • Tap to swipe & compare",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalButton(onClick = { onKeepBest(group) }) {
                            Text("Keep Best")
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(group.items, key = { it.mediaId }) { item ->
                            MediaGridTile(
                                item = item,
                                badgeText = if (item.mediaId == group.bestMediaId) "BEST" else null,
                                modifier = Modifier
                                    .size(96.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onCompareClick(group.groupId, item.mediaId) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickTrashGrid(
    items: List<MediaItem>,
    selectedIds: Set<Long>,
    emptyText: String,
    badgeProvider: (MediaItem) -> String?,
    onMediaClick: (Long) -> Unit,
    onTrashClick: (Long) -> Unit,
    onSelectionChange: (Set<Long>) -> Unit,
    onToggleSelection: (Long) -> Unit,
) {
    if (items.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val isSelectionMode = selectedIds.isNotEmpty()
    val gridState = rememberLazyGridState()

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxSize()
            .photoGridDragSelect(
                gridState = gridState,
                items = items,
                selectedIds = selectedIds,
                idOf = { it.mediaId },
                onSelectionChange = onSelectionChange,
            ),
    ) {
        items(items, key = { it.mediaId }) { item ->
            val isSelected = item.mediaId in selectedIds
            Column {
                MediaGridTile(
                    item = item,
                    badgeText = badgeProvider(item),
                    selectionMode = isSelectionMode,
                    isSelected = isSelected,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            if (isSelectionMode) {
                                onToggleSelection(item.mediaId)
                            } else {
                                onMediaClick(item.mediaId)
                            }
                        },
                )
                FilledTonalButton(
                    onClick = { onTrashClick(item.mediaId) },
                    enabled = !isSelectionMode,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .height(30.dp),
                ) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Queue", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
