package com.novamonitor.ui.components

import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import com.novamonitor.R
import com.novamonitor.model.Sensor
import com.novamonitor.ui.theme.LocalAppPalette

@StringRes
fun Sensor.labelRes(): Int = when (this) {
    Sensor.CPU -> R.string.sensor_cpu
    Sensor.GPU -> R.string.sensor_gpu
    Sensor.MEMORY -> R.string.sensor_memory
    Sensor.CASE -> R.string.sensor_case
}

@StringRes
fun Sensor.shortLabelRes(): Int = when (this) {
    Sensor.CPU -> R.string.sensor_cpu_short
    Sensor.GPU -> R.string.sensor_gpu_short
    Sensor.MEMORY -> R.string.sensor_memory_short
    Sensor.CASE -> R.string.sensor_case_short
}

@Composable
fun Sensor.label(): String = stringResource(labelRes())

/**
 * Cor de assinatura do sensor: o verde/azul/âmbar/roxo do app original,
 * clareado no tema escuro para manter o contraste.
 */
@Composable
fun Sensor.accent(): Color {
    // Com Material You, os acentos vêm das cores do papel de parede.
    if (LocalAppPalette.current == "dynamic") {
        val cs = MaterialTheme.colorScheme
        return when (this) {
            Sensor.CPU -> cs.primary
            Sensor.GPU -> cs.tertiary
            Sensor.MEMORY -> cs.secondary
            Sensor.CASE -> cs.primaryFixedDim
        }
    }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return when (this) {
        Sensor.CPU -> if (dark) Color(0xFF7FD3FF) else Color(0xFF1E6E96)
        Sensor.GPU -> if (dark) Color(0xFF8FB4F0) else Color(0xFF3B6FB6)
        Sensor.MEMORY -> if (dark) Color(0xFFC3A6FF) else Color(0xFF6A4BB8)
        Sensor.CASE -> if (dark) Color(0xFFF0A6D8) else Color(0xFFA03A7A)
    }
}

/**
 * Cor dos gráficos: quatro matizes bem distantes entre si (verde, azul, âmbar
 * e rosa), independentes da paleta do tema para as linhas nunca se
 * confundirem.
 */
@Composable
fun Sensor.chartColor(): Color {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return when (this) {
        Sensor.CPU -> if (dark) Color(0xFF4ADE80) else Color(0xFF15803D)
        Sensor.GPU -> if (dark) Color(0xFF60A5FA) else Color(0xFF1D4ED8)
        Sensor.MEMORY -> if (dark) Color(0xFFFBBF24) else Color(0xFFB45309)
        Sensor.CASE -> if (dark) Color(0xFFF472B6) else Color(0xFFBE185D)
    }
}

/**
 * Faixas de referência da arquitetura do Xbox 360 (CPU Xenon / GPU Xenos),
 * usadas quando o SMC não informa alvo/máximo e o usuário não definiu alvo.
 * São valores de referência da comunidade (operação normal ~50–70 °C e
 * limites térmicos na casa dos 80–90 °C), não uma leitura do console.
 */
data class SensorReference(val warm: Double, val hot: Double, val scaleMax: Double)

fun Sensor.reference(): SensorReference = when (this) {
    Sensor.CPU -> SensorReference(warm = 70.0, hot = 80.0, scaleMax = 90.0)
    Sensor.GPU -> SensorReference(warm = 75.0, hot = 85.0, scaleMax = 95.0)
    Sensor.MEMORY -> SensorReference(warm = 70.0, hot = 80.0, scaleMax = 90.0)
    Sensor.CASE -> SensorReference(warm = 55.0, hot = 65.0, scaleMax = 75.0)
}
