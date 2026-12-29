package com.kleargallery.feature.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kleargallery.core.data.repository.MediaRepository
import com.kleargallery.core.model.VaultItem
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class VaultUiState(
    val isUnlocked: Boolean = false,
    val items: List<VaultItem> = emptyList(),
    val selectedVaultIds: Set<String> = emptySet(),
    val isBusy: Boolean = false,
) {
    val isSelectionMode: Boolean get() = selectedVaultIds.isNotEmpty()
    val selectedItems: List<VaultItem> get() = items.filter { it.vaultId in selectedVaultIds }
}

class VaultViewModel(
    private val repository: MediaRepository,
) : ViewModel() {

    private val isUnlocked = MutableStateFlow(false)
    private val selectedVaultIds = MutableStateFlow<Set<String>>(emptySet())
    private val isBusy = MutableStateFlow(false)
    private val _messages = MutableSharedFlow<String>()
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val uiState: StateFlow<VaultUiState> = combine(
        isUnlocked,
        repository.observeVaultItems(),
        selectedVaultIds,
        isBusy,
    ) { unlocked, items, selected, busy ->
        VaultUiState(
            isUnlocked = unlocked,
            items = items,
            selectedVaultIds = selected,
            isBusy = busy,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = VaultUiState(),
    )

    fun onUnlocked() {
        isUnlocked.value = true
    }

    fun lock() {
        isUnlocked.value = false
        selectedVaultIds.value = emptySet()
    }

    fun updateSelection(ids: Set<String>) {
        selectedVaultIds.value = ids
    }

    fun toggleSelection(vaultId: String) {
        val current = selectedVaultIds.value
        selectedVaultIds.value = if (vaultId in current) current - vaultId else current + vaultId
    }

    fun selectAll() {
        val all = uiState.value.items.map { it.vaultId }.toSet()
        selectedVaultIds.value = if (selectedVaultIds.value.size == all.size) emptySet() else all
    }

    fun clearSelection() {
        selectedVaultIds.value = emptySet()
    }

    suspend fun loadThumbnailBytes(vaultId: String): ByteArray? =
        repository.decryptVaultThumbnail(vaultId)

    suspend fun loadFullBytes(vaultId: String): ByteArray? =
        repository.decryptVaultFull(vaultId)

    suspend fun decryptVideoTempFile(vaultId: String): java.io.File? =
        repository.decryptVaultToTempFile(vaultId, "mp4")

    fun restoreSelected() {
        val items = uiState.value.selectedItems
        if (items.isEmpty() || isBusy.value) return
        viewModelScope.launch {
            isBusy.value = true
            try {
                val restored = repository.restoreFromVault(items)
                selectedVaultIds.value = emptySet()
                _messages.emit("Restored $restored items to Gallery")
            } finally {
                isBusy.value = false
            }
        }
    }

    fun restoreSingle(item: VaultItem) {
        if (isBusy.value) return
        viewModelScope.launch {
            isBusy.value = true
            try {
                val restored = repository.restoreFromVault(listOf(item))
                if (restored > 0) _messages.emit("Restored to Gallery")
            } finally {
                isBusy.value = false
            }
        }
    }

    fun deleteSelectedPermanently() {
        val ids = selectedVaultIds.value.toList()
        if (ids.isEmpty() || isBusy.value) return
        viewModelScope.launch {
            isBusy.value = true
            try {
                repository.deleteFromVaultPermanently(ids)
                selectedVaultIds.value = emptySet()
                _messages.emit("Permanently deleted ${ids.size} items")
            } finally {
                isBusy.value = false
            }
        }
    }

    fun deleteSinglePermanently(vaultId: String) {
        if (isBusy.value) return
        viewModelScope.launch {
            isBusy.value = true
            try {
                repository.deleteFromVaultPermanently(listOf(vaultId))
                _messages.emit("Permanently deleted")
            } finally {
                isBusy.value = false
            }
        }
    }

    companion object {
        fun factory(repository: MediaRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    VaultViewModel(repository) as T
            }
    }
}
