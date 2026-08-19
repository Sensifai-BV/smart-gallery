package com.smartgallery.app.ui.photos

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartgallery.app.core.model.IndexingProgress
import com.smartgallery.app.data.repository.MediaRepository
import com.smartgallery.app.ui.onboarding.hasMediaAccess
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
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
    private val repository: MediaRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    val progress: StateFlow<IndexingProgress> = repository.observeIndexingProgress()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = IndexingProgress()
        )

    private val _hasPermission = MutableStateFlow(hasMediaAccess(context))
    val hasPermission: StateFlow<Boolean> = _hasPermission

    private val _navigateToPhotos = MutableSharedFlow<Unit>()
    val navigateToPhotos: SharedFlow<Unit> = _navigateToPhotos.asSharedFlow()

    init {
        checkPermissionAndScan()
        
        viewModelScope.launch {
            progress.collectLatest { p ->
                val isDone = p.unlocked || (p.total == 0 && !p.isRunning && p.processed == 0)
                if (_hasPermission.value && isDone) {
                    _navigateToPhotos.emit(Unit)
                }
            }
        }
    }

    fun onPermissionResult(granted: Boolean) {
        _hasPermission.value = granted
        if (granted) {
            checkPermissionAndScan()
        }
    }

    private fun checkPermissionAndScan() {
        if (hasMediaAccess(context)) {
            _hasPermission.value = true
            viewModelScope.launch {
                repository.refreshScan()
            }
        } else {
            _hasPermission.value = false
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
