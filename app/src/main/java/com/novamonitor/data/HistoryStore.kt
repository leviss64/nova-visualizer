package com.novamonitor.data

import com.novamonitor.model.GameStat
import com.novamonitor.model.MinMax
import com.novamonitor.model.Sensor
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Um ponto de medição do console (temperaturas em °C + jogo em execução).
 *
 * [aggregated] é só um marcador em memória: true quando o ponto é a média de
 * um minuto inteiro (ver [HistoryStore]). Não é persistido no CSV.
 */
data class Point(
    val t: Long,
    val cpu: Double,
    val gpu: Double,
    val memory: Double,
    val caseTemp: Double,
    val game: String,
    val aggregated: Boolean = false,
    /**
     * Intervalo real de coleta que este ponto representa, em segundos.
     * Com o polling adaptativo (3 s jogando, 10 s parado), o peso de tempo
     * de um ponto cru varia — sem isso, as estatísticas de minutos por jogo
     * ficariam erradas. Pontos agregados valem 1 minuto (ver computeStats).
     * Não é persistido no CSV; ao carregar o arquivo antigo, vale 3 s.
     */
    val intervalSec: Double = 3.0
) {
    fun value(sensor: Sensor): Double = when (sensor) {
        Sensor.CPU -> cpu
        Sensor.GPU -> gpu
        Sensor.MEMORY -> memory
        Sensor.CASE -> caseTemp
    }
}

/** Fatia do histórico pronta para o gráfico. [first] é o ponto mais antigo que existe. */
data class HistorySnapshot(val points: List<Point>, val first: Long, val now: Long)

/** Estatísticas das últimas 24 h e o ranking de jogos dos últimos 7 dias. */
data class StatsSnapshot(val minMax: Map<Sensor, MinMax>, val games: List<GameStat>)

/**
 * Histórico de temperaturas com retenção em dois níveis.
 *
 *  - **recente** ([ArrayDeque] de pontos crus): só os últimos 10 minutos,
 *    que é o detalhe necessário para o gráfico "ao vivo";
 *  - **arquivo**: médias de 1 minuto, até 7 dias. Cada minuto completo é
 *    agregado na ingestão, então a memória fica em ~10 mil pontos;
 *  - poda em lote com `removeFirst()` (O(1)) e o CSV é reescrito podado
 *    periodicamente, então o arquivo não cresce para sempre.
 *
 * A costura entre os dois níveis é feita em [combinedPoints]: só entram
 * médias de minutos totalmente anteriores à janela recente, então nenhum
 * intervalo é contado duas vezes.
 *
 * Thread-safety: todos os acessos passam por [lock]; o MonitorService
 * escreve numa thread só e a UI lê via [queryHistory]/[computeStats].
 */
class HistoryStore(private val filesDir: File) {

    companion object {
        /** Detalhe cru mantido em memória (2 h). */
        const val RECENT_SECONDS = 7200L

        /** Retenção total do histórico (2 h). */
        const val RETENTION_SECONDS = 7200L

        /** A cada N appends, o CSV é reescrito podado. */
        private const val PRUNE_EVERY_APPENDS = 500

        private const val CSV_NAME = "historico.csv"
    }

    private val lock = Any()
    private val recent = ArrayDeque<Point>()
    private val archive = ArrayDeque<Point>()

    // Acumulador do minuto corrente (ainda não fechado).
    private var bucketMinute = -1L
    private var bucketCount = 0
    private var bucketCpu = 0.0
    private var bucketGpu = 0.0
    private var bucketMemory = 0.0
    private var bucketCase = 0.0
    private var bucketGame = ""

    private var appendsSincePrune = 0

    /** A partir deste instante, o ranking de jogos ignora pontos antigos. */
    @Volatile
    private var gamesCutoff = 0L

    /** Pontos em ordem cronológica, sem sobreposição entre arquivo e recente. */
    fun combinedPoints(): List<Point> {
        synchronized(lock) {
            val recentStart = recent.firstOrNull()?.t ?: Long.MAX_VALUE
            val out = ArrayList<Point>(archive.size + recent.size)
            for (p in archive) {
                if (p.t + 60 <= recentStart) out.add(p)
            }
            out.addAll(recent)
            return out
        }
    }

    /** Foto do histórico para as estatísticas (mesma lista de [combinedPoints]). */
    fun snapshot(): List<Point> = combinedPoints()

    /**
     * Ingere um ponto: alimenta o acumulador do minuto, guarda o ponto cru
     * no recente e poda o que saiu da retenção. Se [persist] for true, o
     * ponto também é anexado ao CSV.
     */
    fun add(point: Point, persist: Boolean = true) {
        synchronized(lock) {
            addInternal(point)
        }
        if (persist) appendCsv(point)
    }

