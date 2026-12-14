package com.example.offlinegallery.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import javax.inject.Inject
import javax.inject.Singleton

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "offline_gallery_prefs"
)

/** User-configurable settings controlling model downloads, indexing constraints, and search history. */
data class UserPreferences(
    val wifiOnlyDownload: Boolean = true,
    val requireChargingForIndexing: Boolean = false,
    val indexingPaused: Boolean = false,
    val recentSearches: List<String> = emptyList()
)

/** DataStore-backed preferences repository. */
@Singleton
class UserPreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val WIFI_ONLY_DOWNLOAD = booleanPreferencesKey("wifi_only_download")
        val REQUIRE_CHARGING_FOR_INDEXING = booleanPreferencesKey("require_charging_for_indexing")
        val INDEXING_PAUSED = booleanPreferencesKey("indexing_paused")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches_json")
    }

    val preferences: Flow<UserPreferences> = context.userPreferencesDataStore.data.map { prefs ->
        UserPreferences(
            wifiOnlyDownload = prefs[Keys.WIFI_ONLY_DOWNLOAD] ?: true,
            requireChargingForIndexing = prefs[Keys.REQUIRE_CHARGING_FOR_INDEXING] ?: false,
            indexingPaused = prefs[Keys.INDEXING_PAUSED] ?: false,
            recentSearches = decodeRecentSearches(prefs[Keys.RECENT_SEARCHES])
        )
    }

    suspend fun getSnapshot(): UserPreferences = preferences.first()

    suspend fun setWifiOnlyDownload(enabled: Boolean) {
        context.userPreferencesDataStore.edit { it[Keys.WIFI_ONLY_DOWNLOAD] = enabled }
    }

    suspend fun setRequireChargingForIndexing(enabled: Boolean) {
        context.userPreferencesDataStore.edit { it[Keys.REQUIRE_CHARGING_FOR_INDEXING] = enabled }
    }

    suspend fun setIndexingPaused(paused: Boolean) {
        context.userPreferencesDataStore.edit { it[Keys.INDEXING_PAUSED] = paused }
    }

    suspend fun addRecentSearch(query: String) {
        val normalized = query.trim()
        if (normalized.isEmpty()) return
        context.userPreferencesDataStore.edit { prefs ->
            val current = decodeRecentSearches(prefs[Keys.RECENT_SEARCHES])
            val updated = (listOf(normalized) + current.filterNot { it.equals(normalized, ignoreCase = true) })
                .take(MAX_RECENT_SEARCHES)
            prefs[Keys.RECENT_SEARCHES] = encodeRecentSearches(updated)
        }
    }

    suspend fun clearRecentSearches() {
        context.userPreferencesDataStore.edit { it.remove(Keys.RECENT_SEARCHES) }
    }

    private fun decodeRecentSearches(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            List(array.length()) { idx -> array.getString(idx) }
        }.getOrDefault(emptyList())
    }

    private fun encodeRecentSearches(items: List<String>): String {
        val array = JSONArray()
        items.forEach { array.put(it) }
        return array.toString()
    }

    private companion object {
        const val MAX_RECENT_SEARCHES = 8
    }
}
