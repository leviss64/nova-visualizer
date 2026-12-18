package com.novamonitor.model

/** Os quatro sensores mostrados no app. */
enum class Sensor { CPU, GPU, MEMORY, CASE }

/** Temperaturas em °C dos quatro sensores. */
data class SensorValues(
    val cpu: Double,
    val gpu: Double,
    val memory: Double,
    val case: Double,
) {
    operator fun get(sensor: Sensor): Double = when (sensor) {
        Sensor.CPU -> cpu
        Sensor.GPU -> gpu
        Sensor.MEMORY -> memory
        Sensor.CASE -> case
    }
}

/** Memória RAM do console, em bytes (como o NOVA devolve). */
data class MemoryInfo(val used: Long, val free: Long, val total: Long)

data class MinMax(val min: Double, val max: Double)

/** Um jogo no ranking dos que mais esquentam. */
data class GameStat(
    val name: String,
    val minutes: Double,
    val avgCpu: Double,
    val avgGpu: Double,
    val peak: Double,
)

/**
 * O que pode dar errado ao falar com o console. A UI traduz cada caso com
 * string resources, então trocar o idioma não deixa mensagem antiga na tela.
 */
sealed interface MonitorError {
    data object Searching : MonitorError
    data object ConsoleNotFound : MonitorError
    data object NoConnection : MonitorError
    data object NoResponse : MonitorError
    data object InvalidToken : MonitorError
    data object BadCredentials : MonitorError
    data class Http(val code: Int) : MonitorError
    data class Generic(val text: String? = null) : MonitorError
}

/** De onde vêm os dados de monitoramento. */
enum class MonitorSource { NOVA, DASHLAUNCH }

/**
 * Estado publicado pelo [com.novamonitor.service.MonitorService] e lido
 * pela UI via StateFlow. Substitui o JSON que a WebView consumia.
 */
data class MonitorState(
    val online: Boolean = false,
    val starting: Boolean = true,
    val error: MonitorError? = null,
    val updatedSec: Long = 0L,
    val game: String = "",
    val temps: SensorValues? = null,
    val max: SensorValues? = null,
    val memory: MemoryInfo? = null,
    val stats: Map<Sensor, MinMax> = emptyMap(),
    val games: List<GameStat> = emptyList(),
    val source: MonitorSource = MonitorSource.NOVA,
)
