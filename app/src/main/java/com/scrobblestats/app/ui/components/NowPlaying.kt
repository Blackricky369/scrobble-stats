package com.scrobblestats.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scrobblestats.app.R
import com.scrobblestats.app.data.AudioAnalyzer
import com.scrobblestats.app.domain.InfoField
import com.scrobblestats.app.domain.InfoGroup
import com.scrobblestats.app.domain.NowPlaying
import com.scrobblestats.app.domain.TrackInfoUi
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import com.scrobblestats.app.widget.LivePlayback
import com.scrobblestats.app.widget.MediaAction
import java.time.LocalDate
import java.util.Locale

/** Everything the "now playing" card needs besides the track itself. */
data class NowPlayingUi(
    val live: LivePlayback? = null,
    val loved: Boolean? = null,
    val canLove: Boolean = false,
    val expanded: Boolean = false,
    val info: TrackInfoUi? = null,
    val enabled: Set<InfoField> = InfoField.entries.toSet(),
)

class NowPlayingActions(
    val onControl: (MediaAction) -> Unit = {},
    val onLove: () -> Unit = {},
    val onToggleInfo: () -> Unit = {},
    val onConfigureInfo: () -> Unit = {},
    val onOpenTrack: () -> Unit = {},
)

/** "Now playing" with ♥, media controls and the expandable song infos. */
@Composable
fun NowPlayingCard(np: NowPlaying?, ui: NowPlayingUi, actions: NowPlayingActions) {
    AnimatedVisibility(np != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        val item = np ?: return@AnimatedVisibility
        val accent = LocalAccent.current
        val paused = ui.live != null && !ui.live.playing
        val cover = item.imageUrl ?: ui.info?.deezer?.coverUrl ?: ui.info?.lastFm?.imageUrl
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = Color.Transparent,
            border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        ) {
            Column(Modifier.background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.22f), Amoled.Card)))) {
                val description = stringResource(R.string.a11y_now_playing, item.track, item.artist)
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.details), onClick = actions.onOpenTrack)
                        .semantics(mergeDescendants = true) { contentDescription = description }
                        .padding(start = 12.dp, end = 12.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(cover, item.album ?: item.track, Modifier.size(56.dp), lookup = com.scrobblestats.app.data.ArtKey.forScrobble(item.artist, item.album, item.track))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(if (paused) R.string.np_paused else R.string.now_playing_label).uppercase(),
                            color = if (paused) Amoled.TextSecondary else accent, style = MaterialTheme.typography.labelSmall,
                        )
                        Text(item.track, color = Amoled.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(item.artist, item.album).joinToString(" · "),
                            color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    if (!paused) Equalizer(Modifier.size(width = 30.dp, height = 26.dp), accent)
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = actions.onLove) {
                        val loved = ui.loved == true
                        Icon(
                            if (loved) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            stringResource(if (loved) R.string.unlove else R.string.love),
                            tint = if (loved) accent else Amoled.TextSecondary,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { actions.onControl(MediaAction.PREVIOUS) }, enabled = ui.live?.canPrevious ?: true) {
                        Icon(painterResource(R.drawable.ic_skip_previous), stringResource(R.string.ctl_previous), tint = Amoled.TextPrimary)
                    }
                    IconButton(onClick = { actions.onControl(MediaAction.PLAY_PAUSE) }) {
                        Surface(shape = RoundedCornerShape(50), color = accent, modifier = Modifier.size(40.dp)) {
                            Icon(
                                painterResource(if (ui.live?.playing == false) R.drawable.ic_play else R.drawable.ic_pause),
                                stringResource(R.string.ctl_play_pause), tint = Amoled.OnAccent, modifier = Modifier.padding(8.dp),
                            )
                        }
                    }
                    IconButton(onClick = { actions.onControl(MediaAction.NEXT) }, enabled = ui.live?.canNext ?: true) {
                        Icon(painterResource(R.drawable.ic_skip_next), stringResource(R.string.ctl_next), tint = Amoled.TextPrimary)
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = actions.onToggleInfo) {
                        Icon(
                            if (ui.expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            stringResource(if (ui.expanded) R.string.np_info_hide else R.string.np_info_show), tint = Amoled.TextSecondary,
                        )
                    }
                }
                AnimatedVisibility(ui.expanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    Column(Modifier.background(Amoled.Card).padding(horizontal = 14.dp, vertical = 10.dp)) {
                        TrackInfoSection(ui.info, ui.enabled, actions.onConfigureInfo)
                    }
                }
            }
        }
    }
}

