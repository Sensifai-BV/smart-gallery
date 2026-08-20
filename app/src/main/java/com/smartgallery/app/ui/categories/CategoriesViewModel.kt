package com.smartgallery.app.ui.categories

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartgallery.app.core.model.CategoryBucket
import com.smartgallery.app.core.model.CategoryKind
import com.smartgallery.app.core.model.FaceCluster
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.data.repository.MediaRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class CategoriesUiState(
    val people: List<FaceCluster> = emptyList(),
    val groups: List<CategoryBucket> = emptyList(),
    val families: List<CategoryBucket> = emptyList(),
    val keys: List<CategoryBucket> = emptyList(),
    val duplicates: CategoryBucket? = null,
    val places: List<CategoryBucket> = emptyList(),
    val empty: Boolean = true,
    val pendingMergePrompt: Pair<Long, Pair<String, FaceCluster>>? = null
)

@HiltViewModel
class CategoriesViewModel @Inject constructor(
    private val repository: MediaRepository
) : ViewModel() {

    private val pendingMergePrompt = MutableStateFlow<Pair<Long, Pair<String, FaceCluster>>?>(null)

    val state: StateFlow<CategoriesUiState> = combine(
        repository.observeFaceClusters(),
        repository.observeGroupBuckets(),
        repository.observeFamilyBuckets(),
        repository.observeKeyBuckets(),
        repository.observeDuplicateGroups(),
        repository.observeCities(),
        pendingMergePrompt
    ) { args: Array<Any?> ->
        @Suppress("UNCHECKED_CAST")
        val people = args[0] as List<FaceCluster>
        @Suppress("UNCHECKED_CAST")
        val groups = args[1] as List<CategoryBucket>
        @Suppress("UNCHECKED_CAST")
        val families = args[2] as List<CategoryBucket>
        @Suppress("UNCHECKED_CAST")
        val keys = args[3] as List<CategoryBucket>
        @Suppress("UNCHECKED_CAST")
        val duplicateGroups = args[4] as List<com.smartgallery.app.domain.duplicates.DuplicateGroup>
        @Suppress("UNCHECKED_CAST")
        val cities = args[5] as List<String>
        @Suppress("UNCHECKED_CAST")
        val mergePrompt = args[6] as Pair<Long, Pair<String, FaceCluster>>?

        val sortedPeople = people.sortedWith(
            compareByDescending<FaceCluster> { !it.displayName.isNullOrBlank() }
                .thenByDescending { it.memberCount }
        )

        val duplicateBucket = if (duplicateGroups.isNotEmpty()) {
            val totalDupes = duplicateGroups.sumOf { it.items.size }
            val cover = duplicateGroups.firstOrNull()?.items?.firstOrNull()?.uriString
            CategoryBucket(
                key = "duplicates",
                titleResHint = "album_duplicates",
                localizedTitle = null,
                itemCount = totalDupes,
                coverUriString = cover,
                kind = CategoryKind.KEYS
            )
        } else null

        val placeBuckets = cities.map { city ->
            CategoryBucket(
                key = "city:$city",
                titleResHint = city,
                localizedTitle = city,
                itemCount = 0,
                coverUriString = null,
                kind = CategoryKind.PLACES
            )
        }

        CategoriesUiState(
            people = sortedPeople,
            groups = groups,
            families = families,
            keys = keys,
            duplicates = duplicateBucket,
            places = placeBuckets,
            empty = sortedPeople.isEmpty() && groups.isEmpty() && families.isEmpty() && keys.isEmpty() && duplicateBucket == null,
            pendingMergePrompt = mergePrompt
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoriesUiState())

    fun rename(clusterId: Long, name: String) {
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

    fun dismiss(clusterId: Long) {
        viewModelScope.launch { repository.dismissCluster(clusterId) }
    }
}

@HiltViewModel
class CategoryBrowserViewModel @Inject constructor(
    private val repository: MediaRepository,
    savedStateHandle: androidx.lifecycle.SavedStateHandle
) : ViewModel() {
    private val key: String = savedStateHandle.get<String>("key").orEmpty()
    val title: String = key.removePrefix("group:").removePrefix("person:").removePrefix("city:")

    val items: StateFlow<List<MediaItem>> = when {
        key == "duplicates" -> repository.observeDuplicatesMedia()
        key.startsWith("city:") -> repository.observeByCity(key.removePrefix("city:"))
        key.startsWith("group:") -> repository.observeByPeopleGroup(key.removePrefix("group:"))
        key.startsWith("person:") -> repository.observeMediaForCluster(key.removePrefix("person:").toLongOrNull() ?: 0L)
        key == "places" -> repository.observeMedia()
        key == "documents" -> repository.observeDocuments()
        key == "people" -> repository.observeByStaticCategory("people")
        else -> repository.observeByKeyOrCategory(key)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

@HiltViewModel
class PersonBrowserViewModel @Inject constructor(
    private val repository: MediaRepository,
    savedStateHandle: androidx.lifecycle.SavedStateHandle
) : ViewModel() {
    val clusterId: Long = savedStateHandle.get<Long>("clusterId") ?: 0L
    val items: StateFlow<List<MediaItem>> =
        repository.observeMediaForCluster(clusterId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val cluster: StateFlow<FaceCluster?> =
        repository.observeFaceClusters()
            .combine(kotlinx.coroutines.flow.flowOf(clusterId)) { list, id -> list.firstOrNull { it.id == id } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun rename(name: String) {
        viewModelScope.launch { repository.renamePerson(clusterId, name) }
    }
}
