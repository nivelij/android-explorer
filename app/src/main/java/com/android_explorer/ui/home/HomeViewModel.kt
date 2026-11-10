package com.android_explorer.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.android_explorer.data.FileDetails
import com.android_explorer.data.FileItem
import com.android_explorer.data.FileRepository
import com.android_explorer.data.MediaStoreRepository
import com.android_explorer.data.RecentFilesRepository
import com.android_explorer.data.StorageBreakdown
import com.android_explorer.data.StorageRepository
import com.android_explorer.data.VolumeStat
import com.android_explorer.service.FileJobService
import com.android_explorer.util.Permissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeUiState(
    val loading: Boolean = true,
    val hasAccess: Boolean = false,
    val volumes: List<VolumeStat> = emptyList(),
    val recents: List<FileItem> = emptyList(),
    // Null until the MediaStore pass finishes; Home draws a plain used/free bar until then.
    val breakdown: StorageBreakdown? = null,
)

class HomeViewModel(app: Application) : AndroidViewModel(app) {

    private val storageRepo = StorageRepository(app)
    private val recentsRepo = RecentFilesRepository(app)
    private val fileRepo = FileRepository()
    private val mediaRepo = MediaStoreRepository()

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private val _details = MutableStateFlow<FileDetails?>(null)
    val details: StateFlow<FileDetails?> = _details.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            val hasAccess = Permissions.hasAllFilesAccess()
            _state.value = _state.value.copy(loading = true, hasAccess = hasAccess)
            val volumes = withContext(Dispatchers.IO) { storageRepo.volumes() }
            val recents = if (hasAccess) withContext(Dispatchers.IO) { recentsRepo.recentFiles() } else emptyList()
            _state.value = _state.value.copy(
                loading = false,
                hasAccess = hasAccess,
                volumes = volumes,
                recents = recents,
            )
            if (hasAccess) {
                val breakdown = withContext(Dispatchers.IO) {
                    runCatching { mediaRepo.breakdown(getApplication()) }.getOrNull()
                }
                _state.value = _state.value.copy(breakdown = breakdown)
            }
        }
    }

    fun showDetails(item: FileItem) {
        viewModelScope.launch {
            _details.value = withContext(Dispatchers.IO) { fileRepo.details(item) }
        }
    }

    fun dismissDetails() {
        _details.value = null
    }

    fun delete(item: FileItem) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { fileRepo.delete(listOf(item)) }
            refresh()
        }
    }

    fun extract(item: FileItem) {
        val f = item.file ?: return
        val dest = fileRepo.extractionTargetFor(f)
        FileJobService.extract(getApplication(), f.absolutePath, dest.absolutePath)
    }
}
