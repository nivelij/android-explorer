package com.android_explorer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.android_explorer.data.StorageBreakdown
import com.android_explorer.data.StorageKind
import com.android_explorer.data.VolumeStat
import com.android_explorer.util.Formatting

private data class Slice(val label: String, val bytes: Long, val color: Color)

private fun StorageKind.label(): String = when (this) {
    StorageKind.VIDEO -> "Video"
    StorageKind.IMAGES -> "Pictures"
    StorageKind.AUDIO -> "Music"
    StorageKind.DOCUMENTS -> "Docs"
}

private fun StorageKind.color(): Color = when (this) {
    StorageKind.VIDEO -> FileKind.VIDEO.color
    StorageKind.IMAGES -> FileKind.IMAGE.color
    StorageKind.AUDIO -> FileKind.AUDIO.color
    StorageKind.DOCUMENTS -> FileKind.DOC.color
}

private fun slices(volume: VolumeStat, breakdown: StorageBreakdown?, usedColor: Color): List<Slice> {
    if (breakdown == null) return listOf(Slice("Used", volume.usedBytes, usedColor))
    val typed = StorageKind.entries.map { Slice(it.label(), breakdown.bytesOf(it), it.color()) }
    // MediaStore can't see apps or system data, so whatever it doesn't account for is "Other".
    val other = (volume.usedBytes - typed.sumOf { it.bytes }).coerceAtLeast(0L)
    return typed + Slice("Other", other, FileKind.FILE.color)
}

/**
 * Free space in large type over a bar split by file type. [breakdown] is null until MediaStore has
 * been read; until then the bar shows plain used/free so Home never waits on it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StorageSummary(
    volume: VolumeStat,
    breakdown: StorageBreakdown?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showLegend: Boolean = true,
) {
    val parts = slices(volume, breakdown, MaterialTheme.colorScheme.primary).filter { it.bytes > 0 }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                Formatting.bytes(volume.freeBytes),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Light,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "  free of ${Formatting.bytes(volume.totalBytes)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp).weight(1f),
            )
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = "Browse ${volume.name}",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        Spacer(Modifier.size(10.dp))
        UsageBar(parts, volume.totalBytes)
        if (showLegend) {
            Spacer(Modifier.size(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                parts.forEach { LegendEntry(it) }
            }
        }
    }
}

@Composable
private fun UsageBar(parts: List<Slice>, totalBytes: Long) {
    val free = (totalBytes - parts.sumOf { it.bytes }).coerceAtLeast(0L)
    Row(
        Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // Row weights must be > 0, which is why empty slices are filtered out by the caller.
        parts.forEach { Box(Modifier.weight(it.bytes.toFloat()).fillMaxHeight().background(it.color)) }
        if (free > 0) Spacer(Modifier.weight(free.toFloat()))
    }
}

@Composable
private fun LegendEntry(slice: Slice) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(slice.color))
        Spacer(Modifier.size(6.dp))
        Text(
            "${slice.label} ${Formatting.bytes(slice.bytes)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
