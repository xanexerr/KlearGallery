package com.kleargallery.feature.clean

import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kleargallery.core.data.repository.MediaRepository
import com.kleargallery.core.model.AlbumSummary
import com.kleargallery.core.model.MediaItem
import com.kleargallery.core.model.ReviewState
import com.kleargallery.core.ui.util.formatMonthYear
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class CleanScopeMode {
    ALL,
    BY_MONTH,
    BY_ALBUM,
}

data class CleanBucketChip(
    val key: String,
    val label: String,
    val unreviewedCount: Int,
    val totalCount: Int,
)

data class CleanUiState(
    val scopeMode: CleanScopeMode = CleanScopeMode.ALL,
    val selectedBucketKey: String? = null,
    val buckets: List<CleanBucketChip> = emptyList(),
    val unreviewedQueue: List<MediaItem> = emptyList(),
    val scopeTotalCount: Int = 0,
    val pendingTrash: List<MediaItem> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val canUndo: Boolean = false,
    val sessionKeptCount: Int = 0,
    val sessionTrashedCount: Int = 0,
    val sessionReclaimedBytes: Long = 0L,
) {
    val pendingTrashBytes: Long get() = pendingTrash.sumOf { it.sizeBytes }
    val reviewedInScopeCount: Int get() = (scopeTotalCount - unreviewedQueue.size).coerceAtLeast(0)
}

sealed interface CleanEvent {
    data class LaunchTrashIntent(val intentSender: IntentSender, val mediaIds: List<Long>) : CleanEvent
    data class LaunchMoveDeleteIntent(val intentSender: IntentSender, val mediaIds: List<Long>, val albumName: String) : CleanEvent
    data class ShowMessage(val message: String) : CleanEvent
}

