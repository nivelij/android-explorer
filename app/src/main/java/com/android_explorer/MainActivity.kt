package com.android_explorer

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.android_explorer.data.AppRelease
import com.android_explorer.data.AppUpdateRepository
import com.android_explorer.data.FileItem
import com.android_explorer.data.MediaCategory
import com.android_explorer.data.VolumeStat
import com.android_explorer.data.drive.SHEET_EXPORT_EXTENSION
import com.android_explorer.service.FileJobService
import com.android_explorer.ui.analyzer.StorageAnalyzerScreen
import com.android_explorer.ui.browser.BrowserScreen
import com.android_explorer.ui.browser.DualPaneScreen
import com.android_explorer.ui.drive.DriveBrowserScreen
import com.android_explorer.ui.category.CategoryScreen
import com.android_explorer.job.JobProgress
import com.android_explorer.job.JobProgressBus
import com.android_explorer.ui.components.JobProgressDialog
import com.android_explorer.ui.components.JobStatusBar
import com.android_explorer.ui.editor.EditorScreen
import com.android_explorer.ui.gallery.GalleryScreen
import com.android_explorer.ui.home.HomeScreen
import com.android_explorer.ui.home.HomeViewModel
import com.android_explorer.ui.home.RecentScreen
import com.android_explorer.ui.pdf.PdfScreen
import com.android_explorer.ui.search.SearchScreen
import com.android_explorer.ui.sheet.SheetScreen
import com.android_explorer.ui.theme.AndroidExplorerTheme
import com.android_explorer.ui.update.UpdateDialog
import com.android_explorer.util.FileOpener
import com.android_explorer.util.Permissions
import com.android_explorer.util.PluginManager
import com.android_explorer.util.ThemeManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeMode by ThemeManager.mode.collectAsStateWithLifecycle()
            AndroidExplorerTheme(themeMode = themeMode) {
                AppRoot()
            }
        }
    }
}

