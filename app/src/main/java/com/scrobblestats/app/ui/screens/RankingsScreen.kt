package com.scrobblestats.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scrobblestats.app.domain.ItemKind
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.domain.StatsSnapshot
import com.scrobblestats.app.R
import com.scrobblestats.app.ui.components.Artwork
import com.scrobblestats.app.ui.components.RankMovement
import com.scrobblestats.app.ui.components.rankMovementDescription
import androidx.compose.foundation.clickable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import com.scrobblestats.app.ui.components.EmptyHint
import com.scrobblestats.app.ui.components.fmt
import com.scrobblestats.app.ui.components.pct
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent

private enum class Sort(val labelRes: Int) { PLAYS_DESC(R.string.sort_plays_desc), PLAYS_ASC(R.string.sort_plays_asc), NAME_ASC(R.string.sort_name_asc), NAME_DESC(R.string.sort_name_desc) }

@Composable
fun RankingsScreen(stats: StatsSnapshot?, onOpenItem: ((RankedItem) -> Unit)? = null) {
    val accent = LocalAccent.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(Sort.PLAYS_DESC) }
    var sortOpen by remember { mutableStateOf(false) }

    val source: List<RankedItem> = when (tab) {
        0 -> stats?.topArtists
        1 -> stats?.topAlbums
        else -> stats?.topTracks
    }.orEmpty()
    // rank is fixed by play count, independent of the chosen sort / filter
    val ranked = remember(source) { source.mapIndexed { i, it -> (i + 1) to it } }
    val maxPlays = source.firstOrNull()?.plays?.coerceAtLeast(1) ?: 1
    val total = (stats?.kpis?.scrobbles ?: 0L).coerceAtLeast(source.sumOf { it.plays }).coerceAtLeast(1)
    val visible = remember(ranked, query, sort) {
        val q = query.trim()
        ranked.filter { (_, it) -> q.isEmpty() || it.name.contains(q, true) || (it.subtitle?.contains(q, true) == true) }
            .let { list ->
                when (sort) {
                    Sort.PLAYS_DESC -> list.sortedWith(compareByDescending<Pair<Int, RankedItem>> { it.second.plays }.thenBy { it.first })
                    Sort.PLAYS_ASC -> list.sortedWith(compareBy<Pair<Int, RankedItem>> { it.second.plays }.thenBy { it.first })
                    Sort.NAME_ASC -> list.sortedBy { it.second.name.lowercase() }
                    Sort.NAME_DESC -> list.sortedByDescending { it.second.name.lowercase() }
                }
            }
    }

    Column(Modifier.fillMaxSize()) {
        SecondaryTabRow(
            selectedTabIndex = tab,
            containerColor = Amoled.Background,
            contentColor = accent,
            indicator = {
                TabRowDefaults.SecondaryIndicator(Modifier.tabIndicatorOffset(tab, matchContentSize = false), color = accent)
            },
            divider = { HorizontalDivider(color = Amoled.Outline) },
        ) {
            listOf(stringResource(R.string.tab_artists), stringResource(R.string.tab_albums), stringResource(R.string.tab_tracks)).forEachIndexed { i, t ->
                Tab(
                    selected = tab == i, onClick = { tab = i },
                    text = { Text(t, fontWeight = if (tab == i) FontWeight.SemiBold else FontWeight.Normal) },
                    selectedContentColor = accent, unselectedContentColor = Amoled.TextSecondary,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.search), color = Amoled.TextMuted) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Amoled.TextSecondary) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, stringResource(R.string.clear), tint = Amoled.TextSecondary) }
                },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Amoled.Card, unfocusedContainerColor = Amoled.Card,
                    focusedBorderColor = accent, unfocusedBorderColor = Amoled.Outline, cursorColor = accent,
                ),
            )
            Spacer(Modifier.width(8.dp))
            Box {
                TextButton(onClick = { sortOpen = true }) {
                    Text(stringResource(sort.labelRes), color = accent, style = MaterialTheme.typography.labelLarge)
                    Icon(Icons.Filled.ArrowDropDown, null, tint = accent)
                }
                DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }, containerColor = Amoled.CardRaised) {
                    Sort.entries.forEach { s ->
                        DropdownMenuItem(
                            text = { Text(stringResource(s.labelRes), color = if (s == sort) accent else Amoled.TextPrimary) },
                            onClick = { sort = s; sortOpen = false },
                        )
                    }
                }
            }
        }
        Text(
            stringResource(R.string.entries_of, visible.size.fmt(), source.size.fmt()),
            color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(6.dp))
        if (visible.isEmpty()) {
            EmptyHint(if (source.isEmpty()) stringResource(R.string.empty_period) else stringResource(R.string.no_results, query))
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(visible, key = { _, it -> "${it.second.kind}|${it.first}|${it.second.name}|${it.second.subtitle}" }) { _, (rank, item) ->
                RankRow(rank, item, maxPlays, total, onOpenItem)
            }
        }
    }
}

@Composable
private fun RankRow(rank: Int, item: RankedItem, maxPlays: Long, total: Long, onOpen: ((RankedItem) -> Unit)?) {
    val accent = LocalAccent.current
    val movement = rankMovementDescription(rank, item)
    val description = listOfNotNull(
        stringResource(R.string.a11y_rank, rank), item.name, item.subtitle,
        stringResource(R.string.plays_and_share, item.plays.fmt(), (item.plays.toDouble() / total).pct()), movement,
    ).joinToString(", ")
    Surface(
        shape = RoundedCornerShape(16.dp), color = Amoled.Card, border = BorderStroke(1.dp, Amoled.Outline),
        modifier = Modifier.clearAndSetSemantics { contentDescription = description }
            .then(if (onOpen != null) Modifier.clickable(onClickLabel = stringResource(R.string.details)) { onOpen(item) } else Modifier),
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(38.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "$rank", textAlign = TextAlign.Center,
                    color = if (rank <= 3) accent else Amoled.TextSecondary, fontWeight = FontWeight.Bold,
                )
                RankMovement(rank, item)
            }
            if (item.kind != ItemKind.ARTIST) {
                Artwork(item.imageUrl, item.name, Modifier.size(44.dp))
                Spacer(Modifier.width(12.dp))
            } else {
                Artwork(null, item.name, Modifier.size(44.dp), circle = true)
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(item.name, color = Amoled.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                item.subtitle?.let { Text(it, color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (item.plays.toFloat() / maxPlays).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(5.dp),
                    color = accent, trackColor = Amoled.Outline, strokeCap = StrokeCap.Round,
                    gapSize = 0.dp, drawStopIndicator = {},
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(item.plays.fmt(), color = Amoled.TextPrimary, fontWeight = FontWeight.Bold)
                Text((item.plays.toDouble() / total).pct(), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
