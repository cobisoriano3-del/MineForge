package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.mcforgeDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mcforge_preferences",
)

data class StoredPreferences(
    val folderUri: String? = null,
    val folderName: String? = null,
    val adBlockerEnabled: Boolean = true,
    val blockedRequestsCount: Int = 0,
    val activeSiteName: String? = null,
    val mcpedlLastUrl: String? = null,
    val curseForgeLastUrl: String? = null,
    val totalDownloadsSaved: Int = 0,
    val lastSavedFileName: String? = null,
    val lastSavedAtMs: Long = 0L,
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val FOLDER_URI = stringPreferencesKey("download_folder_uri")
        val FOLDER_NAME = stringPreferencesKey("download_folder_name")
        val AD_BLOCKER_ENABLED = booleanPreferencesKey("ad_blocker_enabled")
        val BLOCKED_REQUESTS_COUNT = intPreferencesKey("blocked_requests_count")
        val ACTIVE_SITE_NAME = stringPreferencesKey("active_site_name")
        val MCPEDL_LAST_URL = stringPreferencesKey("mcpedl_last_url")
        val CURSEFORGE_LAST_URL = stringPreferencesKey("curseforge_last_url")
        val TOTAL_DOWNLOADS_SAVED = intPreferencesKey("total_downloads_saved")
        val LAST_SAVED_FILE_NAME = stringPreferencesKey("last_saved_file_name")
        val LAST_SAVED_AT_MS = longPreferencesKey("last_saved_at_ms")
    }

    val preferencesFlow: Flow<StoredPreferences> = context.mcforgeDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            StoredPreferences(
                folderUri = prefs[Keys.FOLDER_URI],
                folderName = prefs[Keys.FOLDER_NAME],
                adBlockerEnabled = prefs[Keys.AD_BLOCKER_ENABLED] ?: true,
                blockedRequestsCount = (prefs[Keys.BLOCKED_REQUESTS_COUNT] ?: 0).coerceAtLeast(0),
                activeSiteName = prefs[Keys.ACTIVE_SITE_NAME],
                mcpedlLastUrl = prefs[Keys.MCPEDL_LAST_URL],
                curseForgeLastUrl = prefs[Keys.CURSEFORGE_LAST_URL],
                totalDownloadsSaved = (prefs[Keys.TOTAL_DOWNLOADS_SAVED] ?: 0).coerceAtLeast(0),
                lastSavedFileName = prefs[Keys.LAST_SAVED_FILE_NAME],
                lastSavedAtMs = (prefs[Keys.LAST_SAVED_AT_MS] ?: 0L).coerceAtLeast(0L),
            )
        }

    suspend fun saveDownloadFolder(uriString: String, displayName: String) {
        context.mcforgeDataStore.edit { prefs ->
            prefs[Keys.FOLDER_URI] = uriString
            prefs[Keys.FOLDER_NAME] = displayName
        }
    }

    suspend fun setAdBlockerEnabled(enabled: Boolean) {
        context.mcforgeDataStore.edit { prefs ->
            prefs[Keys.AD_BLOCKER_ENABLED] = enabled
        }
    }

    suspend fun saveBlockedRequestsCount(count: Int) {
        context.mcforgeDataStore.edit { prefs ->
            prefs[Keys.BLOCKED_REQUESTS_COUNT] = count.coerceAtLeast(0)
        }
    }

    suspend fun saveActiveSite(siteName: String) {
        context.mcforgeDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_SITE_NAME] = siteName
        }
    }

    suspend fun saveLastUrl(isMcpedl: Boolean, url: String) {
        context.mcforgeDataStore.edit { prefs ->
            val key = if (isMcpedl) Keys.MCPEDL_LAST_URL else Keys.CURSEFORGE_LAST_URL
            prefs[key] = url
        }
    }

    suspend fun resetLastUrls() {
        context.mcforgeDataStore.edit { prefs ->
            prefs.remove(Keys.MCPEDL_LAST_URL)
            prefs.remove(Keys.CURSEFORGE_LAST_URL)
        }
    }

    suspend fun recordDownloadSaved(fileName: String, savedAtMs: Long): Int {
        var newTotal = 0
        context.mcforgeDataStore.edit { prefs ->
            newTotal = ((prefs[Keys.TOTAL_DOWNLOADS_SAVED] ?: 0) + 1).coerceAtLeast(1)
            prefs[Keys.TOTAL_DOWNLOADS_SAVED] = newTotal
            prefs[Keys.LAST_SAVED_FILE_NAME] = fileName
            prefs[Keys.LAST_SAVED_AT_MS] = savedAtMs
        }
        return newTotal
    }
}
