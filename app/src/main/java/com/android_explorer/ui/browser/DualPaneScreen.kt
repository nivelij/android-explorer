@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.android_explorer.ui.browser

import android.view.InputDevice
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.android_explorer.data.FileItem
import com.android_explorer.data.StorageRepository
import com.android_explorer.job.JobProgressBus
import com.android_explorer.ui.components.FileListItem
import com.android_explorer.util.Formatting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** A place a pane can jump to: a volume root, or a folder bounded by its volume. */
private data class Place(val label: String, val root: File, val start: File)

/** Per-pane UI state that lives outside the ViewModel: dialogs, focus, and the focused row. */
@Stable
private class PaneHandle(val vm: BrowserViewModel) {
    val dialogs = BrowserDialogState()
    val focusRequester = FocusRequester()
    var focused by mutableStateOf<FileItem?>(null)
    var hasFocus by mutableStateOf(false)
}

private const val LEFT = 0
private const val RIGHT = 1

/** The right pane opens once per process at the storage root, then keeps wherever it was left. */
private const val RIGHT_PANE_SESSION = Long.MIN_VALUE

/**
 * Landscape browsing: two folders side by side, copy/move straight across, and full control from
 * a gamepad. The left pane shares the single browser's ViewModel, so rotating keeps the folder.
 */
