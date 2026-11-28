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
import com.scrobblestats.app.ui.components.Artwork
import com.scrobblestats.app.ui.components.EmptyHint
import com.scrobblestats.app.ui.components.fmt
import com.scrobblestats.app.ui.components.pct
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent

private enum class Sort(val label: String) { PLAYS_DESC("Meiste Plays"), PLAYS_ASC("Wenigste Plays"), NAME_ASC("Name A–Z"), NAME_DESC("Name Z–A") }

@Composable
fun RankingsScreen(stats: StatsSnapshot?) {
    val accent = LocalAccent.current
    var tab by rememberSaveable { mutableStateOf(0) }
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
            listOf("Künstler", "Alben", "Songs").forEachIndexed { i, t ->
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
                placeholder = { Text("Suchen …", color = Amoled.TextMuted) },
                leadingIcon = { Icon(Icons.Filled.Search, null, tint = Amoled.TextSecondary) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, "Leeren", tint = Amoled.TextSecondary) }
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
                    Text(sort.label, color = accent, style = MaterialTheme.typography.labelLarge)
                    Icon(Icons.Filled.ArrowDropDown, null, tint = accent)
                }
                DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }, containerColor = Amoled.CardRaised) {
                    Sort.entries.forEach { s ->
                        DropdownMenuItem(
                            text = { Text(s.label, color = if (s == sort) accent else Amoled.TextPrimary) },
                            onClick = { sort = s; sortOpen = false },
                        )
                    }
                }
            }
        }
        Text(
            "${visible.size.fmt()} von ${source.size.fmt()} Einträgen",
            color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(6.dp))
        if (visible.isEmpty()) {
            EmptyHint(if (source.isEmpty()) "Keine Daten im Zeitraum" else "Keine Treffer für „$query“")
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(visible, key = { _, it -> "${it.second.kind}|${it.first}|${it.second.name}|${it.second.subtitle}" }) { _, (rank, item) ->
                RankRow(rank, item, maxPlays, total)
            }
        }
    }
}

@Composable
private fun RankRow(rank: Int, item: RankedItem, maxPlays: Long, total: Long) {
    val accent = LocalAccent.current
    Surface(shape = RoundedCornerShape(16.dp), color = Amoled.Card, border = BorderStroke(1.dp, Amoled.Outline)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$rank", modifier = Modifier.width(34.dp), textAlign = TextAlign.Center,
                color = if (rank <= 3) accent else Amoled.TextSecondary, fontWeight = FontWeight.Bold,
            )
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
