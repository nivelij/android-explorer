package com.android_explorer.ui.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android_explorer.data.FileItem
import com.android_explorer.data.SortBy
import com.android_explorer.data.ViewMode
import com.android_explorer.ui.components.FileGridItem
import com.android_explorer.ui.components.FileListItem
import java.io.File

/** The folders between the volume root and [dir] (exclusive), each with the label to show for it. */
fun pathCrumbs(root: File, rootLabel: String, dir: File): List<Pair<String, File>> {
    if (dir.absolutePath == root.absolutePath) return emptyList()
    val crumbs = ArrayDeque<Pair<String, File>>()
    var f = dir.parentFile
    while (f != null && f.absolutePath != root.absolutePath) {
        crumbs.addFirst(f.name to f)
        f = f.parentFile
    }
    crumbs.addFirst(rootLabel to root)
    return crumbs
}

fun SortBy.label(): String = name.lowercase().replaceFirstChar { it.uppercase() }

/** Tappable breadcrumb trail: each folder above the current one jumps straight there. */
@Composable
fun Breadcrumbs(crumbs: List<Pair<String, File>>, onCrumb: (File) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        crumbs.forEach { (label, file) ->
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onCrumb(file) }
                    .padding(horizontal = 2.dp, vertical = 4.dp),
            )
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** "Name ↑" — opens the sort menu; picking the active sort again flips its direction. */
@Composable
fun SortControl(sortBy: SortBy, ascending: Boolean, onSort: (SortBy) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { menu = true }
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(sortBy.label(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(
                if (ascending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                contentDescription = if (ascending) "Ascending" else "Descending",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            SortBy.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text("Sort by ${s.label().lowercase()}") },
                    trailingIcon = if (s == sortBy) {
                        { Icon(if (ascending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward, null) }
                    } else null,
                    // Keep the menu open so tapping the active sort again just flips direction.
                    onClick = { onSort(s) },
                )
            }
        }
    }
}

/** Path, folder name in large type, then sort + item count. Scrolls away with the list. */
@Composable
private fun FolderHeader(
    crumbs: List<Pair<String, File>>,
    title: String,
    state: BrowserUiState,
    onCrumb: (File) -> Unit,
    onSort: (SortBy) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 4.dp)) {
        if (crumbs.isNotEmpty()) Breadcrumbs(crumbs, onCrumb)
        Text(
            title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            SortControl(state.sortBy, state.ascending, onSort)
            Box(Modifier.weight(1f))
            if (!state.loading) {
                Text(
                    "${state.items.size} items",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun LazyListScope.statusItem(state: BrowserUiState) {
    when {
        state.loading -> item { CenteredStatus { CircularProgressIndicator() } }
        state.items.isEmpty() -> item {
            CenteredStatus { Text("Empty folder", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun CenteredStatus(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) { content() }
}

/** The single-browser listing: header first, then list or grid rows. */
@Composable
fun FolderListing(
    state: BrowserUiState,
    crumbs: List<Pair<String, File>>,
    title: String,
    listState: LazyListState,
    gridState: LazyGridState,
    onCrumb: (File) -> Unit,
    onSort: (SortBy) -> Unit,
    onClick: (FileItem) -> Unit,
    onLongClick: (FileItem) -> Unit,
    onIconLongClick: (FileItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val header: @Composable () -> Unit = { FolderHeader(crumbs, title, state, onCrumb, onSort) }
    if (state.view == ViewMode.GRID && !state.loading && state.items.isNotEmpty()) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = 104.dp),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = modifier,
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { header() }
            gridItems(state.items, key = { it.path }) { item ->
                FileGridItem(
                    item = item,
                    selected = item.path in state.selected,
                    onClick = { onClick(item) },
                    onLongClick = { onLongClick(item) },
                    onIconLongClick = { onIconLongClick(item) },
                )
            }
        }
    } else {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = modifier,
        ) {
            item { header() }
            statusItem(state)
            items(state.items, key = { it.path }) { item ->
                FileListItem(
                    item = item,
                    selected = item.path in state.selected,
                    folderSize = if (item.isDirectory) state.folderSizes[item.path] else null,
                    onClick = { onClick(item) },
                    onLongClick = { onLongClick(item) },
                    onIconLongClick = { onIconLongClick(item) },
                )
            }
        }
    }
}