@Composable
fun DualPaneScreen(
    onExit: () -> Unit,
    onOpenFile: (FileItem) -> Unit,
    onSearch: () -> Unit,
    session: Long,
    startDir: File?,
    rootDir: File?,
) {
    val leftVm: BrowserViewModel = viewModel()
    val rightVm: BrowserViewModel = viewModel(key = "rightPane")
    val left = remember(leftVm) { PaneHandle(leftVm) }
    val right = remember(rightVm) { PaneHandle(rightVm) }
    val panes = listOf(left, right)
    var active by rememberSaveable { mutableIntStateOf(LEFT) }
    var gamepadUsed by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    LaunchedEffect(session) {
        val bound = rootDir ?: leftVm.storageRoot
        leftVm.startSession(session, bound, startDir ?: bound)
    }
    LaunchedEffect(Unit) {
        rightVm.startSession(RIGHT_PANE_SESSION, rightVm.storageRoot, rightVm.storageRoot)
    }
    LaunchedEffect(Unit) {
        JobProgressBus.completions.collect { panes.forEach { it.vm.refresh() } }
    }
    val places by produceState(initialValue = emptyList<Place>()) {
        value = withContext(Dispatchers.IO) {
            val volumes = StorageRepository(context).volumes().map { Place(it.name, File(it.path), File(it.path)) }
            val internal = volumes.firstOrNull()
            val download = internal?.let { File(it.root, "Download") }
            volumes + listOfNotNull(download?.takeIf { it.isDirectory }?.let { Place("Download", internal.root, it) })
        }
    }

    // Functions, not vals: the key handler below can outlive the composition that created it, so
    // anything it uses must read the current active side when called.
    fun source() = panes[active]
    fun target() = panes[1 - active]
    val sourceState by source().vm.state.collectAsStateWithLifecycle()

    // Rows are only focusable outside touch mode, and Android leaves touch mode for D-pad keys but
    // not for face or shoulder buttons. So an L1/R1/X/Y press after touching the screen leaves it
    // explicitly before moving focus, and the move waits a frame for the rows to become focusable.
    val view = LocalView.current
    var focusRequests by remember { mutableIntStateOf(0) }
    LaunchedEffect(focusRequests) {
        if (focusRequests == 0) return@LaunchedEffect
        if (view.isInTouchMode) view.requestFocusFromTouch()
        repeat(5) {
            delay(60)
            if (panes[active].hasFocus) return@LaunchedEffect
            runCatching { panes[active].focusRequester.requestFocus() }
        }
    }

    fun activate(index: Int, moveFocus: Boolean) {
        active = index
        if (moveFocus) focusRequests++
    }

    fun sendAcross(move: Boolean) {
        val from = source()
        val items = from.vm.selectedItems().ifEmpty { listOfNotNull(from.focused) }
        from.vm.sendTo(items, target().vm.state.value.dir, move)
    }

    fun swap() {
        val l = left.vm.state.value.dir to left.vm.root
        val r = right.vm.state.value.dir to right.vm.root
        left.vm.openAt(r.second, r.first)
        right.vm.openAt(l.second, l.first)
    }

    fun goBack() {
        val vm = source().vm
        when {
            vm.state.value.inSelectionMode -> vm.clearSelection()
            !vm.navigateUp() -> onExit()
        }
    }

    BackHandler(onBack = ::goBack)

    // Key events only reach Compose through a focused node, and touch mode (or a closed dialog)
    // can leave nothing focused, so focus falls back to the screen itself whenever it is lost.
    val rootFocus = remember { FocusRequester() }
    var rootHasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(rootHasFocus) {
        if (!rootHasFocus) {
            delay(50)
            runCatching { rootFocus.requestFocus() }
        }
    }

    // Our buttons are consumed on key-up too: unhandled, Android turns X into DEL and Y into SPACE
    // (Generic.kcm fallbacks). B is handled here rather than left to its BACK fallback because
    // Compose spends a Back press with a row focused on clearing that focus. A stays unhandled on
    // purpose: its DPAD_CENTER fallback clicks the focused row, which is exactly "open".
    fun onKey(event: KeyEvent): Boolean {
        val native = event.nativeKeyEvent
        val code = native.keyCode
        if (native.isFromSource(InputDevice.SOURCE_GAMEPAD) || AndroidKeyEvent.isGamepadButton(code)) gamepadUsed = true
        val ours = code in PANE_KEYS
        val navigating = code in DPAD_KEYS || code == AndroidKeyEvent.KEYCODE_BUTTON_A
        val landsFocus = (ours && code != AndroidKeyEvent.KEYCODE_BUTTON_B) || navigating
        if (panes.none { it.hasFocus } && landsFocus) {
            // With no row focused, the first press only lands focus — in the side L1/R1 names,
            // otherwise the active one — rather than acting on nothing.
            if (event.type == KeyEventType.KeyDown) {
                activate(
                    when (code) {
                        AndroidKeyEvent.KEYCODE_BUTTON_L1 -> LEFT
                        AndroidKeyEvent.KEYCODE_BUTTON_R1 -> RIGHT
                        else -> active
                    },
                    moveFocus = true,
                )
            }
            return true
        }
        if (!ours) return false
        if (event.type != KeyEventType.KeyDown || native.repeatCount > 0) return true
        when (code) {
            AndroidKeyEvent.KEYCODE_BUTTON_L1 -> activate(LEFT, moveFocus = true)
            AndroidKeyEvent.KEYCODE_BUTTON_R1 -> activate(RIGHT, moveFocus = true)
            AndroidKeyEvent.KEYCODE_BUTTON_X -> source().let { p -> p.focused?.let { p.vm.toggleSelect(it) } }
            AndroidKeyEvent.KEYCODE_BUTTON_Y -> source().let { p -> p.focused?.let { p.dialogs.contextItem = it } }
            AndroidKeyEvent.KEYCODE_BUTTON_R2 -> sendAcross(move = false)
            AndroidKeyEvent.KEYCODE_BUTTON_L2 -> sendAcross(move = true)
            AndroidKeyEvent.KEYCODE_BUTTON_B -> goBack()
        }
        return true
    }

    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .onFocusChanged { rootHasFocus = it.hasFocus }
                .focusRequester(rootFocus)
                .onPreviewKeyEvent(::onKey)
                .focusable(),
        ) {
            Row(Modifier.weight(1f).fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp)) {
                Pane(left, active == LEFT, gamepadUsed, places, onOpenFile, { activate(LEFT, moveFocus = false) }, Modifier.weight(1f))
                CenterActions(
                    towardsRight = active == LEFT,
                    canSend = sourceState.selected.isNotEmpty(),
                    onCopy = { sendAcross(move = false) },
                    onMove = { sendAcross(move = true) },
                    onSwap = ::swap,
                    onHome = onExit,
                    onSearch = onSearch,
                )
                Pane(right, active == RIGHT, gamepadUsed, places, onOpenFile, { activate(RIGHT, moveFocus = false) }, Modifier.weight(1f))
            }
            if (gamepadUsed) ButtonHints() else Spacer(Modifier.size(8.dp))
        }
    }

    panes.forEach { BrowserDialogs(it.dialogs, it.vm, onOpenFile) }
}

