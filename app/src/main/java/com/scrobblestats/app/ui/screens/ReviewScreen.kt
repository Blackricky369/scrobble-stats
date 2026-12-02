package com.scrobblestats.app.ui.screens

import com.scrobblestats.app.ui.components.artKey
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.scrobblestats.app.R
import com.scrobblestats.app.ReviewUi
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.domain.YearReview
import com.scrobblestats.app.ui.components.Artwork
import com.scrobblestats.app.ui.components.Badge
import com.scrobblestats.app.ui.components.EmptyHint
import com.scrobblestats.app.ui.components.Equalizer
import com.scrobblestats.app.ui.components.RhythmBars
import com.scrobblestats.app.ui.components.fmt
import com.scrobblestats.app.ui.components.pct0
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(ui: ReviewUi, onSelectYear: (Int) -> Unit, onBack: () -> Unit, onOpenItem: (RankedItem) -> Unit) {
    val accent = LocalAccent.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data = ui.data
    val pages = data?.let { reviewPages(it) }.orEmpty()
    val pager = rememberPagerState { pages.size.coerceAtLeast(1) }
    val layers = List(14) { rememberGraphicsLayer() }
    val shareText = data?.let { stringResource(R.string.review_share_text, it.year) }.orEmpty()

    Scaffold(
        containerColor = Amoled.Background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.review_title), fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    if (data != null) IconButton(onClick = {
                        scope.launch {
                            val bitmap = layers[pager.currentPage.coerceIn(0, layers.lastIndex)].toImageBitmap().asAndroidBitmap()
                            shareImage(context, bitmap, shareText)
                        }
                    }) { Icon(Icons.Filled.Share, stringResource(R.string.share)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Amoled.Background, titleContentColor = Amoled.TextPrimary,
                    navigationIconContentColor = Amoled.TextPrimary, actionIconContentColor = accent,
                ),
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ui.years.forEach { y ->
                    FilterChip(
                        selected = y == ui.year, onClick = { onSelectYear(y) }, label = { Text("$y") }, shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Amoled.Card, labelColor = Amoled.TextSecondary,
                            selectedContainerColor = accent.copy(alpha = 0.16f), selectedLabelColor = accent,
                        ),
                    )
                }
            }
            when {
                ui.years.isEmpty() -> EmptyHint(stringResource(R.string.empty_local))
                data == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = accent) }
                data.scrobbles == 0L -> EmptyHint(stringResource(R.string.empty_period))
                else -> {
                    data.extras?.coverage?.let { CoverageNote(it, Modifier.padding(horizontal = 20.dp)) }
                    HorizontalPager(pager, Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp), pageSpacing = 12.dp) { page ->
                        ReviewCard(layers[page.coerceIn(0, layers.lastIndex)], data.year) { pages[page](onOpenItem) }
                    }
                    Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.Center) {
                        repeat(pages.size) { i ->
                            Box(
                                Modifier.padding(3.dp).size(if (i == pager.currentPage) 9.dp else 6.dp).clip(CircleShape)
                                    .background(if (i == pager.currentPage) accent else Amoled.Outline)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A card whose pixels are recorded into [layer] so it can be shared as an image. */
@Composable
private fun ReviewCard(layer: GraphicsLayer, year: Int, content: @Composable () -> Unit) {
    val accent = LocalAccent.current
    Box(
        Modifier.fillMaxSize().padding(vertical = 8.dp)
            .drawWithContent { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) }
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.30f), Amoled.Card, Amoled.Background)))
            .padding(24.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Equalizer(Modifier.size(width = 18.dp, height = 16.dp), accent, bars = 3)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.review_card_header, year), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.height(18.dp))
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) { content() }
            Text(stringResource(R.string.app_name), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private typealias Page = @Composable ((RankedItem) -> Unit) -> Unit

private fun reviewPages(r: YearReview): List<Page> = buildList {
    add { _ ->
        Column {
            Big(r.scrobbles.fmt())
            Label(pluralStringResource(R.plurals.scrobbles_word, r.scrobbles.toInt().coerceAtMost(Int.MAX_VALUE)))
            Spacer(Modifier.height(24.dp))
            val lt = r.extras?.listening
            Line(stringResource(R.string.review_hours, (lt?.let { Math.round(it.seconds / 3600.0) } ?: r.estimatedHours).fmt()))
            Line(stringResource(R.string.review_active_days, r.activeDays.fmt()))
            Line(stringResource(R.string.review_artists_tracks, r.artists.fmt(), r.tracks.fmt()))
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    lt == null -> stringResource(R.string.review_hours_note)
                    lt.reliable -> stringResource(R.string.review_hours_measured, lt.knownShare.pct0())
                    else -> stringResource(R.string.review_hours_estimated, lt.knownShare.pct0(), "%d:%02d".format(lt.averageSec / 60, lt.averageSec % 60))
                },
                color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall,
            )
        }
    }
    if (r.topArtists.isNotEmpty()) add { open -> TopList(stringResource(R.string.review_top_artist), r.topArtists, open, circle = true) }
    if (r.topTracks.isNotEmpty()) add { open -> TopList(stringResource(R.string.review_top_track), r.topTracks, open) }
    if (r.topAlbums.isNotEmpty()) add { open -> TopList(stringResource(R.string.review_top_album), r.topAlbums, open) }
    add { _ ->
        Column {
            Label(stringResource(R.string.review_discoveries))
            Big(r.newArtists.fmt())
            Label(stringResource(R.string.review_new_artists))
            r.topNewArtist?.let {
                Spacer(Modifier.height(24.dp))
                Line(stringResource(R.string.review_top_new_artist))
                Text(it, color = LocalAccent.current, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                r.extras?.biggestDiscovery?.let { d -> Text(pluralStringResource(R.plurals.scrobbles_count, d.plays.toInt(), d.plays.fmt()), color = Amoled.TextSecondary) }
            }
            r.extras?.newArtistShare?.let { share ->
                Spacer(Modifier.height(20.dp))
                Line(stringResource(R.string.review_new_vs_known))
                Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(12.dp).clip(RoundedCornerShape(6.dp)).background(Amoled.Outline)) {
                    Box(Modifier.fillMaxWidth(share.toFloat().coerceIn(0f, 1f)).height(12.dp).clip(RoundedCornerShape(6.dp)).background(LocalAccent.current))
                }
                Text(stringResource(R.string.review_new_vs_known_value, share.pct0(), (1 - share).pct0()), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    add { _ ->
        val months = stringArrayResource(R.array.months_short)
        val monthsLong = stringArrayResource(R.array.months_long)
        val best = r.months.indices.maxBy { r.months[it] }
        Column {
            Label(stringResource(R.string.review_best_month))
            Text(monthsLong[best], color = LocalAccent.current, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Line(pluralStringResource(R.plurals.scrobbles_count, r.months[best], r.months[best].fmt()))
            r.extras?.mostVariedMonth?.let { v ->
                Spacer(Modifier.height(8.dp))
                Line(stringResource(R.string.review_varied_month, monthsLong[v], r.extras.variedMonthArtists.fmt()))
            }
            Spacer(Modifier.height(20.dp))
            RhythmBars(r.months, months.toList(), tickEvery = 1, detailLabel = { monthsLong[it] })
        }
    }
    val x = r.extras
    if (x != null && (x.biggestClimber != null || x.rediscovered.isNotEmpty())) add { _ ->
        Column {
            x.biggestClimber?.let { c ->
                Label(stringResource(R.string.review_climber))
                Text(c.name, color = LocalAccent.current, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                c.prevRank?.let { p ->
                    val now = x.climberRank
                    Line(if (now != null) stringResource(R.string.review_climber_ranks, p, now) else stringResource(R.string.review_climber_from, p))
                }
                Spacer(Modifier.height(24.dp))
            }
            if (x.rediscovered.isNotEmpty()) {
                Label(stringResource(R.string.review_rediscovered))
                Text(stringResource(R.string.review_rediscovered_sub), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(8.dp))
                x.rediscovered.forEach { a ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(a.name, Modifier.weight(1f), color = Amoled.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(a.plays.fmt(), color = Amoled.TextSecondary)
                    }
                }
            }
        }
    }
    if (x?.genres != null && x.genres.artistsUsed > 0) add { _ ->
        Column {
            Label(stringResource(R.string.review_genres))
            Spacer(Modifier.height(10.dp))
            com.scrobblestats.app.domain.Genre.entries.sortedByDescending { x.genres.share(it) }.filter { x.genres.share(it) > 0.01 }.take(5).forEach { g ->
                Row(Modifier.padding(vertical = 2.dp)) {
                    Text(stringResource(g.labelRes), Modifier.weight(1f), color = Amoled.TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text(x.genres.share(g).pct0(), color = genreColor(g), fontWeight = FontWeight.Bold)
                }
            }
            if (x.quarters.count { it != null && it.artistsUsed > 0 } >= 2) {
                Spacer(Modifier.height(16.dp))
                Line(stringResource(R.string.review_taste_year))
                Row(Modifier.fillMaxWidth().height(120.dp).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    x.quarters.forEachIndexed { i, q ->
                        Column(Modifier.weight(1f).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Column(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(Amoled.Outline)) {
                                if (q != null && q.artistsUsed > 0) com.scrobblestats.app.domain.Genre.entries.forEach { g ->
                                    val sh = q.share(g).toFloat()
                                    if (sh > 0.001f) Box(Modifier.fillMaxWidth().weight(sh).background(genreColor(g)))
                                }
                            }
                            Text("Q${i + 1}", color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            if (r.topGenres.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(r.topGenres.joinToString(" · "), color = LocalAccent.current, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.genre_tags_note), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
        }
    } else if (r.topGenres.isNotEmpty()) add { _ ->
        Column {
            Label(stringResource(R.string.review_genres))
            Spacer(Modifier.height(12.dp))
            r.topGenres.forEachIndexed { i, g ->
                Text(
                    g, color = if (i == 0) LocalAccent.current else Amoled.TextPrimary,
                    fontSize = (34 - i * 4).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable private fun Big(text: String) =
    Text(text, color = Amoled.TextPrimary, fontSize = 56.sp, fontWeight = FontWeight.Black, maxLines = 1)

@Composable private fun Label(text: String) =
    Text(text, color = Amoled.TextSecondary, style = MaterialTheme.typography.titleMedium)

@Composable private fun Line(text: String) =
    Text(text, color = Amoled.TextPrimary, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 3.dp))

@Composable
private fun TopList(title: String, items: List<RankedItem>, onOpen: (RankedItem) -> Unit, circle: Boolean = false) {
    val accent = LocalAccent.current
    val first = items.first()
    Column {
        Label(title)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Artwork(first.imageUrl.takeIf { !circle }, first.name, Modifier.size(72.dp), circle = circle, lookup = first.artKey())
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(first.name, color = accent, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                first.subtitle?.let { Text(it, color = Amoled.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Badge(pluralStringResource(R.plurals.scrobbles_count, first.plays.toInt(), first.plays.fmt()))
            }
        }
        Spacer(Modifier.height(18.dp))
        items.drop(1).take(4).forEachIndexed { i, it ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 2}", Modifier.width(26.dp), color = Amoled.TextMuted, fontWeight = FontWeight.Bold)
                Text(it.name, Modifier.weight(1f), color = Amoled.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(it.plays.fmt(), color = Amoled.TextSecondary)
            }
        }
    }
}

/** Writes the bitmap to the cache and opens the Android share sheet (FileProvider, no storage permission). */
private suspend fun shareImage(context: Context, bitmap: android.graphics.Bitmap, text: String) {
    val file = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        File(dir, "scrobble-stats-review.png").also { f -> f.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
    }
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TEXT, text)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
