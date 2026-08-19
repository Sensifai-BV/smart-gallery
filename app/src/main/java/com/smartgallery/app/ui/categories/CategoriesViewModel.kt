package com.smartgallery.app.ui.categories

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartgallery.app.core.model.CategoryBucket
import com.smartgallery.app.core.model.FaceCluster
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.data.repository.MediaRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class CategoriesUiState(
    val people: List<FaceCluster> = emptyList(),
    val families: List<CategoryBucket> = emptyList(),
    val keys: List<CategoryBucket> = emptyList(),
    val empty: Boolean = true
)

@HiltViewModel
class CategoriesViewModel @Inject constructor(
    private val repository: MediaRepository
) : ViewModel() {

    val state: StateFlow<CategoriesUiState> = combine(
        repository.observeFaceClusters(),
        repository.observeFamilyBuckets(),
        repository.observeKeyBuckets()
    ) { people, families, keys ->
        CategoriesUiState(
            people = people,
            families = families,
            keys = keys,
            empty = people.isEmpty() && families.isEmpty() && keys.isEmpty()
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoriesUiState())

    fun rename(clusterId: Long, name: String) {
        viewModelScope.launch { repository.renamePerson(clusterId, name) }
    }
}

@HiltViewModel
class CategoryBrowserViewModel @Inject constructor(
    private val repository: MediaRepository,
    savedStateHandle: androidx.lifecycle.SavedStateHandle
) : ViewModel() {
    private val key: String = savedStateHandle.get<String>("key").orEmpty()
    val title: String = key

    val items: StateFlow<List<MediaItem>> = when {
        key == "places" -> repository.observeMedia() // Simplified
        key == "documents" || key == "receipts" || key == "ids" -> repository.observeDocuments()
        key == "people" -> repository.observeByStaticCategory("people")
        else -> repository.observeByPrimaryKey(key).combine(repository.observeByStaticCategory(key)) { pk, sc ->
            (pk + sc).distinctBy { it.id }
        }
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