    private fun addInternal(p: Point) {
        val minute = p.t / 60
        if (bucketMinute != minute) {
            flushBucket()
            bucketMinute = minute
        }
        bucketCount++
        bucketCpu += p.cpu
        bucketGpu += p.gpu
        bucketMemory += p.memory
        bucketCase += p.caseTemp
        bucketGame = p.game

        recent.addLast(p)
        val recentCut = p.t - RECENT_SECONDS
        while (recent.isNotEmpty() && recent.first().t < recentCut) {
            recent.removeFirst()
        }
        val archiveCut = p.t - RETENTION_SECONDS
        while (archive.isNotEmpty() && archive.first().t < archiveCut) {
            archive.removeFirst()
        }
    }

    /** Fecha o minuto acumulado e o guarda como média no arquivo. */
    private fun flushBucket() {
        if (bucketCount == 0 || bucketMinute < 0) return
        val n = bucketCount.toDouble()
        archive.addLast(
            Point(
                t = bucketMinute * 60,
                cpu = bucketCpu / n,
                gpu = bucketGpu / n,
                memory = bucketMemory / n,
                caseTemp = bucketCase / n,
                game = bucketGame,
                aggregated = true
            )
        )
        bucketCount = 0
        bucketCpu = 0.0
        bucketGpu = 0.0
        bucketMemory = 0.0
        bucketCase = 0.0
        bucketGame = ""
    }

    // ---- CSV (persistência em disco) ----

