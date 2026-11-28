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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scrobblestats.app.domain.Kpis
import com.scrobblestats.app.domain.NowPlaying
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.UserProfile
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val dateFmt = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMAN)

@Composable
fun ProfileHeader(profile: UserProfile?, username: String) {
    val accent = LocalAccent.current
    AppCard {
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
                    val days = ChronoUnit.DAYS.between(reg, java.time.LocalDate.now()).coerceAtLeast(0)
                    Text("Dabei seit ${reg.format(dateFmt)}", color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Badge("${days.fmt()} Tage dabei")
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
        Surface(
            modifier = Modifier.fillMaxWidth(),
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
                Artwork(item.imageUrl, item.album ?: item.track, Modifier.size(52.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("LÄUFT GERADE", color = accent, style = MaterialTheme.typography.labelSmall)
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
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiTile(
                Modifier.weight(1f), "Scrobbles", k?.scrobbles?.fmt(),
                k?.let { "Ø ${it.avgPerDay.fmt1()} pro Tag" },
            )
            KpiTile(
                Modifier.weight(1f), "Künstler", k?.artists?.fmt(),
                k?.let {
                    when {
                        it.discoveryRate != null -> "${it.discoveryRate.pct()} neu entdeckt"
                        period == Period.ALL && it.artists > 0 -> "Ø ${(it.scrobbles.toDouble() / it.artists).fmt1()} Plays je Künstler"
                        it.scrobbles > 0 -> "${(it.artists.toDouble() / it.scrobbles).pct()} Entdeckungsrate"
                        else -> null
                    }
                },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiTile(
                Modifier.weight(1f), "Alben", k?.albums?.fmt(),
                k?.takeIf { it.albums > 0 }?.let { "Ø ${(it.scrobbles.toDouble() / it.albums).fmt1()} Plays je Album" },
            )
            KpiTile(
                Modifier.weight(1f), "Songs", k?.tracks?.fmt(),
                k?.takeIf { it.tracks > 0 }?.let { "Ø ${(it.scrobbles.toDouble() / it.tracks).fmt1()} Plays je Song" },
            )
        }
    }
}

@Composable
private fun KpiTile(modifier: Modifier, label: String, value: String?, sub: String?) {
    val accent = LocalAccent.current
    Surface(
        modifier = modifier.aspectRatio(1.55f),
        shape = RoundedCornerShape(20.dp),
        color = Amoled.Card,
        border = BorderStroke(1.dp, Amoled.Outline),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(label.uppercase(), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelSmall)
            Text(
                value ?: "–", color = Amoled.TextPrimary, style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold, maxLines = 1,
            )
            Text(sub ?: " ", color = accent, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
