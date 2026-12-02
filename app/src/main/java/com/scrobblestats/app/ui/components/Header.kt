package com.scrobblestats.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scrobblestats.app.R
import com.scrobblestats.app.domain.Kpis
import com.scrobblestats.app.domain.NowPlaying
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.UserProfile
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

@Composable
fun ProfileHeader(profile: UserProfile?, username: String) {
    val accent = LocalAccent.current
    AppCard(Modifier.semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(76.dp).background(
                    Brush.sweepGradient(listOf(accent, accent.copy(alpha = 0.15f), accent)), RoundedCornerShape(50)
                ).padding(2.5.dp)
            ) {
                Artwork(profile?.imageUrl, profile?.name ?: username, Modifier.size(71.dp), circle = true)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    profile?.name ?: username, style = MaterialTheme.typography.headlineSmall,
                    color = Amoled.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val sub = listOfNotNull(profile?.realName, profile?.country).joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                if (profile != null && profile.registeredUts > 0) {
                    val reg = Instant.ofEpochSecond(profile.registeredUts).atZone(ZoneId.systemDefault()).toLocalDate()
                    val days = ChronoUnit.DAYS.between(reg, LocalDate.now()).coerceAtLeast(0).toInt()
                    Text(
                        stringResource(R.string.member_since, formatDate(profile.registeredUts)),
                        color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(4.dp))
                    Badge(pluralStringResource(R.plurals.days_member, days, days.fmt()))
                }
            }
        }
    }
}

@Composable
fun NowPlayingBanner(np: NowPlaying?) {
    AnimatedVisibility(
        visible = np != null,
        enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically(),
    ) {
        val accent = LocalAccent.current
        val item = np ?: return@AnimatedVisibility
        val description = stringResource(R.string.a11y_now_playing, item.track, item.artist)
        Surface(
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
            shape = RoundedCornerShape(20.dp),
            color = Color.Transparent,
            border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        ) {
            Row(
                Modifier
                    .background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.22f), Amoled.Card)))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(item.imageUrl, item.album ?: item.track, Modifier.size(52.dp), lookup = com.scrobblestats.app.data.ArtKey.forScrobble(item.artist, item.album, item.track))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.now_playing_label).uppercase(), color = accent, style = MaterialTheme.typography.labelSmall)
                    Text(item.track, color = Amoled.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(item.artist, item.album).joinToString(" · "),
                        color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Equalizer(Modifier.size(width = 30.dp, height = 26.dp), accent)
            }
        }
    }
}

@Composable
fun Equalizer(modifier: Modifier, color: Color, bars: Int = 4) {
    val t = rememberInfiniteTransition(label = "eq")
    val durations = listOf(520, 680, 450, 610, 730)
    val heights = (0 until bars).map { i ->
        t.animateFloat(
            initialValue = 0.2f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(durations[i % durations.size], easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "bar$i",
        )
    }
    Canvas(modifier) {
        val gap = size.width * 0.12f
        val w = (size.width - gap * (bars - 1)) / bars
        heights.forEachIndexed { i, h ->
            val bh = size.height * h.value
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (w + gap), size.height - bh),
                size = Size(w, bh),
                cornerRadius = CornerRadius(w / 2, w / 2),
            )
        }
    }
}

@Composable
fun KpiGrid(kpis: Kpis?, period: Period) {
    val k = kpis
    val prev = k?.previous
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (prev != null) {
            Text(stringResource(if (period == Period.MONTH) R.string.kpi_compare_hint_month else R.string.kpi_compare_hint), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiTile(
                Modifier.weight(1f), stringResource(R.string.kpi_scrobbles), k?.scrobbles, prev?.scrobbles,
                k?.let { stringResource(R.string.kpi_avg_per_day, it.avgPerDay.fmt1()) },
            )
            KpiTile(
                Modifier.weight(1f), stringResource(R.string.kpi_artists), k?.artists, prev?.artists,
                k?.let {
                    when {
                        it.discoveryRate != null -> stringResource(R.string.kpi_new_discovered, it.discoveryRate.pct())
                        period == Period.ALL && it.artists > 0 -> stringResource(R.string.kpi_plays_per_artist, (it.scrobbles.toDouble() / it.artists).fmt1())
                        it.scrobbles > 0 -> stringResource(R.string.kpi_discovery_rate, (it.artists.toDouble() / it.scrobbles).pct())
                        else -> null
                    }
                },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiTile(
                Modifier.weight(1f), stringResource(R.string.kpi_albums), k?.albums, prev?.albums,
                k?.takeIf { it.albums > 0 }?.let { stringResource(R.string.kpi_plays_per_album, (it.scrobbles.toDouble() / it.albums).fmt1()) },
            )
            KpiTile(
                Modifier.weight(1f), stringResource(R.string.kpi_tracks), k?.tracks, prev?.tracks,
                k?.takeIf { it.tracks > 0 }?.let { stringResource(R.string.kpi_plays_per_track, (it.scrobbles.toDouble() / it.tracks).fmt1()) },
            )
        }
    }
}

@Composable
private fun KpiTile(modifier: Modifier, label: String, value: Long?, previous: Long?, sub: String?) {
    val accent = LocalAccent.current
    val delta = value?.let { deltaText(it, previous) }
    val description = listOfNotNull(
        label, value?.fmt(), sub,
        delta?.let { stringResource(if (it.second) R.string.a11y_delta_up else R.string.a11y_delta_down, it.first.drop(2)) },
    ).joinToString(", ")
    Surface(
        modifier = modifier.aspectRatio(1.55f).clearAndSetSemantics { contentDescription = description },
        shape = RoundedCornerShape(20.dp),
        color = Amoled.Card,
        border = BorderStroke(1.dp, Amoled.Outline),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(label.uppercase(), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    value?.fmt() ?: "–", color = Amoled.TextPrimary, style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(6.dp))
                if (value != null) DeltaChip(value, previous)
            }
            Text(sub ?: " ", color = accent, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Entry point to the year in review on the overview. */
@Composable
fun ReviewBanner(onOpen: () -> Unit) {
    val accent = LocalAccent.current
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.review_open), onClick = onOpen),
        shape = RoundedCornerShape(20.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, Amoled.Outline),
    ) {
        Row(
            Modifier.background(Brush.horizontalGradient(listOf(Amoled.Card, accent.copy(alpha = 0.18f)))).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.review_title), color = Amoled.TextPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.review_banner_sub), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = accent)
        }
    }
}
