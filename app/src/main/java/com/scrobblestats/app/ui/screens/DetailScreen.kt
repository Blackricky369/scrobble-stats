package com.scrobblestats.app.ui.screens

import androidx.compose.material.icons.filled.Share
import com.scrobblestats.app.ui.components.artKey
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scrobblestats.app.DetailUi
import com.scrobblestats.app.R
import com.scrobblestats.app.domain.ItemDetail
import com.scrobblestats.app.domain.ItemKind
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.ui.components.AlbumGrid
import com.scrobblestats.app.ui.components.AppCard
import com.scrobblestats.app.ui.components.Artwork
import com.scrobblestats.app.ui.components.Badge
import com.scrobblestats.app.ui.components.EmptyHint
import com.scrobblestats.app.ui.components.SectionTitle
import com.scrobblestats.app.ui.components.TimelineChart
import com.scrobblestats.app.ui.components.fmt
import com.scrobblestats.app.ui.components.formatDate
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    ui: DetailUi, rangeLabel: String, onBack: () -> Unit, onOpenItem: (RankedItem) -> Unit,
    onShare: (() -> Unit)? = null,
    /** Extra cards (genres of the artist, 1.5). */
    extra: @Composable () -> Unit = {},
) {
    Scaffold(
        containerColor = Amoled.Background,
        topBar = {
            TopAppBar(
                title = { Text(ui.key.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    if (onShare != null) IconButton(onClick = onShare) {
                        Icon(androidx.compose.material.icons.Icons.Filled.Share, stringResource(R.string.share), tint = LocalAccent.current)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Amoled.Background, titleContentColor = Amoled.TextPrimary, navigationIconContentColor = Amoled.TextPrimary),
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val d = ui.data
            when {
                d != null -> DetailContent(d, rangeLabel, onOpenItem, extra)
                ui.error != null -> EmptyHint(ui.error)
                else -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = LocalAccent.current)
            }
        }
    }
}

@Composable
private fun DetailContent(d: ItemDetail, rangeLabel: String, onOpenItem: (RankedItem) -> Unit, extra: @Composable () -> Unit = {}) {
    val accent = LocalAccent.current
    val uri = LocalUriHandler.current
    ScrollPage {
        AppCard(Modifier.semantics(mergeDescendants = true) {}) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Artwork(
                    d.imageUrl.takeIf { d.kind != ItemKind.ARTIST }, d.name, Modifier.size(84.dp), circle = d.kind == ItemKind.ARTIST,
                    lookup = RankedItem(d.kind, d.name, if (d.kind == ItemKind.ARTIST) null else d.artist, 0, null).artKey(),
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(when (d.kind) { ItemKind.ARTIST -> R.string.kind_artist; ItemKind.ALBUM -> R.string.kind_album; ItemKind.TRACK -> R.string.kind_track }).uppercase(),
                        color = accent, style = MaterialTheme.typography.labelSmall,
                    )
                    Text(d.name, color = Amoled.TextPrimary, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    d.artist?.let { Text(it, color = Amoled.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCell(Modifier.weight(1f), stringResource(R.string.detail_plays_total), d.plays.fmt())
                StatCell(Modifier.weight(1f), rangeLabel, d.playsInRange.fmt())
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCell(Modifier.weight(1f), stringResource(R.string.detail_first), d.firstUts?.let { formatDate(it, "dMMMyyyy") } ?: "–")
                StatCell(Modifier.weight(1f), stringResource(R.string.detail_last), d.lastUts?.let { formatDate(it, "dMMMyyyy") } ?: "–")
            }
            if (d.plays == 0L) {
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.detail_not_synced), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
            }
        }

        extra()
        AppCard {
            SectionTitle(stringResource(R.string.detail_history), stringResource(R.string.detail_history_sub, stringResource(d.bucket.labelRes)))
            TimelineChart(d.timeline, d.bucket, emptyText = stringResource(R.string.detail_no_history))
        }

        d.info?.let { info ->
            AppCard {
                SectionTitle(stringResource(R.string.detail_about))
                if (info.listeners != null || info.globalPlaycount != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        info.listeners?.let { StatCell(Modifier.weight(1f), stringResource(R.string.detail_listeners), it.fmt()) }
                        info.globalPlaycount?.let { StatCell(Modifier.weight(1f), stringResource(R.string.detail_global_plays), it.fmt()) }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                if (info.tags.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        info.tags.forEach { Badge(it) }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                info.summary?.let { summary ->
                    var expanded by rememberSaveable { mutableStateOf(false) }
                    Text(
                        summary, color = Amoled.TextSecondary, style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (expanded) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(onClickLabel = stringResource(R.string.show_more)) { expanded = !expanded },
                    )
                }
                info.url?.let { url ->
                    TextButton(onClick = { runCatching { uri.openUri(url) } }) { Text(stringResource(R.string.open_on_lastfm), color = accent) }
                }
            }
        }

        if (d.topTracks.isNotEmpty()) AppCard {
            SectionTitle(stringResource(if (d.kind == ItemKind.ALBUM) R.string.detail_tracklist else R.string.detail_top_tracks))
            val max = d.topTracks.first().plays.coerceAtLeast(1)
            d.topTracks.forEachIndexed { i, t -> MiniRow(i + 1, t, max) { onOpenItem(t) } }
        }

        if (d.topAlbums.isNotEmpty()) AppCard {
            SectionTitle(stringResource(R.string.detail_albums))
            AlbumGrid(d.topAlbums, max = 12, onOpen = onOpenItem)
        }
    }
}

@Composable
private fun StatCell(modifier: Modifier, label: String, value: String) {
    Surface(modifier, shape = RoundedCornerShape(14.dp), color = Amoled.CardRaised) {
        Column(Modifier.padding(12.dp)) {
            Text(label, color = Amoled.TextSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, color = Amoled.TextPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }
    }
}

@Composable
private fun MiniRow(rank: Int, item: RankedItem, max: Long, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val description = "$rank. ${item.name}, ${item.plays.fmt()}"
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }
            .clickable(onClickLabel = stringResource(R.string.details), onClick = onClick).padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$rank", Modifier.width(28.dp), color = if (rank <= 3) accent else Amoled.TextMuted, fontWeight = FontWeight.Bold)
        Column(Modifier.weight(1f)) {
            Text(item.name, color = Amoled.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { item.plays / max.toFloat() }, Modifier.fillMaxWidth().height(4.dp),
                color = accent, trackColor = Amoled.Outline, strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(item.plays.fmt(), color = Amoled.TextPrimary, fontWeight = FontWeight.SemiBold)
    }
}

