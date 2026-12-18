package com.novamonitor.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.text.style.TextOverflow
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
import kotlin.math.roundToInt

/**
 * Gráfico de temperaturas desenhado em Canvas puro (sem biblioteca):
 * grade com escala em °C/°F, uma linha por sensor, quebra de segmento em
 * intervalos sem dados, toque/arrasto com crosshair e leitura do ponto.
 *
 * O eixo X mostra sempre a janela [windowSec] terminando em [end] (0 = agora),
 * então trocar a janela (5 min, 15 min…) ou navegar no tempo muda de fato o
 * que aparece. Arrastar com dois dedos anda pela janela ([onPanSeconds]).
 */
@Composable
fun HistoryChart(
    points: List<Point>,
    windowSec: Long,
    unit: String,
    live: Boolean,
    modifier: Modifier = Modifier,
    chartHeight: Dp = 220.dp,
    end: Long = 0L,
    onPanSeconds: ((Long) -> Unit)? = null,
) {
    var hover by remember { mutableStateOf<Int?>(null) }
    val currentPoints by rememberUpdatedState(points)
    val currentPan by rememberUpdatedState(onPanSeconds)
    // Janela visível: termina em `end` (navegação no passado) ou agora (ao vivo).
    // `rememberUpdatedState` mantém esses valores frescos dentro do gesture,
    // que não reinicia a cada segundo.
    val nowSec = System.currentTimeMillis() / 1000L
    val viewEnd = if (end in 1L until nowSec) end else nowSec
    val viewStart = viewEnd - windowSec
    val currentStart by rememberUpdatedState(viewStart)
    val currentEnd by rememberUpdatedState(viewEnd)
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
                    val leftPx = 44.dp.toPx()
                    val rightPx = 8.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        hover = nearestIndex(
                            currentPoints, down.position.x, size.width.toFloat(),
                            leftPx, rightPx, currentStart, currentEnd,
                        )
                        var twoFingers = false
                        var accumSec = 0f
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size >= 2) {
                                // Dois dedos: desliza a janela no tempo em vez
                                // de mexer no crosshair.
                                twoFingers = true
                                var dx = 0f
                                pressed.forEach { c -> dx += c.position.x - c.previousPosition.x }
                                dx /= pressed.size
                                val plotW = (size.width - leftPx - rightPx).coerceAtLeast(1f)
                                accumSec += -dx / plotW * windowSec
                                val whole = accumSec.toLong()
                                if (whole != 0L) {
                                    currentPan?.invoke(whole)
                                    accumSec -= whole
                                }
                                event.changes.forEach { it.consume() }
                            } else if (pressed.size == 1 && !twoFingers) {
                                val c = pressed.first()
                                hover = nearestIndex(
                                    currentPoints, c.position.x, size.width.toFloat(),
                                    leftPx, rightPx, currentStart, currentEnd,
                                )
                                // Consome o arrasto horizontal (crosshair) para
                                // não virar swipe do pager de abas.
                                val dx = c.position.x - down.position.x
                                val dy = c.position.y - down.position.y
                                if (abs(dx) > abs(dy) && abs(dx) > viewConfiguration.touchSlop) {
                                    c.consume()
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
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

            fun disp(v: Double) = if (unit == "f") v * 1.8 + 32.0 else v

            val values = points.flatMap { p ->
                Sensor.entries.map { disp(p.value(it)) }.filter { it.isFinite() }
            }
            if (values.isEmpty()) return@Canvas
            // Escala robusta: ignora os 2% extremos, para um outlier não
            // achatar/esticar o gráfico inteiro.
            val sorted = values.sorted()
            val p02 = sorted[(sorted.size * 0.02).toInt().coerceIn(0, sorted.lastIndex)]
            val p98 = sorted[(sorted.size * 0.98).toInt().coerceIn(0, sorted.lastIndex)]
            val lo = floor(p02 / 5.0) * 5.0 - 5.0
            var hi = ceil(p98 / 5.0) * 5.0 + 5.0
            if (hi - lo < 1.0) hi = lo + 1.0

            val plotW = size.width - left - right
            val plotH = size.height - top - bottom

            fun xOf(t: Long) = left + plotW * (t - viewStart).toFloat() / (viewEnd - viewStart).toFloat()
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

            // Espaço típico entre pontos (quartil inferior dos intervalos:
            // um buraco grande não infla a referência). Um intervalo muito
            // maior que esse = console desligado / app fechado, então a linha
            // é quebrada em vez de ligar a temperatura antiga à nova.
            val gaps = ArrayList<Long>(points.size - 1)
            for (i in 1 until points.size) gaps.add(points[i].t - points[i - 1].t)
            gaps.sort()
            val nominal = (gaps.getOrNull(gaps.size / 4)?.toDouble() ?: 1.0).coerceIn(1.0, 60.0)
            val maxGap = (nominal * 3).coerceIn(10.0, 90.0)

            // Linhas dos sensores, quebradas quando falta dado.
            for (sensor in Sensor.entries) {
                val color = sensorColors.getValue(sensor)
                val path = Path()
                var started = false
                var prevT = 0L
                var prevV = Double.NaN
                for (p in points) {
                    val v = p.value(sensor)
                    if (!v.isFinite()) continue
                    val x = xOf(p.t)
                    val y = yOf(v)
                    // Salto impossível entre pontos = leitura corrompida: quebra a
                    // linha em vez de desenhar o rabisco vertical.
                    val jump = !prevV.isNaN() && abs(v - prevV) > 12.0
                    val gap = started && (p.t - prevT).toDouble() > maxGap
                    if (!started || jump || gap) {
                        path.moveTo(x, y)
                        started = true
                    } else {
                        path.lineTo(x, y)
                    }
                    prevT = p.t
                    prevV = v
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
                val tt = viewStart + (viewEnd - viewStart) * i / 3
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
            style = MaterialTheme.typography.labelMedium.tabular(),
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
    from: Long,
    to: Long,
): Int? {
    if (points.size < 2 || width <= left + right) return null
    // Conta em Double: epoch em Float perde precisão (~100 s) e escolhia
    // o ponto errado no toque do gráfico.
    val fraction = ((x - left) / (width - left - right)).coerceIn(0f, 1f).toDouble()
    val time = from + (fraction * (to - from)).toLong()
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
