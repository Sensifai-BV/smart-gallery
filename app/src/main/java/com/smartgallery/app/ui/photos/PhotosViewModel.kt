package com.smartgallery.app.ui.photos

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartgallery.app.core.model.IndexingProgress
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.core.model.SearchFilters
import com.smartgallery.app.data.preferences.UserPreferences
import com.smartgallery.app.data.repository.MediaRepository
import com.smartgallery.app.ui.photos.components.SearchSuggestion
import com.smartgallery.app.ui.util.DateHeaders
import com.smartgallery.app.ui.util.GalleryRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class PhotosUiState(
    val rows: List<GalleryRow> = emptyList(),
    val items: List<MediaItem> = emptyList(),
    val query: String = "",
    val searchActive: Boolean = false,
    val isSearching: Boolean = false,
    val progress: IndexingProgress = IndexingProgress(),
    val bannerVisible: Boolean = true,
    val unlocked: Boolean = false,
    val recents: List<String> = emptyList(),
    val suggestions: List<SearchSuggestion> = defaultSuggestions(),
    val empty: Boolean = true,
    val resultCount: Int = 0
)

private fun defaultSuggestions(): List<SearchSuggestion> = listOf(
    SearchSuggestion("beach"),
    SearchSuggestion("receipt"),
    SearchSuggestion("dog"),
    SearchSuggestion("screenshot"),
    SearchSuggestion("last summer")
)

@HiltViewModel
class PhotosViewModel @Inject constructor(
    private val repository: MediaRepository,
    private val preferences: UserPreferences
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val searchActive = MutableStateFlow(false)
    private val bannerVisible = MutableStateFlow(true)

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private val visibleItems = query
        .debounce { if (it.isEmpty()) 0L else 180L }
        .distinctUntilChanged()
        .flatMapLatest { text ->
            if (text.isBlank()) {
                repository.observeMedia()
            } else {
                flow {
                    emit(repository.search(text, SearchFilters()).items)
                }
            }
        }

    val state: StateFlow<PhotosUiState> = combine(
        visibleItems,
        query,
        searchActive,
        bannerVisible,
        combine(repository.observeIndexingProgress(), preferences.recentSearches, ::Pair)
    ) { items, q, active, banner, (progress, recents) ->
        val unlocked = progress.unlocked || items.isNotEmpty()
        PhotosUiState(
            rows = DateHeaders.group(items),
            items = items,
            query = q,
            searchActive = active,
            isSearching = q.isNotBlank(),
            progress = progress,
            bannerVisible = banner,
            unlocked = unlocked,
            recents = recents,
            suggestions = defaultSuggestions(),
            empty = items.isEmpty(),
            resultCount = items.size
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PhotosUiState()
    )

    init {
        viewModelScope.launch {
            repository.refreshScan()
        }
    }

    fun onQueryChange(value: String) {
        query.value = value
    }

    fun onSearch(value: String) {
        query.value = value
        viewModelScope.launch { preferences.addRecentSearch(value) }
    }

    fun onActiveChange(active: Boolean) {
        searchActive.value = active
    }

    fun dismissBanner() {
        bannerVisible.value = false
    }

    fun retryIndexing() {
        viewModelScope.launch { repository.startIndexing(force = true) }
    }
}


