package io.rbware.zamboni.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.rbware.zamboni.R
import io.rbware.zamboni.data.model.StatLine
import io.rbware.zamboni.data.model.StatType

internal class StatTableRow(
    val title: String,
    val subtitle: String?,
    val stats: StatLine,
    val onClick: (() -> Unit)? = null,
)

/**
 * A table of [rows] whose names stay put while the stats scroll sideways. Columns no row has a
 * value for are left out.
 *
 * @param sortable lets a tap on a heading sort by it; otherwise rows stay as given.
 * @param total a last row in bold.
 */
@Composable
internal fun StatTable(
    heading: String,
    rows: List<StatTableRow>,
    columns: List<StatType>,
    sortable: Boolean = false,
    total: StatTableRow? = null,
) {
    val shown = remember(rows, columns) { columns.filter { type -> rows.any { type in it.stats } } }
    var sortedBy by rememberSaveable { mutableStateOf<StatType?>(null) }
    var reversed by rememberSaveable { mutableStateOf(false) }
    val sorted = remember(rows, sortedBy, reversed) { sortRows(rows, sortedBy, reversed) }
    // Rows have a fixed height to line up on both sides, so they grow with the text size.
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val headerHeight = HeaderHeight * scale
    val rowHeight = RowHeight * scale
    val cellWidth = CellWidth * scale

    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.width(NameWidth * scale)) {
            Box(Modifier.height(headerHeight), contentAlignment = Alignment.CenterStart) {
                Text(heading, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
            sorted.forEach { NameCell(it, rowHeight, isTotal = false) }
            total?.let { NameCell(it, rowHeight, isTotal = true) }
        }
        Column(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            Row(Modifier.height(headerHeight)) {
                shown.forEach { type ->
                    HeaderCell(
                        type = type,
                        width = cellWidth,
                        selected = sortable && sortedBy == type,
                        onClick = if (sortable) {
                            {
                                reversed = sortedBy == type && !reversed
                                sortedBy = type
                            }
                        } else {
                            null
                        },
                    )
                }
            }
            HorizontalDivider(Modifier.width(cellWidth * shown.size))
            sorted.forEach { StatCells(it, shown, cellWidth, rowHeight, isTotal = false) }
            total?.let { StatCells(it, shown, cellWidth, rowHeight, isTotal = true) }
        }
    }
}

/** Best first (or worst first if [reversed]), with rows that don't have the stat always last. */
internal fun sortRows(rows: List<StatTableRow>, by: StatType?, reversed: Boolean): List<StatTableRow> {
    if (by == null) return rows
    val (with, without) = rows.partition { by in it.stats }
    val ascending = by.lowerIsBetter != reversed
    val sorted = if (ascending) with.sortedBy { it.stats.getValue(by) } else with.sortedByDescending { it.stats.getValue(by) }
    return sorted + without
}

@Composable
private fun HeaderCell(type: StatType, width: Dp, selected: Boolean, onClick: (() -> Unit)?) {
    val name = stringResource(type.label)
    val sortLabel = stringResource(R.string.stats_sort_by, name)
    val sortedLabel = stringResource(R.string.stats_sorted)
    Box(
        modifier = Modifier
            .width(width)
            .fillMaxHeight()
            .then(if (onClick != null) Modifier.clickable(onClickLabel = sortLabel, onClick = onClick) else Modifier),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Text(
            stringResource(type.shortLabel),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else null,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.semantics {
                contentDescription = name
                if (selected) stateDescription = sortedLabel
            },
        )
    }
}

@Composable
private fun Modifier.statRow(row: StatTableRow, height: Dp, isTotal: Boolean): Modifier = this
    .height(height)
    .then(if (isTotal) Modifier.background(MaterialTheme.colorScheme.surfaceContainer) else Modifier)
    .then(if (row.onClick != null) Modifier.clickable(onClick = row.onClick) else Modifier)

@Composable
private fun NameCell(row: StatTableRow, height: Dp, isTotal: Boolean) {
    Column(
        modifier = Modifier.fillMaxWidth().statRow(row, height, isTotal).padding(end = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            row.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isTotal) FontWeight.Bold else FontWeight.Medium,
            color = if (row.onClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (row.subtitle != null) {
            Text(
                row.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StatCells(row: StatTableRow, columns: List<StatType>, width: Dp, height: Dp, isTotal: Boolean) {
    val locale = LocalConfiguration.current.locales[0]
    Row(Modifier.statRow(row, height, isTotal), verticalAlignment = Alignment.CenterVertically) {
        columns.forEach { type ->
            Text(
                row.stats[type]?.let { formatStat(type, it, locale) } ?: "-",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isTotal) FontWeight.Bold else null,
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.width(width),
            )
        }
    }
}

private val NameWidth = 144.dp
/** Leaves a column cut off at the edge of most phones, showing there is more to scroll to. */
private val CellWidth = 50.dp
private val HeaderHeight = 48.dp
private val RowHeight = 52.dp
