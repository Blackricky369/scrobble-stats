package com.scrobblestats.app.ui.components

import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scrobblestats.app.R
import com.scrobblestats.app.domain.AverageScope
import com.scrobblestats.app.domain.Compatibility
import com.scrobblestats.app.domain.Genre
import com.scrobblestats.app.domain.GenreProfile
import com.scrobblestats.app.domain.GenreUi
import com.scrobblestats.app.domain.Streaks
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import java.util.Locale

/** Last.fm reports countries by English name ("Germany") – show them in the app language. */
fun localizedCountry(english: String): String {
    val code = Locale.getISOCountries().firstOrNull { Locale.Builder().setRegion(it).build().getDisplayCountry(Locale.ENGLISH).equals(english, true) }
    return code?.let { Locale.Builder().setRegion(it).build().getDisplayCountry(Locale.getDefault()) } ?: english
}

/** How a share compares to the average; second = true (more), false (less), null (similar / n/a). */
@Composable
fun compareText(me: Double, avg: Double): Pair<String, Boolean?> = when {
    me < 0.005 && avg < 0.005 -> "–" to null
    avg < 0.005 -> stringResource(R.string.genre_much_more) to true
    me / avg >= 10 -> stringResource(R.string.genre_more_x, "10+") to true
    me / avg >= 1.15 -> stringResource(R.string.genre_more_x, (me / avg).fmt1()) to true
    me < 0.005 -> stringResource(R.string.genre_hardly) to false
    me / avg <= 0.85 -> stringResource(R.string.genre_less, (1 - me / avg).pct0()) to false
    else -> stringResource(R.string.genre_about_avg) to null
}

