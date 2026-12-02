package com.scrobblestats.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import com.scrobblestats.app.R
import com.scrobblestats.app.domain.Bucket
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.domain.TimelinePoint
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import java.time.Instant
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow

private fun niceMax(v: Int): Int {
    if (v <= 4) return 4
    val mag = 10.0.pow(log10(v.toDouble()).toInt().toDouble())
    val n = v / mag
    val nice = when { n <= 1 -> 1.0; n <= 2 -> 2.0; n <= 2.5 -> 2.5; n <= 5 -> 5.0; else -> 10.0 }
    return ceil(nice * mag).toInt()
}

@Composable
private fun labelFor(uts: Long, bucket: Bucket): String {
    val d = Instant.ofEpochSecond(uts).atZone(ZoneId.systemDefault())
    return when (bucket) {
        Bucket.DAY -> d.format(dateFormatter("EEEdMMM"))
        Bucket.WEEK -> stringResource(R.string.week_from, d.format(dateFormatter("dMMM")))
        Bucket.MONTH -> d.format(dateFormatter("MMMMyyyy"))
    }
}

private fun shortLabel(uts: Long, bucket: Bucket): String =
    Instant.ofEpochSecond(uts).atZone(ZoneId.systemDefault()).format(dateFormatter(if (bucket == Bucket.MONTH) "MMMyy" else "dMMM"))

// ==================================================================== line / area chart

@Composable
fun TimelineChart(
    points: List<TimelinePoint>, bucket: Bucket, modifier: Modifier = Modifier, emptyText: String? = null,
    /** How a single value reads (default "N scrobbles"); with it the average-per-bucket summary is not shown. */
    valueText: (@Composable (Int) -> String)? = null,
) {
    val accent = LocalAccent.current
    val measurer = rememberTextMeasurer()
    var selected by remember(points) { mutableStateOf<Int?>(null) }
    val reveal = remember(points) { Animatable(0f) }
    LaunchedEffect(points) { reveal.animateTo(1f, tween(800, easing = FastOutSlowInEasing)) }

    Column(modifier) {
        if (points.isEmpty() || points.all { it.count == 0 }) { EmptyHint(emptyText ?: stringResource(R.string.empty_local)); return@Column }
        val sum = points.sumOf { it.count }
        val active = points.count { it.count > 0 }
        val sel = selected?.let { points.getOrNull(it) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (sel != null) labelFor(sel.startUts, bucket)
                    else if (valueText != null) stringResource(R.string.timeline_tap)
                    else stringResource(R.string.timeline_avg, (sum.toDouble() / points.size).fmt1(), stringResource(bucket.labelRes)),
                    color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    if (sel != null) (valueText?.invoke(sel.count) ?: pluralStringResource(R.plurals.scrobbles_count, sel.count, sel.count.fmt()))
                    else if (valueText != null) stringResource(R.string.peak, labelFor(points.maxBy { it.count }.startUts, bucket)) + " · " + valueText(points.maxOf { it.count })
                    else stringResource(R.string.timeline_active, active.fmt(), points.size.fmt()),
                    color = Amoled.TextPrimary, fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        val maxY = niceMax(points.maxOf { it.count })
        val labelStyle = TextStyle(color = Amoled.TextMuted, fontSize = 10.sp)
        val peak = points.maxBy { it.count }
        val description = stringResource(
            R.string.a11y_timeline, sum.fmt(), shortLabel(points.first().startUts, bucket), shortLabel(points.last().startUts, bucket),
            labelFor(peak.startUts, bucket), peak.count.fmt(),
        )
        Canvas(
            Modifier.fillMaxWidth().height(190.dp).semantics { contentDescription = description }
                .pointerInput(points) {
                    val left = 34.dp.toPx()
                    fun idx(x: Float) = (((x - left) / (size.width - left)) * (points.size - 1)).let { Math.round(it) }.coerceIn(0, points.size - 1)
                    detectTapGestures { selected = idx(it.x).takeIf { i -> i != selected } }
                }
                .pointerInput(points) {
                    val left = 34.dp.toPx()
                    fun idx(x: Float) = (((x - left) / (size.width - left)) * (points.size - 1)).let { Math.round(it) }.coerceIn(0, points.size - 1)
                    detectDragGestures(onDragStart = { selected = idx(it.x) }) { change, _ -> selected = idx(change.position.x) }
                }
        ) {
            val left = 34.dp.toPx()
            val bottom = size.height - 18.dp.toPx()
            val top = 6.dp.toPx()
            val w = size.width - left
            val h = bottom - top
            // recessive grid
            for (g in 0..3) {
                val y = bottom - h * g / 3f
                drawLine(Amoled.Outline, Offset(left, y), Offset(size.width, y), 1.dp.toPx(),
                    pathEffect = if (g == 0) null else PathEffect.dashPathEffect(floatArrayOf(6f, 8f)))
                val t = measurer.measure((maxY * g / 3).fmt(), labelStyle)
                drawText(t, topLeft = Offset(left - t.size.width - 6.dp.toPx(), y - t.size.height / 2f))
            }
            val n = points.size
            fun px(i: Int) = left + if (n == 1) w / 2 else w * i / (n - 1).toFloat()
            fun py(v: Int) = bottom - h * (v / maxY.toFloat()) * reveal.value

            val line = Path()
            points.forEachIndexed { i, p ->
                val x = px(i); val y = py(p.count)
                if (i == 0) line.moveTo(x, y) else {
                    val px0 = px(i - 1); val py0 = py(points[i - 1].count)
                    val cx = (px0 + x) / 2
                    line.cubicTo(cx, py0, cx, y, x, y)
                }
            }
            val area = Path().apply {
                addPath(line); lineTo(px(n - 1), bottom); lineTo(px(0), bottom); close()
            }
            drawPath(area, Brush.verticalGradient(listOf(accent.copy(alpha = 0.38f), accent.copy(alpha = 0.0f)), startY = top, endY = bottom))
            drawPath(line, accent, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))

            // x labels: start, middle, end
            listOf(0, n / 2, n - 1).distinct().forEach { i ->
                val t = measurer.measure(shortLabel(points[i].startUts, bucket), labelStyle)
                val x = (px(i) - t.size.width / 2f).coerceIn(left, size.width - t.size.width)
                drawText(t, topLeft = Offset(x, bottom + 4.dp.toPx()))
            }
            selected?.let { i ->
                val x = px(i); val y = py(points[i].count)
                drawLine(Amoled.TextSecondary.copy(alpha = 0.6f), Offset(x, top), Offset(x, bottom), 1.dp.toPx())
                drawCircle(Amoled.Card, 6.dp.toPx(), Offset(x, y))
                drawCircle(accent, 4.dp.toPx(), Offset(x, y))
            }
        }
    }
}

