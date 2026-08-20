package com.smartgallery.app.ui.photos

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartgallery.app.core.ai.ModelDownloadManager
import com.smartgallery.app.core.model.IndexingProgress
import com.smartgallery.app.data.repository.MediaRepository
import com.smartgallery.app.ui.onboarding.hasMediaAccess
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface SetupState {
    data object CheckingPermission : SetupState
    data class PermissionDenied(val isPermanent: Boolean = false) : SetupState
    data class DownloadingModels(
        val progressFraction: Float = 0f,
        val statusMessage: String = "",
        val downloadedBytes: Long = 0L,
        val totalBytes: Long = 0L,
        val hasFailed: Boolean = false,
        val errorMessage: String? = null
    ) : SetupState
    data class ScanningMedia(val statusMessage: String = "") : SetupState
    data class IndexingLibrary(
        val processed: Int = 0,
        val total: Int = 0,
        val percent: Int = 0,
        val isRunning: Boolean = true,
        val statusMessage: String = ""
    ) : SetupState
    data object Ready : SetupState
}

@HiltViewModel
class IndexingViewModel @Inject constructor(
    private val repository: MediaRepository,
    private val modelDownloadManager: ModelDownloadManager,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val _setupState = MutableStateFlow<SetupState>(SetupState.CheckingPermission)
    val setupState: StateFlow<SetupState> = _setupState.asStateFlow()

    val indexingProgress: StateFlow<IndexingProgress> = repository.observeIndexingProgress()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = IndexingProgress()
        )

    private val _navigateToPhotos = MutableSharedFlow<Unit>()
    val navigateToPhotos: SharedFlow<Unit> = _navigateToPhotos.asSharedFlow()

    private var setupJob: Job? = null
    private var hasStarted = false

    init {
        startSetupFlow()
    }

    fun onPermissionResult(granted: Boolean) {
        if (granted) {
            startSetupFlow()
        } else {
            _setupState.value = SetupState.PermissionDenied(isPermanent = false)
        }
    }

    fun startSetupFlow() {
        setupJob?.cancel()
        setupJob = viewModelScope.launch {
            if (!hasMediaAccess(context)) {
                _setupState.value = SetupState.PermissionDenied(isPermanent = false)
                return@launch
            }

            // Step 1: Check Models
            if (!modelDownloadManager.areAllModelsDownloaded()) {
                val missingBytes = modelDownloadManager.getTotalMissingBytes()
                _setupState.value = SetupState.DownloadingModels(
                    progressFraction = 0f,
                    statusMessage = "Downloading AI models for visual recognition...",
                    downloadedBytes = 0L,
                    totalBytes = missingBytes,
                    hasFailed = false
                )

                val result = modelDownloadManager.downloadModels { progress, status, dl, total ->
                    _setupState.value = SetupState.DownloadingModels(
                        progressFraction = progress,
                        statusMessage = status,
                        downloadedBytes = dl,
                        totalBytes = total,
                        hasFailed = false
                    )
                }

                if (result.isFailure) {
                    _setupState.value = SetupState.DownloadingModels(
                        progressFraction = 0f,
                        statusMessage = "Could not download AI models.",
                        downloadedBytes = 0L,
                        totalBytes = missingBytes,
                        hasFailed = true,
                        errorMessage = result.exceptionOrNull()?.message
                    )
                    return@launch
                }
            }

            proceedToScanningAndIndexing()
        }
    }

    fun retryModelDownload() {
        startSetupFlow()
    }

    fun skipModelDownload() {
        viewModelScope.launch {
            proceedToScanningAndIndexing()
        }
    }

    private suspend fun proceedToScanningAndIndexing() {
        _setupState.value = SetupState.ScanningMedia(statusMessage = "Scanning media library...")
        repository.refreshScan()
        delay(600)

        // Observe indexing progress
        indexingProgress.collectLatest { p ->
            if (p.total == 0 && !p.isRunning) {
                // Empty library or scan completed with 0 items
                _setupState.value = SetupState.Ready
                _navigateToPhotos.emit(Unit)
            } else {
                _setupState.value = SetupState.IndexingLibrary(
                    processed = p.processed,
                    total = p.total,
                    percent = p.percent,
                    isRunning = p.isRunning,
                    statusMessage = "Indexing photos and videos..."
                )

                if (p.unlocked || (p.total > 0 && p.processed >= p.total)) {
                    _setupState.value = SetupState.Ready
                    _navigateToPhotos.emit(Unit)
                }
            }
        }
    }

    fun onBrowseAnyway() {
        val current = _setupState.value
        if (current is SetupState.IndexingLibrary && (current.processed >= 1 || current.total == 0)) {
            viewModelScope.launch {
                _setupState.value = SetupState.Ready
                _navigateToPhotos.emit(Unit)
            }
        } else if (current is SetupState.ScanningMedia) {
            viewModelScope.launch {
                _setupState.value = SetupState.Ready
                _navigateToPhotos.emit(Unit)
            }
        }
    }
}