@Composable
private fun GenreRadar(a: GenreProfile, b: GenreProfile?, aLabel: String, bLabel: String?, selected: Int?, onSelect: (Int?) -> Unit) {
    val accent = LocalAccent.current
    val genres = Genre.entries
    val labels = genres.map { stringResource(it.labelRes) }
    val top = genres.sortedByDescending { a.share(it) }.take(3)
    val description = stringResource(
        R.string.a11y_radar, aLabel,
        top.joinToString(", ") { "${labels[it.ordinal]} ${a.share(it).pct()}" + (b?.let { p -> " (${bLabel.orEmpty()} ${p.share(it).pct()})" } ?: "") },
    )
    RadarChart(
        labels = labels, primary = genres.map { a.share(it) }, secondary = b?.let { p -> genres.map { p.share(it) } },
        primaryColor = accent, description = description, selected = selected, onSelect = onSelect,
    )
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        LegendDot(accent); Text(aLabel, color = Amoled.TextPrimary, style = MaterialTheme.typography.bodySmall)
        if (bLabel != null) {
            Spacer(Modifier.width(18.dp))
            LegendDot(Amoled.TextSecondary); Text(bLabel, color = Amoled.TextPrimary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun LegendDot(c: Color) {
    Box(Modifier.padding(end = 6.dp).size(10.dp).clip(CircleShape).background(c))
}

/** "Your genre profile vs. the average listener" with percentages. */
@Composable
fun GenreCard(ui: GenreUi?, periodLabel: String, onScope: (AverageScope) -> Unit, onShare: ((GenreProfile) -> Unit)? = null) {
    val accent = LocalAccent.current
    AppCard {
        val mineForShare = ui?.mine?.takeIf { it.artistsUsed > 0 }
        SectionTitle(stringResource(R.string.genre_title), stringResource(R.string.genre_sub, periodLabel), trailing = if (onShare != null && mineForShare != null) {
            { androidx.compose.material3.IconButton({ onShare(mineForShare) }) { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Share, stringResource(R.string.share), tint = accent) } }
        } else null)
        val country = ui?.country?.let { localizedCountry(it) }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOfNotNull(AverageScope.WORLD to stringResource(R.string.genre_world), country?.let { AverageScope.COUNTRY to it }).forEach { (scope, label) ->
                val sel = (ui?.scope ?: AverageScope.WORLD) == scope
                FilterChip(
                    selected = sel, onClick = { onScope(scope) }, label = { Text(stringResource(R.string.genre_vs, label)) },
                    shape = RoundedCornerShape(50),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Amoled.CardRaised, labelColor = Amoled.TextSecondary,
                        selectedContainerColor = accent.copy(alpha = 0.16f), selectedLabelColor = accent,
                    ),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val mine = ui?.mine
        val avg = ui?.average
        when {
            ui?.error != null && mine == null -> EmptyHint(ui.error)
            mine == null || ui.loading -> {
                Text(stringResource(R.string.genre_loading), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent, trackColor = Amoled.Outline)
            }
            mine.artistsUsed == 0 -> EmptyHint(stringResource(R.string.empty_tags))
            else -> {
                var selected by remember(mine, avg) { mutableStateOf<Int?>(null) }
                val avgLabel = if (ui.scope == AverageScope.COUNTRY && country != null) stringResource(R.string.genre_avg_of, country) else stringResource(R.string.genre_avg_world)
                GenreRadar(mine, avg, stringResource(R.string.genre_you), avgLabel, selected) { selected = it }
                Spacer(Modifier.height(14.dp))
                Genre.entries.sortedByDescending { maxOf(mine.share(it), avg?.share(it) ?: 0.0) }.forEach { g ->
                    GenreRow(g, mine.share(g), avg?.share(g), highlighted = selected == g.ordinal)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.genre_footer, if (ui.scope == AverageScope.COUNTRY && country != null) country else stringResource(R.string.genre_world)),
                    color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun GenreRow(g: Genre, me: Double, avg: Double?, highlighted: Boolean) {
    val accent = LocalAccent.current
    val name = stringResource(g.labelRes)
    val cmp = avg?.let { compareText(me, it) }
    val description = listOfNotNull(name, stringResource(R.string.genre_you) + " " + me.pct(), avg?.let { "Ø " + it.pct() }, cmp?.first).joinToString(", ")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (highlighted) Amoled.CardRaised else Color.Transparent)
            .clearAndSetSemantics { contentDescription = description }
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name, Modifier.weight(1f), color = Amoled.TextPrimary, style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Text(me.pct(), Modifier.width(50.dp), style = MaterialTheme.typography.bodyMedium, color = accent, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.End)
        if (avg != null) {
            Text("Ø " + avg.pct(), Modifier.width(58.dp), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall, textAlign = androidx.compose.ui.text.style.TextAlign.End)
            Spacer(Modifier.width(6.dp))
            val (txt, up) = cmp!!
            Box(Modifier.width(78.dp), contentAlignment = Alignment.CenterEnd) {
                Badge(txt, when (up) { true -> accent; false -> Amoled.TextSecondary; null -> Amoled.TextMuted })
            }
        }
    }
}

/** Taste match with another user (friend profile). */
@Composable
fun CompatibilityCard(c: Compatibility?, loading: Boolean, friendName: String, tooFew: Boolean = false, onShare: ((Compatibility) -> Unit)? = null) {
    val accent = LocalAccent.current
    AppCard {
        SectionTitle(stringResource(R.string.compat_title), stringResource(R.string.compat_sub, friendName), trailing = if (onShare != null && c != null) {
            { androidx.compose.material3.IconButton({ onShare(c) }) { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Share, stringResource(R.string.share), tint = accent) } }
        } else null)
        when {
            c != null -> {
                val verdict = stringResource(
                    when { c.score >= 80 -> R.string.compat_v4; c.score >= 60 -> R.string.compat_v3; c.score >= 40 -> R.string.compat_v2; else -> R.string.compat_v1 }
                )
                val description = stringResource(R.string.a11y_compat, c.score, verdict)
                Row(Modifier.clearAndSetSemantics { contentDescription = description }, verticalAlignment = Alignment.CenterVertically) {
                    Text("${c.score} %", color = accent, fontSize = 44.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(verdict, color = Amoled.TextPrimary, fontWeight = FontWeight.Bold)
                        Text(
                            stringResource(R.string.compat_parts, c.genreMatch.pct(), c.artistMatch.pct()),
                            color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (c.sharedArtists.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.compat_shared), color = Amoled.TextSecondary, style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        c.sharedArtists.forEach { Badge(it) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                var selected by remember(c) { mutableStateOf<Int?>(null) }
                GenreRadar(c.mine, c.theirs, stringResource(R.string.genre_you), friendName, selected) { selected = it }
            }
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = accent, trackColor = Amoled.Outline)
            tooFew -> Text(stringResource(R.string.compat_too_few, friendName), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodyMedium)
            else -> EmptyHint(stringResource(R.string.empty_data))
        }
    }
}

/** Listening streaks and milestone scrobbles (overview). */
@Composable
fun StreakCard(s: Streaks, onOpen: (() -> Unit)? = null, onOpenItem: ((com.scrobblestats.app.domain.RankedItem) -> Unit)? = null) {
    val accent = LocalAccent.current
    AppCard(if (onOpen != null) Modifier.clickable(onClickLabel = stringResource(R.string.streak_open), onClick = onOpen) else Modifier) {
        SectionTitle(stringResource(R.string.streak_title), trailing = onOpen?.let {
            { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = accent) }
        })
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StreakCell(Modifier.weight(1f), "🔥 " + pluralStringResource(R.plurals.days_count, s.current, s.current.fmt()), stringResource(R.string.streak_current))
            StreakCell(Modifier.weight(1f), "🏆 " + pluralStringResource(R.plurals.days_count, s.longest, s.longest.fmt()), stringResource(R.string.streak_longest))
        }
        s.nextMilestone?.let { next ->
            Spacer(Modifier.height(14.dp))
            val prev = s.milestones.lastOrNull()?.number ?: 0L
            Text(
                stringResource(R.string.streak_next, (next - s.total).fmt(), next.fmt()),
                color = Amoled.TextPrimary, style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { ((s.total - prev).toFloat() / (next - prev)).coerceIn(0f, 1f) },
                Modifier.fillMaxWidth().height(6.dp), color = accent, trackColor = Amoled.Outline,
                strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
            )
        }
        if (s.milestones.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            s.milestones.takeLast(4).reversed().forEach { m ->
                val description = stringResource(R.string.a11y_milestone, m.number.fmt(), m.track, m.artist, formatDate(m.uts, "dMMMyyyy"))
                Row(
                    Modifier.fillMaxWidth()
                        .then(if (onOpenItem != null) Modifier.clickable(onClickLabel = stringResource(R.string.details)) {
                            onOpenItem(com.scrobblestats.app.domain.RankedItem(com.scrobblestats.app.domain.ItemKind.TRACK, m.track, m.artist, 0, null))
                        } else Modifier)
                        .clearAndSetSemantics { contentDescription = description }.padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("#" + m.number.fmt(), Modifier.width(84.dp), color = accent, fontWeight = FontWeight.Bold)
                    Column(Modifier.weight(1f)) {
                        Text(m.track, color = Amoled.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(m.artist + " · " + formatDate(m.uts, "dMMMyyyy"), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun StreakCell(modifier: Modifier, value: String, label: String) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Amoled.CardRaised).padding(12.dp)) {
        Text(value, color = Amoled.TextPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        Text(label, color = Amoled.TextSecondary, style = MaterialTheme.typography.labelSmall)
    }
}
