package com.novamonitor.data

import java.io.File
import kotlin.math.max
import kotlin.math.min
import org.json.JSONArray
import org.json.JSONObject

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
)

/**
 * Histórico de temperaturas com retenção em dois níveis.
 *
 * Problema original: 1 ponto a cada 3 s guardado por 7 dias em memória
 * (~200 mil pontos num ArrayList), com `recomputeStats()` varrendo tudo a
 * cada ~30 s, `queryHistory()` copiando/filtrando tudo e poda com
 * `removeAt(0)` — O(n) por remoção. O CSV em disco também nunca era podado.
 *
 * Como funciona agora:
 *  - **recente** ([ArrayDeque] de pontos crus): só os últimos 10 minutos
 *    (~200 pontos). É o que o gráfico "ao vivo" precisa com detalhe;
 *  - **arquivo**: médias de 1 minuto, até 7 dias (~10 mil pontos). Cada
 *    minuto completo é agregado na ingestão, então o total em memória fica
 *    em ~10 mil pontos em vez de ~200 mil;
 *  - poda em lote com `removeFirst()` de [ArrayDeque] (O(1) por remoção) e
 *    o CSV é reescrito podado periodicamente, então o arquivo não cresce
 *    para sempre.
 *
 * A costura entre os dois níveis é feita em [combinedPoints]: só entram
 * médias de minutos totalmente anteriores à janela recente, então nenhum
 * intervalo é contado duas vezes e a emenda (no máximo 60 s) fica abaixo
 * do limiar de quebra de segmento do gráfico (90 s).
 *
 * Thread-safety: todos os acessos passam por [lock]; o [MonitorService]
 * escreve numa thread só e a UI lê via [queryHistory]/[computeStats].
 */
class HistoryStore(private val filesDir: File) {

    companion object {
        /** Detalhe cru mantido em memória (10 min). */
        const val RECENT_SECONDS = 600L

        /** Retenção total do histórico (7 dias). */
        const val RETENTION_SECONDS = 7 * 86400L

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
     * cru: antes, o `split(",")` da leitura quebrava a linha. Agora o campo
     * é escapado no formato CSV (aspas duplas, `"` interno vira `""`).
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

    /**
     * Reescreve o CSV mantendo só os últimos 7 dias. Sem isso, o arquivo
     * crescia sem limite e cada reinício do app relia tudo.
     */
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

    // ---- Consultas (mesmo formato JSON de antes, consumido pelo HTML) ----

    fun queryHistory(winIn: Long, toIn: Long, minT: Long, maxNIn: Int): String {
        val now = System.currentTimeMillis() / 1000L
        val to = if (toIn <= 0 || toIn > now) now else toIn
        val win = winIn.coerceIn(60L, 7 * 86400L)
        val from = max(to - win, minT)
        val maxN = maxNIn.coerceIn(50, 1000)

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

        val arr = JSONArray()
        for (p in sampled) {
            arr.put(
                JSONObject().apply {
                    put("t", p.t)
                    put("cpu", p.cpu)
                    put("gpu", p.gpu)
                    put("memory", p.memory)
                    put("case", p.caseTemp)
                    if (p.game.isNotEmpty()) put("game", p.game)
                }
            )
        }
        return JSONObject().apply {
            put("points", arr)
            put("first", firstTs)
            put("now", now)
        }.toString()
    }

    /**
     * Estatísticas das últimas 24 h (mín/máx por sensor) e os 5 jogos que
     * mais esquentam nos últimos 7 dias. Devolve (stats, games) no mesmo
     * formato JSON de antes.
     *
     * Peso de tempo: antes, cada ponto valia 3 s (`n * 3 / 60` minutos).
     * Agora um ponto agregado vale 1 minuto e um ponto cru vale o seu
     * [Point.intervalSec] (3 s jogando, 10 s parado), e as médias de
     * CPU/GPU são ponderadas por esse peso — sem isso, os pontos crus
     * recentes dominariam a média dos jogos.
     */
    fun computeStats(): Pair<JSONObject?, JSONArray?> {
        val now = System.currentTimeMillis() / 1000L
        val day = now - 86400L
        val snapshot = snapshot()

        val mins = mutableMapOf<String, Double>()
        val maxs = mutableMapOf<String, Double>()
        fun upd(k: String, v: Double) {
            mins[k] = min(mins[k] ?: v, v)
            maxs[k] = max(maxs[k] ?: v, v)
        }

        class GameAcc(var minutes: Double = 0.0, var c: Double = 0.0, var g: Double = 0.0, var peak: Double = 0.0)
        val gamesMap = mutableMapOf<String, GameAcc>()

        for (p in snapshot) {
            if (p.t >= day) {
                upd("cpu", p.cpu)
                upd("gpu", p.gpu)
                upd("memory", p.memory)
                upd("case", p.caseTemp)
            }
            if (p.game.isNotEmpty() && p.game != "Dashboard") {
                val weightMin = if (p.aggregated) 1.0 else p.intervalSec / 60.0
                val acc = gamesMap.getOrPut(p.game) { GameAcc() }
                acc.minutes += weightMin
                acc.c += p.cpu * weightMin
                acc.g += p.gpu * weightMin
                acc.peak = max(acc.peak, max(p.cpu, p.gpu))
            }
        }

        val stats = if (mins.isEmpty()) {
            null
        } else {
            JSONObject().apply {
                for (k in mins.keys) {
                    put(k, JSONArray().apply { put(mins[k]); put(maxs[k]) })
                }
            }
        }

        val sortedGames = gamesMap.entries
            .filter { it.value.minutes >= 1.0 }
            .sortedByDescending { (it.value.c + it.value.g) / it.value.minutes }
            .take(5)

        val games = JSONArray().apply {
            for ((name, a) in sortedGames) {
                put(
                    JSONObject().apply {
                        put("name", name)
                        put("minutes", a.minutes)
                        put("avgCpu", a.c / a.minutes)
                        put("avgGpu", a.g / a.minutes)
                        put("peak", a.peak)
                    }
                )
            }
        }
        return Pair(stats, games)
    }
}
