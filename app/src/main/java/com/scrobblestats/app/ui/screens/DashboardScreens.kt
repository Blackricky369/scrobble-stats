package com.scrobblestats.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.scrobblestats.app.domain.DataSource
import com.scrobblestats.app.domain.NowPlaying
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.StatsSnapshot
import com.scrobblestats.app.domain.TagUi
import com.scrobblestats.app.domain.UserProfile
import com.scrobblestats.app.ui.components.AlbumGrid
import com.scrobblestats.app.ui.components.AppCard
import com.scrobblestats.app.ui.components.BubbleChart
import com.scrobblestats.app.ui.components.DonutChart
import com.scrobblestats.app.ui.components.KpiGrid
import com.scrobblestats.app.ui.components.NowPlayingBanner
import com.scrobblestats.app.ui.components.ProfileHeader
import com.scrobblestats.app.ui.components.RhythmBars
import com.scrobblestats.app.ui.components.SectionTitle
import com.scrobblestats.app.ui.components.TimelineChart
import com.scrobblestats.app.ui.components.WordCloud
import com.scrobblestats.app.ui.components.EmptyHint
import com.scrobblestats.app.ui.components.fmt
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.fillMaxWidth
import com.scrobblestats.app.ui.theme.LocalAccent
import com.scrobblestats.app.ui.components.buildSlices
import com.scrobblestats.app.ui.theme.Amoled

@Composable
private fun ScrollPage(content: @Composable () -> Unit) {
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
    val text = when (stats.source) {
        DataSource.LOCAL -> "Berechnet aus der lokalen Datenbank · offline verfügbar"
        DataSource.API -> if (stats.period.apiPeriod == null) "Live von Last.fm (Weekly-Chart-Endpoints) · lokale Historie wird noch geladen"
        else "Live von Last.fm · lokale Historie wird noch geladen"
    }
    Text(text, color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 4.dp))
}

@Composable
fun OverviewScreen(username: String, profile: UserProfile?, nowPlaying: NowPlaying?, period: Period, stats: StatsSnapshot?) {
    ScrollPage {
        ProfileHeader(profile, username)
        NowPlayingBanner(nowPlaying)
        KpiGrid(stats?.kpis, period)
        SourceNote(stats)
        AppCard {
            SectionTitle("Top-Künstler", "Blasengröße = Anzahl der Plays · ${period.label}")
            BubbleChart(stats?.topArtists.orEmpty())
        }
        AppCard {
            SectionTitle("Hör-Verlauf", "Scrobbles ${stats?.bucket?.label ?: ""} · ${period.label}")
            TimelineChart(stats?.timeline.orEmpty(), stats?.bucket ?: com.scrobblestats.app.domain.Bucket.DAY)
        }
        AppCard {
            SectionTitle("Künstler-Verteilung", "Anteil an allen Scrobbles im Zeitraum")
            DonutChart(stats?.let { buildSlices(it.topArtists, it.kpis.scrobbles) }.orEmpty())
        }
    }
}

private val weekdayShort = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")
private val weekdayLong = listOf("Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag")

@Composable
fun AnalysisScreen(period: Period, stats: StatsSnapshot?, tags: TagUi? = null) {
    ScrollPage {
        val note = if (stats != null && stats.source == DataSource.API) " · bisher synchronisierte Scrobbles" else ""
        AppCard {
            SectionTitle("Schlagwortwolke", "Genres & Stile deiner Top-Künstler · ${period.label}")
            TagCloudContent(tags)
        }
        AppCard {
            SectionTitle("Tageszeit", "Aktivität nach Uhrzeit (0–23 Uhr)$note")
            RhythmBars(
                stats?.hourly ?: IntArray(24), (0..23).map { "$it" }, tickEvery = 3,
                detailLabel = { "%02d:00 – %02d:59 Uhr".format(it, it) },
            )
        }
        AppCard {
            SectionTitle("Wochentag", "Aktivität Mo–So$note")
            RhythmBars(stats?.weekday ?: IntArray(7), weekdayShort, tickEvery = 1, detailLabel = { weekdayLong[it] })
        }
        AppCard {
            SectionTitle("Top-Alben", "Cover-Raster · ${period.label}")
            AlbumGrid(stats?.topAlbums.orEmpty())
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
                "Basierend auf Last.fm-Tags von ${cloud.artistsUsed.fmt()} Künstlern, gewichtet nach deinen Plays",
                color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall,
            )
        }
        tags?.error != null -> EmptyHint(tags.error)
        else -> {
            val t = tags ?: TagUi(loading = true)
            Column(Modifier.fillMaxWidth().padding(vertical = 20.dp)) {
                Text(
                    if (t.total > 0) "Lade Schlagwörter … ${t.done.fmt()} / ${t.total.fmt()} Künstler" else "Lade Schlagwörter …",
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
