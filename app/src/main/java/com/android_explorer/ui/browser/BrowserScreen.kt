package com.android_explorer.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.android_explorer.data.FileItem
import com.android_explorer.data.ViewMode
import com.android_explorer.job.JobProgressBus
import com.android_explorer.ui.components.SelectionActionBar
import com.android_explorer.ui.components.SelectionTopBar
import com.android_explorer.ui.components.ThemeMenuItems

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    onExit: () -> Unit,
    onOpenFile: (FileItem) -> Unit,
    onSearch: () -> Unit,
    // Identifies this browse session; the start folder is applied once per session.
    session: Long,
    startDir: java.io.File? = null,
    // The volume root this session is bounded to (navigateUp stops here). Defaults to internal.
    rootDir: java.io.File? = null,
    // Title shown at the root (e.g. "Internal storage" or an SD card's label).
    rootLabel: String? = null,
    viewModel: BrowserViewModel = viewModel(),
) {
    LaunchedEffect(session) {
        val bound = rootDir ?: viewModel.storageRoot
        viewModel.startSession(session, bound, startDir ?: bound)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val dialogs = rememberBrowserDialogState()
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()

    // Refresh whenever any file job ends — a cancelled or failed job still leaves files on disk.
    LaunchedEffect(Unit) {
        JobProgressBus.completions.collect { viewModel.refresh() }
    }
    LaunchedEffect(state.dir) {
        listState.scrollToItem(0)
        gridState.scrollToItem(0)
    }

    BackHandler {
        when {
            state.inSelectionMode -> viewModel.clearSelection()
            !viewModel.navigateUp() -> onExit()
        }
    }

    val label = rootLabel ?: "Internal storage"
    val title = if (viewModel.canGoUp) state.dir.name else label
    // The big title lives in the list header; the bar only repeats it once that has scrolled away.
    val headerScrolledAway by remember {
        derivedStateOf {
            if (viewModel.state.value.view == ViewMode.GRID) gridState.firstVisibleItemIndex > 0
            else listState.firstVisibleItemIndex > 0
        }
    }

    Scaffold(
        topBar = {
            if (state.inSelectionMode) {
                SelectionTopBar(
                    count = state.selected.size,
                    onClose = viewModel::clearSelection,
                    onSelectAll = viewModel::selectAll,
                )
            } else {
                BrowserBar(
                    title = if (headerScrolledAway) title else "",
                    grid = state.view == ViewMode.GRID,
                    showPaste = state.hasClipboard,
                    onPaste = viewModel::paste,
                    onUp = { if (!viewModel.navigateUp()) onExit() },
                    onSearch = onSearch,
                    onSelect = viewModel::enterSelectionMode,
                    onToggleView = viewModel::toggleView,
                    onNewFolder = { dialogs.showNewFolder = true },
                    onNewFile = { dialogs.showNewFile = true },
                    onToggleHidden = viewModel::toggleHidden,
                )
            }
        },
        bottomBar = {
            if (state.inSelectionMode && state.selected.isNotEmpty()) {
                SelectionActionBar(selectionActions(viewModel, dialogs))
            }
        },
    ) { padding ->
        FolderListing(
            state = state,
            crumbs = pathCrumbs(viewModel.root, label, state.dir),
            title = title,
            listState = listState,
            gridState = gridState,
            onCrumb = viewModel::navigateTo,
            onSort = viewModel::setSort,
            onClick = { dialogs.click(it, viewModel, onOpenFile) },
            onLongClick = { dialogs.longClick(it, viewModel) },
            onIconLongClick = viewModel::selectFromIcon,
            modifier = Modifier.padding(padding).fillMaxSize(),
        )
    }

    BrowserDialogs(dialogs, viewModel, onOpenFile)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserBar(
    title: String,
    grid: Boolean,
    showPaste: Boolean,
    onPaste: () -> Unit,
    onUp: () -> Unit,
    onSearch: () -> Unit,
    onSelect: () -> Unit,
    onToggleView: () -> Unit,
    onNewFolder: () -> Unit,
    onNewFile: () -> Unit,
    onToggleHidden: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onUp) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Up")
            }
        },
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        actions = {
            // Keep the header lean: Paste (when relevant), Search, Select, then everything else
            // (view mode + sort + create/hidden/theme) tucked into the overflow menu.
            if (showPaste) {
                IconButton(onClick = onPaste) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste")
                }
            }
            IconButton(onClick = onSearch) {
                Icon(Icons.Rounded.Search, contentDescription = "Search")
            }
            IconButton(onClick = onSelect) {
                Icon(Icons.Rounded.Checklist, contentDescription = "Select")
            }
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "More")
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(if (grid) "List view" else "Grid view") },
                    leadingIcon = {
                        Icon(if (grid) Icons.Rounded.ViewList else Icons.Rounded.GridView, null)
                    },
                    onClick = { onToggleView(); menu = false },
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("New folder") },
                    leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) },
                    onClick = { onNewFolder(); menu = false },
                )
                DropdownMenuItem(
                    text = { Text("New file") },
                    leadingIcon = { Icon(Icons.Rounded.NoteAdd, null) },
                    onClick = { onNewFile(); menu = false },
                )
                DropdownMenuItem(
                    text = { Text("Toggle hidden files") },
                    leadingIcon = { Icon(Icons.Rounded.Visibility, null) },
                    onClick = { onToggleHidden(); menu = false },
                )
                HorizontalDivider()
                ThemeMenuItems(onChosen = { menu = false })
            }
        },
    )
}