@Composable
private fun AppRoot() {
    val context = LocalContext.current
    val homeViewModel: HomeViewModel = viewModel()
    // Non-null while browsing; holds the folder to open (storage root for "Browse files",
    // or a specific folder for a home-screen shortcut). rememberSaveable survives process death.
    var browsePath by rememberSaveable { mutableStateOf<String?>(null) }
    // The volume mount the browse session is bounded to (navigateUp stops here) + its display
    // label. For internal storage / shortcuts this stays the shared-storage root; browsing a
    // removable volume sets both to that volume (see the Storage pane's per-volume tap).
    var browseRoot by rememberSaveable { mutableStateOf<String?>(null) }
    var browseLabel by rememberSaveable { mutableStateOf<String?>(null) }
    // New id each time browsing starts from Home/Search, so the start folder is applied once per
    // session and not again when rotation swaps the single browser for the two panes.
    var browseSession by rememberSaveable { mutableStateOf(0L) }
    val rootPath = remember { android.os.Environment.getExternalStorageDirectory().absolutePath }
    // Non-null while viewing a device-wide media category (Documents/Pictures/Music/Video).
    // Stored as the enum name so rememberSaveable can persist it across process death.
    var categoryName by rememberSaveable { mutableStateOf<String?>(null) }
    // True while the full-screen filename search is open (a top-level destination).
    var searching by rememberSaveable { mutableStateOf(false) }
    // Activity uses configChanges (no recreation on rotation), so remember survives rotation.
    var editorFile by remember { mutableStateOf<File?>(null) }
    var pdfFile by remember { mutableStateOf<File?>(null) }
    var imageFile by remember { mutableStateOf<File?>(null) }
    var sheetFile by remember { mutableStateOf<File?>(null) }
    // True while browsing Google Drive (a top-level destination, like the local browser).
    var driveBrowsing by rememberSaveable { mutableStateOf(false) }
    // True while viewing the full recent-files list (reached from the Home "Recent" strip).
    var showRecents by rememberSaveable { mutableStateOf(false) }
    // True while the disk-usage analyzer is open (reached from the Home "Analyze" shortcut).
    var analyzing by rememberSaveable { mutableStateOf(false) }
    // A newer GitHub release found by the launch-time check, until the user answers the prompt.
    var update by remember { mutableStateOf<AppRelease?>(null) }

    // Shared open resolver, honouring the Plugins settings: built-in editor for text, built-in
    // reader for PDFs (each only when its plugin is enabled), otherwise the system "open with".
    val openFile: (FileItem) -> Unit = { item ->
        val f = item.file
        if (f != null) {
            when {
                item.isEditableText && PluginManager.textEditorEnabled -> editorFile = f
                item.isPdf && PluginManager.pdfReaderEnabled -> pdfFile = f
                item.isImage && PluginManager.imageViewerEnabled -> imageFile = f
                item.extension == SHEET_EXPORT_EXTENSION -> sheetFile = f
                item.extension == "apk" -> FileOpener.installApk(context, f)
                else -> FileOpener.open(context, f)
            }
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* result ignored; jobs still run, just without a visible notification */ }

    LaunchedEffect(Unit) {
        if (Permissions.needsNotificationPermission) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(Unit) {
        update = withContext(Dispatchers.IO) { AppUpdateRepository.newerRelease() }
    }

    // Reload storage/recents on resume — also catches returning from the All-files settings screen.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { homeViewModel.refresh() }

    // Only "is a job running" is read here: collecting the progress itself would recompose every
    // screen on each tick (see JobProgressBus.completions).
    val jobRunning by remember {
        JobProgressBus.progress.map { it?.state == JobProgress.State.RUNNING }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    var jobExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(jobRunning) { if (!jobRunning) jobExpanded = false }

    Column(Modifier.fillMaxSize()) {
        // While the job bar shows it owns the bottom navigation-bar inset, so screens above don't pad
        // for it twice. Bottom only: in landscape with 3-button navigation the bar sits at the side.
        val screenInsets = if (jobRunning) {
            Modifier.consumeWindowInsets(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
        } else Modifier
        Box(Modifier.weight(1f).fillMaxWidth().then(screenInsets)) {
            val editing = editorFile
            val viewingPdf = pdfFile
            val viewingImage = imageFile
            val viewingSheet = sheetFile
            val browsing = browsePath
            // Two panes need the width of a landscape screen; anything narrower gets the single list.
            val configuration = LocalConfiguration.current
            val wide = configuration.screenWidthDp > configuration.screenHeightDp && configuration.screenWidthDp >= 600
            val category = categoryName?.let { runCatching { MediaCategory.valueOf(it) }.getOrNull() }
            when {
                editing != null -> EditorScreen(file = editing, onClose = { editorFile = null })
                viewingPdf != null -> PdfScreen(file = viewingPdf, onClose = { pdfFile = null })
                viewingImage != null -> GalleryScreen(file = viewingImage, onClose = { imageFile = null })
                viewingSheet != null -> SheetScreen(file = viewingSheet, onClose = { sheetFile = null })
                searching -> SearchScreen(
                    onExit = { searching = false },
                    onOpenFile = openFile,
                    onOpenFolder = {
                        browsePath = it.absolutePath; browseRoot = rootPath; browseLabel = null; browseSession++
                        searching = false
                    },
                )
                category != null -> CategoryScreen(
                    category = category,
                    onExit = { categoryName = null },
                    onOpenFile = openFile,
                )
                browsing != null && wide -> DualPaneScreen(
                    onExit = { browsePath = null },
                    onOpenFile = openFile,
                    onSearch = { searching = true },
                    session = browseSession,
                    startDir = File(browsing),
                    rootDir = browseRoot?.let { File(it) },
                )
                browsing != null -> BrowserScreen(
                    onExit = { browsePath = null },
                    onOpenFile = openFile,
                    onSearch = { searching = true },
                    session = browseSession,
                    startDir = File(browsing),
                    rootDir = browseRoot?.let { File(it) },
                    rootLabel = browseLabel,
                )
                driveBrowsing -> DriveBrowserScreen(
                    onExit = { driveBrowsing = false },
                    onOpenFile = openFile,
                )
                showRecents -> RecentScreen(
                    viewModel = homeViewModel,
                    onExit = { showRecents = false },
                    onOpenFile = openFile,
                )
                analyzing -> StorageAnalyzerScreen(
                    onExit = { analyzing = false },
                    onOpenFile = openFile,
                )
                else -> {
                    HomeScreen(
                        viewModel = homeViewModel,
                        onBrowse = { vol ->
                            browsePath = vol.path; browseRoot = vol.path; browseLabel = vol.name; browseSession++
                        },
                        onOpenFolder = {
                            browsePath = it.absolutePath; browseRoot = rootPath; browseLabel = null; browseSession++
                        },
                        onOpenCategory = { categoryName = it.name },
                        onOpenFile = openFile,
                        onSearch = { searching = true },
                        onRequestAccess = { context.startActivity(Permissions.allFilesAccessIntent(context)) },
                        onOpenDrive = { driveBrowsing = true },
                        onOpenRecents = { showRecents = true },
                        onOpenAnalyzer = { analyzing = true },
                    )
                }
            }
            update?.let { release ->
                UpdateDialog(
                    release = release,
                    onUpdate = { FileJobService.downloadUpdate(context, release); update = null },
                    onDismiss = { update = null },
                )
            }
        }
        if (jobRunning) JobStatusBar(onExpand = { jobExpanded = true })
    }
    JobProgressDialog(showRunning = jobExpanded, onHide = { jobExpanded = false })
}
