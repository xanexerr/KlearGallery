package com.kleargallery.feature.gallery

import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kleargallery.core.data.edit.PhotoEditSpec
import com.kleargallery.core.data.repository.MediaRepository
import com.kleargallery.core.data.sync.AppThemeMode
import com.kleargallery.core.data.sync.GallerySettings
import com.kleargallery.core.model.AlbumSummary
import com.kleargallery.core.model.MediaItem
import com.kleargallery.core.model.MediaTag
import com.kleargallery.core.model.MediaType
import com.kleargallery.core.model.ReviewState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class GalleryTabMode {
    PHOTOS,
    ALBUMS,
}

enum class GalleryFilter {
    ALL,
    FAVORITES,
    VIDEOS,
}

enum class GallerySortOrder(val label: String) {
    DATE_DESC("Newest first"),
    DATE_ASC("Oldest first"),
    SIZE_DESC("Largest first"),
    NAME_ASC("Name (A–Z)"),
}

data class GalleryUiState(
    val mode: GalleryTabMode = GalleryTabMode.PHOTOS,
    val filter: GalleryFilter = GalleryFilter.ALL,
    val sortOrder: GallerySortOrder = GallerySortOrder.DATE_DESC,
    val selectedTagId: Long? = null,
    val columnCount: Int = 3,
    val searchQuery: String = "",
    val selectedAlbum: AlbumSummary? = null,
    val mediaItems: List<MediaItem> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val tags: List<MediaTag> = emptyList(),
    val isSyncing: Boolean = false,
    val selectedIds: Set<Long> = emptySet(),
) {
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
    val selectedItems: List<MediaItem> get() = mediaItems.filter { it.mediaId in selectedIds }
    val selectedTotalBytes: Long get() = selectedItems.sumOf { it.sizeBytes }
}

sealed interface GalleryEvent {
    data class LaunchTrashIntent(val intentSender: IntentSender, val mediaIds: List<Long>) : GalleryEvent
    data class LaunchMoveDeleteIntent(val intentSender: IntentSender, val mediaIds: List<Long>, val albumName: String) : GalleryEvent
    data class LaunchVaultDeleteIntent(val intentSender: IntentSender, val mediaIds: List<Long>) : GalleryEvent
    data class ShowMessage(val message: String) : GalleryEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class GalleryViewModel(
    private val repository: MediaRepository,
) : ViewModel() {

    private val mode = MutableStateFlow(GalleryTabMode.PHOTOS)
    private val filter = MutableStateFlow(GalleryFilter.ALL)
    private val sortOrder = MutableStateFlow(GallerySortOrder.DATE_DESC)
    private val selectedTagId = MutableStateFlow<Long?>(null)
    private val columnCountOverride = MutableStateFlow<Int?>(null)
    private val searchQuery = MutableStateFlow("")
    private val selectedAlbum = MutableStateFlow<AlbumSummary?>(null)
    private val isSyncing = MutableStateFlow(false)
    private val selectedIds = MutableStateFlow<Set<Long>>(emptySet())

    val settings: StateFlow<GallerySettings> = repository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GallerySettings(),
    )

    private val effectiveColumns = combine(settings, columnCountOverride) { s, override ->
        override ?: s.defaultColumns
    }

    private val _events = MutableSharedFlow<GalleryEvent>()
    val events: SharedFlow<GalleryEvent> = _events.asSharedFlow()

    private val rawMediaFlow = combine(searchQuery, selectedAlbum, selectedTagId) { query, album, tagId ->
        Triple(query.trim(), album, tagId)
    }.flatMapLatest { (query, album, tagId) ->
        when {
            query.isNotEmpty() -> repository.searchMedia(query)
            tagId != null -> repository.observeByTag(tagId)
            album != null -> repository.observeByBucket(album.bucketId)
            else -> repository.observeActiveMedia()
        }
    }

    private val mediaFlow = combine(rawMediaFlow, filter, sortOrder) { items, activeFilter, order ->
        val filtered = when (activeFilter) {
            GalleryFilter.ALL -> items
            GalleryFilter.FAVORITES -> items.filter { it.isFavorite }
            GalleryFilter.VIDEOS -> items.filter { it.mediaType == MediaType.VIDEO }
        }
        when (order) {
            GallerySortOrder.DATE_DESC -> filtered.sortedByDescending { it.dateTakenMs }
            GallerySortOrder.DATE_ASC -> filtered.sortedBy { it.dateTakenMs }
            GallerySortOrder.SIZE_DESC -> filtered.sortedByDescending { it.sizeBytes }
            GallerySortOrder.NAME_ASC -> filtered.sortedBy { it.displayName.lowercase() }
        }
    }

