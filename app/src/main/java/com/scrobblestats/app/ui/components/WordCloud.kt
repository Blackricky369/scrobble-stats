package com.scrobblestats.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.scrobblestats.app.R
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scrobblestats.app.domain.TagCloud
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Places rectangles (largest first) along an elliptical Archimedean spiral around the
 * centre so that none overlap. Returns the top-left corner per word, or null if it didn't fit.
 */
internal fun placeWords(sizes: List<Pair<Float, Float>>, width: Float, height: Float, gap: Float): List<Offset?> {
    val placed = ArrayList<Rect>()
    val cx = width / 2f; val cy = height / 2f
    val stretch = (width / height) * 1.25f
    return sizes.mapIndexed { i, (w, h) ->
        if (w > width || h > height) return@mapIndexed null
        var theta = i * 2.39996f // golden angle → organic variety
        val step = 0.12f
        var result: Offset? = null
        var guard = 0
        while (guard++ < 6000) {
            val r = 1.6f * (theta - i * 2.39996f) // radius grows from 0
            val x = cx + r * cos(theta) * stretch - w / 2f
            val y = cy + r * sin(theta) - h / 2f
            if (x < 0 || y < 0 || x + w > width || y + h > height) {
                if (r > width) break
                theta += step; continue
            }
            val rect = Rect(x - gap, y - gap, x + w + gap, y + h + gap)
            if (placed.none { it.overlaps(rect) }) {
                placed += Rect(x, y, x + w, y + h)
                result = Offset(x, y)
                break
            }
            theta += step
        }
        result
    }
}

private class PlacedWord(val index: Int, val layout: TextLayoutResult, val topLeft: Offset) {
    val rect get() = Rect(topLeft, androidx.compose.ui.geometry.Size(layout.size.width.toFloat(), layout.size.height.toFloat()))
}

@Composable
fun WordCloud(cloud: TagCloud, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    var selected by remember(cloud) { mutableStateOf<Int?>(null) }
    val appear = remember(cloud) { Animatable(0f) }
    LaunchedEffect(cloud) { appear.animateTo(1f, tween(1000, easing = FastOutSlowInEasing)) }

    Column(modifier) {
        if (cloud.words.isEmpty()) { EmptyHint(stringResource(R.string.empty_tags)); return@Column }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val widthPx = constraints.maxWidth.toFloat()
            val areaHeight = widthPx * 1.15f
            val layout = remember(cloud, widthPx) {
                val maxW = cloud.words.first().weight
                val minW = cloud.words.last().weight
                val scale = (widthPx / with(density) { 380.dp.toPx() }).coerceIn(0.75f, 1.6f)
                val minSp = 12f * scale; val maxSp = 46f * scale
                fun measure(i: Int, factor: Float): TextLayoutResult {
                    val t = if (maxW == minW) 1.0 else (cloud.words[i].weight - minW) / (maxW - minW)
                    val sp = (minSp + (maxSp - minSp) * t.pow(0.75).toFloat()) * factor
                    return measurer.measure(
                        cloud.words[i].label,
                        TextStyle(fontSize = (sp / density.fontScale).sp, fontWeight = if (t > 0.45) FontWeight.SemiBold else FontWeight.Normal),
                        maxLines = 1,
                    )
                }
                var layouts = cloud.words.indices.map { i ->
                    var m = measure(i, 1f); var f = 1f
                    while (m.size.width > widthPx * 0.94f && f > 0.4f) { f *= 0.85f; m = measure(i, f) }
                    m
                }
                val gap = with(density) { 3.dp.toPx() }
                var spots = placeWords(layouts.map { it.size.width.toFloat() to it.size.height.toFloat() }, widthPx, areaHeight, gap)
                // second chance for words that didn't fit: shrink them a bit
                if (spots.any { it == null }) {
                    layouts = layouts.mapIndexed { i, l -> if (spots[i] == null) measure(i, 0.75f) else l }
                    spots = placeWords(layouts.map { it.size.width.toFloat() to it.size.height.toFloat() }, widthPx, areaHeight, gap)
                }
                val words = layouts.indices.mapNotNull { i -> spots[i]?.let { PlacedWord(i, layouts[i], it) } }
                // crop to the used area so the card has no empty bands
                val top = words.minOf { it.topLeft.y }
                val bottom = words.maxOf { it.topLeft.y + it.layout.size.height }
                words.map { PlacedWord(it.index, it.layout, it.topLeft - Offset(0f, top)) } to (bottom - top)
            }
            val (words, usedHeight) = layout
            val description = stringResource(R.string.a11y_tag_cloud, cloud.words.take(8).joinToString(", ") { it.label })
            Canvas(
                Modifier.fillMaxWidth().height(with(density) { usedHeight.toDp() }).semantics { contentDescription = description }
                    .pointerInput(words) {
                        detectTapGestures { p ->
                            val hit = words.firstOrNull { it.rect.inflate(4f).contains(p) }?.index
                            selected = if (hit == null || hit == selected) null else hit
                        }
                    }
            ) {
                val n = cloud.words.size
                words.forEach { w ->
                    val rank = w.index
                    val t = 1f - rank / n.toFloat()
                    val base = when {
                        rank < 3 -> accent
                        else -> lerp(Amoled.TextMuted, Amoled.TextPrimary, t.pow(0.6f))
                    }
                    val delay = rank / n.toFloat() * 0.6f
                    val prog = ((appear.value - delay) / 0.4f).coerceIn(0f, 1f)
                    val alpha = when {
                        selected == null -> 1f
                        selected == rank -> 1f
                        else -> 0.28f
                    } * prog
                    val color = if (selected == rank) accent else base
                    drawText(w.layout, color = color.copy(alpha = color.alpha * alpha), topLeft = w.topLeft + Offset(0f, (1 - prog) * 12f))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        val sel = selected?.let { cloud.words.getOrNull(it) }
        Surface(shape = RoundedCornerShape(14.dp), color = Amoled.CardRaised, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (sel == null) {
                    Text(stringResource(R.string.tag_hint), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("#${selected!! + 1}", color = accent, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(sel.label, color = Amoled.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(R.string.tag_detail, sel.share.pct(), sel.topArtists.joinToString(", ")),
                            color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