    /**
     * Nome do jogo com vírgula/aspas/quebra de linha não pode ser gravado
     * cru: o campo é escapado no formato CSV (aspas duplas, `"` interno
     * vira `""`).
     */
    internal fun csvEscape(value: String): String {
        return if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }
    }

    /** Parser CSV mínimo (um campo pode vir entre aspas, com `""` escapado). */
    internal fun parseCsvLine(line: String): List<String>? {
        val out = ArrayList<String>()
        var i = 0
        while (i < line.length) {
            if (line[i] == '"') {
                val sb = StringBuilder()
                i++
                while (i < line.length) {
                    if (line[i] == '"') {
                        if (i + 1 < line.length && line[i + 1] == '"') {
                            sb.append('"')
                            i += 2
                        } else {
                            i++
                            break
                        }
                    } else {
                        sb.append(line[i])
                        i++
                    }
                }
                out.add(sb.toString())
                if (i < line.length && line[i] == ',') i++
            } else {
                val next = line.indexOf(',', i)
                if (next == -1) {
                    out.add(line.substring(i))
                    i = line.length
                } else {
                    out.add(line.substring(i, next))
                    i = next + 1
                }
            }
        }
        return out.ifEmpty { null }
    }

    private fun appendCsv(p: Point) {
        try {
            val f = File(filesDir, CSV_NAME)
            val row = "${p.t},${"%.2f".format(p.cpu)},${"%.2f".format(p.gpu)}," +
                "${"%.2f".format(p.memory)},${"%.2f".format(p.caseTemp)},${csvEscape(p.game)}\n"
            f.appendText(row)
            appendsSincePrune++
            if (appendsSincePrune >= PRUNE_EVERY_APPENDS) {
                appendsSincePrune = 0
                pruneCsvFile()
            }
        } catch (_: Exception) {
        }
    }

    /** Reescreve o CSV mantendo só os últimos 7 dias. */
    fun pruneCsvFile() {
        try {
            val f = File(filesDir, CSV_NAME)
            if (!f.exists()) return
            val cut = (System.currentTimeMillis() / 1000L) - RETENTION_SECONDS
            val tmp = File(filesDir, "$CSV_NAME.tmp")
            tmp.bufferedWriter().use { w ->
                f.forEachLine { line ->
                    val t = line.substringBefore(',').toLongOrNull()
                    if (t != null && t >= cut) {
                        w.write(line)
                        w.newLine()
                    }
                }
            }
            tmp.renameTo(f)
        } catch (_: Exception) {
        }
    }

    /** Carrega o CSV (só últimos 7 dias) reconstruindo recente + arquivo. */
    fun loadCsv() {
        val f = File(filesDir, CSV_NAME)
        if (!f.exists()) return
        val cut = (System.currentTimeMillis() / 1000L) - RETENTION_SECONDS
        try {
            f.forEachLine { line ->
                val cols = parseCsvLine(line) ?: return@forEachLine
                if (cols.size >= 5) {
                    val t = cols[0].toLongOrNull() ?: return@forEachLine
                    if (t >= cut) {
                        val p = Point(
                            t = t,
                            cpu = cols[1].toDoubleOrNull() ?: 0.0,
                            gpu = cols[2].toDoubleOrNull() ?: 0.0,
                            memory = cols[3].toDoubleOrNull() ?: 0.0,
                            caseTemp = cols[4].toDoubleOrNull() ?: 0.0,
                            game = if (cols.size > 5) cols[5] else ""
                        )
                        synchronized(lock) { addInternal(p) }
                    }
                }
            }
            synchronized(lock) { flushBucket() }
        } catch (_: Exception) {
        }
        // O arquivo antigo pode ter meses de linhas: poda na primeira carga.
        pruneCsvFile()
    }

    // ---- Consultas ----

    /** Apaga todo o histórico em memória e o CSV do disco. */
    fun clearAll() {
        synchronized(lock) {
            recent.clear()
            archive.clear()
            bucketMinute = -1L
            bucketCount = 0
            bucketCpu = 0.0
            bucketGpu = 0.0
            bucketMemory = 0.0
            bucketCase = 0.0
            bucketGame = ""
        }
        appendsSincePrune = 0
        runCatching { File(filesDir, CSV_NAME).delete() }
    }

    /** Zera só o ranking de jogos; o histórico de temperaturas continua. */
    fun clearGames() {
        gamesCutoff = System.currentTimeMillis() / 1000L
    }

    /**
     * Fatia do histórico numa janela [winIn] terminando em [toIn] (0 = agora),
     * reduzida a no máximo [maxNIn] pontos por amostragem com média.
     */
    fun queryHistory(winIn: Long, toIn: Long, minT: Long, maxNIn: Int): HistorySnapshot {
        val now = System.currentTimeMillis() / 1000L
        val to = if (toIn <= 0 || toIn > now) now else toIn
        val win = winIn.coerceIn(60L, RETENTION_SECONDS)
        val from = max(to - win, minT)
        val maxN = maxNIn.coerceIn(50, 4000)

        val points = combinedPoints()
        val firstTs = if (points.isNotEmpty()) max(points.first().t, minT) else now
        val slice = points.filter { it.t in from..to }

        val sampled = if (slice.size <= maxN) {
            slice
        } else {
            val step = (slice.size + maxN - 1) / maxN
            val out = ArrayList<Point>(maxN)
            var i = 0
            while (i < slice.size) {
                val j = min(i + step, slice.size)
                var c = 0.0
                var g = 0.0
                var m = 0.0
                var cs = 0.0
                for (k in i until j) {
                    c += slice[k].cpu
                    g += slice[k].gpu
                    m += slice[k].memory
                    cs += slice[k].caseTemp
                }
                val n = (j - i).toDouble()
                out.add(Point(slice[i].t, c / n, g / n, m / n, cs / n, slice[j - 1].game))
                i += step
            }
            out
        }

        return HistorySnapshot(points = sampled, first = firstTs, now = now)
    }

    /**
     * Estatísticas das últimas 24 h (mín/máx por sensor) e os 5 jogos que
     * mais esquentam nos últimos 7 dias.
     *
     * Peso de tempo: um ponto agregado vale 1 minuto e um ponto cru vale o
     * seu [Point.intervalSec] (3 s jogando, 10 s parado), e as médias de
     * CPU/GPU são ponderadas por esse peso.
     */
    fun computeStats(): StatsSnapshot {
        val now = System.currentTimeMillis() / 1000L
        val day = now - 86400L
        val snapshot = snapshot()

        val mins = mutableMapOf<Sensor, Double>()
        val maxs = mutableMapOf<Sensor, Double>()
        fun upd(k: Sensor, v: Double) {
            mins[k] = min(mins[k] ?: v, v)
            maxs[k] = max(maxs[k] ?: v, v)
        }

        class GameAcc(var minutes: Double = 0.0, var c: Double = 0.0, var g: Double = 0.0, var peak: Double = 0.0)
        val gamesMap = mutableMapOf<String, GameAcc>()

        for (p in snapshot) {
            if (p.t >= day) {
                upd(Sensor.CPU, p.cpu)
                upd(Sensor.GPU, p.gpu)
                upd(Sensor.MEMORY, p.memory)
                upd(Sensor.CASE, p.caseTemp)
            }
            if (p.game.isNotEmpty() && p.game != "Dashboard" && p.t >= gamesCutoff) {
                val weightMin = if (p.aggregated) 1.0 else p.intervalSec / 60.0
                val acc = gamesMap.getOrPut(p.game) { GameAcc() }
                acc.minutes += weightMin
                acc.c += p.cpu * weightMin
                acc.g += p.gpu * weightMin
                acc.peak = max(acc.peak, max(p.cpu, p.gpu))
            }
        }

        val stats = mins.mapValues { (sensor, min) -> MinMax(min, maxs[sensor] ?: min) }

        val games = gamesMap.entries
            .filter { it.value.minutes >= 1.0 }
            .sortedByDescending { (it.value.c + it.value.g) / it.value.minutes }
            .take(5)
            .map { (name, a) ->
                GameStat(
                    name = name,
                    minutes = a.minutes,
                    avgCpu = a.c / a.minutes,
                    avgGpu = a.g / a.minutes,
                    peak = a.peak,
                )
            }

        return StatsSnapshot(minMax = stats, games = games)
    }
}