    val uiState: StateFlow<GalleryUiState> = combine(
        mode,
        filter,
        sortOrder,
        selectedTagId,
        effectiveColumns,
        searchQuery,
        selectedAlbum,
        mediaFlow,
        repository.observeAlbums(),
        repository.observeAllTags(),
        isSyncing,
        selectedIds,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        GalleryUiState(
            mode = values[0] as GalleryTabMode,
            filter = values[1] as GalleryFilter,
            sortOrder = values[2] as GallerySortOrder,
            selectedTagId = values[3] as Long?,
            columnCount = values[4] as Int,
            searchQuery = values[5] as String,
            selectedAlbum = values[6] as AlbumSummary?,
            mediaItems = values[7] as List<MediaItem>,
            albums = values[8] as List<AlbumSummary>,
            tags = values[9] as List<MediaTag>,
            isSyncing = values[10] as Boolean,
            selectedIds = values[11] as Set<Long>,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GalleryUiState(),
    )

    fun setSortOrder(order: GallerySortOrder) {
        sortOrder.value = order
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { repository.setDynamicColor(enabled) }
    }

    fun setDefaultColumns(columns: Int) {
        columnCountOverride.value = null
        viewModelScope.launch { repository.setDefaultColumns(columns) }
    }

    fun setBlurThreshold(threshold: Float) {
        viewModelScope.launch { repository.setBlurThreshold(threshold) }
    }

    suspend fun clearCaches(): Long = repository.clearCaches()

    suspend fun saveEditedCopy(item: MediaItem, spec: PhotoEditSpec) {
        val ok = repository.saveEditedPhotoCopy(item, spec)
        _events.emit(
            GalleryEvent.ShowMessage(
                if (ok) "Saved edited copy to KlearEdited" else "Could not save edited photo",
            ),
        )
    }

    fun setMode(newMode: GalleryTabMode) {
        mode.value = newMode
        selectedIds.value = emptySet()
        if (newMode == GalleryTabMode.ALBUMS) {
            selectedAlbum.value = null
            selectedTagId.value = null
        }
    }

    fun setFilter(newFilter: GalleryFilter) {
        filter.value = newFilter
        selectedIds.value = emptySet()
    }

    fun selectTagFilter(tagId: Long?) {
        selectedTagId.value = if (selectedTagId.value == tagId) null else tagId
        selectedIds.value = emptySet()
    }

    fun observeTagsForMedia(mediaId: Long): StateFlow<List<MediaTag>> =
        repository.observeTagsForMedia(mediaId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun createTagForMedia(name: String, mediaIds: List<Long>) {
        viewModelScope.launch {
            val tag = repository.createTagAndAttach(name, mediaIds)
            if (tag != null) {
                _events.emit(GalleryEvent.ShowMessage("Added #${tag.name}"))
            }
        }
    }

    fun toggleTagForMedia(tag: MediaTag, mediaIds: List<Long>, currentlyAttached: Boolean) {
        viewModelScope.launch {
            if (currentlyAttached) {
                repository.detachTag(tag.tagId, mediaIds)
            } else {
                repository.attachTag(tag.tagId, mediaIds)
            }
        }
    }

    fun copyOrMoveItemsToAlbum(items: List<MediaItem>, albumName: String, move: Boolean) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val result = repository.copyOrMoveToAlbum(items, albumName, move)
            if (result.copiedCount == 0) {
                _events.emit(GalleryEvent.ShowMessage("Could not copy items to $albumName"))
                return@launch
            }
            val sender = result.deleteOriginalIntentSender
            if (move && sender != null) {
                _events.emit(
                    GalleryEvent.LaunchMoveDeleteIntent(
                        intentSender = sender,
                        mediaIds = result.copiedOriginalIds,
                        albumName = albumName,
                    ),
                )
            } else {
                selectedIds.value = emptySet()
                val verb = if (move) "Moved" else "Copied"
                _events.emit(GalleryEvent.ShowMessage("$verb ${result.copiedCount} items to $albumName"))
            }
        }
    }

