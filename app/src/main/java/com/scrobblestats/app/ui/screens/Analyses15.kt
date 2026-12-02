package com.scrobblestats.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scrobblestats.app.CompareUi
import com.scrobblestats.app.GenreEvoUi
import com.scrobblestats.app.R
import com.scrobblestats.app.SessionsUi
import com.scrobblestats.app.domain.Bucket
import com.scrobblestats.app.domain.Coverage
import com.scrobblestats.app.domain.Genre
import com.scrobblestats.app.domain.GenreProfile
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.domain.TimeRange
import com.scrobblestats.app.domain.TimelinePoint
import com.scrobblestats.app.ui.components.AppCard
import com.scrobblestats.app.ui.components.Artwork
import com.scrobblestats.app.ui.components.EmptyHint
import com.scrobblestats.app.ui.components.PeriodChips
import com.scrobblestats.app.ui.components.RankMovement
import com.scrobblestats.app.ui.components.RhythmBars
import com.scrobblestats.app.ui.components.SectionTitle
import com.scrobblestats.app.ui.components.TimelineChart
import com.scrobblestats.app.ui.components.artKey
import com.scrobblestats.app.ui.components.dateFormatter
import com.scrobblestats.app.ui.components.deltaText
import com.scrobblestats.app.ui.components.fmt
import com.scrobblestats.app.ui.components.fmt1
import com.scrobblestats.app.ui.components.formatDate
import com.scrobblestats.app.ui.components.pct0
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// ---------------------------------------------------------------- shared bits

/** Fixed colours for the eight broad genres (readable on dark and light cards). */
fun genreColor(g: Genre): Color = when (g) {
    Genre.ROCK -> Color(0xFFE5484D)
    Genre.METAL -> Color(0xFF8E8E9A)
    Genre.POP -> Color(0xFFF76BB5)
    Genre.HIPHOP -> Color(0xFFF5A524)
    Genre.ELECTRONIC -> Color(0xFF22C3EE)
    Genre.INDIE -> Color(0xFF7C66F0)
    Genre.RNB -> Color(0xFF2EB67D)
    Genre.JAZZ -> Color(0xFFC9A227)
}

/** "1:23 h" / "45 min". */
@Composable
fun durationText(sec: Long): String {
    val min = (sec + 30) / 60
    return if (min >= 60) stringResource(R.string.duration_h_min, (min / 60).toInt(), (min % 60).toInt())
    else stringResource(R.string.duration_min, min.toInt())
}

fun rangeText(r: TimeRange): String {
    val f = dateFormatter("dMMMyy")
    val z = ZoneId.systemDefault()
    return Instant.ofEpochSecond(r.fromUts).atZone(z).format(f) + " – " + Instant.ofEpochSecond(r.toUts - 1).atZone(z).format(f)
}

/** Note shown when statistics rest on incomplete local data (sync not finished). */
@Composable
fun CoverageNote(c: Coverage?, modifier: Modifier = Modifier) {
    if (c == null || c.complete) return
    val text = if (c.syncedFromUts != null) stringResource(R.string.coverage_partial, formatDate(c.syncedFromUts, "dMMMyyyy"))
    else stringResource(R.string.coverage_none)
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.error.copy(alpha = 0.10f)).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("⚠", color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.width(8.dp))
        Text(text, color = Amoled.TextPrimary, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun EstimateNote(text: String) {
    Text("≈ $text", color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun <T> Chips(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    val accent = LocalAccent.current
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (v, label) ->
            val sel = v == selected
            FilterChip(
                selected = sel, onClick = { onSelect(v) }, label = { Text(label) }, shape = RoundedCornerShape(50),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Amoled.CardRaised, labelColor = Amoled.TextSecondary,
                    selectedContainerColor = accent.copy(alpha = 0.16f), selectedLabelColor = accent,
                ),
            )
        }
    }
}

/** Entry points on the analysis tab. */
@Composable
fun MoreAnalysesCard(onCompare: () -> Unit, onSessions: () -> Unit, onGenres: (() -> Unit)?) {
    AppCard {
        SectionTitle(stringResource(R.string.more_title), stringResource(R.string.more_sub))
        LinkRow(stringResource(R.string.compare_title), stringResource(R.string.compare_short), onCompare)
        LinkRow(stringResource(R.string.sessions_title), stringResource(R.string.sessions_short), onSessions)
        if (onGenres != null) LinkRow(stringResource(R.string.genre_evo_title), stringResource(R.string.genre_evo_short), onGenres)
    }
}

