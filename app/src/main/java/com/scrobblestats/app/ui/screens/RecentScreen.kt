package com.scrobblestats.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scrobblestats.app.R
import com.scrobblestats.app.data.local.QueuedScrobble
import com.scrobblestats.app.data.local.ScrobbleEntity
import com.scrobblestats.app.domain.ItemKind
import com.scrobblestats.app.domain.OnThisDay
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.ui.components.AppCard
import com.scrobblestats.app.data.ArtKey
import com.scrobblestats.app.ui.components.Artwork
import com.scrobblestats.app.ui.components.artKey
import com.scrobblestats.app.ui.components.EmptyHint
import com.scrobblestats.app.ui.components.SectionTitle
import com.scrobblestats.app.ui.components.dateFormatter
import com.scrobblestats.app.ui.components.fmt
import com.scrobblestats.app.ui.components.formatDate
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class SearchResults(val query: String, val artists: List<RankedItem>, val albums: List<RankedItem>, val tracks: List<RankedItem>) {
    val isEmpty get() = artists.isEmpty() && albums.isEmpty() && tracks.isEmpty()
}

data class RecentUi(
    val items: List<ScrobbleEntity> = emptyList(),
    val hasMore: Boolean = true,
    val loading: Boolean = false,
    val query: String = "",
    val results: SearchResults? = null,
    val onThisDay: List<OnThisDay> = emptyList(),
    val queued: List<QueuedScrobble> = emptyList(),
)

