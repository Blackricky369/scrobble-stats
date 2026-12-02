package com.scrobblestats.app.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.scrobblestats.app.R
import com.scrobblestats.app.domain.Compatibility
import com.scrobblestats.app.domain.Genre
import com.scrobblestats.app.domain.GenreProfile
import com.scrobblestats.app.domain.ItemDetail
import com.scrobblestats.app.domain.ItemKind
import com.scrobblestats.app.domain.PeriodComparison
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.domain.StatsSnapshot
import com.scrobblestats.app.ui.components.Artwork
import com.scrobblestats.app.ui.components.Equalizer
import com.scrobblestats.app.ui.components.artKey
import com.scrobblestats.app.ui.components.deltaText
import com.scrobblestats.app.ui.components.fmt
import com.scrobblestats.app.ui.components.fmt1
import com.scrobblestats.app.ui.components.formatDate
import com.scrobblestats.app.ui.components.pct0
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What can be shared as an image card (in the design of the year in review). */
sealed interface ShareContent {
    data class Artist(val detail: ItemDetail, val rangeLabel: String, val genres: GenreProfile?) : ShareContent
    data class Genres(val profile: GenreProfile, val label: String) : ShareContent
    data class Period(val stats: StatsSnapshot, val label: String) : ShareContent
    data class Compare(val c: PeriodComparison, val labelA: String, val labelB: String) : ShareContent
    data class Compat(val c: Compatibility, val me: String, val friend: String) : ShareContent
}

/** Preview of the card with a share button. */
@Composable
fun ShareScreen(content: ShareContent, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    val accent = LocalAccent.current
    val text = stringResource(R.string.share_card_text)
    SubPage(stringResource(R.string.share_title), onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(0.62f)
                    .drawWithContent { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) }
                    .clip(RoundedCornerShape(28.dp))
                    .background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.30f), Amoled.Card, Amoled.Background)))
                    .padding(22.dp)
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Equalizer(Modifier.size(width = 18.dp, height = 16.dp), accent, bars = 3)
                        Spacer(Modifier.width(8.dp))
                        Text(header(content), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        when (content) {
                            is ShareContent.Artist -> ArtistCard(content)
                            is ShareContent.Genres -> GenresCard(content.profile)
                            is ShareContent.Period -> PeriodCard(content.stats)
                            is ShareContent.Compare -> CompareCard(content)
                            is ShareContent.Compat -> CompatCard(content)
                        }
                    }
                    Text(stringResource(R.string.app_name), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(
                { scope.launch { shareBitmap(context, layer.toImageBitmap().asAndroidBitmap(), text, "scrobble-stats-card.png") } },
                Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Amoled.OnAccent),
            ) {
                Icon(Icons.Filled.Share, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.share), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun header(c: ShareContent): String = when (c) {
    is ShareContent.Artist -> c.rangeLabel
    is ShareContent.Genres -> stringResource(R.string.share_header_genres, c.label)
    is ShareContent.Period -> c.label
    is ShareContent.Compare -> "${c.labelA}  vs.  ${c.labelB}"
    is ShareContent.Compat -> stringResource(R.string.share_header_compat)
}

@Composable private fun Big(text: String, color: androidx.compose.ui.graphics.Color = Amoled.TextPrimary) =
    Text(text, color = color, fontSize = 48.sp, fontWeight = FontWeight.Black, maxLines = 1)

@Composable private fun Label(text: String) = Text(text, color = Amoled.TextSecondary, style = MaterialTheme.typography.titleMedium)

@Composable private fun Line(text: String) =
    Text(text, color = Amoled.TextPrimary, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
private fun Ranked(items: List<RankedItem>, max: Int = 5) {
    items.take(max).forEachIndexed { i, it ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${i + 1}", Modifier.width(24.dp), color = if (i == 0) LocalAccent.current else Amoled.TextMuted, fontWeight = FontWeight.Bold)
            Text(it.name, Modifier.weight(1f), color = Amoled.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(it.plays.fmt(), color = Amoled.TextSecondary)
        }
    }
}

@Composable
private fun GenreBars(p: GenreProfile, max: Int = 6) {
    Genre.entries.sortedByDescending { p.share(it) }.filter { p.share(it) > 0.005 }.take(max).forEach { g ->
        Column(Modifier.padding(vertical = 3.dp)) {
            Row {
                Text(stringResource(g.labelRes), Modifier.weight(1f), color = Amoled.TextPrimary, fontWeight = FontWeight.SemiBold)
                Text(p.share(g).pct0(), color = genreColor(g), fontWeight = FontWeight.Bold)
            }
            Box(Modifier.fillMaxWidth().padding(top = 3.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Amoled.Outline)) {
                Box(Modifier.fillMaxWidth(p.share(g).toFloat().coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(4.dp)).background(genreColor(g)))
            }
        }
    }
}

@Composable
private fun ArtistCard(c: ShareContent.Artist) {
    val d = c.detail
    val accent = LocalAccent.current
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Artwork(d.imageUrl.takeIf { d.kind != ItemKind.ARTIST }, d.name, Modifier.size(72.dp), circle = d.kind == ItemKind.ARTIST,
                lookup = RankedItem(d.kind, d.name, if (d.kind == ItemKind.ARTIST) null else d.artist, 0, null).artKey())
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(d.name, color = accent, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                d.artist?.let { Text(it, color = Amoled.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        Spacer(Modifier.height(16.dp))
        Big(d.plays.fmt())
        Label(pluralStringResource(R.plurals.scrobbles_word, d.plays.toInt().coerceAtMost(Int.MAX_VALUE)))
        Spacer(Modifier.height(8.dp))
        Line(stringResource(R.string.share_in_range, d.playsInRange.fmt(), c.rangeLabel))
        d.firstUts?.let { Line(stringResource(R.string.share_since, formatDate(it, "dMMMyyyy"))) }
        if (d.topTracks.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.detail_top_tracks), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge)
            Ranked(d.topTracks, 3)
        }
        c.genres?.takeIf { it.artistsUsed > 0 }?.let {
            Spacer(Modifier.height(8.dp))
            GenreBars(it, 3)
        }
    }
}

@Composable
private fun GenresCard(p: GenreProfile) {
    Column {
        Label(stringResource(R.string.share_my_genres))
        Spacer(Modifier.height(10.dp))
        GenreBars(p, 8)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.genre_tags_note), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun PeriodCard(s: StatsSnapshot) {
    Column {
        Big(s.kpis.scrobbles.fmt())
        Label(pluralStringResource(R.plurals.scrobbles_word, s.kpis.scrobbles.toInt().coerceAtMost(Int.MAX_VALUE)))
        Spacer(Modifier.height(8.dp))
        Line(stringResource(R.string.review_artists_tracks, s.kpis.artists.fmt(), s.kpis.tracks.fmt()))
        Line(stringResource(R.string.kpi_avg_per_day, s.kpis.avgPerDay.fmt1()))
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.section_top_artists), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge)
        Ranked(s.topArtists, 5)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.review_top_track), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge)
        Ranked(s.topTracks, 3)
    }
}

