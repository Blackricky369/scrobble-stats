package com.scrobblestats.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.scrobblestats.app.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scrobblestats.app.domain.RankedItem
import com.scrobblestats.app.ui.theme.Amoled
import com.scrobblestats.app.ui.theme.LocalAccent
import kotlin.math.hypot
import kotlin.math.sqrt

internal data class Circle(val x: Float, val y: Float, val r: Float)

/**
 * Greedy front-placement circle packing: each new circle (largest first) is placed tangent
 * to two already placed circles at the free position closest to the centre.
 */
internal fun pack(radii: List<Float>, aspect: Float): List<Circle> {
    val placed = ArrayList<Circle>(radii.size)
    val pad = 0.012f
    fun fits(x: Float, y: Float, r: Float) = placed.all { hypot(x - it.x, y - it.y) >= it.r + r + pad - 1e-4f }
    fun score(x: Float, y: Float) = (x / aspect) * (x / aspect) + y * y

    radii.forEachIndexed { i, r ->
        when (i) {
            0 -> placed += Circle(0f, 0f, r)
            1 -> placed += Circle(placed[0].r + r + pad, 0f, r)
            else -> {
                var best: Circle? = null
                var bestScore = Float.MAX_VALUE
                for (a in placed.indices) for (b in a + 1 until placed.size) {
                    val ca = placed[a]; val cb = placed[b]
                    val ra = ca.r + r + pad; val rb = cb.r + r + pad
                    val dx = cb.x - ca.x; val dy = cb.y - ca.y
                    val d = hypot(dx, dy)
                    if (d > ra + rb || d < kotlin.math.abs(ra - rb) || d == 0f) continue
                    val l = (ra * ra - rb * rb + d * d) / (2 * d)
                    val h = sqrt((ra * ra - l * l).coerceAtLeast(0f))
                    val mx = ca.x + l * dx / d; val my = ca.y + l * dy / d
                    for (s in listOf(1f, -1f)) {
                        val x = mx + s * h * (-dy) / d
                        val y = my + s * h * dx / d
                        val sc = score(x, y)
                        if (sc < bestScore && fits(x, y, r)) { bestScore = sc; best = Circle(x, y, r) }
                    }
                }
                placed += best ?: run {
                    // Fallback: ring around the current cluster
                    val maxExtent = placed.maxOf { hypot(it.x, it.y) + it.r }
                    Circle(maxExtent + r, 0f, r)
                }
            }
        }
    }
    return placed
}

@Composable
fun BubbleChart(items: List<RankedItem>, modifier: Modifier = Modifier, maxBubbles: Int = 30, onOpen: ((RankedItem) -> Unit)? = null) {
    val accent = LocalAccent.current
    val data = remember(items) { items.filter { it.plays > 0 }.take(maxBubbles) }
    val total = remember(items) { items.sumOf { it.plays }.coerceAtLeast(1) }
    var selected by remember(data) { mutableStateOf<Int?>(null) }
    val appear = remember(data) { Animatable(0f) }
    LaunchedEffect(data) { appear.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val measurer = rememberTextMeasurer()
    // dark halo keeps the white labels readable on light accents (gold, cyan, emerald)
    val labelShadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.75f), Offset(0f, 1f), blurRadius = 6f)
    val aspect = 1.15f
    val circles = remember(data) {
        if (data.isEmpty()) emptyList()
        else {
            val max = data.first().plays.toFloat()
            pack(data.map { sqrt(it.plays / max) * 0.5f + 0.0001f }, aspect)
        }
    }

    Column(modifier) {
        if (data.isEmpty()) { EmptyHint(stringResource(R.string.empty_artists)); return@Column }
        var layout by remember { mutableStateOf<List<Circle>>(emptyList()) }
        val description = stringResource(
            R.string.a11y_bubble_chart,
            data.take(5).joinToString(", ") { "${it.name} ${it.plays.fmt()}" },
        )
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(aspect).semantics { contentDescription = description }
                .pointerInput(data) {
                    detectTapGestures { p ->
                        val hit = layout.indexOfFirst { hypot(p.x - it.x, p.y - it.y) <= it.r }
                        selected = if (hit < 0 || hit == selected) null else hit
                    }
                }
        ) {
            // fit packing into canvas
            val minX = circles.minOf { it.x - it.r }; val maxX = circles.maxOf { it.x + it.r }
            val minY = circles.minOf { it.y - it.r }; val maxY = circles.maxOf { it.y + it.r }
            val scale = minOf(size.width / (maxX - minX), size.height / (maxY - minY)) * 0.98f
            val ox = size.width / 2 - (minX + maxX) / 2 * scale
            val oy = size.height / 2 - (minY + maxY) / 2 * scale
            val screen = circles.map { Circle(ox + it.x * scale, oy + it.y * scale, it.r * scale) }
            layout = screen

            screen.forEachIndexed { i, c ->
                val delay = i.toFloat() / screen.size * 0.5f
                val prog = ((appear.value - delay) / 0.5f).coerceIn(0f, 1f)
                val r = c.r * prog
                if (r <= 0.5f) return@forEachIndexed
                val alpha = 0.95f - 0.6f * (i.toFloat() / screen.size.coerceAtLeast(1))
                val isSel = selected == i
                val center = Offset(c.x, c.y)
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(accent.copy(alpha = alpha), accent.copy(alpha = alpha * 0.55f)),
                        center = Offset(c.x - r * 0.35f, c.y - r * 0.35f), radius = r * 1.6f,
                    ),
                    radius = r, center = center,
                )
                if (isSel) drawCircle(Color.White, r, center, style = Stroke(width = 2.dp.toPx()))
                else if (selected != null) drawCircle(Color.Black.copy(alpha = 0.45f), r, center)

                // labels
                val item = data[i]
                if (r > 18.dp.toPx() && prog > 0.9f) {
                    val fs = (r / 4.2f).coerceIn(9.sp.toPx(), 15.sp.toPx())
                    val w = (r * 1.6f).toInt().coerceAtLeast(1)
                    val name = measurer.measure(
                        item.name,
                        TextStyle(color = Color.White, fontSize = (fs / density / fontScale).sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, shadow = labelShadow),
                        maxLines = if (r > 40.dp.toPx()) 2 else 1, overflow = TextOverflow.Ellipsis,
                        constraints = Constraints(maxWidth = w),
                    )
                    val plays = measurer.measure(
                        item.plays.fmt(),
                        TextStyle(color = Color.White.copy(alpha = 0.9f), fontSize = (fs * 0.8f / density / fontScale).sp, textAlign = TextAlign.Center, shadow = labelShadow),
                        constraints = Constraints(maxWidth = w),
                    )
                    val totalH = name.size.height + plays.size.height
                    drawText(name, topLeft = Offset(c.x - name.size.width / 2f, c.y - totalH / 2f))
                    drawText(plays, topLeft = Offset(c.x - plays.size.width / 2f, c.y - totalH / 2f + name.size.height))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        val sel = selected?.let { data.getOrNull(it) }
        Surface(shape = RoundedCornerShape(14.dp), color = Amoled.CardRaised, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (sel == null) {
                    Text(stringResource(R.string.bubble_hint), color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("#${selected!! + 1}", color = accent, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(sel.name, color = Amoled.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(R.string.plays_and_share, sel.plays.fmt(), (sel.plays.toDouble() / total).pct()),
                            color = Amoled.TextSecondary, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (onOpen != null) TextButton(onClick = { onOpen(sel) }) { Text(stringResource(R.string.details), color = accent) }
                }
            }
        }
    }
}
