package com.smartgallery.app.ui.photos

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.insertSeparators
import androidx.paging.map
import com.smartgallery.app.core.model.FaceCluster
import com.smartgallery.app.core.model.IndexingProgress
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.core.model.SearchFilters
import com.smartgallery.app.data.preferences.UserPreferences
import com.smartgallery.app.data.repository.MediaRepository
import com.smartgallery.app.ui.photos.components.SearchSuggestion
import com.smartgallery.app.ui.util.DateHeaders
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed class PagingItem {
    data class Photo(val item: MediaItem) : PagingItem()
    data class Header(val epochMs: Long) : PagingItem()
}

@Immutable
data class PhotosUiState(
    val query: String = "",
    val searchActive: Boolean = false,
    val isSearching: Boolean = false,
    val bannerVisible: Boolean = true,
    val recents: List<String> = emptyList(),
    val suggestions: List<SearchSuggestion> = defaultSuggestions(),
    val resultCount: Int = 0,
    val pendingMergePrompt: Pair<Long, Pair<String, FaceCluster>>? = null // (renamingClusterId, (name, existingCluster))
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
    private val pendingMergePrompt = MutableStateFlow<Pair<Long, Pair<String, FaceCluster>>?>(null)

    val pagedMedia: Flow<PagingData<PagingItem>> = repository.observePagedMedia()
        .map { pagingData ->
            pagingData.map { PagingItem.Photo(it) }
                .insertSeparators { before, after ->
                    val afterItem = (after as? PagingItem.Photo)?.item ?: return@insertSeparators null
                    val beforeItem = (before as? PagingItem.Photo)?.item
                    if (beforeItem == null || !DateHeaders.isSameDay(beforeItem.dateTakenEpochMs, afterItem.dateTakenEpochMs)) {
                        PagingItem.Header(afterItem.dateTakenEpochMs)
                    } else {
                        null
                    }
                }
        }
        .cachedIn(viewModelScope)

    val indexingProgress: StateFlow<IndexingProgress> = repository.observeIndexingProgress()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = IndexingProgress()
        )

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val searchResults: Flow<List<MediaItem>> = query
        .debounce { if (it.isEmpty()) 0L else 180L }
        .distinctUntilChanged()
        .flatMapLatest { text ->
            if (text.isBlank()) {
                flowOf(emptyList())
            } else {
                flow {
                    emit(repository.search(text, SearchFilters()).items)
                }
            }
        }

    val unnamedCluster: StateFlow<FaceCluster?> = combine(
        repository.observeUnnamedUndismissedClusters(),
        repository.observeSkippedClusterIds(),
        indexingProgress
    ) { unnamedList, skippedIds, progress ->
        if (progress.unlocked) {
            // Who is this card: memberCount >= 3, not dismissed, not skipped
            unnamedList.firstOrNull { it.id !in skippedIds && it.memberCount >= 3 }
        } else {
            null
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null
    )

    val state: StateFlow<PhotosUiState> = combine(
        query,
        searchActive,
        bannerVisible,
        preferences.recentSearches,
        pendingMergePrompt
    ) { q, active, banner, recents, mergePrompt ->
        PhotosUiState(
            query = q,
            searchActive = active,
            isSearching = q.isNotBlank(),
            bannerVisible = banner,
            recents = recents,
            suggestions = defaultSuggestions(),
            pendingMergePrompt = mergePrompt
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

    fun savePersonName(clusterId: Long, name: String) {
        viewModelScope.launch {
            val trimmed = name.trim()
            val existing = repository.checkPersonNameExists(trimmed, clusterId)
            if (existing != null) {
                pendingMergePrompt.value = clusterId to (trimmed to existing)
            } else {
                repository.renamePerson(clusterId, trimmed)
            }
        }
    }

    fun confirmMerge() {
        val prompt = pendingMergePrompt.value ?: return
        val clusterId = prompt.first
        val existingCluster = prompt.second.second
        viewModelScope.launch {
            repository.mergePersonClusters(loserClusterId = clusterId, winnerClusterId = existingCluster.id)
            pendingMergePrompt.value = null
        }
    }

    fun keepSeparate() {
        val prompt = pendingMergePrompt.value ?: return
        val clusterId = prompt.first
        val name = prompt.second.first
        viewModelScope.launch {
            repository.renamePerson(clusterId, name)
            pendingMergePrompt.value = null
        }
    }

    fun dismissMergeDialog() {
        pendingMergePrompt.value = null
    }

    fun skipPerson(clusterId: Long) {
        viewModelScope.launch { repository.skipCluster(clusterId) }
    }

    fun dismissPerson(clusterId: Long) {
        viewModelScope.launch { repository.dismissCluster(clusterId) }
    }
}
