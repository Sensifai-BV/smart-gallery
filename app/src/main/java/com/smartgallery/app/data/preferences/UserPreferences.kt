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

    suspend fun setOnboardingComplete() {
        context.dataStore.edit { it[ONBOARDING] = true }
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
    }
}
