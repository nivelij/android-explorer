package com.android_explorer.ui.browser

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.android_explorer.archive.ArchiveType
import com.android_explorer.data.FileDetails
import com.android_explorer.data.FileItem
import com.android_explorer.data.FileRepository
import com.android_explorer.data.NodeRef
import com.android_explorer.data.SortBy
import com.android_explorer.data.TransferClipboard
import com.android_explorer.data.ViewMode
import com.android_explorer.service.FileJobService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class BrowserUiState(
    val dir: File,
    val items: List<FileItem> = emptyList(),
    val selected: Set<String> = emptySet(),
    val sortBy: SortBy = SortBy.NAME,
    val ascending: Boolean = true,
    val showHidden: Boolean = false,
    val view: ViewMode = ViewMode.LIST,
    val folderSizes: Map<String, Long> = emptyMap(),
    // Mirrors the app-wide TransferClipboard (may hold local or Drive items from either browser).
    val hasClipboard: Boolean = false,
    // Toggled on by the top-bar Select action; lets selection mode start with nothing selected.
    val selectionMode: Boolean = false,
    val loading: Boolean = true,
) {
    val inSelectionMode: Boolean get() = selectionMode || selected.isNotEmpty()
}

class BrowserViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = FileRepository()
    // The volume root the current browse session is bounded to (internal by default; set to a
    // removable volume's mount when browsing an SD card / USB). navigateUp stops here.
    var root: File = repo.storageRoot
        private set

    private val _state = MutableStateFlow(BrowserUiState(dir = root))
    val state: StateFlow<BrowserUiState> = _state.asStateFlow()

    private val _details = MutableStateFlow<FileDetails?>(null)
    val details: StateFlow<FileDetails?> = _details.asStateFlow()

    init {
        refresh()
        // Reflect the shared clipboard (set by this or the Drive browser) into the paste affordance.
        viewModelScope.launch {
            TransferClipboard.clip.collect { c -> _state.value = _state.value.copy(hasClipboard = c != null) }
        }
    }

    private var folderSizeJob: Job? = null

    fun refresh() {
        val s = _state.value
        _state.value = s.copy(loading = true, folderSizes = emptyMap())
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                repo.list(s.dir, s.showHidden, s.sortBy, s.ascending)
            }
            _state.value = _state.value.copy(items = items, loading = false)
            computeFolderSizes(items)
        }
    }

    /** Computes directory sizes off the main thread, filling them in as each completes. */
    private fun computeFolderSizes(items: List<FileItem>) {
        folderSizeJob?.cancel()
        val dirs = items.filter { it.isDirectory }
        if (dirs.isEmpty()) return
        folderSizeJob = viewModelScope.launch {
            val sizes = HashMap(_state.value.folderSizes)
            for (dir in dirs) {
                val f = dir.file ?: continue
                val size = withContext(Dispatchers.IO) { repo.folderSize(f) }
                sizes[dir.path] = size
                // Publish incrementally so the UI updates as sizes arrive.
                _state.value = _state.value.copy(folderSizes = HashMap(sizes))
            }
        }
    }

    fun open(item: FileItem) {
        if (item.isDirectory) item.file?.let { navigateTo(it) }
    }

    fun navigateTo(dir: File) {
        _state.value = _state.value.copy(dir = dir, selected = emptySet())
        refresh()
    }

    /**
     * Enter a browse session bounded to [rootDir] (the volume mount), opening at [startDir].
     * For internal storage both are the shared-storage root; for a removable volume they are its
     * `/storage/<uuid>` mount, so navigateUp stops at the volume instead of walking into `/storage`.
     */
    fun openAt(rootDir: File, startDir: File) {
        root = rootDir
        navigateTo(startDir)
    }

    private var session: Long? = null

    /**
     * [openAt], but only once per browse session. The same ViewModel backs the single browser and
     * the left pane, and rotating swaps one for the other; without this, every swap would jump back
     * to the folder the session started in.
     */
    fun startSession(id: Long, rootDir: File, startDir: File) {
        if (session == id) return
        session = id
        openAt(rootDir, startDir)
    }

    /** Returns false when already at the storage root (caller may then exit the screen). */
    fun navigateUp(): Boolean {
        val current = _state.value.dir
        if (current.absolutePath == root.absolutePath) return false
        val parent = current.parentFile ?: return false
        navigateTo(parent)
        return true
    }

    val canGoUp: Boolean get() = _state.value.dir.absolutePath != root.absolutePath

    fun toggleSelect(item: FileItem) {
        val sel = _state.value.selected.toMutableSet()
        if (!sel.add(item.path)) sel.remove(item.path)
        _state.value = _state.value.copy(selected = sel)
    }

    /** Enter selection mode from the top bar with nothing selected yet (row taps then toggle items). */
    fun enterSelectionMode() {
        _state.value = _state.value.copy(selectionMode = true)
    }

    /**
     * Long-press on a row's icon (Gmail-style): enters selection mode and *adds* the item (never
     * deselects — that's what the in-mode row/icon tap is for), so the first long-press always starts
     * a selection with that item checked.
     */
    fun selectFromIcon(item: FileItem) {
        val sel = _state.value.selected.toMutableSet()
        sel.add(item.path)
        _state.value = _state.value.copy(selectionMode = true, selected = sel)
    }

    fun selectAll() {
        val s = _state.value
        _state.value = s.copy(selectionMode = true, selected = s.items.map { it.path }.toSet())
    }

    fun clearSelection() {
        _state.value = _state.value.copy(selected = emptySet(), selectionMode = false)
    }

    fun selectedItems(): List<FileItem> {
        val sel = _state.value.selected
        return _state.value.items.filter { it.path in sel }
    }

    fun setSort(sortBy: SortBy) {
        val s = _state.value
        val ascending = if (s.sortBy == sortBy) !s.ascending else true
        _state.value = s.copy(sortBy = sortBy, ascending = ascending)
        refresh()
    }

    fun toggleHidden() {
        _state.value = _state.value.copy(showHidden = !_state.value.showHidden)
        refresh()
    }

    fun toggleView() {
        val next = if (_state.value.view == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
        _state.value = _state.value.copy(view = next)
    }

    fun deleteSelected() = delete(selectedItems())

    fun delete(items: List<FileItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.delete(items) }
            clearSelection()
            refresh()
        }
    }

    fun rename(item: FileItem, newName: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.rename(item, newName) }
            clearSelection()
            refresh()
        }
    }

    // ------------------------------------------------------------- clipboard

    fun copyToClipboard(items: List<FileItem>, cut: Boolean) {
        if (items.isEmpty()) return
        TransferClipboard.set(items, cut)
        _state.value = _state.value.copy(selected = emptySet())
    }

    fun clearClipboard() = TransferClipboard.clear()

    fun paste() {
        val clip = TransferClipboard.current ?: return
        // Runs in the foreground service so a large paste survives navigating away and reports real
        // progress. The service owns the clip from here: it clears the clipboard and the screen
        // refreshes off JobProgressBus.completions.
        FileJobService.paste(getApplication(), clip, NodeRef.Local(_state.value.dir))
    }

    /** Copies or moves [items] straight into [dest] (the other pane), leaving the clipboard alone. */
    fun sendTo(items: List<FileItem>, dest: File, move: Boolean) {
        if (items.isEmpty()) return
        FileJobService.transfer(getApplication(), TransferClipboard.Clip(items, move), NodeRef.Local(dest))
        clearSelection()
    }

    fun createFolder(name: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.createFolder(_state.value.dir, name) }
            refresh()
        }
    }

    fun createFile(name: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.createFile(_state.value.dir, name) }
            refresh()
        }
    }

    fun extract(item: FileItem) {
        val f = item.file ?: return
        val dest = repo.extractionTargetFor(f)
        FileJobService.extract(getApplication(), f.absolutePath, dest.absolutePath)
    }

    /** Extract [item] into a user-chosen [destParent] (a folder named after the archive is created). */
    fun extractTo(item: FileItem, destParent: File) {
        val f = item.file ?: return
        val dest = repo.extractionTargetIn(destParent, f)
        FileJobService.extract(getApplication(), f.absolutePath, dest.absolutePath)
    }

    fun subFolders(dir: File): List<File> = repo.subFolders(dir)

    val storageRoot: File get() = repo.storageRoot

    fun compress(items: List<FileItem>, fileName: String, type: ArchiveType) {
        if (items.isEmpty()) return
        val dest = File(_state.value.dir, fileName)
        FileJobService.compress(getApplication(), items.map { it.path }, dest.absolutePath, type)
        clearSelection()
    }

    fun defaultArchiveNameFor(items: List<FileItem>): String =
        if (items.size == 1) items.first().name.substringBeforeLast('.') else _state.value.dir.name

    fun showDetails(item: FileItem) {
        viewModelScope.launch {
            _details.value = withContext(Dispatchers.IO) { repo.details(item) }
        }
    }

    fun dismissDetails() {
        _details.value = null
    }
}
