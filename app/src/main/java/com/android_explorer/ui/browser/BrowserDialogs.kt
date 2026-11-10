package com.android_explorer.ui.browser

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Unarchive
import com.android_explorer.data.FileItem
import com.android_explorer.ui.components.ContextAction
import com.android_explorer.ui.components.ArchiveActionDialog
import com.android_explorer.ui.components.ArchiveContentsDialog
import com.android_explorer.ui.components.CompressDialog
import com.android_explorer.ui.components.ConfirmDialog
import com.android_explorer.ui.components.FileContextSheet
import com.android_explorer.ui.components.FileDetailsDialog
import com.android_explorer.ui.components.FolderPickerDialog
import com.android_explorer.ui.components.TextPromptDialog
import com.android_explorer.util.FileOpener
import com.android_explorer.util.Wallpaper

/**
 * Which dialog or sheet one folder view has open. Shared by the single browser and each pane of
 * the two-pane layout, so both get the same menus without duplicating them.
 */
@Stable
class BrowserDialogState {
    var contextItem by mutableStateOf<FileItem?>(null)
    var archiveAction by mutableStateOf<FileItem?>(null)
    var previewItem by mutableStateOf<FileItem?>(null)
    var folderPickerFor by mutableStateOf<FileItem?>(null)
    var renameItem by mutableStateOf<FileItem?>(null)
    var compressItems by mutableStateOf<List<FileItem>>(emptyList())
    var deleteItems by mutableStateOf<List<FileItem>>(emptyList())
    var showNewFolder by mutableStateOf(false)
    var showNewFile by mutableStateOf(false)

    /** A row tap: toggles in selection mode, otherwise opens (archives ask what to do first). */
    fun click(item: FileItem, viewModel: BrowserViewModel, onOpenFile: (FileItem) -> Unit) {
        when {
            viewModel.state.value.inSelectionMode -> viewModel.toggleSelect(item)
            item.isDirectory -> viewModel.open(item)
            item.isArchive -> archiveAction = item
            else -> onOpenFile(item)
        }
    }

    /** A row long-press: toggles in selection mode, otherwise opens the context sheet. */
    fun longClick(item: FileItem, viewModel: BrowserViewModel) {
        if (viewModel.state.value.inSelectionMode) viewModel.toggleSelect(item) else contextItem = item
    }
}

@Composable
fun rememberBrowserDialogState(): BrowserDialogState = remember { BrowserDialogState() }