/** "Recently played" (local history, works offline), search in the whole history and "on this day". */
@Composable
fun RecentScreen(
    ui: RecentUi,
    onQuery: (String) -> Unit,
    onLoadMore: () -> Unit,
    onOpenItem: (RankedItem) -> Unit,
    onOpenQueue: () -> Unit,
) {
    val accent = LocalAccent.current
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val timeFormat = dateFormatter("Hm")
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "search") {
            OutlinedTextField(
                ui.query, onQuery, Modifier.fillMaxWidth().padding(bottom = 10.dp), singleLine = true,
                placeholder = { Text(stringResource(R.string.recent_search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, null, tint = Amoled.TextSecondary) },
                trailingIcon = {
                    if (ui.query.isNotEmpty()) IconButton({ onQuery("") }) { Icon(Icons.Filled.Clear, stringResource(R.string.search_clear), tint = Amoled.TextSecondary) }
                },
                shape = RoundedCornerShape(14.dp), colors = appFieldColors(),
            )
        }
        val q = ui.query.trim()
        if (q.isNotEmpty()) {
            val r = ui.results
            when {
                q.length < 2 -> item { EmptyHint(stringResource(R.string.search_min)) }
                r == null -> item { EmptyHint(stringResource(R.string.loading_ellipsis)) }
                r.isEmpty -> item { EmptyHint(stringResource(R.string.search_none, q)) }
                else -> {
                    listOf(R.string.search_artists to r.artists, R.string.search_albums to r.albums, R.string.search_tracks to r.tracks).forEach { (title, list) ->
                        if (list.isNotEmpty()) {
                            item(key = "h$title") { GroupHeader(stringResource(title)) }
                            items(list, key = { "s$title-${it.subtitle}-${it.name}" }) { hit -> SearchRow(hit) { onOpenItem(hit) } }
                        }
                    }
                }
            }
            return@LazyColumn
        }

        if (ui.onThisDay.isNotEmpty()) item(key = "otd") {
            AppCard(Modifier.padding(bottom = 10.dp)) {
                SectionTitle(stringResource(R.string.otd_title), stringResource(R.string.otd_sub))
                ui.onThisDay.forEach { d -> OnThisDayRow(d, onOpenItem) }
            }
        }
        if (ui.queued.isNotEmpty()) {
            item(key = "qh") { GroupHeader(stringResource(R.string.recent_queued) + " · " + ui.queued.size.fmt(), onClick = onOpenQueue) }
            items(ui.queued.take(20), key = { "q${it.id}" }) { q ->
                val time = Instant.ofEpochSecond(q.uts).atZone(zone)
                ScrobbleRow(
                    title = q.track, sub = q.artist, image = null,
                    trailing = (if (time.toLocalDate() == today) "" else formatDate(q.uts, "dMMM") + " ") + time.format(timeFormat),
                    pending = true,
                ) { onOpenQueue() }
            }
        }
        if (ui.items.isEmpty() && !ui.loading) item { EmptyHint(stringResource(R.string.recent_empty)) }
        var lastDay: LocalDate? = null
        ui.items.forEach { s ->
            val time = Instant.ofEpochSecond(s.uts).atZone(zone)
            val day = time.toLocalDate()
            if (day != lastDay) {
                lastDay = day
                item(key = "d$day") {
                    GroupHeader(
                        when (day) {
                            today -> stringResource(R.string.day_today)
                            today.minusDays(1) -> stringResource(R.string.day_yesterday)
                            else -> formatDate(s.uts, "EEEEdMMMMyyyy")
                        }
                    )
                }
            }
            item(key = "r${s.id}") {
                ScrobbleRow(
                    s.track, s.artist + if (s.album.isNotBlank()) " · " + s.album else "", s.imageUrl, time.format(timeFormat),
                    lookup = ArtKey.forScrobble(s.artist, s.album, s.track),
                ) {
                    onOpenItem(RankedItem(ItemKind.TRACK, s.track, s.artist, 0, s.imageUrl))
                }
            }
        }
        if (ui.hasMore && ui.items.isNotEmpty()) item(key = "more") {
            OutlinedButton(onLoadMore, Modifier.fillMaxWidth().padding(vertical = 10.dp), enabled = !ui.loading, shape = RoundedCornerShape(12.dp)) {
                Text(stringResource(R.string.recent_load_more), color = accent)
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun GroupHeader(text: String, onClick: (() -> Unit)? = null) {
    Text(
        text, color = LocalAccent.current, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(top = 12.dp, bottom = 6.dp).semantics { heading() },
    )
}

@Composable
private fun ScrobbleRow(title: String, sub: String, image: String?, trailing: String, pending: Boolean = false, lookup: ArtKey? = null, onClick: () -> Unit) {
    val description = "$title, $sub, $trailing"
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.details), onClick = onClick)
            .clearAndSetSemantics { contentDescription = description }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (pending) Icon(painterResource(R.drawable.ic_history), null, Modifier.size(40.dp).padding(8.dp), tint = Amoled.TextSecondary)
        else Artwork(image, title, Modifier.size(40.dp), circle = lookup is ArtKey.Artist, lookup = lookup)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Amoled.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Text(sub, color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text(trailing, color = if (pending) LocalAccent.current else Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun SearchRow(hit: RankedItem, onClick: () -> Unit) {
    ScrobbleRow(
        hit.name, hit.subtitle ?: stringResource(R.string.kind_artist), hit.imageUrl,
        pluralStringResource(R.plurals.scrobbles_count, hit.plays.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), hit.plays.fmt()),
        lookup = hit.artKey(), onClick = onClick,
    )
}

@Composable
private fun OnThisDayRow(d: OnThisDay, onOpenItem: (RankedItem) -> Unit) {
    val accent = LocalAccent.current
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(pluralStringResource(R.plurals.otd_years_ago, d.yearsAgo, d.yearsAgo), color = accent, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(
                formatDate(d.dateUts, "dMMMyyyy") + " · " + pluralStringResource(R.plurals.scrobbles_count, d.scrobbles.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), d.scrobbles.fmt()),
                color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall,
            )
        }
        d.topTracks.forEach { t ->
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.details)) { onOpenItem(t) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(t.imageUrl, t.name, Modifier.size(32.dp), lookup = t.artKey())
                Spacer(Modifier.width(10.dp))
                Text(t.name + " – " + t.subtitle.orEmpty(), color = Amoled.TextPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("×" + t.plays.fmt(), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
