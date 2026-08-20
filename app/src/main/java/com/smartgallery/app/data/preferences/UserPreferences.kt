package com.smartgallery.app.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "smart_gallery_prefs")

@Singleton
class UserPreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val onboardingComplete: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[ONBOARDING] == true
    }

    val recentSearches: Flow<List<String>> = context.dataStore.data.map { prefs ->
        prefs[RECENTS]?.toList()?.asReversed() ?: emptyList()
    }

    val skippedFaceClusters: Flow<Set<Long>> = context.dataStore.data.map { prefs ->
        prefs[SKIPPED_CLUSTERS]?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
    }

    val hideDuplicatesOnTimeline: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[HIDE_DUPLICATES] ?: true // Default true
    }

    suspend fun setOnboardingComplete() {
        context.dataStore.edit { it[ONBOARDING] = true }
    }

    suspend fun setHideDuplicatesOnTimeline(hide: Boolean) {
        context.dataStore.edit { it[HIDE_DUPLICATES] = hide }
    }

    suspend fun skipFaceCluster(clusterId: Long) {
        context.dataStore.edit { prefs ->
            val current = prefs[SKIPPED_CLUSTERS]?.toMutableSet() ?: mutableSetOf()
            current.add(clusterId.toString())
            prefs[SKIPPED_CLUSTERS] = current
        }
    }

    suspend fun resetSkippedFaceClusters() {
        context.dataStore.edit { prefs ->
            prefs.remove(SKIPPED_CLUSTERS)
        }
    }

    suspend fun addRecentSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = prefs[RECENTS]?.toMutableList() ?: mutableListOf()
            current.remove(trimmed)
            current.add(trimmed)
            while (current.size > 12) current.removeAt(0)
            prefs[RECENTS] = current.toSet()
        }
    }

    companion object {
        private val ONBOARDING = booleanPreferencesKey("onboarding_complete")
        private val RECENTS = stringSetPreferencesKey("recent_searches")
        private val SKIPPED_CLUSTERS = stringSetPreferencesKey("skipped_face_clusters")
        private val HIDE_DUPLICATES = booleanPreferencesKey("hide_duplicates_timeline")
    }
}
