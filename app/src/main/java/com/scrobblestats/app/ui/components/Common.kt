package com.scrobblestats.app.ui.components

import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import com.scrobblestats.app.R
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Number formats that follow the current app language (cached per locale, thread-safe). */
private object Fmt {
    private var locale: Locale? = null
    private lateinit var int: NumberFormat
    private lateinit var dec: NumberFormat
    private lateinit var pct: NumberFormat
    private lateinit var pct0: NumberFormat

    @Synchronized private fun ensure() {
        val l = Locale.getDefault()
        if (l == locale) return
        locale = l
        int = NumberFormat.getIntegerInstance(l)
        dec = NumberFormat.getNumberInstance(l).apply { maximumFractionDigits = 1; minimumFractionDigits = 1 }
        pct = NumberFormat.getPercentInstance(l).apply { maximumFractionDigits = 1; minimumFractionDigits = 1 }
        pct0 = NumberFormat.getPercentInstance(l).apply { maximumFractionDigits = 0 }
    }

    @Synchronized fun int(v: Long): String { ensure(); return int.format(v) }
    @Synchronized fun dec(v: Double): String { ensure(); return dec.format(v) }
    @Synchronized fun pct(v: Double): String { ensure(); return pct.format(v) }
    @Synchronized fun pct0(v: Double): String { ensure(); return pct0.format(v) }
}

fun Long.fmt(): String = Fmt.int(this)
fun Int.fmt(): String = Fmt.int(this.toLong())
fun Double.fmt1(): String = Fmt.dec(this)
fun Double.pct(): String = Fmt.pct(this)
fun Double.pct0(): String = Fmt.pct0(this)

/** Date formatter for a skeleton such as "dMMMyyyy", localized for the current app language. */
fun dateFormatter(skeleton: String): DateTimeFormatter {
    val l = Locale.getDefault()
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(l, skeleton), l)
}

fun formatDate(uts: Long, skeleton: String = "dMMMMyyyy"): String =
    Instant.ofEpochSecond(uts).atZone(ZoneId.systemDefault()).format(dateFormatter(skeleton))

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = Amoled.Card,
        border = BorderStroke(1.dp, Amoled.Outline),
    ) {
        Column(Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun SectionTitle(title: String, subtitle: String? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 3.dp, height = 18.dp).clip(RoundedCornerShape(2.dp)).background(LocalAccent.current))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Amoled.TextPrimary)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Amoled.TextSecondary)
        }
        trailing?.invoke()
    }
}

/** Label of a period chip; the custom chip shows its dates once chosen. */
@Composable
fun periodLabel(p: Period, custom: Pair<Long, Long>?): String =
    if (p == Period.CUSTOM && custom != null) {
        val f = dateFormatter("dMMMyy")
        val z = ZoneId.systemDefault()
        Instant.ofEpochSecond(custom.first).atZone(z).format(f) + " – " +
            Instant.ofEpochSecond(custom.second - 1).atZone(z).format(f)
    } else stringResource(p.labelRes)

@Composable
fun PeriodChips(
    selected: Period,
    onSelect: (Period) -> Unit,
    modifier: Modifier = Modifier,
    custom: Pair<Long, Long>? = null,
    onCustom: (() -> Unit)? = null,
    /** Periods the user chose to show (settings); the selected one always stays visible. */
    visible: Set<Period> = Period.entries.toSet(),
) {
    val accent = LocalAccent.current
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Period.entries.filter { (it != Period.CUSTOM || onCustom != null) && (it in visible || it == selected) }.forEach { p ->
            val isSel = p == selected
            FilterChip(
                selected = isSel,
                onClick = { if (p == Period.CUSTOM) onCustom?.invoke() else onSelect(p) },
                label = {
                    Text(
                        if (p == Period.CUSTOM && custom == null) stringResource(R.string.period_custom_pick) else periodLabel(p, custom),
                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                    )
                },
                shape = RoundedCornerShape(50),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Amoled.Card,
                    labelColor = Amoled.TextSecondary,
                    selectedContainerColor = accent.copy(alpha = 0.16f),
                    selectedLabelColor = accent,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true, selected = isSel,
                    borderColor = Amoled.Outline, selectedBorderColor = accent.copy(alpha = 0.6f),
                    borderWidth = 1.dp, selectedBorderWidth = 1.dp,
                ),
            )
        }
    }
}

/** Cover / avatar image with a tinted monogram fallback (Last.fm often has no artwork). */
/** Looks up pictures Last.fm does not deliver (artist pictures, missing covers); null in previews/tests. */
val LocalArtwork = androidx.compose.runtime.staticCompositionLocalOf<com.scrobblestats.app.data.ArtworkRepository?> { null }

/** Setting "Pictures from Deezer" – off: no lookups, pictures already shown disappear at once. */
val LocalArtworkEnabled = androidx.compose.runtime.compositionLocalOf { true }

