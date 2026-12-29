package com.kleargallery.feature.smart

import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kleargallery.core.data.analysis.AnalysisProgress
import com.kleargallery.core.data.repository.MediaRepository
import com.kleargallery.core.model.CleanStats
import com.kleargallery.core.model.DuplicateGroup
import com.kleargallery.core.model.MediaItem
import com.kleargallery.core.model.ReviewState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class SmartCategory {
    DUPLICATES,
    BLURRY,
    SCREENSHOTS,
    LARGE_VIDEOS,
}

data class SmartCleanUiState(
    val selectedCategory: SmartCategory = SmartCategory.DUPLICATES,
    val stats: CleanStats = CleanStats(0, 0, 0, 0, 0L, 0, 0L, 0, 0, 0L, 0),
    val progress: AnalysisProgress = AnalysisProgress(),
    val duplicateGroups: List<DuplicateGroup> = emptyList(),
    val blurryPhotos: List<MediaItem> = emptyList(),
    val screenshots: List<MediaItem> = emptyList(),
    val largeVideos: List<MediaItem> = emptyList(),
    val selectedIds: Set<Long> = emptySet(),
    val autoScanEnabled: Boolean = true,
    val duplicateMaxHamming: Int = 7,
) {
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
    val currentGridItems: List<MediaItem>
        get() = when (selectedCategory) {
            SmartCategory.BLURRY -> blurryPhotos
            SmartCategory.SCREENSHOTS -> screenshots
            SmartCategory.LARGE_VIDEOS -> largeVideos
            SmartCategory.DUPLICATES -> emptyList()
        }
    val selectedItems: List<MediaItem>
        get() = currentGridItems.filter { it.mediaId in selectedIds }
    val selectedTotalBytes: Long
        get() = selectedItems.sumOf { it.sizeBytes }
}

sealed interface SmartEvent {
    data class LaunchTrashIntent(val intentSender: IntentSender, val mediaIds: List<Long>) : SmartEvent
    data class ShowMessage(val message: String) : SmartEvent
}

class SmartCleanViewModel(
    private val repository: MediaRepository,
) : ViewModel() {

    private val selectedCategory = MutableStateFlow(SmartCategory.DUPLICATES)
    private val selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    private val _events = MutableSharedFlow<SmartEvent>()
    val events: SharedFlow<SmartEvent> = _events.asSharedFlow()

    val uiState: StateFlow<SmartCleanUiState> = combine(
        selectedCategory,
        repository.observeCleanStats(),
        repository.analysisProgress,
        repository.observeDuplicateGroups(),
        repository.observeBlurryPhotos(),
        repository.observeScreenshots(),
        repository.observeLargeVideos(),
        selectedIds,
        repository.autoScanEnabled,
        repository.duplicateMaxHamming,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        SmartCleanUiState(
            selectedCategory = values[0] as SmartCategory,
            stats = values[1] as CleanStats,
            progress = values[2] as AnalysisProgress,
            duplicateGroups = values[3] as List<DuplicateGroup>,
            blurryPhotos = values[4] as List<MediaItem>,
            screenshots = values[5] as List<MediaItem>,
            largeVideos = values[6] as List<MediaItem>,
            selectedIds = values[7] as Set<Long>,
            autoScanEnabled = values[8] as Boolean,
            duplicateMaxHamming = values[9] as Int,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SmartCleanUiState(),
    )

    fun setAutoScanEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setAutoScanEnabled(enabled)
        }
    }

    fun setDuplicateSensitivity(maxHamming: Int) {
        viewModelScope.launch {
            repository.setDuplicateSensitivity(maxHamming)
        }
    }

    fun selectCategory(category: SmartCategory) {
        selectedCategory.value = category
        selectedIds.value = emptySet()
    }

    fun updateSelection(newSelection: Set<Long>) {
        selectedIds.value = newSelection
    }

    fun toggleSelection(mediaId: Long) {
        val current = selectedIds.value
        selectedIds.value = if (mediaId in current) current - mediaId else current + mediaId
    }

    fun clearSelection() {
        selectedIds.value = emptySet()
    }

    fun selectAllInCurrentCategory() {
        val visibleIds = uiState.value.currentGridItems.map { it.mediaId }.toSet()
        selectedIds.value = if (selectedIds.value.size == visibleIds.size) emptySet() else visibleIds
    }

    fun requestTrashSelected() {
        val items = uiState.value.selectedItems
        if (items.isEmpty()) return
        viewModelScope.launch {
            val sender = repository.prepareBatchTrashRequest(items)
            if (sender != null) {
                _events.emit(SmartEvent.LaunchTrashIntent(sender, items.map { it.mediaId }))
            } else {
                selectedIds.value = emptySet()
                _events.emit(SmartEvent.ShowMessage("Moved ${items.size} items to trash"))
            }
        }
    }

    fun onTrashRequestResult(approved: Boolean, mediaIds: List<Long>) {
        if (!approved) return
        viewModelScope.launch {
            repository.removeTrashedItemsLocally(mediaIds)
            selectedIds.value = selectedIds.value - mediaIds.toSet()
            _events.emit(SmartEvent.ShowMessage("Moved ${mediaIds.size} items to system trash"))
        }
    }

    fun startSmartScan() {
        viewModelScope.launch {
            repository.runSmartAnalysis()
        }
    }

    fun keepBestAndTrashDuplicates(group: DuplicateGroup) {
        val toTrash = group.items
            .filter { it.mediaId != group.bestMediaId }
            .map { it.mediaId }
        if (toTrash.isEmpty()) return
        viewModelScope.launch {
            repository.setReviewState(group.bestMediaId, ReviewState.KEPT)
            repository.setReviewStateBulk(toTrash, ReviewState.PENDING_TRASH)
        }
    }

    fun applyDuplicateSelection(keepIds: List<Long>, trashIds: List<Long>) {
        viewModelScope.launch {
            if (keepIds.isNotEmpty()) {
                repository.setReviewStateBulk(keepIds, ReviewState.KEPT)
            }
            if (trashIds.isNotEmpty()) {
                repository.setReviewStateBulk(trashIds, ReviewState.PENDING_TRASH)
            }
        }
    }

    fun queueForTrash(mediaId: Long) {
        viewModelScope.launch {
            repository.setReviewState(mediaId, ReviewState.PENDING_TRASH)
        }
    }

    companion object {
        fun factory(repository: MediaRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    SmartCleanViewModel(repository) as T
            }
    }
}