// ---------------------------------------------------------------- period comparison

/** Ready-made pairs (A, B) for the comparison. */
fun comparePresets(zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): List<Pair<Int, Pair<TimeRange, TimeRange>>> {
    fun r(a: LocalDate, bExclusive: LocalDate) = TimeRange(Period.CUSTOM, a.atStartOfDay(zone).toEpochSecond(), bExclusive.atStartOfDay(zone).toEpochSecond())
    val month = today.withDayOfMonth(1)
    val y = today.year
    val q1 = LocalDate.of(y, 1, 1)
    return listOf(
        R.string.preset_month to (r(month.minusMonths(1), month) to r(month, today.plusDays(1))),
        R.string.preset_month_last_year to (r(month.minusYears(1), today.plusDays(1).minusYears(1)) to r(month, today.plusDays(1))),
        R.string.preset_year to (r(LocalDate.of(y - 1, 1, 1), LocalDate.of(y, 1, 1)) to r(q1, today.plusDays(1))),
        R.string.preset_ytd to (r(LocalDate.of(y - 1, 1, 1), today.plusDays(1).minusYears(1)) to r(q1, today.plusDays(1))),
        R.string.preset_q1 to (r(LocalDate.of(y - 1, 1, 1), LocalDate.of(y - 1, 4, 1)) to r(q1, LocalDate.of(y, 4, 1))),
        R.string.preset_summer to (r(LocalDate.of(y - 1, 6, 1), LocalDate.of(y - 1, 9, 1)) to r(LocalDate.of(y, 6, 1), LocalDate.of(y, 9, 1))),
        R.string.preset_halves to (r(LocalDate.of(y - 1, 1, 1), LocalDate.of(y - 1, 7, 1)) to r(LocalDate.of(y - 1, 7, 1), LocalDate.of(y, 1, 1))),
    ).filter { (_, p) -> p.second.fromUts < p.second.toUts && p.second.fromUts <= today.atStartOfDay(zone).toEpochSecond() }
}

