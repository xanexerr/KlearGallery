package com.kleargallery.core.data.sync

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.syncDataStore by preferencesDataStore(name = "sync_preferences")

enum class AppThemeMode(val code: String, val label: String) {
    SYSTEM("SYSTEM", "System"),
    LIGHT("LIGHT", "Light"),
    DARK("DARK", "Dark"),
    ;

    companion object {
        fun fromCode(code: String?): AppThemeMode = entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

data class GallerySettings(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val defaultColumns: Int = 3,
    val blurThreshold: Float = 60f,
    val autoScanEnabled: Boolean = true,
)

data class SyncState(
    val mediaStoreVersion: String?,
    val lastSyncedGeneration: Long,
)

class SyncPreferences(private val context: Context) {
    private val keyVersion = stringPreferencesKey("mediastore_version")
    private val keyGeneration = longPreferencesKey("last_synced_generation")
    private val keyAutoScan = booleanPreferencesKey("auto_scan_enabled")
    private val keySensitivity = intPreferencesKey("duplicate_max_hamming")
    private val keyThemeMode = stringPreferencesKey("theme_mode")
    private val keyDynamicColor = booleanPreferencesKey("dynamic_color")
    private val keyDefaultColumns = intPreferencesKey("default_columns")
    private val keyBlurThreshold = floatPreferencesKey("blur_threshold")

    val autoScanEnabled: Flow<Boolean> = context.syncDataStore.data.map { prefs ->
        prefs[keyAutoScan] ?: true
    }

    val duplicateMaxHamming: Flow<Int> = context.syncDataStore.data.map { prefs ->
        prefs[keySensitivity] ?: 7
    }

    val settings: Flow<GallerySettings> = context.syncDataStore.data.map { prefs ->
        GallerySettings(
            themeMode = AppThemeMode.fromCode(prefs[keyThemeMode]),
            dynamicColor = prefs[keyDynamicColor] ?: true,
            defaultColumns = (prefs[keyDefaultColumns] ?: 3).coerceIn(2, 5),
            blurThreshold = (prefs[keyBlurThreshold] ?: 60f).coerceIn(25f, 140f),
            autoScanEnabled = prefs[keyAutoScan] ?: true,
        )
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

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.syncDataStore.edit { it[keyThemeMode] = mode.code }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.syncDataStore.edit { it[keyDynamicColor] = enabled }
    }

    suspend fun setDefaultColumns(columns: Int) {
        context.syncDataStore.edit { it[keyDefaultColumns] = columns.coerceIn(2, 5) }
    }

    suspend fun setBlurThreshold(threshold: Float) {
        context.syncDataStore.edit { it[keyBlurThreshold] = threshold.coerceIn(25f, 140f) }
    }
}
