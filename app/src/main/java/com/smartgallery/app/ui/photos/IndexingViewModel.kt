package com.smartgallery.app.ui.photos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartgallery.app.core.model.IndexingProgress
import com.smartgallery.app.data.repository.MediaRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class IndexingViewModel @Inject constructor(
    private val repository: MediaRepository
) : ViewModel() {

    val progress: StateFlow<IndexingProgress> = repository.observeIndexingProgress()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = IndexingProgress()
        )

    private val _navigateToPhotos = MutableSharedFlow<Unit>()
    val navigateToPhotos: SharedFlow<Unit> = _navigateToPhotos.asSharedFlow()

    init {
        viewModelScope.launch {
            repository.refreshScan()
            
            progress.collectLatest { p ->
                if (p.unlocked || (p.total == 0 && !p.isRunning && p.processed == 0)) {
                    _navigateToPhotos.emit(Unit)
                }
            }
        }
    }

    fun onBrowseAnyway() {
        if (progress.value.processed >= 1) {
            viewModelScope.launch {
                _navigateToPhotos.emit(Unit)
            }
        }
    }
}
