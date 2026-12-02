package com.scrobblestats.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.scrobblestats.app.R
import com.scrobblestats.app.data.DashCard
import com.scrobblestats.app.domain.Bucket
import com.scrobblestats.app.domain.DataSource
import com.scrobblestats.app.domain.NowPlaying
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.domain.StatsSnapshot
import com.scrobblestats.app.domain.TagUi
import com.scrobblestats.app.domain.UserProfile
import com.scrobblestats.app.ui.components.AlbumGrid
import com.scrobblestats.app.ui.components.AppCard
import com.scrobblestats.app.ui.components.BubbleChart
import com.scrobblestats.app.ui.components.DonutChart
import com.scrobblestats.app.ui.components.EmptyHint
import com.scrobblestats.app.ui.components.KpiGrid
import com.scrobblestats.app.ui.components.NowPlayingBanner
import com.scrobblestats.app.ui.components.ProfileHeader
import com.scrobblestats.app.ui.components.ReviewBanner
import com.scrobblestats.app.ui.components.RhythmBars
import com.scrobblestats.app.ui.components.SectionTitle
import com.scrobblestats.app.ui.components.TimelineChart
import com.scrobblestats.app.ui.components.WordCloud
import com.scrobblestats.app.ui.components.buildSlices
import com.scrobblestats.app.ui.components.fmt
import com.scrobblestats.app.ui.components.periodLabel
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent

