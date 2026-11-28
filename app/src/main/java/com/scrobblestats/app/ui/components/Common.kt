package com.scrobblestats.app.ui.components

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import com.scrobblestats.app.domain.Period
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import java.text.NumberFormat
import java.util.Locale

private val intFormat: NumberFormat = NumberFormat.getIntegerInstance(Locale.GERMANY)
private val decFormat: NumberFormat = NumberFormat.getNumberInstance(Locale.GERMANY).apply {
    maximumFractionDigits = 1; minimumFractionDigits = 1
}

fun Long.fmt(): String = intFormat.format(this)
fun Int.fmt(): String = intFormat.format(this)
fun Double.fmt1(): String = decFormat.format(this)
fun Double.pct(): String = decFormat.format(this * 100) + " %"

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
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Amoled.TextPrimary)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Amoled.TextSecondary)
        }
        trailing?.invoke()
    }
}

@Composable
fun PeriodChips(selected: Period, onSelect: (Period) -> Unit, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Period.entries.forEach { p ->
            val isSel = p == selected
            FilterChip(
                selected = isSel,
                onClick = { onSelect(p) },
                label = { Text(p.label, fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal) },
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
@Composable
fun Artwork(url: String?, fallbackText: String, modifier: Modifier = Modifier, circle: Boolean = false) {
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
            model = url, contentDescription = fallbackText,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            loading = { Box(Modifier.fillMaxSize().background(Amoled.CardRaised)) },
            error = { fallback() },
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
