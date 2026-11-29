package com.scrobblestats.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scrobblestats.app.ui.theme.Amoled
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/** Pure – unit tested. Tapping the selected axis again clears the selection. */
fun nextSelection(selected: Int?, tapped: Int): Int? = if (tapped == selected) null else tapped

/**
 * Radar ("spider") chart with one axis per label. [primary] is drawn filled in [primaryColor],
 * [secondary] (e.g. the average) as a grey outline underneath. Values are shares (0..1).
 */
@Composable
fun RadarChart(
    labels: List<String>,
    primary: List<Double>,
    secondary: List<Double>?,
    primaryColor: Color,
    description: String,
    selected: Int?,
    onSelect: (Int?) -> Unit,
    modifier: Modifier = Modifier,
    secondaryColor: Color = Amoled.TextSecondary,
) {
    val measurer = rememberTextMeasurer()
    val grow = remember(primary, secondary) { Animatable(0f) }
    LaunchedEffect(primary, secondary) { grow.animateTo(1f, tween(800, easing = FastOutSlowInEasing)) }
    val n = labels.size
    // The tap handler lives as long as the chart; read the *current* selection, otherwise a second
    // tap on the same axis compared against the stale value and could never deselect it.
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)
    // scale to the next 10 % above the largest value so both shapes stay readable
    val maxValue = (ceil((listOf(primary, secondary.orEmpty()).flatten().maxOrNull() ?: 0.1) * 10) / 10).coerceIn(0.1, 1.0)

    Canvas(
        modifier.fillMaxWidth().aspectRatio(1.05f)
            .semantics { contentDescription = description }
            .pointerInput(n) {
                detectTapGestures { p ->
                    val c = Offset(size.width / 2f, size.height / 2f)
                    var a = atan2(p.y - c.y, p.x - c.x) + PI / 2
                    if (a < 0) a += 2 * PI
                    val idx = ((a / (2 * PI) * n) + 0.5).toInt() % n
                    currentOnSelect(nextSelection(currentSelected, idx))
                }
            }
    ) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension / 2f - 56.dp.toPx()
        fun point(i: Int, value: Double): Offset {
            val ang = -PI / 2 + 2 * PI * i / n
            // square-root scale: small shares stay visible next to a dominant genre
            val r = radius * kotlin.math.sqrt((value / maxValue).coerceIn(0.0, 1.0)).toFloat()
            return Offset(center.x + r * cos(ang).toFloat(), center.y + r * sin(ang).toFloat())
        }
        // grid: 4 rings + spokes
        for (ring in 1..4) {
            val v = maxValue * (ring / 4.0) * (ring / 4.0) // rings at the real values of the sqrt scale
            val path = Path()
            for (i in 0 until n) { val pt = point(i, v); if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y) }
            path.close()
            drawPath(path, Amoled.Outline, style = Stroke(1.dp.toPx(), pathEffect = if (ring < 4) PathEffect.dashPathEffect(floatArrayOf(6f, 8f)) else null))
            val t = measurer.measure((v).pct(), TextStyle(color = Amoled.TextMuted, fontSize = 9.sp))
            val ringTop = point(0, v)
            drawText(t, topLeft = Offset(center.x + 6.dp.toPx(), ringTop.y - t.size.height / 2f))
        }
        for (i in 0 until n) {
            drawLine(if (i == selected) primaryColor.copy(alpha = 0.7f) else Amoled.Outline, center, point(i, maxValue), (if (i == selected) 2 else 1).dp.toPx())
        }
        fun shape(values: List<Double>): Path = Path().apply {
            values.forEachIndexed { i, v -> val pt = point(i, v * grow.value); if (i == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y) }
            close()
        }
        secondary?.let {
            val p = shape(it)
            drawPath(p, secondaryColor.copy(alpha = 0.14f))
            drawPath(p, secondaryColor.copy(alpha = 0.8f), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
        }
        val p = shape(primary)
        drawPath(p, primaryColor.copy(alpha = 0.28f))
        drawPath(p, primaryColor, style = Stroke(2.dp.toPx()))
        primary.forEachIndexed { i, v -> drawCircle(primaryColor, (if (i == selected) 5f else 3.5f).dp.toPx(), point(i, v * grow.value)) }

        // axis labels outside the outer ring
        labels.forEachIndexed { i, label ->
            val ang = -PI / 2 + 2 * PI * i / n
            val t = measurer.measure(
                label,
                TextStyle(
                    color = if (i == selected) primaryColor else Amoled.TextSecondary, fontSize = 11.sp,
                    fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Medium,
                ),
            )
            val lx = center.x + (radius + 10.dp.toPx()) * cos(ang).toFloat()
            val ly = center.y + (radius + 10.dp.toPx()) * sin(ang).toFloat()
            val x = when {
                cos(ang) > 0.3 -> lx
                cos(ang) < -0.3 -> lx - t.size.width
                else -> lx - t.size.width / 2f
            }
            val y = when {
                sin(ang) > 0.3 -> ly
                sin(ang) < -0.3 -> ly - t.size.height
                else -> ly - t.size.height / 2f
            }
            drawText(t, topLeft = Offset(x.coerceIn(0f, size.width - t.size.width), y.coerceIn(0f, size.height - t.size.height)))
        }
    }
}