private val PANE_KEYS = setOf(
    AndroidKeyEvent.KEYCODE_BUTTON_B,
    AndroidKeyEvent.KEYCODE_BUTTON_X,
    AndroidKeyEvent.KEYCODE_BUTTON_Y,
    AndroidKeyEvent.KEYCODE_BUTTON_L1,
    AndroidKeyEvent.KEYCODE_BUTTON_R1,
    AndroidKeyEvent.KEYCODE_BUTTON_L2,
    AndroidKeyEvent.KEYCODE_BUTTON_R2,
)

private val DPAD_KEYS = setOf(
    AndroidKeyEvent.KEYCODE_DPAD_UP,
    AndroidKeyEvent.KEYCODE_DPAD_DOWN,
    AndroidKeyEvent.KEYCODE_DPAD_LEFT,
    AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
)

@Composable
private fun Pane(
    pane: PaneHandle,
    active: Boolean,
    gamepadUsed: Boolean,
    places: List<Place>,
    onOpenFile: (FileItem) -> Unit,
    onActivate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm = pane.vm
    val state by vm.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    LaunchedEffect(state.dir) { listState.scrollToItem(0) }
    // Opening or leaving a folder removes the focused row; with a controller in use, focus goes to
    // the new listing instead of falling out of the pane.
    val view = LocalView.current
    LaunchedEffect(state.dir, state.loading) {
        if (active && gamepadUsed && !view.isInTouchMode && !state.loading && !pane.hasFocus) {
            delay(50)
            runCatching { pane.focusRequester.requestFocus() }
        }
    }
    val rootLabel = places.firstOrNull { it.root == vm.root && it.start == vm.root }?.label ?: "Internal storage"
    val shape = RoundedCornerShape(16.dp)
    val border = if (active) BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

    Column(
        modifier
            .fillMaxHeight()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(border, shape)
            // Any touch inside makes this the active side, without stealing the touch itself.
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    onActivate()
                }
            }
            .onFocusChanged {
                pane.hasFocus = it.hasFocus
                if (it.hasFocus) onActivate()
            },
    ) {
        PaneHeader(pane, state, rootLabel, places)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // The list stays composed while loading so the pane's focus requester always has
            // somewhere to land.
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(4.dp),
                // focusRestorer: switching back to this side lands on the row last focused here.
                modifier = Modifier.fillMaxSize().focusRequester(pane.focusRequester).focusRestorer(),
            ) {
                items(state.items, key = { it.path }) { item ->
                    FileListItem(
                        item = item,
                        selected = item.path in state.selected,
                        folderSize = if (item.isDirectory) state.folderSizes[item.path] else null,
                        onClick = { pane.dialogs.click(item, vm, onOpenFile) },
                        onLongClick = { pane.dialogs.longClick(item, vm) },
                        onIconLongClick = { vm.selectFromIcon(item) },
                        compact = true,
                        modifier = Modifier.onFocusChanged {
                            if (it.isFocused) pane.focused = item else if (pane.focused == item) pane.focused = null
                        },
                    )
                }
            }
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.items.isEmpty() -> Text(
                    "Empty folder",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        PaneFooter(pane, state)
    }
}