@Composable
fun BrowserDialogs(
    dialogs: BrowserDialogState,
    viewModel: BrowserViewModel,
    onOpenFile: (FileItem) -> Unit,
) {
    val context = LocalContext.current
    val details by viewModel.details.collectAsStateWithLifecycle()

    if (dialogs.compressItems.isNotEmpty()) {
        CompressDialog(
            defaultName = viewModel.defaultArchiveNameFor(dialogs.compressItems),
            onDismiss = { dialogs.compressItems = emptyList() },
            onConfirm = { name, type ->
                viewModel.compress(dialogs.compressItems, name, type)
                dialogs.compressItems = emptyList()
            },
        )
    }
    if (dialogs.showNewFolder) {
        TextPromptDialog(
            title = "New folder",
            label = "Folder name",
            onDismiss = { dialogs.showNewFolder = false },
            onConfirm = { viewModel.createFolder(it); dialogs.showNewFolder = false },
        )
    }
    if (dialogs.showNewFile) {
        TextPromptDialog(
            title = "New file",
            label = "File name",
            onDismiss = { dialogs.showNewFile = false },
            onConfirm = { viewModel.createFile(it); dialogs.showNewFile = false },
        )
    }
    if (dialogs.deleteItems.isNotEmpty()) {
        ConfirmDialog(
            title = "Delete ${dialogs.deleteItems.size} item(s)?",
            message = "This cannot be undone.",
            confirmLabel = "Delete",
            onDismiss = { dialogs.deleteItems = emptyList() },
            onConfirm = { viewModel.delete(dialogs.deleteItems); dialogs.deleteItems = emptyList() },
        )
    }
    dialogs.renameItem?.let { item ->
        TextPromptDialog(
            title = "Rename",
            label = "Name",
            initial = item.name,
            onDismiss = { dialogs.renameItem = null },
            onConfirm = { viewModel.rename(item, it); dialogs.renameItem = null },
        )
    }
    dialogs.contextItem?.let { item ->
        val close = { dialogs.contextItem = null }
        FileContextSheet(
            item = item,
            onDismiss = close,
            onOpen = {
                if (item.isDirectory) viewModel.open(item) else onOpenFile(item)
                close()
            },
            onCopy = { viewModel.copyToClipboard(listOf(item), cut = false); close() },
            onCut = { viewModel.copyToClipboard(listOf(item), cut = true); close() },
            onRename = { dialogs.renameItem = item; close() },
            onZip = { dialogs.compressItems = listOf(item); close() },
            onViewContents = if (item.isArchive) { { dialogs.previewItem = item; close() } } else null,
            onExtract = if (item.isArchive) { { viewModel.extract(item); close() } } else null,
            onShare = if (!item.isDirectory) { { item.file?.let { FileOpener.share(context, it) }; close() } } else null,
            onSetWallpaper = if (item.isImage) { { item.file?.let { Wallpaper.setAsWallpaper(context, it) }; close() } } else null,
            onDelete = { dialogs.deleteItems = listOf(item); close() },
            onDetails = { viewModel.showDetails(item); close() },
        )
    }
    details?.let { FileDetailsDialog(details = it, onDismiss = viewModel::dismissDetails) }
    dialogs.archiveAction?.let { item ->
        ArchiveActionDialog(
            name = item.name,
            onDismiss = { dialogs.archiveAction = null },
            onViewContents = { dialogs.previewItem = item; dialogs.archiveAction = null },
            onExtractHere = { viewModel.extract(item); dialogs.archiveAction = null },
            onExtractTo = { dialogs.folderPickerFor = item; dialogs.archiveAction = null },
            onOpen = { item.file?.let { FileOpener.open(context, it) }; dialogs.archiveAction = null },
        )
    }
    dialogs.previewItem?.let { item ->
        ArchiveContentsDialog(
            item = item,
            onDismiss = { dialogs.previewItem = null },
            onExtract = { viewModel.extract(item); dialogs.previewItem = null },
        )
    }
    dialogs.folderPickerFor?.let { item ->
        FolderPickerDialog(
            startDir = viewModel.state.value.dir,
            rootDir = viewModel.storageRoot,
            listFolders = viewModel::subFolders,
            onDismiss = { dialogs.folderPickerFor = null },
            onPick = { dir -> viewModel.extractTo(item, dir); dialogs.folderPickerFor = null },
        )
    }
}

/** What the bottom selection bar offers; Extract only for a single selected archive. */
fun selectionActions(viewModel: BrowserViewModel, dialogs: BrowserDialogState): List<ContextAction> {
    val selected = viewModel.selectedItems()
    val archive = selected.singleOrNull()?.takeIf { it.isArchive }
    return buildList {
        add(ContextAction(Icons.Rounded.ContentCopy, "Copy") { viewModel.copyToClipboard(selected, cut = false) })
        add(ContextAction(Icons.Rounded.ContentCut, "Cut") { viewModel.copyToClipboard(selected, cut = true) })
        if (archive != null) {
            add(ContextAction(Icons.Rounded.Unarchive, "Extract") { viewModel.extract(archive); viewModel.clearSelection() })
        }
        add(ContextAction(Icons.Rounded.Archive, "Zip") { dialogs.compressItems = selected })
        add(ContextAction(Icons.Rounded.Delete, "Delete", destructive = true) { dialogs.deleteItems = selected })
    }
}