    fun onMoveDeleteResult(approved: Boolean, mediaIds: List<Long>, albumName: String) {
        viewModelScope.launch {
            if (approved) {
                repository.removeTrashedItemsLocally(mediaIds)
            }
            repository.syncMediaStore()
            selectedIds.value = emptySet()
            val msg = if (approved) {
                "Moved ${mediaIds.size} items to $albumName"
            } else {
                "Copied to $albumName (originals kept)"
            }
            _events.emit(GalleryEvent.ShowMessage(msg))
        }
    }

    fun hideSelectedToVault() {
        val items = uiState.value.selectedItems
        if (items.isEmpty()) return
        viewModelScope.launch {
            val res = repository.hideToVault(items)
            if (res.hiddenCount == 0) {
                _events.emit(GalleryEvent.ShowMessage("Could not encrypt items for Vault"))
                return@launch
            }
            val sender = res.deleteOriginalIntentSender
            if (sender != null) {
                _events.emit(GalleryEvent.LaunchVaultDeleteIntent(sender, res.hiddenOriginalIds))
            } else {
                selectedIds.value = emptySet()
                _events.emit(GalleryEvent.ShowMessage("Hidden ${res.hiddenCount} items in Private Vault"))
            }
        }
    }

    fun onVaultDeleteResult(approved: Boolean, mediaIds: List<Long>) {
        viewModelScope.launch {
            if (approved) {
                repository.removeTrashedItemsLocally(mediaIds)
            }
            repository.syncMediaStore()
            selectedIds.value = emptySet()
            val msg = if (approved) {
                "Hidden ${mediaIds.size} items in Private Vault"
            } else {
                "Copied to Vault (originals kept in Gallery)"
            }
            _events.emit(GalleryEvent.ShowMessage(msg))
        }
    }

    fun setColumnCount(columns: Int) {
        columnCountOverride.value = columns.coerceIn(2, 5)
    }

    fun cycleColumnCount() {
        val current = uiState.value.columnCount
        val next = when (current) {
            2 -> 3
            3 -> 4
            4 -> 5
            else -> 2
        }
        columnCountOverride.value = next
    }

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
    }

    fun selectAlbum(album: AlbumSummary) {
        selectedAlbum.value = album
        selectedIds.value = emptySet()
        mode.value = GalleryTabMode.PHOTOS
    }

    fun clearSelectedAlbum() {
        selectedAlbum.value = null
        selectedIds.value = emptySet()
    }

    fun updateSelection(newSelection: Set<Long>) {
        selectedIds.value = newSelection
    }

    fun toggleSelection(mediaId: Long) {
        val current = selectedIds.value
        selectedIds.value = if (mediaId in current) current - mediaId else current + mediaId
    }

    fun selectAllVisible() {
        val visibleIds = uiState.value.mediaItems.map { it.mediaId }.toSet()
        selectedIds.value = if (selectedIds.value.size == visibleIds.size) emptySet() else visibleIds
    }

    fun clearSelection() {
        selectedIds.value = emptySet()
    }

    fun requestTrashSelected() {
        val items = uiState.value.selectedItems
        if (items.isEmpty()) return
        viewModelScope.launch {
            val sender = repository.prepareBatchTrashRequest(items)
            if (sender != null) {
                _events.emit(GalleryEvent.LaunchTrashIntent(sender, items.map { it.mediaId }))
            } else {
                selectedIds.value = emptySet()
                _events.emit(GalleryEvent.ShowMessage("Moved ${items.size} items to trash"))
            }
        }
    }

    fun onTrashRequestResult(approved: Boolean, mediaIds: List<Long>) {
        if (!approved) return
        viewModelScope.launch {
            repository.removeTrashedItemsLocally(mediaIds)
            selectedIds.value = selectedIds.value - mediaIds.toSet()
            _events.emit(GalleryEvent.ShowMessage("Moved ${mediaIds.size} items to system trash"))
        }
    }

    fun syncNow() {
        if (isSyncing.value) return
        viewModelScope.launch {
            isSyncing.value = true
            try {
                repository.syncMediaStore()
            } finally {
                isSyncing.value = false
            }
        }
    }

    fun observeMediaItem(mediaId: Long): StateFlow<MediaItem?> =
        repository.observeMediaById(mediaId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun toggleFavorite(mediaId: Long) {
        viewModelScope.launch { repository.toggleFavorite(mediaId) }
    }

    fun queueForTrash(mediaId: Long) {
        viewModelScope.launch { repository.setReviewState(mediaId, ReviewState.PENDING_TRASH) }
    }

    companion object {
        fun factory(repository: MediaRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    GalleryViewModel(repository) as T
            }
    }
}
