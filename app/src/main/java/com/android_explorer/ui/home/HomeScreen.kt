package com.android_explorer.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android_explorer.BuildConfig
import com.android_explorer.R
import com.android_explorer.data.FileItem
import com.android_explorer.data.MediaCategory
import com.android_explorer.data.StorageBreakdown
import com.android_explorer.data.StorageKind
import com.android_explorer.data.VolumeStat
import com.android_explorer.ui.components.ArchiveContentsDialog
import com.android_explorer.ui.components.ConfirmDialog
import com.android_explorer.ui.components.FileDetailsDialog
import com.android_explorer.ui.components.FileKind
import com.android_explorer.ui.components.PlaceRow
import com.android_explorer.ui.components.PluginsDialog
import com.android_explorer.ui.components.RecentsContextSheet
import com.android_explorer.ui.components.SectionLabel
import com.android_explorer.ui.components.StorageSummary
import com.android_explorer.ui.components.ThemeOverflowMenu
import com.android_explorer.ui.components.colorFor
import com.android_explorer.ui.components.iconFor
import com.android_explorer.ui.drive.DrivePlaceRow
import com.android_explorer.util.FileOpener
import com.android_explorer.util.Formatting
import com.android_explorer.util.Wallpaper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onBrowse: (VolumeStat) -> Unit,
    onOpenFolder: (java.io.File) -> Unit,
    onOpenCategory: (MediaCategory) -> Unit,
    onOpenFile: (FileItem) -> Unit,
    onSearch: () -> Unit,
    onRequestAccess: () -> Unit,
    onOpenDrive: () -> Unit,
    onOpenRecents: () -> Unit,
    onOpenAnalyzer: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val details by viewModel.details.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var contextItem by remember { mutableStateOf<FileItem?>(null) }
    var previewItem by remember { mutableStateOf<FileItem?>(null) }
    var deleteItem by remember { mutableStateOf<FileItem?>(null) }
    var showPlugins by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.app_name),
                        fontWeight = FontWeight.Light,
                        style = MaterialTheme.typography.headlineMedium,
                    )
                },
                actions = {
                    IconButton(onClick = onSearch) {
                        Icon(Icons.Rounded.Search, contentDescription = "Search")
                    }
                    IconButton(onClick = { showPlugins = true }) {
                        Icon(Icons.Rounded.Extension, contentDescription = "Plugins")
                    }
                    ThemeOverflowMenu()
                },
            )
        },
    ) { padding ->
        if (!state.hasAccess) {
            AccessPrompt(Modifier.padding(padding), onRequestAccess)
            return@Scaffold
        }

        BoxWithConstraints(Modifier.padding(padding).fillMaxSize()) {
            val landscape = maxWidth > maxHeight
            // Archives open the contents preview (they have no default "open" app); everything else
            // defers to the host (editor for text, otherwise "open with").
            val onOpenRecent: (FileItem) -> Unit = { if (it.isArchive) previewItem = it else onOpenFile(it) }
            val storage: @Composable () -> Unit = {
                StorageBlock(state.volumes, state.breakdown, onBrowse, onOpenAnalyzer)
            }
            val places: @Composable () -> Unit = {
                Places(state.volumes, state.breakdown, onBrowse, onOpenFolder, onOpenCategory, onOpenDrive)
            }
            if (landscape) {
                Row(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
                    Column(Modifier.weight(0.45f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        storage()
                        places()
                        Spacer(Modifier.size(12.dp))
                    }
                    VerticalDivider(Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.weight(0.55f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        Recents(state.recents, limit = 10, onOpenRecent, { contextItem = it }, onOpenRecents)
                        AppVersionFooter()
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                ) {
                    storage()
                    places()
                    Recents(state.recents, limit = 5, onOpenRecent, { contextItem = it }, onOpenRecents)
                    AppVersionFooter()
                }
            }
        }
    }

    contextItem?.let { item ->
        RecentsContextSheet(
            item = item,
            onDismiss = { contextItem = null },
            onOpen = {
                if (item.isArchive) previewItem = item else onOpenFile(item)
                contextItem = null
            },
            onViewContents = if (item.isArchive) { { previewItem = item; contextItem = null } } else null,
            onExtract = if (item.isArchive) { { viewModel.extract(item); contextItem = null } } else null,
            onShare = if (!item.isDirectory) { { item.file?.let { FileOpener.share(context, it) }; contextItem = null } } else null,
            onSetWallpaper = if (item.isImage) { { item.file?.let { Wallpaper.setAsWallpaper(context, it) }; contextItem = null } } else null,
            onDetails = { viewModel.showDetails(item); contextItem = null },
            onDelete = { deleteItem = item; contextItem = null },
        )
    }
    previewItem?.let { item ->
        ArchiveContentsDialog(
            item = item,
            onDismiss = { previewItem = null },
            onExtract = { viewModel.extract(item); previewItem = null },
        )
    }
    details?.let { FileDetailsDialog(details = it, onDismiss = viewModel::dismissDetails) }
    deleteItem?.let { item ->
        ConfirmDialog(
            title = "Delete ${item.name}?",
            message = "This cannot be undone.",
            confirmLabel = "Delete",
            onDismiss = { deleteItem = null },
            onConfirm = { viewModel.delete(item); deleteItem = null },
        )
    }
    if (showPlugins) PluginsDialog(onDismiss = { showPlugins = false })
}

/** The primary volume's free space and type breakdown, plus the way into the analyzer. */
@Composable
private fun StorageBlock(
    volumes: List<VolumeStat>,
    breakdown: StorageBreakdown?,
    onBrowse: (VolumeStat) -> Unit,
    onOpenAnalyzer: () -> Unit,
) {
    val primary = volumes.firstOrNull()
    SectionLabel(primary?.name ?: "Storage")
    if (primary == null) {
        Text(
            "No volumes found",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        return
    }
    StorageSummary(primary, breakdown, onClick = { onBrowse(primary) })
    TextButton(onClick = onOpenAnalyzer, modifier = Modifier.padding(start = 2.dp)) {
        Icon(Icons.Rounded.DonutLarge, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(8.dp))
        Text("Analyze storage")
    }
}

/**
 * Every way into the files, as plain rows: removable volumes, Download (opens the folder for
 * hierarchical browsing), the device-wide media categories, then Drive.
 */
@Composable
private fun Places(
    volumes: List<VolumeStat>,
    breakdown: StorageBreakdown?,
    onBrowse: (VolumeStat) -> Unit,
    onOpenFolder: (java.io.File) -> Unit,
    onOpenCategory: (MediaCategory) -> Unit,
    onOpenDrive: () -> Unit,
) {
    val download = remember {
        java.io.File(android.os.Environment.getExternalStorageDirectory(), "Download")
    }
    val count: (StorageKind) -> String? = { kind -> breakdown?.let { "%,d".format(it.countOf(kind)) } }
    SectionLabel("Places")
    volumes.drop(1).forEach { volume ->
        PlaceRow(
            title = volume.name,
            meta = "${Formatting.bytes(volume.freeBytes)} free",
            leading = { PlaceIcon(rememberVectorPainter(Icons.Rounded.SdCard), MaterialTheme.colorScheme.primary) },
            onClick = { onBrowse(volume) },
        )
    }
    if (download.isDirectory) {
        PlaceRow(
            title = "Download",
            leading = { PlaceIcon(painterResource(R.drawable.ic_folder_download), FileKind.FOLDER.color) },
            onClick = { onOpenFolder(download) },
        )
    }
    CategoryRow("Documents", Icons.Rounded.Description, FileKind.DOC.color, count(StorageKind.DOCUMENTS)) {
        onOpenCategory(MediaCategory.DOCUMENTS)
    }
    CategoryRow("Pictures", Icons.Rounded.Image, FileKind.IMAGE.color, count(StorageKind.IMAGES)) {
        onOpenCategory(MediaCategory.IMAGES)
    }
    CategoryRow("Music", Icons.Rounded.MusicNote, FileKind.AUDIO.color, count(StorageKind.AUDIO)) {
        onOpenCategory(MediaCategory.AUDIO)
    }
    CategoryRow("Video", Icons.Rounded.Movie, FileKind.VIDEO.color, count(StorageKind.VIDEO)) {
        onOpenCategory(MediaCategory.VIDEO)
    }
    DrivePlaceRow(onOpenDrive)
}

@Composable
private fun CategoryRow(title: String, icon: ImageVector, tint: Color, meta: String?, onClick: () -> Unit) {
    PlaceRow(
        title = title,
        meta = meta,
        leading = { PlaceIcon(rememberVectorPainter(icon), tint) },
        onClick = onClick,
    )
}

@Composable
private fun PlaceIcon(painter: Painter, tint: Color) {
    Icon(painter, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
}

/** The last few files as rows; "See all" opens the full list grouped by date. */
@Composable
private fun Recents(
    recents: List<FileItem>,
    limit: Int,
    onOpen: (FileItem) -> Unit,
    onLongPress: (FileItem) -> Unit,
    onSeeAll: () -> Unit,
) {
    SectionLabel("Recent") {
        if (recents.isNotEmpty()) TextButton(onClick = onSeeAll) { Text("See all") }
    }
    if (recents.isEmpty()) {
        Text(
            "No recent files",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
        return
    }
    recents.take(limit).forEach { item ->
        PlaceRow(
            title = item.name,
            meta = Formatting.relativeTime(item.lastModified),
            leading = { PlaceIcon(rememberVectorPainter(iconFor(item)), colorFor(item)) },
            onClick = { onOpen(item) },
            onLongClick = { onLongPress(item) },
        )
    }
}

/** Low-emphasis app-version stamp at the foot of Home; tracks the GitHub release tag (see build.gradle). */
@Composable
private fun AppVersionFooter(modifier: Modifier = Modifier) {
    Text(
        text = "v${BuildConfig.VERSION_NAME}",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(top = 24.dp, bottom = 8.dp),
    )
}

@Composable
private fun AccessPrompt(modifier: Modifier, onRequestAccess: () -> Unit) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Rounded.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(56.dp),
            )
            Spacer(Modifier.size(16.dp))
            Text("All-files access needed", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.size(8.dp))
            Text(
                "android_explorer needs permission to read and manage files on your device so it can browse folders and extract archives.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(24.dp))
            Button(onClick = onRequestAccess) { Text("Grant access") }
        }
    }
}