private fun dur(sec: Int) = "%d:%02d".format(sec / 60, sec % 60)
private fun dec(v: Double, digits: Int = 1, sign: Boolean = false) = String.format(Locale.getDefault(), if (sign) "%+.${digits}f" else "%.${digits}f", v)

@Composable
private fun TrackInfoSection(info: TrackInfoUi?, enabled: Set<InfoField>, onConfigure: () -> Unit) {
    val accent = LocalAccent.current
    if (enabled.isEmpty()) {
        Text(stringResource(R.string.info_none_enabled), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
        TextButton(onConfigure) { Text(stringResource(R.string.info_configure), color = accent) }
        return
    }
    if (info == null || (info.loading && info.deezer == null && info.lastFm == null && info.localPlays == null)) {
        Text(stringResource(R.string.info_loading), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent, trackColor = Amoled.Outline)
        return
    }
    val yes = stringResource(R.string.yes_short)
    val no = stringResource(R.string.no_short)
    val d = info.deezer
    val a = info.album
    val ar = info.artist
    val au = info.audio
    val lf = info.lastFm
    fun on(f: InfoField) = f in enabled
    val trackPos = d?.trackPosition?.let { stringResource(R.string.info_track_pos, it, d.diskNumber ?: 1) }
    val values: Map<InfoField, String?> = mapOf(
        InfoField.RELEASE_DATE to d?.releaseDate?.let { runCatching { formatDate(LocalDate.parse(it).atStartOfDay(java.time.ZoneId.systemDefault()).toEpochSecond(), "dMMMyyyy") }.getOrDefault(it) },
        InfoField.DURATION to d?.durationSec?.takeIf { it > 0 }?.let { dur(it) },
        InfoField.BPM to d?.bpm?.let { dec(it, 0) },
        InfoField.GAIN to d?.gainDb?.let { dec(it, 1, sign = true) + " dB" },
        InfoField.POPULARITY to d?.rank?.takeIf { it > 0 }?.fmt(),
        InfoField.EXPLICIT to d?.explicit?.let { if (it) yes else no },
        InfoField.ISRC to d?.isrc,
        InfoField.TRACK_NUMBER to trackPos,
        InfoField.COUNTRIES to d?.countries?.takeIf { it > 0 }?.fmt(),
        InfoField.LABEL to a?.label,
        InfoField.GENRE to a?.genres?.takeIf { it.isNotEmpty() }?.joinToString(", "),
        InfoField.ALBUM_TYPE to a?.type?.replaceFirstChar { it.titlecase() },
        InfoField.TRACK_COUNT to a?.tracks?.fmt(),
        InfoField.ALBUM_FANS to a?.fans?.fmt(),
        InfoField.ARTIST_FANS to ar?.fans?.fmt(),
        InfoField.ALBUM_COUNT to ar?.albums?.fmt(),
        InfoField.LOUDNESS to au?.lufs?.let { dec(it) + " LUFS" },
        InfoField.PEAK to au?.peakDb?.let { dec(it) + " dBFS" },
        InfoField.BASS to au?.bassShare?.pct0(),
        InfoField.LOWEST_TONE to au?.lowestToneHz?.let { dec(it, 0) + " Hz · " + AudioAnalyzer.noteName(it) },
        InfoField.YOUR_PLAYS to listOfNotNull(info.localPlays, lf?.userPlaycount).maxOrNull()?.fmt(),
        InfoField.FIRST_LISTEN to info.firstListenUts?.let { formatDate(it, "dMMMyyyy") },
        InfoField.LISTENERS to lf?.listeners?.fmt(),
        InfoField.GLOBAL_PLAYS to lf?.globalPlaycount?.fmt(),
    )
    // Deezer does not know the song: Last.fm's own facts (length, album, published) stand in.
    val lastFmFacts: List<Pair<String, String>> = if (d == null && lf != null) listOfNotNull(
        lf.durationSec?.takeIf { it > 0 && on(InfoField.DURATION) }?.let { stringResource(R.string.info_duration) to dur(it) },
        lf.album?.let { stringResource(R.string.info_lastfm_album) to (if (lf.albumArtist != null && !lf.albumArtist.equals(lf.album, true)) "${lf.album} · ${lf.albumArtist}" else lf.album) },
        lf.published?.let { stringResource(R.string.info_published) to it.substringBefore(",").trim() },
    ) else emptyList()
    var first = true
    InfoGroup.entries.forEach { group ->
        val fields = InfoField.entries.filter { it.group == group && on(it) }
        if (fields.isEmpty()) return@forEach
        val cells = fields.filter { it != InfoField.CONTRIBUTORS && it != InfoField.TAGS && it != InfoField.ABOUT }
            .mapNotNull { f -> values[f]?.let { stringResource(f.labelRes) to it } } +
            (if (group == InfoGroup.LASTFM) lastFmFacts else emptyList())
        val about = if (InfoField.ABOUT in fields) lf?.summary else null
        val contributors = if (InfoField.CONTRIBUTORS in fields) d?.contributors?.takeIf { it.isNotEmpty() } else null
        val tags = if (InfoField.TAGS in fields) lf?.tags?.takeIf { it.isNotEmpty() } else null
        val audioPending = group == InfoGroup.AUDIO && info.audioLoading
        if (cells.isEmpty() && contributors == null && tags == null && about == null && !audioPending && !(group == InfoGroup.AUDIO && d != null && d.previewUrl == null)) return@forEach
        if (!first) { Spacer(Modifier.height(8.dp)); HorizontalDivider(color = Amoled.Outline); Spacer(Modifier.height(8.dp)) }
        first = false
        Text(stringResource(group.labelRes), color = accent, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(6.dp))
        cells.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (label, v) -> InfoCell(Modifier.weight(1f), label, v) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        contributors?.let { InfoCell(Modifier.fillMaxWidth().padding(vertical = 3.dp), stringResource(R.string.info_contributors), it.joinToString(", ")) }
        about?.let { InfoCell(Modifier.fillMaxWidth().padding(vertical = 3.dp), stringResource(R.string.info_about), it) }
        tags?.let {
            Text(stringResource(R.string.info_tags), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { it.forEach { t -> Badge(t) } }
        }
        if (audioPending) {
            Text(stringResource(R.string.info_audio_loading), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent, trackColor = Amoled.Outline)
        } else if (group == InfoGroup.AUDIO && au == null && d != null && d.previewUrl == null) {
            Text(stringResource(R.string.info_audio_none), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (info.notFound) {
        Spacer(Modifier.height(6.dp))
        Text(stringResource(if (lf != null) R.string.info_not_found_lastfm else R.string.info_not_found), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
    }
    if (info.error != null) {
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.info_offline), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.info_source), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
        TextButton(onConfigure) { Text(stringResource(R.string.info_configure), color = accent) }
    }
}

@Composable
private fun InfoCell(modifier: Modifier, label: String, value: String) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(Amoled.CardRaised).padding(horizontal = 10.dp, vertical = 7.dp).semantics(mergeDescendants = true) {}) {
        Text(label, color = Amoled.TextSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, color = Amoled.TextPrimary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}