/**
 * Cover or artist picture. Without [url] – or when [url] cannot be loaded (CDN changed, host
 * blocked, 404 …) – [lookup] (if given) finds one on Deezer; until then, and when there is none,
 * the first letter is shown.
 */
@Composable
fun Artwork(url: String?, fallbackText: String, modifier: Modifier = Modifier, circle: Boolean = false, lookup: com.scrobblestats.app.data.ArtKey? = null) {
    val all = LocalArtwork.current
    val enabled = LocalArtworkEnabled.current
    var failed by androidx.compose.runtime.remember(url) { androidx.compose.runtime.mutableStateOf(false) }
    if (lookup != null && all != null && (url.isNullOrBlank() || failed)) {
        // 1. the player's own cover stored on this device (YouTube Music & co.), 2. online sources if switched on
        val initial = all.local(lookup) ?: if (enabled) all.cached(lookup) else null
        val found by androidx.compose.runtime.produceState(initial, lookup.id, enabled) {
            value = all.local(lookup) ?: if (enabled) all.resolve(lookup) else null
        }
        ArtworkImage(found, fallbackText, modifier, circle)
    } else {
        ArtworkImage(url, fallbackText, modifier, circle, onError = if (lookup != null && all != null) { { failed = true } } else null)
    }
}

/** Picture lookup for a ranked item without image (artists always, albums/tracks if Last.fm had none). */
fun RankedItem.artKey(): com.scrobblestats.app.data.ArtKey? = when (kind) {
    com.scrobblestats.app.domain.ItemKind.ARTIST -> com.scrobblestats.app.data.ArtKey.Artist(name)
    com.scrobblestats.app.domain.ItemKind.ALBUM -> subtitle?.let { com.scrobblestats.app.data.ArtKey.Album(it, name) }
    com.scrobblestats.app.domain.ItemKind.TRACK -> subtitle?.let { com.scrobblestats.app.data.ArtKey.Track(it, name) }
}

@Composable
private fun ArtworkImage(url: String?, fallbackText: String, modifier: Modifier, circle: Boolean, onError: (() -> Unit)? = null) {
    val shape = if (circle) CircleShape else RoundedCornerShape(10.dp)
    val accent = LocalAccent.current
    val fallback: @Composable () -> Unit = {
        Box(
            Modifier.fillMaxSize().background(Amoled.Card).background(accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                fallbackText.trim().take(1).uppercase().ifEmpty { "♪" },
                color = accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
            )
        }
    }
    Box(modifier.clip(shape).border(1.dp, Amoled.Outline, shape)) {
        if (url.isNullOrBlank()) fallback()
        else SubcomposeAsyncImage(
            model = url, contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            loading = { Box(Modifier.fillMaxSize().background(Amoled.CardRaised)) },
            error = { fallback() },
            onError = onError?.let { cb -> { _ -> cb() } },
        )
    }
}

@Composable
fun EmptyHint(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Amoled.TextMuted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun Badge(text: String, color: Color = LocalAccent.current) {
    Surface(color = color.copy(alpha = 0.16f), shape = RoundedCornerShape(50)) {
        Text(
            text, color = color, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Relative change, e.g. "▲ 18 %". Null when there is nothing meaningful to compare. */
fun deltaText(current: Long, previous: Long?): Pair<String, Boolean>? {
    if (previous == null || previous <= 0) return null
    val change = (current - previous).toDouble() / previous
    val up = change >= 0
    return ((if (up) "▲ " else "▼ ") + kotlin.math.abs(change).pct()) to up
}

@Composable
fun DeltaChip(current: Long, previous: Long?) {
    val d = deltaText(current, previous) ?: return
    Badge(d.first, if (d.second) LocalAccent.current else Amoled.TextSecondary)
}

/** Movement of an item in a ranking compared to the previous window. */
@Composable
fun RankMovement(rank: Int, item: RankedItem, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    val (text, color) = when {
        item.isNew -> stringResource(R.string.rank_new) to accent
        item.prevRank == null -> return
        item.prevRank > rank -> "▲${item.prevRank - rank}" to accent
        item.prevRank < rank -> "▼${rank - item.prevRank}" to Amoled.TextMuted
        else -> "=" to Amoled.TextMuted
    }
    Text(text, color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = modifier, maxLines = 1)
}

@Composable
fun rankMovementDescription(rank: Int, item: RankedItem): String? = when {
    item.isNew -> stringResource(R.string.a11y_rank_new)
    item.prevRank == null -> null
    item.prevRank > rank -> pluralStringResource(R.plurals.a11y_rank_up, item.prevRank - rank, item.prevRank - rank)
    item.prevRank < rank -> pluralStringResource(R.plurals.a11y_rank_down, rank - item.prevRank, rank - item.prevRank)
    else -> stringResource(R.string.a11y_rank_same)
}
