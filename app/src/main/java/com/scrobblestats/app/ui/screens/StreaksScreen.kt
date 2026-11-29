package com.scrobblestats.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scrobblestats.app.R
import com.scrobblestats.app.domain.Badge
import com.scrobblestats.app.domain.BadgeKind
import com.scrobblestats.app.domain.DayCount
import com.scrobblestats.app.domain.ItemKind
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.domain.StreakDetails
import com.scrobblestats.app.ui.components.AppCard
import com.scrobblestats.app.ui.components.EmptyHint
import com.scrobblestats.app.ui.components.SectionTitle
import com.scrobblestats.app.ui.components.fmt
import com.scrobblestats.app.ui.components.fmt1
import com.scrobblestats.app.ui.components.formatDate
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import java.time.ZoneId

data class StreaksUi(val data: StreakDetails? = null, val loading: Boolean = true)

/** Streaks & milestones: calendar heatmap, record, forecasts, badges and per-artist streaks. Everything is tappable. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreaksScreen(
    ui: StreaksUi,
    reminder: Boolean,
    onReminder: (Boolean) -> Unit,
    onBack: () -> Unit,
    onOpenItem: (RankedItem) -> Unit,
) {
    Scaffold(
        containerColor = Amoled.Background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.streak_title), fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Amoled.Background, titleContentColor = Amoled.TextPrimary, navigationIconContentColor = Amoled.TextPrimary),
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val d = ui.data
            when {
                d != null -> StreaksContent(d, reminder, onReminder, onOpenItem)
                ui.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = LocalAccent.current)
                else -> EmptyHint(stringResource(R.string.streak_needs_history))
            }
        }
    }
}

@Composable
private fun StreaksContent(d: StreakDetails, reminder: Boolean, onReminder: (Boolean) -> Unit, onOpenItem: (RankedItem) -> Unit) {
    val accent = LocalAccent.current
    val s = d.streaks
    var badge by remember { mutableStateOf<Badge?>(null) }
    ScrollPage {
        AppCard {
            SectionTitle(stringResource(R.string.streak_current).replaceFirstChar { it.titlecase() })
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Cell(Modifier.weight(1f), "🔥 " + pluralStringResource(R.plurals.days_count, s.current, s.current.fmt()), stringResource(R.string.streak_current))
                Cell(Modifier.weight(1f), "🏆 " + pluralStringResource(R.plurals.days_count, s.longest, s.longest.fmt()), stringResource(R.string.streak_longest))
            }
            Spacer(Modifier.height(12.dp))
            if (s.longest > 0) {
                val toRecord = s.longest - s.current
                Text(
                    if (toRecord <= 0) stringResource(R.string.streak_is_record) else pluralStringResource(R.plurals.streak_to_record, toRecord + 1, (toRecord + 1).fmt()),
                    color = Amoled.TextPrimary, style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (s.current.toFloat() / s.longest).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(6.dp),
                    color = accent, trackColor = Amoled.Outline, strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
                )
                s.longestEndUts?.let { end ->
                    val start = end - (s.longest - 1) * 86_400L
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.streak_record_from, formatDate(start, "dMMMyyyy"), formatDate(end, "dMMMyyyy")),
                        color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.reminder_toggle), color = Amoled.TextPrimary)
                    Text(stringResource(R.string.reminder_toggle_sub), color = Amoled.TextMuted, style = MaterialTheme.typography.bodySmall)
                }
                Switch(reminder, onReminder, colors = SwitchDefaults.colors(checkedTrackColor = accent, checkedThumbColor = Amoled.OnAccent))
            }
        }

        AppCard {
            SectionTitle(stringResource(R.string.streak_heatmap), stringResource(R.string.streak_heatmap_sub))
            Heatmap(d.days)
        }

        AppCard {
            SectionTitle(stringResource(R.string.milestone_next), stringResource(R.string.milestone_pace, d.perDayAvg30.fmt1()))
            d.upcoming.forEach { m ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("#" + m.number.fmt(), Modifier.width(96.dp), color = accent, fontWeight = FontWeight.Bold)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.milestone_remaining, m.remaining.fmt()), color = Amoled.TextPrimary)
                        Text(
                            m.etaUts?.let { stringResource(R.string.milestone_eta, formatDate(it, "dMMMyyyy")) } ?: stringResource(R.string.milestone_no_eta),
                            color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                val prev = s.milestones.lastOrNull { it.number < m.number }?.number ?: 0L
                LinearProgressIndicator(
                    progress = { ((s.total - prev).toFloat() / (m.number - prev)).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(4.dp),
                    color = accent, trackColor = Amoled.Outline, strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
                )
            }
        }

        if (s.milestones.isNotEmpty()) AppCard {
            SectionTitle(stringResource(R.string.milestone_reached))
            s.milestones.reversed().forEach { m ->
                val description = stringResource(R.string.a11y_milestone, m.number.fmt(), m.track, m.artist, formatDate(m.uts, "dMMMyyyy"))
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.details)) {
                        onOpenItem(RankedItem(ItemKind.TRACK, m.track, m.artist, 0, null))
                    }.semantics(mergeDescendants = true) { contentDescription = description }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("#" + m.number.fmt(), Modifier.width(96.dp), color = accent, fontWeight = FontWeight.Bold)
                    Column(Modifier.weight(1f)) {
                        Text(m.track, color = Amoled.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(m.artist + " · " + formatDate(m.uts, "dMMMyyyy"), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        AppCard {
            SectionTitle(stringResource(R.string.badges_title))
            d.badges.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { b -> BadgeTile(Modifier.weight(1f), b) { badge = b } }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        if (d.artistStreaks.isNotEmpty()) AppCard {
            SectionTitle(stringResource(R.string.artist_streaks_title), stringResource(R.string.artist_streaks_sub))
            d.artistStreaks.forEachIndexed { i, a ->
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.details)) {
                        onOpenItem(RankedItem(ItemKind.ARTIST, a.artist, null, 0, null))
                    }.padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${i + 1}", Modifier.width(28.dp), color = if (i < 3) accent else Amoled.TextMuted, fontWeight = FontWeight.Bold)
                    Column(Modifier.weight(1f)) {
                        Text(a.artist, color = Amoled.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        a.endDate?.let {
                            Text(formatDate(it.atStartOfDay(ZoneId.systemDefault()).toEpochSecond(), "dMMMyyyy"), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (a.current >= 2) {
                        com.scrobblestats.app.ui.components.Badge("🔥 " + stringResource(R.string.artist_streak_running) + " " + a.current.fmt())
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(pluralStringResource(R.plurals.days_count, a.longest, a.longest.fmt()), color = Amoled.TextPrimary, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    badge?.let { b ->
        AlertDialog(
            onDismissRequest = { badge = null },
            containerColor = Amoled.CardRaised,
            title = { Text(badgeTitle(b)) },
            text = {
                Column {
                    Text(badgeDescription(b), color = Amoled.TextSecondary)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (b.achieved) stringResource(R.string.badge_achieved) else stringResource(R.string.badge_progress, b.progress.fmt(), b.threshold.fmt()),
                        color = LocalAccent.current, fontWeight = FontWeight.Bold,
                    )
                }
            },
            confirmButton = { TextButton({ badge = null }) { Text(stringResource(R.string.close), color = LocalAccent.current) } },
        )
    }
}

@Composable
private fun badgeTitle(b: Badge) = when (b.kind) {
    BadgeKind.STREAK -> stringResource(R.string.badge_streak, b.threshold.fmt())
    BadgeKind.SCROBBLES -> stringResource(R.string.badge_scrobbles, b.threshold.fmt())
    BadgeKind.ARTISTS -> stringResource(R.string.badge_artists, b.threshold.fmt())
    BadgeKind.NIGHT -> stringResource(R.string.badge_night)
    BadgeKind.DAY -> stringResource(R.string.badge_day)
}

@Composable
private fun badgeDescription(b: Badge) = when (b.kind) {
    BadgeKind.STREAK -> stringResource(R.string.badge_streak_desc, b.threshold.fmt())
    BadgeKind.SCROBBLES -> stringResource(R.string.badge_scrobbles_desc, b.threshold.fmt())
    BadgeKind.ARTISTS -> stringResource(R.string.badge_artists_desc, b.threshold.fmt())
    BadgeKind.NIGHT -> stringResource(R.string.badge_night_desc)
    BadgeKind.DAY -> stringResource(R.string.badge_day_desc)
}

private fun badgeEmoji(k: BadgeKind) = when (k) {
    BadgeKind.STREAK -> "🔥"; BadgeKind.SCROBBLES -> "🎧"; BadgeKind.ARTISTS -> "🎤"; BadgeKind.NIGHT -> "🦉"; BadgeKind.DAY -> "🏃"
}

@Composable
private fun BadgeTile(modifier: Modifier, b: Badge, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val title = badgeTitle(b)
    Column(
        modifier.clip(RoundedCornerShape(14.dp))
            .background(if (b.achieved) accent.copy(alpha = 0.16f) else Amoled.CardRaised)
            .clickable(onClickLabel = stringResource(R.string.badge_open), onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = title + if (b.achieved) "" else " (${b.progress} / ${b.threshold})" }
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(badgeEmoji(b.kind), Modifier.alpha(if (b.achieved) 1f else 0.35f), style = MaterialTheme.typography.headlineSmall)
        Text(title, color = if (b.achieved) Amoled.TextPrimary else Amoled.TextSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!b.achieved) {
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { (b.progress.toFloat() / b.threshold).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(3.dp),
                color = accent, trackColor = Amoled.Outline, gapSize = 0.dp, drawStopIndicator = {},
            )
        }
    }
}

@Composable
private fun Cell(modifier: Modifier, value: String, label: String) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Amoled.CardRaised).padding(12.dp)) {
        Text(value, color = Amoled.TextPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        Text(label, color = Amoled.TextSecondary, style = MaterialTheme.typography.labelSmall)
    }
}

/** GitHub-style calendar: one column per week, Monday on top. Tap a day for its count. */
@Composable
private fun Heatmap(days: List<DayCount>) {
    val accent = LocalAccent.current
    var selected by remember(days) { mutableStateOf<DayCount?>(days.lastOrNull()) }
    val max = days.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
    val weeks = days.chunked(7)
    val scroll = rememberScrollState()
    LaunchedEffect(weeks.size) { scroll.scrollTo(scroll.maxValue) }
    val cell = 13.dp
    val gap = 3.dp
    Box(Modifier.horizontalScroll(scroll)) {
        Canvas(
            Modifier.size(width = (cell + gap) * weeks.size, height = (cell + gap) * 7)
                .pointerInput(days) {
                    detectTapGestures { p ->
                        val step = (cell + gap).toPx()
                        val w = (p.x / step).toInt(); val dIdx = (p.y / step).toInt()
                        weeks.getOrNull(w)?.getOrNull(dIdx)?.let { selected = it }
                    }
                }
        ) {
            val step = (cell + gap).toPx()
            val c = cell.toPx()
            weeks.forEachIndexed { w, week ->
                week.forEachIndexed { i, day ->
                    val level = heatLevel(day.count, max)
                    val color = if (level == 0) Amoled.Outline else accent.copy(alpha = 0.25f + 0.75f * level / 4f)
                    drawRoundRect(color, Offset(w * step, i * step), Size(c, c), CornerRadius(3.dp.toPx()))
                    if (day == selected) drawRoundRect(Amoled.TextPrimary, Offset(w * step, i * step), Size(c, c), CornerRadius(3.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            selected?.let { stringResource(R.string.streak_heatmap_cell, formatDate(it.date.atStartOfDay(ZoneId.systemDefault()).toEpochSecond(), "EEEdMMMyyyy"), it.count.fmt()) }.orEmpty(),
            color = Amoled.TextPrimary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
        )
        Text(stringResource(R.string.streak_less), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
        (0..4).forEach { l ->
            Box(Modifier.padding(horizontal = 2.dp).size(10.dp).clip(RoundedCornerShape(2.dp)).background(if (l == 0) Amoled.Outline else accent.copy(alpha = 0.25f + 0.75f * l / 4f)))
        }
        Text(stringResource(R.string.streak_more), color = Amoled.TextMuted, style = MaterialTheme.typography.labelSmall)
    }
}

/** Pure – unit tested. 0 = no plays, 1..4 = quartiles of the busiest day. */
fun heatLevel(count: Int, max: Int): Int = when {
    count <= 0 -> 0
    else -> (1 + (count - 1) * 4 / max.coerceAtLeast(1)).coerceIn(1, 4)
}