@Composable
fun ScrollPage(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(PaddingValues(horizontal = 16.dp, vertical = 8.dp)),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        content()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun SourceNote(stats: StatsSnapshot?) {
    if (stats == null) return
    val text = when {
        stats.source == DataSource.LOCAL -> stringResource(R.string.source_local)
        stats.period.apiPeriod == null -> stringResource(R.string.source_api_weekly)
        else -> stringResource(R.string.source_api)
    }
    Text(text, color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 4.dp))
    // 1.5: say clearly when curves rest on incomplete local data
    stats.curveFromUts?.let { from ->
        Text(
            if (from >= stats.range.toUts) stringResource(R.string.source_curve_none) else stringResource(R.string.source_curve_from, com.scrobblestats.app.ui.components.formatDate(from, "dMMMyyyy")),
            color = MaterialTheme.colorScheme.error.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
fun OverviewScreen(
    username: String,
    profile: UserProfile?,
    nowPlaying: NowPlaying?,
    period: Period,
    custom: Pair<Long, Long>?,
    stats: StatsSnapshot?,
    onOpenItem: ((RankedItem) -> Unit)?,
    onOpenReview: (() -> Unit)?,
    showTimeline: Boolean = true,
    showSourceNote: Boolean = true,
    streaks: com.scrobblestats.app.domain.Streaks? = null,
    extra: (@Composable () -> Unit)? = null,
    /** Replaces the simple banner (own profile: controls, ♥ and song infos). */
    nowPlayingSlot: (@Composable () -> Unit)? = null,
    onOpenStreaks: (() -> Unit)? = null,
    /** Cards switched off in the settings. */
    hidden: Set<DashCard> = emptySet(),
) {
    val label = periodLabel(period, custom)
    ScrollPage {
        ProfileHeader(profile, username)
        if (nowPlayingSlot != null) nowPlayingSlot() else NowPlayingBanner(nowPlaying)
        KpiGrid(stats?.kpis, period)
        if (showSourceNote) SourceNote(stats)
        extra?.invoke()
        if (onOpenReview != null && DashCard.REVIEW !in hidden) ReviewBanner(onOpenReview)
        if (DashCard.STREAKS !in hidden) streaks?.let { com.scrobblestats.app.ui.components.StreakCard(it, onOpenStreaks, onOpenItem) }
        if (DashCard.TOP_ARTISTS !in hidden) AppCard {
            SectionTitle(stringResource(R.string.section_top_artists), stringResource(R.string.section_top_artists_sub, label))
            BubbleChart(stats?.topArtists.orEmpty(), onOpen = onOpenItem)
        }
        if (showTimeline && DashCard.TIMELINE !in hidden) AppCard {
            SectionTitle(
                stringResource(R.string.section_timeline),
                stringResource(R.string.section_timeline_sub, stringResource((stats?.bucket ?: Bucket.DAY).labelRes), label),
            )
            TimelineChart(stats?.timeline.orEmpty(), stats?.bucket ?: Bucket.DAY)
        }
        if (DashCard.DISTRIBUTION !in hidden) AppCard {
            SectionTitle(stringResource(R.string.section_distribution), stringResource(R.string.section_distribution_sub))
            val other = stringResource(R.string.other)
            DonutChart(stats?.let { buildSlices(it.topArtists, it.kpis.scrobbles, other) }.orEmpty())
        }
    }
}

@Composable
fun AnalysisScreen(
    period: Period,
    custom: Pair<Long, Long>?,
    stats: StatsSnapshot?,
    tags: TagUi?,
    onOpenItem: ((RankedItem) -> Unit)?,
    genre: com.scrobblestats.app.domain.GenreUi? = null,
    onGenreScope: (com.scrobblestats.app.domain.AverageScope) -> Unit = {},
    hidden: Set<DashCard> = emptySet(),
    /** Entry points to the further analyses (1.5). */
    top: (@Composable () -> Unit)? = null,
    onShareGenres: ((com.scrobblestats.app.domain.GenreProfile) -> Unit)? = null,
) {
    val label = periodLabel(period, custom)
    val weekdayShort = stringArrayResource(R.array.weekdays_short)
    val weekdayLong = stringArrayResource(R.array.weekdays_long)
    val hourFormat = stringResource(R.string.hour_range)
    ScrollPage {
        val note = if (stats != null && stats.source == DataSource.API) stringResource(R.string.note_synced_only) else ""
        top?.invoke()
        if (DashCard.TAG_CLOUD !in hidden) AppCard {
            SectionTitle(stringResource(R.string.section_tag_cloud), stringResource(R.string.section_tag_cloud_sub, label))
            TagCloudContent(tags)
        }
        if (DashCard.GENRE_RADAR !in hidden) com.scrobblestats.app.ui.components.GenreCard(genre, label, onGenreScope, onShare = onShareGenres)
        if (DashCard.HOURS !in hidden) AppCard {
            SectionTitle(stringResource(R.string.section_hours), stringResource(R.string.section_hours_sub) + note)
            RhythmBars(
                stats?.hourly ?: IntArray(24), (0..23).map { "$it" }, tickEvery = 3,
                detailLabel = { hourFormat.format(it, it) },
            )
        }
        if (DashCard.WEEKDAYS !in hidden) AppCard {
            SectionTitle(stringResource(R.string.section_weekdays), stringResource(R.string.section_weekdays_sub) + note)
            RhythmBars(stats?.weekday ?: IntArray(7), weekdayShort.toList(), tickEvery = 1, detailLabel = { weekdayLong[it] })
        }
        if (DashCard.TOP_ALBUMS !in hidden) AppCard {
            SectionTitle(stringResource(R.string.section_top_albums), stringResource(R.string.section_top_albums_sub, label))
            AlbumGrid(stats?.topAlbums.orEmpty(), onOpen = onOpenItem)
        }
        SourceNote(stats)
    }
}

@Composable
private fun TagCloudContent(tags: TagUi?) {
    val cloud = tags?.cloud
    when {
        cloud != null -> {
            WordCloud(cloud)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.tag_cloud_footer, cloud.artistsUsed.fmt()),
                color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall,
            )
        }
        tags?.error != null -> EmptyHint(tags.error)
        else -> {
            val t = tags ?: TagUi(loading = true)
            Column(Modifier.fillMaxWidth().padding(vertical = 20.dp)) {
                Text(
                    if (t.total > 0) stringResource(R.string.tags_loading_progress, t.done.fmt(), t.total.fmt()) else stringResource(R.string.tags_loading),
                    color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                if (t.total > 0) LinearProgressIndicator(
                    progress = { t.done / t.total.toFloat() }, Modifier.fillMaxWidth(),
                    color = LocalAccent.current, trackColor = Amoled.Outline, drawStopIndicator = {},
                ) else LinearProgressIndicator(Modifier.fillMaxWidth(), color = LocalAccent.current, trackColor = Amoled.Outline)
            }
        }
    }
}
