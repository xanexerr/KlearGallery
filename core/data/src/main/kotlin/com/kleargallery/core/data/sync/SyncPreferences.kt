package com.kleargallery.core.data.sync

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.syncDataStore by preferencesDataStore(name = "sync_preferences")

data class SyncState(
    val mediaStoreVersion: String?,
    val lastSyncedGeneration: Long,
)

class SyncPreferences(private val context: Context) {
    private val keyVersion = stringPreferencesKey("mediastore_version")
    private val keyGeneration = longPreferencesKey("last_synced_generation")
    private val keyAutoScan = booleanPreferencesKey("auto_scan_enabled")
    private val keySensitivity = intPreferencesKey("duplicate_max_hamming")

    val autoScanEnabled: Flow<Boolean> = context.syncDataStore.data.map { prefs ->
        prefs[keyAutoScan] ?: true
    }

    val duplicateMaxHamming: Flow<Int> = context.syncDataStore.data.map { prefs ->
        prefs[keySensitivity] ?: 7
    }

    suspend fun read(): SyncState {
        val prefs = context.syncDataStore.data.first()
        return SyncState(
            mediaStoreVersion = prefs[keyVersion],
            lastSyncedGeneration = prefs[keyGeneration] ?: 0L,
        )
    }

    suspend fun update(version: String?, generation: Long) {
        context.syncDataStore.edit { prefs ->
            if (version != null) {
                prefs[keyVersion] = version
            }
            prefs[keyGeneration] = generation
        }
    }

    suspend fun setAutoScanEnabled(enabled: Boolean) {
        context.syncDataStore.edit { it[keyAutoScan] = enabled }
    }

    suspend fun setDuplicateMaxHamming(maxHamming: Int) {
        context.syncDataStore.edit { it[keySensitivity] = maxHamming.coerceIn(2, 16) }
    }
}