class CleanViewModel(
    private val repository: MediaRepository,
) : ViewModel() {

    private val scopeMode = MutableStateFlow(CleanScopeMode.ALL)
    private val selectedBucketKey = MutableStateFlow<String?>(null)
    private val undoStack = MutableStateFlow<List<Long>>(emptyList())
    private val sessionStats = MutableStateFlow(Triple(0, 0, 0L))
    private val _events = MutableSharedFlow<CleanEvent>()
    val events: SharedFlow<CleanEvent> = _events.asSharedFlow()

    val uiState: StateFlow<CleanUiState> = combine(
        scopeMode,
        selectedBucketKey,
        repository.observeActiveMedia(),
        repository.observePendingTrash(),
        repository.observeAlbums(),
        undoStack,
        sessionStats,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val mode = values[0] as CleanScopeMode
        val bucketKey = values[1] as String?
        @Suppress("UNCHECKED_CAST")
        val allActive = values[2] as List<MediaItem>
        @Suppress("UNCHECKED_CAST")
        val pending = values[3] as List<MediaItem>
        @Suppress("UNCHECKED_CAST")
        val albums = values[4] as List<AlbumSummary>
        @Suppress("UNCHECKED_CAST")
        val undo = values[5] as List<Long>
        @Suppress("UNCHECKED_CAST")
        val stats = values[6] as Triple<Int, Int, Long>

        val allUnreviewed = allActive.filter { it.reviewState == ReviewState.UNREVIEWED }

        val buckets = when (mode) {
            CleanScopeMode.ALL -> emptyList()
            CleanScopeMode.BY_MONTH -> {
                allActive.groupBy { formatMonthYear(it.dateTakenMs) }
                    .map { (month, items) ->
                        val unrev = items.count { it.reviewState == ReviewState.UNREVIEWED }
                        CleanBucketChip(key = month, label = month, unreviewedCount = unrev, totalCount = items.size)
                    }
                    .filter { it.unreviewedCount > 0 }
            }
            CleanScopeMode.BY_ALBUM -> {
                allActive.groupBy { it.bucketId }
                    .map { (bucketId, items) ->
                        val name = items.first().bucketName
                        val unrev = items.count { it.reviewState == ReviewState.UNREVIEWED }
                        CleanBucketChip(
                            key = bucketId.toString(),
                            label = name,
                            unreviewedCount = unrev,
                            totalCount = items.size,
                        )
                    }
                    .filter { it.unreviewedCount > 0 }
                    .sortedByDescending { it.unreviewedCount }
            }
        }

        val effectiveKey = when {
            mode == CleanScopeMode.ALL -> null
            bucketKey != null && buckets.any { it.key == bucketKey } -> bucketKey
            else -> buckets.firstOrNull()?.key
        }

        val scopedAll = when (mode) {
            CleanScopeMode.ALL -> allActive
            CleanScopeMode.BY_MONTH -> if (effectiveKey != null) {
                allActive.filter { formatMonthYear(it.dateTakenMs) == effectiveKey }
            } else {
                emptyList()
            }
            CleanScopeMode.BY_ALBUM -> if (effectiveKey != null) {
                allActive.filter { it.bucketId.toString() == effectiveKey }
            } else {
                emptyList()
            }
        }

        val scopedQueue = when (mode) {
            CleanScopeMode.ALL -> allUnreviewed
            else -> scopedAll.filter { it.reviewState == ReviewState.UNREVIEWED }
        }

        CleanUiState(
            scopeMode = mode,
            selectedBucketKey = effectiveKey,
            buckets = buckets,
            unreviewedQueue = scopedQueue,
            scopeTotalCount = scopedAll.size,
            pendingTrash = pending,
            albums = albums,
            canUndo = undo.isNotEmpty(),
            sessionKeptCount = stats.first,
            sessionTrashedCount = stats.second,
            sessionReclaimedBytes = stats.third,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CleanUiState(),
    )

    fun setScopeMode(mode: CleanScopeMode) {
        scopeMode.value = mode
        selectedBucketKey.value = null
    }

    fun selectBucket(key: String) {
        selectedBucketKey.value = key
    }

    fun keep(item: MediaItem) {
        viewModelScope.launch {
            repository.setReviewState(item.mediaId, ReviewState.KEPT)
            undoStack.value = undoStack.value + item.mediaId
            val s = sessionStats.value
            sessionStats.value = Triple(s.first + 1, s.second, s.third)
        }
    }

    fun queueTrash(item: MediaItem) {
        viewModelScope.launch {
            repository.setReviewState(item.mediaId, ReviewState.PENDING_TRASH)
            undoStack.value = undoStack.value + item.mediaId
            val s = sessionStats.value
            sessionStats.value = Triple(s.first, s.second + 1, s.third + item.sizeBytes)
        }
    }

    fun moveOrCopyToAlbumAndKeep(item: MediaItem, albumName: String, move: Boolean) {
        viewModelScope.launch {
            repository.setReviewState(item.mediaId, ReviewState.KEPT)
            val result = repository.copyOrMoveToAlbum(listOf(item), albumName, move)
            if (result.copiedCount == 0) {
                _events.emit(CleanEvent.ShowMessage("Could not move item to $albumName"))
                return@launch
            }
            val sender = result.deleteOriginalIntentSender
            if (move && sender != null) {
                _events.emit(
                    CleanEvent.LaunchMoveDeleteIntent(
                        intentSender = sender,
                        mediaIds = result.copiedOriginalIds,
                        albumName = albumName,
                    ),
                )
            } else {
                val verb = if (move) "Moved" else "Copied"
                _events.emit(CleanEvent.ShowMessage("$verb to $albumName"))
            }
        }
    }

    fun onMoveDeleteResult(approved: Boolean, mediaIds: List<Long>, albumName: String) {
        viewModelScope.launch {
            if (approved) {
                repository.removeTrashedItemsLocally(mediaIds)
            }
            repository.syncMediaStore()
            val msg = if (approved) "Moved to $albumName" else "Copied to $albumName (original kept)"
            _events.emit(CleanEvent.ShowMessage(msg))
        }
    }

    fun undoLast() {
        val lastId = undoStack.value.lastOrNull() ?: return
        undoStack.value = undoStack.value.dropLast(1)
        viewModelScope.launch {
            repository.setReviewState(lastId, ReviewState.UNREVIEWED)
        }
    }

    fun restoreFromTrashQueue(mediaId: Long) {
        viewModelScope.launch {
            repository.setReviewState(mediaId, ReviewState.KEPT)
        }
    }

    fun restoreBulkFromTrashQueue(mediaIds: List<Long>) {
        if (mediaIds.isEmpty()) return
        viewModelScope.launch {
            repository.setReviewStateBulk(mediaIds, ReviewState.KEPT)
            _events.emit(CleanEvent.ShowMessage("Restored ${mediaIds.size} items"))
        }
    }

    fun requestClearTrashItems(items: List<MediaItem> = uiState.value.pendingTrash) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val sender = repository.prepareBatchTrashRequest(items)
            if (sender != null) {
                _events.emit(CleanEvent.LaunchTrashIntent(sender, items.map { it.mediaId }))
            } else {
                _events.emit(CleanEvent.ShowMessage("Cleared ${items.size} items"))
            }
        }
    }

    fun onTrashRequestResult(approved: Boolean, mediaIds: List<Long>) {
        if (!approved) return
        viewModelScope.launch {
            repository.removeTrashedItemsLocally(mediaIds)
            _events.emit(CleanEvent.ShowMessage("Cleared ${mediaIds.size} items to system trash"))
        }
    }

    companion object {
        fun factory(repository: MediaRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    CleanViewModel(repository) as T
            }
    }
}