// ==================================================================== donut

data class Slice(val label: String, val value: Long, val color: Color)

fun buildSlices(items: List<RankedItem>, total: Long, otherLabel: String, maxSlices: Int = 8): List<Slice> {
    val top = items.filter { it.plays > 0 }.take(maxSlices)
    val slices = top.mapIndexed { i, it -> Slice(it.name, it.plays, Amoled.Series[i % Amoled.Series.size]) }
    val rest = (total.coerceAtLeast(items.sumOf { it.plays }) - top.sumOf { it.plays })
    return if (rest > 0) slices + Slice(otherLabel, rest, Amoled.Other) else slices
}

@Composable
fun DonutChart(slices: List<Slice>, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    var selected by remember(slices) { mutableStateOf<Int?>(null) }
    val sweep = remember(slices) { Animatable(0f) }
    LaunchedEffect(slices) { sweep.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val total = slices.sumOf { it.value }.coerceAtLeast(1)

    Column(modifier) {
        if (slices.isEmpty()) { EmptyHint(stringResource(R.string.empty_data)); return@Column }
        val scrobblesLabel = stringResource(R.string.kpi_scrobbles)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(
                Modifier.size(220.dp).semantics { hideFromAccessibility() }.pointerInput(slices) {
                    detectTapGestures { p ->
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val d = hypot(p.x - c.x, p.y - c.y)
                        val outer = size.width / 2f
                        if (d < outer * 0.55f || d > outer) { selected = null; return@detectTapGestures }
                        var ang = (atan2(p.y - c.y, p.x - c.x) * 180 / PI).toFloat() + 90f
                        if (ang < 0) ang += 360f
                        var acc = 0f
                        val idx = slices.indexOfFirst { s -> acc += s.value * 360f / total; ang <= acc }
                        selected = if (idx == selected) null else idx
                    }
                }
            ) {
                val stroke = 28.dp.toPx()
                val r = size.minDimension / 2 - stroke / 2 - 4.dp.toPx()
                val gapDeg = if (slices.size > 1) (2.dp.toPx() / r * 180f / PI.toFloat()) else 0f
                var start = -90f
                slices.forEachIndexed { i, s ->
                    val full = s.value * 360f / total
                    val sw = (full * sweep.value - gapDeg).coerceAtLeast(0.1f)
                    val isSel = selected == i
                    val dim = selected != null && !isSel
                    drawArc(
                        color = if (dim) s.color.copy(alpha = 0.35f) else s.color,
                        startAngle = start * sweep.value + (-90f) * (1 - sweep.value) + gapDeg / 2,
                        sweepAngle = sw, useCenter = false,
                        topLeft = Offset(size.width / 2 - r, size.height / 2 - r),
                        size = Size(r * 2, r * 2),
                        style = Stroke(width = if (isSel) stroke + 8.dp.toPx() else stroke),
                    )
                    start += full
                }
                val s = selected?.let { slices[it] }
                val big = measurer.measure(
                    if (s != null) (s.value.toDouble() / total).pct() else total.fmt(),
                    TextStyle(color = Amoled.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold),
                )
                val small = measurer.measure(
                    s?.label ?: scrobblesLabel,
                    TextStyle(color = Amoled.TextSecondary, fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    constraints = androidx.compose.ui.unit.Constraints(maxWidth = (r * 1.3f).toInt()),
                )
                val th = big.size.height + small.size.height
                drawText(big, topLeft = Offset(size.width / 2 - big.size.width / 2, size.height / 2 - th / 2))
                drawText(small, topLeft = Offset(size.width / 2 - small.size.width / 2, size.height / 2 - th / 2 + big.size.height))
            }
        }
        Spacer(Modifier.height(14.dp))
        // legend – identity never relies on colour alone: name + value + share
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            slices.forEachIndexed { i, s ->
                val legendDescription = "${s.label}: ${s.value.fmt()}, ${(s.value.toDouble() / total).pct()}"
                Row(
                    Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = legendDescription }.clip(RoundedCornerShape(10.dp))
                        .background(if (selected == i) Amoled.CardRaised else Color.Transparent)
                        .clickable { selected = if (selected == i) null else i }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(s.color))
                    Spacer(Modifier.width(10.dp))
                    Text(s.label, Modifier.weight(1f), color = Amoled.TextPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(s.value.fmt(), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.width(10.dp))
                    Text((s.value.toDouble() / total).pct(), color = Amoled.TextPrimary, style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.width(52.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                }
            }
        }
    }
}

// ==================================================================== bar chart

@Composable
fun RhythmBars(
    values: IntArray, labels: List<String>, tickEvery: Int, detailLabel: (Int) -> String, modifier: Modifier = Modifier,
    /** How a count reads (default "N scrobbles"). */
    countText: (@Composable (Int) -> String)? = null,
) {
    val accent = LocalAccent.current
    val measurer = rememberTextMeasurer()
    var selected by remember(values.toList()) { mutableStateOf<Int?>(null) }
    val grow = remember(values.toList()) { Animatable(0f) }
    LaunchedEffect(values.toList()) { grow.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
    val max = values.maxOrNull() ?: 0
    val peak = values.indices.maxByOrNull { values[it] } ?: 0
    val total = values.sum().coerceAtLeast(1)

    Column(modifier) {
        if (max == 0) { EmptyHint(stringResource(R.string.empty_local)); return@Column }
        val shown = selected ?: peak
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(if (selected == null) stringResource(R.string.peak, detailLabel(peak)) else detailLabel(shown), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
                Text(
                    (countText?.invoke(values[shown]) ?: pluralStringResource(R.plurals.scrobbles_count, values[shown], values[shown].fmt())) + " · " + (values[shown].toDouble() / total).pct(),
                    color = Amoled.TextPrimary, fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        val top3 = values.indices.sortedByDescending { values[it] }.take(3).filter { values[it] > 0 }
        val description = stringResource(R.string.a11y_bars, top3.joinToString(", ") { "${detailLabel(it)} ${values[it].fmt()}" })
        Canvas(
            Modifier.fillMaxWidth().height(150.dp).semantics { contentDescription = description }.pointerInput(values.toList()) {
                fun idx(x: Float) = (x / size.width * values.size).toInt().coerceIn(0, values.size - 1)
                detectTapGestures { selected = idx(it.x).takeIf { i -> i != selected } }
            }.pointerInput(values.toList()) {
                fun idx(x: Float) = (x / size.width * values.size).toInt().coerceIn(0, values.size - 1)
                detectDragGestures(onDragStart = { selected = idx(it.x) }) { c, _ -> selected = idx(c.position.x) }
            }
        ) {
            val bottom = size.height - 18.dp.toPx()
            val slot = size.width / values.size
            val gap = 2.dp.toPx().coerceAtLeast(slot * 0.18f)
            val bw = slot - gap
            val rad = 4.dp.toPx().coerceAtMost(bw / 2)
            drawLine(Amoled.Outline, Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())
            values.forEachIndexed { i, v ->
                val bh = (bottom - 4.dp.toPx()) * v / max.toFloat() * grow.value
                val x = i * slot + gap / 2
                val color = when {
                    selected == i -> accent
                    selected == null && i == peak -> accent
                    else -> accent.copy(alpha = 0.42f)
                }
                if (bh > 0.5f) {
                    // rounded data end, square at the baseline
                    val path = Path().apply {
                        addRoundRect(RoundRect(x, bottom - bh, x + bw, bottom,
                            topLeftCornerRadius = CornerRadius(rad), topRightCornerRadius = CornerRadius(rad),
                            bottomLeftCornerRadius = CornerRadius.Zero, bottomRightCornerRadius = CornerRadius.Zero))
                    }
                    drawPath(path, color)
                }
                if (i % tickEvery == 0 || values.size <= 7) {
                    val t = measurer.measure(labels[i], TextStyle(color = if (i == shown) Amoled.TextPrimary else Amoled.TextMuted, fontSize = 10.sp))
                    drawText(t, topLeft = Offset(x + bw / 2 - t.size.width / 2, bottom + 4.dp.toPx()))
                }
            }
        }
    }
}