@Composable
private fun PaneHeader(pane: PaneHandle, state: BrowserUiState, rootLabel: String, places: List<Place>) {
    val vm = pane.vm
    var placesMenu by remember { mutableStateOf(false) }
    var overflow by remember { mutableStateOf(false) }
    val crumbs = pathCrumbs(vm.root, rootLabel, state.dir)
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { vm.navigateUp() }, enabled = vm.canGoUp) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Up")
        }
        Column(Modifier.weight(1f)) {
            if (crumbs.isNotEmpty()) Breadcrumbs(crumbs, vm::navigateTo)
            Text(
                if (vm.canGoUp) state.dir.name else rootLabel,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SortControl(state.sortBy, state.ascending, vm::setSort)
        Box {
            IconButton(onClick = { placesMenu = true }) {
                Icon(Icons.Rounded.Storage, contentDescription = "Go to")
            }
            DropdownMenu(expanded = placesMenu, onDismissRequest = { placesMenu = false }) {
                places.forEach { place ->
                    DropdownMenuItem(
                        text = { Text(place.label) },
                        onClick = { vm.openAt(place.root, place.start); placesMenu = false },
                    )
                }
            }
        }
        Box {
            IconButton(onClick = { overflow = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "More")
            }
            DropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                if (state.hasClipboard) {
                    DropdownMenuItem(text = { Text("Paste here") }, onClick = { vm.paste(); overflow = false })
                }
                DropdownMenuItem(text = { Text("Select") }, onClick = { vm.enterSelectionMode(); overflow = false })
                DropdownMenuItem(text = { Text("Select all") }, onClick = { vm.selectAll(); overflow = false })
                DropdownMenuItem(text = { Text("New folder") }, onClick = { pane.dialogs.showNewFolder = true; overflow = false })
                DropdownMenuItem(text = { Text("New file") }, onClick = { pane.dialogs.showNewFile = true; overflow = false })
                DropdownMenuItem(text = { Text("Toggle hidden files") }, onClick = { vm.toggleHidden(); overflow = false })
            }
        }
    }
}

@Composable
private fun PaneFooter(pane: PaneHandle, state: BrowserUiState) {
    val vm = pane.vm
    Row(
        Modifier.fillMaxWidth().height(36.dp).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.inSelectionMode) {
            val selected = vm.selectedItems()
            Text(
                "${selected.size} selected · ${Formatting.bytes(selected.sumOf { if (it.isDirectory) state.folderSizes[it.path] ?: 0L else it.size })}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            FooterAction(Icons.Rounded.Archive, "Zip", enabled = selected.isNotEmpty()) { pane.dialogs.compressItems = selected }
            FooterAction(Icons.Rounded.Delete, "Delete", enabled = selected.isNotEmpty()) { pane.dialogs.deleteItems = selected }
            FooterAction(Icons.Rounded.Close, "Clear selection") { vm.clearSelection() }
        } else {
            Text(
                if (state.loading) "" else "${state.items.size} items",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun FooterAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(36.dp)) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
    }
}

/** The strip between the panes: Home at the top, copy/move/swap in the middle, search at the bottom. */
@Composable
private fun CenterActions(
    towardsRight: Boolean,
    canSend: Boolean,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onSwap: () -> Unit,
    onHome: () -> Unit,
    onSearch: () -> Unit,
) {
    Column(
        Modifier.width(72.dp).fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconButton(onClick = onHome) { Icon(Icons.Rounded.Home, contentDescription = "Home") }
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilledIconButton(onClick = onCopy, enabled = canSend) {
                Icon(
                    if (towardsRight) Icons.AutoMirrored.Rounded.ArrowForward else Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Copy to the other side",
                )
            }
            ActionLabel("Copy")
            OutlinedIconButton(onClick = onMove, enabled = canSend) {
                Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = "Move to the other side")
            }
            ActionLabel("Move")
            OutlinedIconButton(onClick = onSwap) {
                Icon(Icons.Rounded.SwapHoriz, contentDescription = "Swap sides")
            }
            ActionLabel("Swap")
        }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onSearch) { Icon(Icons.Rounded.Search, contentDescription = "Search") }
    }
}

@Composable
private fun ActionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Shown only once a controller has been used, so touch-only users never see it. */
@Composable
private fun ButtonHints() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Hint(listOf("L1", "R1"), "switch side")
        Hint(listOf("A"), "open")
        Hint(listOf("X"), "select")
        Hint(listOf("Y"), "menu")
        Hint(listOf("R2"), "copy across")
        Hint(listOf("L2"), "move across")
        Hint(listOf("B"), "back")
    }
}

@Composable
private fun Hint(buttons: List<String>, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        buttons.forEach { b ->
            Box(
                Modifier
                    .padding(end = 4.dp)
                    .border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant, RoundedCornerShape(10.dp))
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            ) {
                Text(b, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