@Composable
fun CompareScreen(
    ui: CompareUi,
    onBack: () -> Unit,
    onRanges: (TimeRange, TimeRange) -> Unit,
    onPickA: () -> Unit,
    onPickB: () -> Unit,
    onOpenItem: (RankedItem) -> Unit,
    onShare: (() -> Unit)?,
) {
    val accent = LocalAccent.current
    SubPage(stringResource(R.string.compare_title), onBack, actions = {
        if (ui.result != null && onShare != null) IconButton(onShare) { Icon(Icons.Filled.Share, stringResource(R.string.share), tint = accent) }
    }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.compare_sub), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
            val presets = comparePresets()
            Chips<Pair<TimeRange, TimeRange>?>(presets.map { it.second to stringResource(it.first) }, ui.a?.let { a -> ui.b?.let { b -> a to b } }) { p ->
                p?.let { (a, b) -> onRanges(a, b) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RangeButton(Modifier.weight(1f), "A", ui.a, Amoled.TextSecondary, onPickA)
                RangeButton(Modifier.weight(1f), "B", ui.b, accent, onPickB)
            }
            val r = ui.result
            when {
                ui.loading && r == null -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent, trackColor = Amoled.Outline)
                ui.error != null && r == null -> EmptyHint(ui.error)
                r != null -> {
                    if (ui.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent, trackColor = Amoled.Outline)
                    CoverageNote(r.coverageA.takeIf { !it.complete } ?: r.coverageB)
                    CompareTable(r)
                    if (r.genresA != null && r.genresB != null && r.genresA.artistsUsed > 0 && r.genresB.artistsUsed > 0) GenreCompareCard(r.genresA, r.genresB)
                    var tab by rememberSaveable { mutableIntStateOf(0) }
                    AppCard {
                        SectionTitle(stringResource(R.string.compare_rankings), stringResource(R.string.compare_rankings_sub))
                        Chips(listOf(0 to stringResource(R.string.kpi_artists), 1 to stringResource(R.string.kpi_albums), 2 to stringResource(R.string.kpi_tracks)), tab) { tab = it }
                        Spacer(Modifier.height(8.dp))
                        val list = when (tab) { 0 -> r.b.topArtists; 1 -> r.b.topAlbums; else -> r.b.topTracks }.take(25)
                        if (list.isEmpty()) EmptyHint(stringResource(R.string.empty_period))
                        list.forEachIndexed { i, it -> CompareRow(i + 1, it) { onOpenItem(it) } }
                    }
                    if (r.droppedArtists.isNotEmpty()) AppCard {
                        SectionTitle(stringResource(R.string.compare_dropped), stringResource(R.string.compare_dropped_sub))
                        r.droppedArtists.forEach { Text("• " + it.name, color = Amoled.TextPrimary, modifier = Modifier.clickable { onOpenItem(it) }.padding(vertical = 3.dp)) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun RangeButton(modifier: Modifier, label: String, r: TimeRange?, color: Color, onClick: () -> Unit) {
    OutlinedButton(onClick, modifier, shape = RoundedCornerShape(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
        Column(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.compare_period, label), color = color, style = MaterialTheme.typography.labelSmall)
            Text(r?.let { rangeText(it) } ?: "…", color = Amoled.TextPrimary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CompareTable(r: com.scrobblestats.app.domain.PeriodComparison) {
    val accent = LocalAccent.current
    AppCard {
        SectionTitle(stringResource(R.string.compare_numbers))
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
            Spacer(Modifier.weight(1.3f))
            Text("A", Modifier.weight(1f), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.End)
            Text("B", Modifier.weight(1f), color = accent, style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.End)
            Spacer(Modifier.width(70.dp))
        }
        listOf(
            stringResource(R.string.kpi_scrobbles) to (r.a.kpis.scrobbles to r.b.kpis.scrobbles),
            stringResource(R.string.kpi_artists) to (r.a.kpis.artists to r.b.kpis.artists),
            stringResource(R.string.kpi_albums) to (r.a.kpis.albums to r.b.kpis.albums),
            stringResource(R.string.kpi_tracks) to (r.a.kpis.tracks to r.b.kpis.tracks),
        ).forEach { (label, v) -> NumRow(label, v.first.fmt(), v.second.fmt(), v.second, v.first) }
        NumRow(stringResource(R.string.compare_per_day), r.a.kpis.avgPerDay.fmt1(), r.b.kpis.avgPerDay.fmt1(), (r.b.kpis.avgPerDay * 10).toLong(), (r.a.kpis.avgPerDay * 10).toLong())
        val na = r.a.kpis.newArtists; val nb = r.b.kpis.newArtists
        if (na != null && nb != null) NumRow(stringResource(R.string.compare_new_artists), na.fmt(), nb.fmt(), nb, na)
    }
}

@Composable
private fun NumRow(label: String, a: String, b: String, bv: Long, av: Long) {
    val accent = LocalAccent.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1.3f), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(a, Modifier.weight(1f), color = Amoled.TextPrimary, textAlign = androidx.compose.ui.text.style.TextAlign.End)
        Text(b, Modifier.weight(1f), color = Amoled.TextPrimary, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.End)
        Box(Modifier.width(70.dp), contentAlignment = Alignment.CenterEnd) {
            deltaText(bv, av)?.let { (t, up) -> Text(t, color = if (up) accent else Amoled.TextSecondary, style = MaterialTheme.typography.labelSmall) }
        }
    }
}

@Composable
private fun GenreCompareCard(a: GenreProfile, b: GenreProfile) {
    val accent = LocalAccent.current
    AppCard {
        SectionTitle(stringResource(R.string.compare_genres), stringResource(R.string.genre_tags_note))
        Genre.entries.sortedByDescending { maxOf(a.share(it), b.share(it)) }.forEach { g ->
            val d = b.share(g) - a.share(g)
            Column(Modifier.padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(genreColor(g)))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(g.labelRes), Modifier.weight(1f), color = Amoled.TextPrimary, style = MaterialTheme.typography.bodyMedium)
                    Text(a.share(g).pct0() + " → " + b.share(g).pct0(), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        (if (d >= 0) "+" else "−") + kotlin.math.abs(d * 100).let { "%.0f".format(it) } + " " + stringResource(R.string.points_short),
                        color = if (d > 0.005) accent else Amoled.TextMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(64.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    )
                }
                ShareBar(a.share(g), Amoled.TextMuted)
                ShareBar(b.share(g), genreColor(g))
            }
        }
    }
}

@Composable
private fun ShareBar(share: Double, color: Color) {
    Box(Modifier.fillMaxWidth().padding(top = 2.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Amoled.Outline)) {
        Box(Modifier.fillMaxWidth(share.toFloat().coerceIn(0f, 1f)).height(5.dp).clip(RoundedCornerShape(3.dp)).background(color))
    }
}

@Composable
private fun CompareRow(rank: Int, item: RankedItem, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$rank", Modifier.width(28.dp), color = Amoled.TextMuted, fontWeight = FontWeight.Bold)
        Artwork(item.imageUrl, item.name, Modifier.size(36.dp), circle = item.kind == com.scrobblestats.app.domain.ItemKind.ARTIST, lookup = item.artKey())
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, color = Amoled.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.subtitle?.let { Text(it, color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Text(item.plays.fmt(), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.width(40.dp), contentAlignment = Alignment.CenterEnd) { RankMovement(rank, item) }
    }
}

// ---------------------------------------------------------------- listening sessions

@Composable
fun SessionsScreen(ui: SessionsUi, custom: Pair<Long, Long>?, visible: Set<Period>, onBack: () -> Unit, onPeriod: (Period) -> Unit, onGap: (Int) -> Unit) {
    val accent = LocalAccent.current
    SubPage(stringResource(R.string.sessions_title), onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            PeriodChips(ui.period, onPeriod, custom = custom, visible = visible + ui.period)
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.sessions_gap), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge)
                Chips(listOf(15, 30, 45, 60, 90).map { it to stringResource(R.string.duration_min, it) }, ui.gap, onGap)
                Text(stringResource(R.string.sessions_explain, ui.gap), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
                val d = ui.data
                when {
                    d == null -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent, trackColor = Amoled.Outline)
                    else -> {
                        if (ui.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent, trackColor = Amoled.Outline)
                        CoverageNote(d.coverage)
                        if (d.sessions == 0) EmptyHint(stringResource(R.string.empty_period)) else {
                            AppCard {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Stat(Modifier.weight(1f), d.sessions.fmt(), stringResource(R.string.sessions_count))
                                    Stat(Modifier.weight(1f), d.perActiveDay.fmt1(), stringResource(R.string.sessions_per_day))
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Stat(Modifier.weight(1f), "≈ " + durationText(d.avgSec), stringResource(R.string.sessions_avg))
                                    Stat(Modifier.weight(1f), "≈ " + durationText(d.medianSec), stringResource(R.string.sessions_median))
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Stat(Modifier.weight(1f), d.avgArtists.fmt1(), stringResource(R.string.sessions_artists))
                                    Stat(Modifier.weight(1f), d.avgAlbums.fmt1(), stringResource(R.string.sessions_albums))
                                }
                                EstimateNote(stringResource(R.string.sessions_estimate, (d.lengthsKnownShare).pct0()))
                            }
                            d.longest?.let { l ->
                                AppCard {
                                    SectionTitle(stringResource(R.string.sessions_longest))
                                    Text("≈ " + durationText(l.durationSec), color = accent, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                                    Text(
                                        formatDate(l.startUts, "EEEEdMMMMyyyy") + ", " + Instant.ofEpochSecond(l.startUts).atZone(ZoneId.systemDefault()).format(dateFormatter("Hm")),
                                        color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall,
                                    )
                                    Text(
                                        pluralStringResource(R.plurals.scrobbles_count, l.plays, l.plays.fmt()) + " · " + pluralStringResource(R.plurals.artists_count, l.artists, l.artists.fmt()) +
                                            (l.topArtist?.let { " · $it" } ?: ""),
                                        color = Amoled.TextPrimary, style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                            AppCard {
                                val hour = d.topStartHour
                                SectionTitle(stringResource(R.string.sessions_start), hour?.let { stringResource(R.string.sessions_start_top, stringResource(R.string.hour_range).format(it, it)) })
                                val hourFormat = stringResource(R.string.hour_range)
                                RhythmBars(d.startHours, (0..23).map { "$it" }, tickEvery = 3, detailLabel = { hourFormat.format(it, it) },
                                    countText = { n -> pluralStringResource(R.plurals.sessions_count, n, n.fmt()) })
                            }
                            if (d.trend.size >= 2) AppCard {
                                SectionTitle(stringResource(R.string.sessions_trend), stringResource(if (d.trendBucket == Bucket.WEEK) R.string.sessions_trend_week else R.string.sessions_trend_month))
                                TimelineChart(d.trend.map { TimelinePoint(it.startUts, it.sessions) }, d.trendBucket,
                                    valueText = { n -> pluralStringResource(R.plurals.sessions_count, n, n.fmt()) })
                                Spacer(Modifier.height(8.dp))
                                Text(stringResource(R.string.sessions_trend_avg), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge)
                                TimelineChart(d.trend.map { TimelinePoint(it.startUts, (it.avgSec / 60).toInt()) }, d.trendBucket,
                                    valueText = { n -> "≈ " + stringResource(R.string.duration_min, n) })
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun Stat(modifier: Modifier, value: String, label: String) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(Amoled.CardRaised).padding(10.dp)) {
        Text(value, color = Amoled.TextPrimary, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, color = Amoled.TextSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 2)
    }
}

// ---------------------------------------------------------------- genre development

@Composable
fun GenreEvolutionScreen(ui: GenreEvoUi, onBack: () -> Unit, onPeriod: (Period) -> Unit, onShare: (() -> Unit)?) {
    val accent = LocalAccent.current
    SubPage(stringResource(R.string.genre_evo_title), onBack, actions = {
        if (ui.data != null && onShare != null) IconButton(onShare) { Icon(Icons.Filled.Share, stringResource(R.string.share), tint = accent) }
    }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            val options = listOf(Period.M6, Period.M12, Period.ALL)
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Chips(options.map { it to stringResource(it.labelRes) }, ui.period, onPeriod)
                Text(stringResource(R.string.genre_tags_note), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
                val d = ui.data
                when {
                    ui.disabled -> EmptyHint(stringResource(R.string.cards_needs_genres))
                    ui.error != null && d == null -> EmptyHint(ui.error)
                    d == null -> {
                        Text(
                            if (ui.total > 0) stringResource(R.string.tags_loading_progress, ui.done.fmt(), ui.total.fmt()) else stringResource(R.string.tags_loading),
                            color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall,
                        )
                        if (ui.total > 0) LinearProgressIndicator({ ui.done / ui.total.toFloat() }, Modifier.fillMaxWidth(), color = accent, trackColor = Amoled.Outline, drawStopIndicator = {})
                        else LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent, trackColor = Amoled.Outline)
                    }
                    d.artistsUsed == 0 -> EmptyHint(stringResource(R.string.empty_tags))
                    else -> GenreEvolutionContent(d)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
fun GenreEvolutionContent(d: com.scrobblestats.app.domain.GenreEvolution) {
    val accent = LocalAccent.current
    var selected by remember(d) { mutableStateOf<Genre?>(null) }
    CoverageNote(d.coverage)
    if (d.rising != null || d.falling != null) AppCard {
        SectionTitle(stringResource(R.string.genre_evo_trend))
        d.rising?.let { (g, v) -> TrendLine("▲", stringResource(g.labelRes), "+%.0f".format(v * 100), accent) }
        d.falling?.let { (g, v) -> TrendLine("▼", stringResource(g.labelRes), "−%.0f".format(-v * 100), Amoled.TextSecondary) }
    }
    AppCard {
        SectionTitle(stringResource(R.string.genre_evo_chart), stringResource(R.string.genre_evo_chart_sub))
        StackedShares(d.points, selected)
        Spacer(Modifier.height(8.dp))
        // legend = genre picker for the single-genre view and the drill-down
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Genre.entries.sortedByDescending { d.overall.share(it) }.forEach { g ->
                val sel = selected == g
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(if (sel) genreColor(g).copy(alpha = 0.25f) else Amoled.CardRaised)
                        .clickable { selected = if (sel) null else g }.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(genreColor(g)))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(g.labelRes), color = Amoled.TextPrimary, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Text(stringResource(R.string.genre_evo_tap), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 6.dp))
    }
    selected?.let { g ->
        AppCard {
            SectionTitle(stringResource(g.labelRes), stringResource(R.string.genre_evo_sub_genres))
            TimelineChart(d.points.map { TimelinePoint(it.startUts, (it.share(g) * 100).toInt()) }, Bucket.MONTH, valueText = { n -> "$n %" })
            Text(stringResource(R.string.genre_evo_percent), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(8.dp))
            val subs = d.subGenres[g].orEmpty()
            if (subs.isEmpty()) EmptyHint(stringResource(R.string.empty_tags))
            subs.forEach { s ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(s.label, Modifier.weight(1f), color = Amoled.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(s.share.pct0(), color = genreColor(g), fontWeight = FontWeight.SemiBold)
                }
                ShareBar(s.share, genreColor(g))
            }
        }
    }
    AppCard {
        SectionTitle(stringResource(R.string.genre_evo_overall))
        Genre.entries.sortedByDescending { d.overall.share(it) }.filter { d.overall.share(it) > 0.004 }.forEach { g ->
            Row(Modifier.fillMaxWidth().clickable { selected = g }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(genreColor(g)))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(g.labelRes), Modifier.weight(1f), color = Amoled.TextPrimary)
                Text(d.overall.share(g).pct0(), color = Amoled.TextSecondary)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Amoled.TextMuted)
            }
        }
    }
}

@Composable
private fun TrendLine(arrow: String, genre: String, points: String, color: Color) {
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(arrow, color = color, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
        Text(genre, Modifier.weight(1f), color = Amoled.TextPrimary, fontWeight = FontWeight.SemiBold)
        Text(points + " " + stringResource(R.string.points_short), color = color)
    }
}

/** 100 % stacked areas: each genre's share per month (or quarter/year). [highlight] dims the others. */
@Composable
fun StackedShares(points: List<com.scrobblestats.app.domain.GenrePoint>, highlight: Genre?, modifier: Modifier = Modifier) {
    val used = points.filter { it.shares.isNotEmpty() }
    if (used.size < 2) { EmptyHint(stringResource(R.string.genre_evo_too_short)); return }
    val monthFormat = dateFormatter("MMMyy")
    val outline = Amoled.Outline
    val description = stringResource(R.string.genre_evo_chart)
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = description }) {
            val n = used.size
            val step = size.width / (n - 1)
            val bottoms = FloatArray(n) { size.height }
            Genre.entries.forEach { g ->
                val tops = FloatArray(n) { i -> bottoms[i] - (used[i].share(g) * size.height).toFloat() }
                val path = Path().apply {
                    moveTo(0f, bottoms[0])
                    for (i in 0 until n) lineTo(i * step, tops[i])
                    for (i in n - 1 downTo 0) lineTo(i * step, bottoms[i])
                    close()
                }
                val alpha = if (highlight == null || highlight == g) 0.9f else 0.18f
                drawPath(path, genreColor(g).copy(alpha = alpha))
                for (i in 0 until n) bottoms[i] = tops[i]
            }
            drawRect(outline, Offset.Zero, Size(size.width, size.height), style = Stroke(1f))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            val z = ZoneId.systemDefault()
            fun label(uts: Long) = Instant.ofEpochSecond(uts).atZone(z).format(monthFormat)
            Text(label(used.first().startUts), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Text(label(used.last().startUts), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Main genres of one artist (detail page). */
@Composable
fun ArtistGenresCard(p: GenreProfile, subs: List<com.scrobblestats.app.domain.SubGenre>) {
    if (p.artistsUsed == 0) return
    AppCard {
        SectionTitle(stringResource(R.string.detail_genres), stringResource(R.string.genre_tags_note))
        Genre.entries.sortedByDescending { p.share(it) }.filter { p.share(it) > 0.01 }.forEach { g ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(genreColor(g)))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(g.labelRes), Modifier.weight(1f), color = Amoled.TextPrimary)
                Text(p.share(g).pct0(), color = Amoled.TextSecondary)
            }
            ShareBar(p.share(g), genreColor(g))
        }
        if (subs.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                subs.forEach { com.scrobblestats.app.ui.components.Badge(it.label) }
            }
        }
    }
}