@Composable
private fun CompareCard(c: ShareContent.Compare) {
    val accent = LocalAccent.current
    Column {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("A", color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge)
                Text(c.c.a.kpis.scrobbles.fmt(), color = Amoled.TextPrimary, fontSize = 32.sp, fontWeight = FontWeight.Black, maxLines = 1)
            }
            Column(Modifier.weight(1f)) {
                Text("B", color = accent, style = MaterialTheme.typography.labelLarge)
                Text(c.c.b.kpis.scrobbles.fmt(), color = accent, fontSize = 32.sp, fontWeight = FontWeight.Black, maxLines = 1)
            }
        }
        deltaText(c.c.b.kpis.scrobbles, c.c.a.kpis.scrobbles)?.let { Text(it.first + " Scrobbles", color = if (it.second) accent else Amoled.TextSecondary, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(10.dp))
        Line(stringResource(R.string.share_compare_artists, c.c.a.kpis.artists.fmt(), c.c.b.kpis.artists.fmt()))
        Line(stringResource(R.string.share_compare_tracks, c.c.a.kpis.tracks.fmt(), c.c.b.kpis.tracks.fmt()))
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.share_top_b), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge)
        c.c.b.topArtists.take(5).forEachIndexed { i, it ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", Modifier.width(24.dp), color = if (i == 0) accent else Amoled.TextMuted, fontWeight = FontWeight.Bold)
                Text(it.name, Modifier.weight(1f), color = Amoled.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                com.scrobblestats.app.ui.components.RankMovement(i + 1, it)
            }
        }
        if (c.c.genresA != null && c.c.genresB != null) {
            val top = Genre.entries.maxByOrNull { c.c.genresB.share(it) - c.c.genresA.share(it) }
            top?.takeIf { c.c.genresB.share(it) - c.c.genresA.share(it) > 0.01 }?.let {
                Spacer(Modifier.height(8.dp))
                Line(stringResource(R.string.share_compare_genre_up, stringResource(it.labelRes)))
            }
        }
    }
}

@Composable
private fun CompatCard(c: ShareContent.Compat) {
    val accent = LocalAccent.current
    Column {
        Label("${c.me}  ×  ${c.friend}")
        Spacer(Modifier.height(8.dp))
        Big(c.c.score.toString() + " %", accent)
        Label(stringResource(R.string.share_compat_match))
        Spacer(Modifier.height(10.dp))
        Line(stringResource(R.string.share_compat_genres, c.c.genreMatch.pct0()))
        Line(stringResource(R.string.share_compat_artists, c.c.artistMatch.pct0()))
        if (c.c.sharedArtists.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.share_compat_shared), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge)
            c.c.sharedArtists.take(5).forEach { a ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(accent))
                    Spacer(Modifier.width(8.dp))
                    Text(a, color = Amoled.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Writes the bitmap to the cache and opens the Android share sheet (FileProvider, no storage permission). */
suspend fun shareBitmap(context: Context, bitmap: android.graphics.Bitmap, text: String, name: String) {
    val file = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        File(dir, name).also { f -> f.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
    }
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TEXT, text)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Suppress("unused") private val spacing = Arrangement.spacedBy(4.dp)
