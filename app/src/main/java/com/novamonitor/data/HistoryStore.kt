package com.novamonitor.data

import com.novamonitor.model.GameStat
import com.novamonitor.model.MinMax
import com.novamonitor.model.Sensor
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Um ponto de medição do console (temperaturas em °C + jogo em execução).
 *
 * [intervalSec] é o tempo real desde o ponto anterior, em segundos: a coleta
 * não é perfeitamente regular (HTTP lento, pacote UDP perdido) e esse peso de
 * tempo evita estatísticas erradas no ranking de jogos.
 */
data class Point(
    val t: Long,
    val cpu: Double,
    val gpu: Double,
    val memory: Double,
    val caseTemp: Double,
    val game: String,
    val intervalSec: Double = 3.0,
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

/** Estatísticas do histórico disponível e o ranking de jogos. */
data class StatsSnapshot(val minMax: Map<Sensor, MinMax>, val games: List<GameStat>)

/**
 * Histórico de temperaturas: uma lista única de pontos crus com 2 h de
 * retenção, persistida em CSV.
 *
 * Formato do CSV (uma linha por leitura, sem cabeçalho):
 *
 * ```
 * hora,cpu,gpu,memoria,carcaca
 * 1734361234,55.12,48.20,45.00,38.75
 * ```
 *
 * [hora] em segundos epoch e as temperaturas em °C com ponto decimal fixo
 * (independente do idioma do aparelho). Nada de médias, marcadores ou linha de
 * "mantém": com o console desligado (ou o app fechado) simplesmente não entra
 * linha nova, e o gráfico quebra a linha nesse buraco em vez de ligar a
 * temperatura antiga à nova.
 *
 * Thread-safety: os acessos passam por [lock]; o MonitorService escreve numa
 * thread só e a UI lê via [queryHistory]/[computeStats].
 */
class HistoryStore(private val filesDir: File) {

    companion object {
        /** Retenção do histórico (2 h). */
        const val RETENTION_SECONDS = 7200L

        /** A cada N appends, o CSV é reescrito podado. */
        private const val PRUNE_EVERY_APPENDS = 500

        private const val CSV_NAME = "historico.csv"

        /**
         * Número com ponto decimal, sempre em en-US: `String.format` sem
         * Locale explícito gravaria "55,12" num aparelho em português e
         * quebraria as colunas do CSV.
         */
        private fun num(v: Double): String = String.format(Locale.US, "%.2f", v)
    }

    private val lock = Any()

    /** Pontos crus em ordem de chegada (o CSV não guarda médias). */
    private val entries = ArrayDeque<Point>()

    private var appendsSincePrune = 0

    /** A partir deste instante, o ranking de jogos ignora pontos antigos. */
    @Volatile
    private var gamesCutoff = 0L

    /**
     * Pontos em ordem cronológica, sem dois pontos no mesmo segundo (fica com
     * o mais recente). Relógio alterado ou CSV antigo pode bagunçar a ordem, e
     * ponto fora de ordem vira zigue-zague ilegível no gráfico.
     */
    fun points(): List<Point> = synchronized(lock) {
        val list = entries.toList()
        if (list.size < 2) {
            list
        } else {
            // Ordem cronológica é a regra (só CSV antigo ou relógio alterado
            // bagunça): evita ordenar ~7200 pontos a cada consulta de 1 s.
            var ordered = true
            var duplicate = false
            for (i in 1 until list.size) {
                val a = list[i - 1].t
                val b = list[i].t
                if (b < a) {
                    ordered = false
                    break
                }
                if (b == a) duplicate = true
            }
            if (ordered && !duplicate) {
                list
            } else {
                val sorted = if (ordered) list else list.sortedBy { it.t }
                val out = ArrayList<Point>(sorted.size)
                for (p in sorted) {
                    if (out.isNotEmpty() && out[out.size - 1].t == p.t) {
                        out[out.size - 1] = p
                    } else {
                        out.add(p)
                    }
                }
                out
            }
        }
    }

    /**
     * Ingere um ponto: guarda no histórico e poda o que saiu da retenção.
     * Leituras corrompidas do SMC (0 °C, 99 °C…) são descartadas e, se
     * [persist] for true, o ponto também é anexado ao CSV.
     */
    fun add(point: Point, persist: Boolean = true) {
        if (!plausible(point)) return
        synchronized(lock) {
            entries.addLast(point)
            val cut = point.t - RETENTION_SECONDS
            while (entries.isNotEmpty() && entries.first().t < cut) {
                entries.removeFirst()
            }
        }
        if (persist) appendCsv(point)
    }

    /** Leituras corrompidas do SMC distorcem o gráfico e as faixas mín/máx. */
    private fun plausible(p: Point): Boolean =
        listOf(p.cpu, p.gpu, p.memory, p.caseTemp)
            .all { it.isFinite() && it in 15.0..95.0 }

    // ---- CSV (persistência em disco) ----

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

    /** Anexa uma linha `hora,cpu,gpu,memoria,carcaca` ao CSV. */
    private fun appendCsv(p: Point) {
        try {
            val f = File(filesDir, CSV_NAME)
            val row = "${p.t},${num(p.cpu)},${num(p.gpu)},${num(p.memory)},${num(p.caseTemp)}\n"
            f.appendText(row)
            appendsSincePrune++
            if (appendsSincePrune >= PRUNE_EVERY_APPENDS) {
                appendsSincePrune = 0
                pruneCsvFile()
            }
        } catch (_: Exception) {
        }
    }

    /** Reescreve o CSV mantendo só os últimos 2 h. */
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

    /**
     * Carrega o CSV (só últimos 2 h). Aceita também o formato antigo de 6
     * colunas (`hora,cpu,gpu,memoria,carcaca,jogo`), aproveitando o jogo para o
     * ranking. O intervalo de cada ponto é derivado do espaço até o anterior.
     */
    fun loadCsv() {
        val f = File(filesDir, CSV_NAME)
        if (!f.exists()) return
        val cut = (System.currentTimeMillis() / 1000L) - RETENTION_SECONDS
        var prevT: Long? = null
        try {
            f.forEachLine { line ->
                val cols = parseCsvLine(line) ?: return@forEachLine
                if (cols.size < 5) return@forEachLine
                val t = cols[0].toLongOrNull() ?: return@forEachLine
                if (t < cut) return@forEachLine
                val p = Point(
                    t = t,
                    cpu = cols[1].toDoubleOrNull() ?: return@forEachLine,
                    gpu = cols[2].toDoubleOrNull() ?: return@forEachLine,
                    memory = cols[3].toDoubleOrNull() ?: return@forEachLine,
                    caseTemp = cols[4].toDoubleOrNull() ?: return@forEachLine,
                    game = cols.getOrNull(5) ?: "",
                    intervalSec = prevT?.let { (t - it).coerceIn(1L, 600L).toDouble() } ?: 1.0,
                )
                if (!plausible(p)) return@forEachLine
                synchronized(lock) { entries.addLast(p) }
                prevT = t
            }
        } catch (_: Exception) {
        }
        // O arquivo antigo pode ter linhas de meses: poda na primeira carga.
        pruneCsvFile()
    }

    // ---- Consultas ----

    /** Apaga todo o histórico em memória e o CSV do disco. */
    fun clearAll() {
        synchronized(lock) {
            entries.clear()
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

        val all = points()
        val firstTs = if (all.isNotEmpty()) max(all.first().t, minT) else now
        val slice = all.filter { it.t in from..to }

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
     * Estatísticas do histórico disponível (mín/máx por sensor) e os 5 jogos
     * que mais esquentam.
     *
     * Peso de tempo: cada ponto vale o seu [Point.intervalSec] e as médias de
     * CPU/GPU são ponderadas por esse peso.
     */
    fun computeStats(): StatsSnapshot {
        val now = System.currentTimeMillis() / 1000L
        val day = now - 86400L
        val snapshot = points()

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
                val weightMin = p.intervalSec / 60.0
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
