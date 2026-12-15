package com.novamonitor.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.novamonitor.R
import com.novamonitor.model.MemoryInfo
import com.novamonitor.model.MinMax
import com.novamonitor.model.Sensor
import com.novamonitor.ui.theme.tonal
import com.novamonitor.util.toDisplay
import com.novamonitor.util.toDisplayText
import com.novamonitor.util.unitSymbol

@Composable
private fun warnColor(): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFFF2B85C) else Color(0xFF9A6A00)

/**
 * Card de um sensor: valor grande, barra com marcas de alvo/máx e faixa de
 * 24 h. As cores vêm do acento do sensor, garantindo contraste nos dois temas.
 */
@Composable
fun SensorCard(
    sensor: Sensor,
    value: Double?,
    max: Double?,
    range: MinMax?,
    unit: String,
    index: Int,
    modifier: Modifier = Modifier,
    userTarget: Double? = null,
    onTargetChange: (Double?) -> Unit = {},
) {
    val accent = sensor.accent()
    val (container, content) = tonal(accent)
    val cs = MaterialTheme.colorScheme

    val valueV = value?.takeIf { it.isFinite() }
    // Só o alvo definido pelo usuário vira marcador: "Remover" deixa apenas
    // o máximo oficial do componente na barra. O sensor do case não tem
    // máximo oficial, então nele o alvo ideal nem se aplica.
    val targetV = if (sensor == Sensor.CASE) null else userTarget?.takeIf { it.isFinite() }
    // A placa-mãe nem sempre tem máximo no SMC; nesse caso usa o pico
    // observado nas últimas 2 h para o card ficar completo. O sensor do case
    // não tem máximo oficial, então nele nada de "Máx".
    val maxV = if (sensor == Sensor.CASE) {
        null
    } else {
        max?.takeIf { it.isFinite() } ?: range?.max?.takeIf { it.isFinite() }
    }
    var pencilVisible by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf(false) }

    // O lápis some sozinho alguns segundos depois de aparecer.
    LaunchedEffect(pencilVisible) {
        if (pencilVisible) {
            kotlinx.coroutines.delay(4000)
            pencilVisible = false
        }
    }

    val lo = if (maxV != null) 30.0 else 15.0
    val hi = maxV?.let { it + 6 } ?: sensor.reference().scaleMax
    fun frac(v: Double) = ((v - lo) / (hi - lo)).coerceIn(0.0, 1.0).toFloat()

    val reference = sensor.reference()
    val hot = valueV != null && (maxV?.let { valueV >= it - 5 } ?: (valueV >= reference.hot))
    val warn = !hot && valueV != null && (targetV?.let { valueV >= it } ?: (valueV >= reference.warm))
    val gaugeColor = when {
        hot -> cs.error
        warn -> warnColor()
        else -> accent
    }

    Surface(
        modifier = modifier
            .reveal(index)
            .pointerInput(sensor) {
                detectTapGestures(
                    onLongPress = { pencilVisible = !pencilVisible },
                    onTap = { pencilVisible = false },
                )
            },
        shape = RoundedCornerShape(28.dp),
        color = container,
        contentColor = content,
    ) {
        Box {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(accent))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(sensor.labelRes()),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(6.dp))
            val unitStyle = MaterialTheme.typography.titleMedium
            Text(
                buildAnnotatedString {
                    append(valueV?.toDisplay(unit)?.toString() ?: "–")
                    withStyle(SpanStyle(fontSize = unitStyle.fontSize)) {
                        append(unitSymbol(unit))
                    }
                },
                style = MaterialTheme.typography.displaySmallEmphasized,
            )
            Spacer(Modifier.height(10.dp))
            TempGauge(
                fraction = valueV?.let(::frac) ?: 0f,
                color = gaugeColor,
                targetFraction = targetV?.let(::frac),
                maxFraction = maxV?.let(::frac),
            )
            Spacer(Modifier.height(8.dp))
            // Duas linhas balanceadas: estado + máximo, faixa + alvo.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when {
                        hot -> stringResource(R.string.temp_near_limit)
                        warn -> stringResource(R.string.temp_fan_up)
                        valueV != null -> stringResource(R.string.temp_normal)
                        else -> ""
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        hot -> cs.error
                        warn -> warnColor()
                        else -> content.copy(alpha = .72f)
                    },
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                if (maxV != null) {
                    Text(
                        stringResource(R.string.temp_max, maxV.toDisplayText(unit)),
                        style = MaterialTheme.typography.labelSmall,
                        color = content.copy(alpha = .72f),
                        maxLines = 1,
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = range?.let {
                        stringResource(
                            R.string.range_24h,
                            it.min.toDisplayText(unit),
                            it.max.toDisplayText(unit),
                        )
                    } ?: "",
                    style = MaterialTheme.typography.labelSmall,
                    color = content.copy(alpha = .72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (targetV != null) {
                    Text(
                        stringResource(R.string.temp_target, targetV.toDisplayText(unit)),
                        style = MaterialTheme.typography.labelSmall,
                        color = content.copy(alpha = .72f),
                        maxLines = 1,
                    )
                }
            }
        }
            if (pencilVisible && sensor != Sensor.CASE) {
                FilledTonalIconButton(
                    onClick = {
                        pencilVisible = false
                        editTarget = true
                    },
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(38.dp),
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        NovaIcons.Edit,
                        contentDescription = stringResource(R.string.target_edit),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
    if (editTarget) {
        TargetDialog(
            sensor = sensor,
            current = targetV,
            unit = unit,
            onSave = { onTargetChange(it); editTarget = false },
            onReset = { onTargetChange(null); editTarget = false },
            onDismiss = { editTarget = false },
        )
    }
}

/** Diálogo central para definir o alvo ideal de um componente (só no app). */
@Composable
private fun TargetDialog(
    sensor: Sensor,
    current: Double?,
    unit: String,
    onSave: (Double) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    fun toDisplay(c: Double) = if (unit == "f") c * 1.8 + 32 else c
    fun toCelsius(d: Double) = if (unit == "f") (d - 32) / 1.8 else d
    var text by remember { mutableStateOf(current?.let { "%.0f".format(toDisplay(it)) } ?: "") }
    val parsed = text.replace(',', '.').toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(NovaIcons.Edit, contentDescription = null) },
        title = { Text(stringResource(R.string.target_edit_title, stringResource(sensor.labelRes()))) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.target_edit_hint)) },
                    suffix = { Text(unitSymbol(unit)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.target_edit_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { parsed?.let { onSave(toCelsius(it)) } },
                enabled = parsed != null,
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            Row {
                if (current != null) {
                    TextButton(onReset) { Text(stringResource(R.string.target_reset)) }
                }
                TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

/** Barra arredondada com preenchimento animado e marcas opcionais de alvo/máx. */
@Composable
fun TempGauge(
    fraction: Float,
    color: Color,
    targetFraction: Float?,
    maxFraction: Float?,
    modifier: Modifier = Modifier,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val track = if (dark) Color.White.copy(alpha = .16f) else Color.Black.copy(alpha = .1f)
    val tick = if (dark) Color.White.copy(alpha = .45f) else Color.Black.copy(alpha = .35f)
    val animated by animateFloatAsState(
        fraction.coerceIn(0f, 1f),
        MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "gauge",
    )
    Canvas(modifier.fillMaxWidth().height(10.dp)) {
        val h = size.height
        val radius = CornerRadius(h / 2f)
        drawRoundRect(color = track, cornerRadius = radius, size = size)
        if (animated > 0f) {
            drawRoundRect(
                color = color,
                cornerRadius = radius,
                size = Size(size.width * animated, h),
            )
        }
        listOfNotNull(targetFraction, maxFraction).forEach { f ->
            val x = size.width * f.coerceIn(0f, 1f)
            drawLine(
                color = tick,
                start = Offset(x, -2.dp.toPx()),
                end = Offset(x, h + 2.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
            )
        }
    }
}

/** Memória RAM do console, com a mesma barra dos sensores. */
@Composable
fun MemoryCard(memory: MemoryInfo?, index: Int, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.reveal(index),
        shape = RoundedCornerShape(28.dp),
        color = cs.secondaryContainer,
        contentColor = cs.onSecondaryContainer,
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Text(stringResource(R.string.memory_title), style = MaterialTheme.typography.titleMediumEmphasized)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    "${stringResource(R.string.memory_used)} ${mb(memory?.used ?: 0L)}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "${stringResource(R.string.memory_free)} ${mb(memory?.free ?: 0L)}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(10.dp))
            val fraction = if (memory != null && memory.total > 0) {
                memory.used.toFloat() / memory.total
            } else {
                0f
            }
            TempGauge(fraction = fraction, color = cs.primary, targetFraction = null, maxFraction = null)
        }
    }
}

private fun mb(bytes: Long): String = "${bytes / 1048576} MB"

/** Jogo em execução (ou o aviso de que nenhum está rodando). */
@Composable
fun GameCard(game: String, index: Int, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.reveal(index),
        shape = RoundedCornerShape(28.dp),
        color = cs.tertiaryContainer,
        contentColor = cs.onTertiaryContainer,
    ) {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(MaterialShapes.Cookie6Sided.toShape()).background(cs.tertiary),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.material3.Icon(
                    NovaIcons.SportsEsports,
                    contentDescription = null,
                    tint = cs.onTertiary,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                if (game.isEmpty()) stringResource(R.string.no_game) else stringResource(R.string.now_playing, game),
                style = MaterialTheme.typography.titleMediumEmphasized,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
