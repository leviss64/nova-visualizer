package com.novamonitor.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.novamonitor.R
import com.novamonitor.data.Point
import com.novamonitor.model.Sensor
import com.novamonitor.util.toDisplay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Gráfico de temperaturas desenhado em Canvas puro (sem biblioteca):
 * grade com escala em °C/°F, uma linha por sensor, quebra de segmento em
 * intervalos sem dados, toque/arrasto com crosshair e leitura do ponto.
 */
@Composable
fun HistoryChart(
    points: List<Point>,
    windowSec: Long,
    unit: String,
    live: Boolean,
    modifier: Modifier = Modifier,
    chartHeight: Dp = 220.dp,
) {
    var hover by remember { mutableStateOf<Int?>(null) }
    val currentPoints by androidx.compose.runtime.rememberUpdatedState(points)
    val textMeasurer = rememberTextMeasurer()
    val sensorColors = Sensor.entries.associateWith { it.chartColor() }
    val names = HashMap<Sensor, String>()
    for (sensor in Sensor.entries) names[sensor] = stringResource(sensor.shortLabelRes())
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val crosshair = MaterialTheme.colorScheme.onSurface
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp)
    val timeFormat = remember(windowSec) {
        SimpleDateFormat(if (windowSec >= 86400) "dd/MM HH:mm" else "HH:mm", Locale.getDefault())
    }
    val collecting = stringResource(R.string.collecting)
    val nowLabel = stringResource(R.string.now_label)

    Column(modifier) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(chartHeight)
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        hover = nearestIndex(currentPoints, pos.x, size.width.toFloat(), 44.dp.toPx(), 8.dp.toPx())
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { pos ->
                            hover = nearestIndex(currentPoints, pos.x, size.width.toFloat(), 44.dp.toPx(), 8.dp.toPx())
                        },
                        onHorizontalDrag = { change, _ ->
                            hover = nearestIndex(currentPoints, change.position.x, size.width.toFloat(), 44.dp.toPx(), 8.dp.toPx())
                        },
                    )
                }
        ) {
            val left = 44.dp.toPx()
            val right = 8.dp.toPx()
            val top = 8.dp.toPx()
            val bottom = 22.dp.toPx()

            if (points.size < 2) {
                val measured = textMeasurer.measure(collecting, labelStyle.copy(color = labelColor))
                drawText(
                    measured,
                    topLeft = Offset(
                        (size.width - measured.size.width) / 2f,
                        (size.height - measured.size.height) / 2f,
                    ),
                )
                return@Canvas
            }

            val t0 = points.first().t
            val span = max(1L, points.last().t - t0)

            fun disp(v: Double) = if (unit == "f") v * 1.8 + 32.0 else v

            val values = points.flatMap { p ->
                Sensor.entries.map { disp(p.value(it)) }.filter { it.isFinite() }
            }
            if (values.isEmpty()) return@Canvas
            val lo = floor(values.min() / 5.0) * 5.0 - 5.0
            var hi = ceil(values.max() / 5.0) * 5.0 + 5.0
            if (hi - lo < 1.0) hi = lo + 1.0

            val plotW = size.width - left - right
            val plotH = size.height - top - bottom

            fun xOf(t: Long) = left + plotW * (t - t0).toFloat() / span.toFloat()
            fun yDisp(v: Double) = top + plotH * (1f - ((v - lo) / (hi - lo)).toFloat())
            fun yOf(celsius: Double) = yDisp(disp(celsius))

            // Grade horizontal + escala.
            for (i in 0..3) {
                val v = lo + (hi - lo) * i / 3.0
                val y = yDisp(v)
                drawLine(
                    color = gridColor,
                    start = Offset(left, y),
                    end = Offset(size.width - right, y),
                    strokeWidth = 1.dp.toPx(),
                )
                drawChartLabel(
                    textMeasurer, "${v.roundToInt()}°", left - 8.dp.toPx(), y,
                    labelStyle.copy(color = labelColor), TextAlign.Right,
                )
            }

            // Linhas dos sensores, quebradas quando falta dado.
            val threshold = max(90.0, 4.0 * span.toDouble() / (points.size - 1))
            for (sensor in Sensor.entries) {
                val color = sensorColors.getValue(sensor)
                val path = Path()
                var started = false
                var prevT = 0L
                for (p in points) {
                    val v = p.value(sensor)
                    if (!v.isFinite()) continue
                    val x = xOf(p.t)
                    val y = yOf(v)
                    if (!started || (p.t - prevT).toDouble() > threshold) {
                        path.moveTo(x, y)
                        started = true
                    } else {
                        path.lineTo(x, y)
                    }
                    prevT = p.t
                }
                drawPath(
                    path = path,
                    color = color,
                    style = Stroke(
                        width = 2.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }

            // Rótulos de tempo.
            for (i in 0..3) {
                val tt = t0 + span * i / 3
                val x = left + plotW * i / 3f
                val text = if (i == 3 && live) nowLabel else timeFormat.format(Date(tt * 1000))
                drawChartLabel(
                    textMeasurer, text, x, size.height - bottom / 2f,
                    labelStyle.copy(color = labelColor),
                    when (i) {
                        0 -> TextAlign.Left
                        3 -> TextAlign.Right
                        else -> TextAlign.Center
                    },
                )
            }

            // Crosshair do ponto tocado.
            hover?.let { idx ->
                val p = points.getOrNull(idx) ?: return@let
                val x = xOf(p.t)
                drawLine(
                    color = crosshair.copy(alpha = .35f),
                    start = Offset(x, top),
                    end = Offset(x, size.height - bottom),
                    strokeWidth = 1.dp.toPx(),
                )
            }
        }

        val hovered = hover?.let { points.getOrNull(it) }
        Text(
            text = hovered?.let { p ->
                buildString {
                    append(timeFormat.format(Date(p.t * 1000)))
                    append("  •  ")
                    Sensor.entries.forEachIndexed { i, sensor ->
                        if (i > 0) append("   ")
                        append(names.getValue(sensor))
                        append(' ')
                        append(p.value(sensor).toDisplay(unit))
                        append('°')
                    }
                    if (p.game.isNotEmpty()) append("  (").append(p.game).append(')')
                }
            } ?: " ",
            style = MaterialTheme.typography.labelMedium,
            color = labelColor,
            maxLines = 1,
            modifier = Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp),
        )
    }
}

/** Índice do ponto mais próximo de uma coordenada X do gráfico. */
private fun nearestIndex(
    points: List<Point>,
    x: Float,
    width: Float,
    left: Float,
    right: Float,
): Int? {
    if (points.size < 2 || width <= left + right) return null
    val t0 = points.first().t
    val span = max(1L, points.last().t - t0)
    val time = t0 + ((x - left) / (width - left - right)).coerceIn(0f, 1f) * span
    var best = 0
    var bestDist = Double.MAX_VALUE
    points.forEachIndexed { i, p ->
        val d = abs(p.t - time).toDouble()
        if (d < bestDist) {
            bestDist = d
            best = i
        }
    }
    return best
}

private fun DrawScope.drawChartLabel(
    textMeasurer: TextMeasurer,
    text: String,
    x: Float,
    y: Float,
    style: TextStyle,
    align: TextAlign = TextAlign.Left,
) {
    val measured = textMeasurer.measure(text, style)
    val dx = when (align) {
        TextAlign.Center -> x - measured.size.width / 2f
        TextAlign.Right -> x - measured.size.width
        else -> x
    }
    drawText(measured, topLeft = Offset(dx, y - measured.size.height / 2f))
}
