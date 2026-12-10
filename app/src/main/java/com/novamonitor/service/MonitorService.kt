package com.novamonitor.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.novamonitor.MainActivity
import com.novamonitor.data.HistoryStore
import com.novamonitor.data.NovaClient
import com.novamonitor.data.Point
import com.novamonitor.data.SecurePrefs
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/**
 * Serviço em primeiro plano que monitora o Xbox 360 via API do NOVA.
 *
 * Ciclo (antes: tudo sequencial e bloqueante numa única thread):
 *  1. busca /temperature, /memory em paralelo (e /title a cada 3 ciclos,
 *     /smc a cada 20) com um pool de 3 threads;
 *  2. agrega o ponto no [HistoryStore] (detalhe recente + médias por minuto);
 *  3. publica o estado em [lastStateJson], lido pela WebView via
 *     `AndroidApp.getState()`;
 *  4. atualiza a notificação de status — só quando algo relevante mudou
 *     (ver [notifyStatus]).
 *
 * Intervalo adaptativo: 3 s enquanto joga ou está quente (o comportamento
 * de antes), 10 s no dashboard / console frio, para gastar menos bateria e
 * rede quando não há nada de interessante acontecendo. O intervalo real de
 * cada ponto é registrado em [Point.intervalSec], então as estatísticas de
 * tempo por jogo continuam corretas.
 */
class MonitorService : Service() {

    companion object {
        @Volatile
        var lastStateJson: String = "{\"online\":false,\"error\":\"Iniciando monitoramento...\"}"
        const val CH_STATUS = "nova_status"
        const val CH_ALERT = "nova_alert"

        // Canal da antiga notificação "ao vivo" (com barra de progresso),
        // removido quando o canal padrão é criado.
        private const val CH_STATUS_OLD = "nova_status_live"

        private const val POLL_HOT_MS = 3000L
        private const val POLL_IDLE_MS = 10000L
        private const val HOT_THRESHOLD_C = 65.0

        private var history: HistoryStore? = null

        fun queryHistory(win: Long, to: Long, minT: Long, maxN: Int): String {
            val h = history ?: return JSONObject().apply {
                val now = System.currentTimeMillis() / 1000L
                put("points", JSONArray())
                put("first", now)
                put("now", now)
            }.toString()
            return h.queryHistory(win, to, minT, maxN)
        }
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val fetchPool: ExecutorService = Executors.newFixedThreadPool(3)
    @Volatile private var running = false
    private var targetObj: JSONObject? = null
    private var maxObj: JSONObject? = null
    private var cachedStats: JSONObject? = null
    private var cachedGames: JSONArray? = null
    private var currentGame = ""
    private var lastAlertTime = 0L

    // Último conteúdo notificado: a notificação só é reenviada quando muda.
    private var lastNotifiedLine1: String? = null
    private var lastNotifiedLine2: String? = null
    private var lastNotifiedOnline: Boolean? = null

    /**
     * Idioma do app para a notificação e as mensagens de erro: a escolha
     * feita no botão de idioma da WebView (salva em "nova_ui"/"lang" pelo
     * `AndroidApp.setLang()`), ou o idioma do aparelho quando ainda não
     * houve escolha. O texto inicial de `lastStateJson` (no companion)
     * fica em português e é substituído em segundos pelo ciclo de polling
     * já traduzido.
     */
    private fun appLang(): String {
        val saved = getSharedPreferences("nova_ui", Context.MODE_PRIVATE).getString("lang", null)
        if (saved == "en" || saved == "pt") return saved
        return if (Locale.getDefault().language == "pt") "pt" else "en"
    }
    private fun isEn(): Boolean = appLang() == "en"

    /** Traduz as mensagens de erro conhecidas do polling para o inglês. */
    private fun trServiceError(msg: String?): String {
        return when (msg) {
            null -> "No response from the console"
            "Sem resposta do console" -> "No response from the console"
            "Token inválido retornado pelo Nova" -> "Invalid token returned by NOVA"
            else -> msg
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannels()
        val store = HistoryStore(filesDir)
        history = store
        store.loadCsv()
        recomputeStats()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notif = buildStatusNotification(if (isEn()) "Connecting to Xbox 360..." else "Conectando ao Xbox 360...", "")
        startForeground(1, notif)

        if (!running) {
            running = true
            executor.execute { pollLoop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        executor.shutdownNow()
        fetchPool.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            // O canal da antiga notificação "ao vivo" some das configurações
            // para não restar um canal duplicado e sem uso.
            nm.deleteNotificationChannel(CH_STATUS_OLD)
            nm.createNotificationChannel(
                // A notificação padrão não precisa interromper: IMPORTANCE_LOW.
                // O alerta crítico tem canal próprio HIGH.
                NotificationChannel(CH_STATUS, if (isEn()) "Monitoring" else "Monitoramento", NotificationManager.IMPORTANCE_LOW).apply {
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(CH_ALERT, if (isEn()) "Temperature alerts" else "Alertas de Temperatura", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    /**
     * Notificação padrão do sistema: título fixo "Nova Monitor" e texto
     * com as temperaturas, sem barra de progresso, sem subtexto e sem
     * categoria especial. O jogo atual aparece como segunda linha quando
     * a notificação é expandida.
     *
     * Antes era uma notificação "ao vivo" (canal "Monitoramento em tempo
     * real", título com CPU/GPU e `setProgress` com a temperatura da CPU
     * como barra), que se comportava igual à antiga e não agradou — por
     * isso a troca pelo formato padrão. Ela continua `ongoing` porque o
     * serviço em primeiro plano é obrigado pelo Android a manter uma
     * notificação visível enquanto roda, mas não dá para dispensá-la
     * deslizando.
     *
     * Ex.: "Nova Monitor" / "CPU 62°C • GPU 58°C • Mem 55°C • Placa 48°C"
     * (em inglês, "Board" no lugar de "Placa")
     * (+ "Halo 3" na segunda linha, ao expandir).
     */
    private fun buildStatusNotification(text: String, detail: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CH_STATUS)
            .setContentTitle("Nova Monitor")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (detail.isNotEmpty()) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText("$text\n$detail"))
        }

        return builder.build()
    }

    /**
     * Reenvia a notificação só quando há mudança relevante: temperatura
     * arredondada (≥ 1 °C), troca de jogo ou mudança de online/offline.
     * Antes ela era reconstruída e reenviada a cada 3 s mesmo sem mudar
     * nada, acordando a UI e gastando bateria à toa.
     */
    private fun notifyStatus(line1: String, line2: String, online: Boolean) {
        if (line1 == lastNotifiedLine1 && line2 == lastNotifiedLine2 && online == lastNotifiedOnline) {
            return
        }
        lastNotifiedLine1 = line1
        lastNotifiedLine2 = line2
        lastNotifiedOnline = online
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(1, buildStatusNotification(line1, line2))
    }

    private fun sendCriticalAlert(title: String, msg: String) {
        val now = System.currentTimeMillis()
        if (now - lastAlertTime < 120_000) return
        lastAlertTime = now

        val nm = getSystemService(NotificationManager::class.java)
        val n = NotificationCompat.Builder(this, CH_ALERT)
            .setContentTitle(title)
            .setContentText(msg)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        nm.notify(2, n)
    }

    private fun toC(f: Double) = (f - 32.0) / 1.8

    private fun recomputeStats() {
        val (stats, games) = history?.computeStats() ?: return
        cachedStats = stats
        cachedGames = games
    }

    private fun <T> getOrNull(future: Future<T>): T? {
        return try {
            future.get(5, TimeUnit.SECONDS)
        } catch (_: Exception) {
            future.cancel(true)
            null
        }
    }

    private fun pollLoop() {
        val prefs = SecurePrefs.get(this)
        var n = 0
        var fails = 0
        // Intervalo do ciclo corrente: é o tempo dormido antes dele, por isso
        // vive fora do loop e só é reajustado no fim de cada ciclo.
        var intervalMs = POLL_HOT_MS

        while (running) {
            var base = prefs.getString("base_url", "") ?: ""
            val isAuto = prefs.getBoolean("auto", false)
            val user = prefs.getString("user", "") ?: ""
            val pass = prefs.getString("pass", "") ?: ""
            val tokenRef = AtomicReference(prefs.getString("token", "") ?: "")

            if (user.isEmpty()) {
                Thread.sleep(POLL_HOT_MS)
                continue
            }

            if (base.isEmpty() && isAuto) {
                val found = NovaClient.discoverConsole()
                if (found != null) {
                    base = found
                    prefs.edit().putString("base_url", base).apply()
                }
            }

            if (base.isEmpty()) {
                val searching = if (isEn()) "Searching for the console on the Wi-Fi network..." else "Procurando console na rede Wi-Fi..."
                lastStateJson = "{\"online\":false,\"error\":\"$searching\"}"
                notifyStatus(searching, "", false)
                Thread.sleep(4000)
                continue
            }

            try {
                // Dispara as leituras em paralelo: antes, /temperature, /memory,
                // /title e /smc eram sequenciais e cada uma podia travar até
                // 3,5 s. O retry de 401 é centralizado em getJsonAuth.
                val onNewToken: (String) -> Unit = { fresh ->
                    tokenRef.set(fresh)
                    prefs.edit().putString("token", fresh).apply()
                }
                val tempFuture = fetchPool.submit(Callable {
                    NovaClient.getJsonAuth(base, "/temperature", user, pass, tokenRef.get(), onNewToken)
                })
                val memFuture = fetchPool.submit(Callable {
                    NovaClient.getJsonAuth(base, "/memory", user, pass, tokenRef.get(), onNewToken)
                })
                val titleFuture = if (n % 3 == 0) {
                    fetchPool.submit(Callable {
                        NovaClient.getJsonAuth(base, "/title", user, pass, tokenRef.get(), onNewToken)
                    })
                } else {
                    null
                }
                val smcFuture = if (targetObj == null || n % 20 == 0) {
                    fetchPool.submit(Callable {
                        NovaClient.getJsonAuth(base, "/smc", user, pass, tokenRef.get(), onNewToken)
                    })
                } else {
                    null
                }

                val (code, body) = getOrNull(tempFuture)
                    ?: throw Exception(if (isEn()) "No response reading /temperature" else "Sem resposta ao ler /temperature")
                if (code != 200) throw Exception(if (isEn()) "HTTP $code reading /temperature" else "HTTP $code ao ler /temperature")
                fails = 0

                val tj = JSONObject(body)
                val isC = tj.optBoolean("celsius", true)
                fun norm(v: Double) = if (isC) v else toC(v)

                val cpu = norm(tj.optDouble("cpu"))
                val gpu = norm(tj.optDouble("gpu"))
                val memT = norm(tj.optDouble("memory"))
                val caseT = norm(tj.optDouble("case"))

                var memObj: JSONObject? = null
                val memResult = getOrNull(memFuture)
                if (memResult?.first == 200) memObj = JSONObject(memResult.second)

                titleFuture?.let { f ->
                    val (gCode, gBody) = getOrNull(f) ?: return@let
                    if (gCode == 200) {
                        val raw = gBody.trim()
                        val obj = if (raw.startsWith("[")) JSONArray(raw).optJSONObject(0) else JSONObject(raw)
                        if (obj != null) {
                            val path = obj.optString("path", "").replace('\\', '/')
                            val tid = obj.optString("titleid", "")
                            currentGame = if (path.lowercase().contains("aurora") || tid.equals("0xFFFE07D1", true)) {
                                "Dashboard"
                            } else {
                                val parts = path.trim('/').split("/")
                                if (parts.size >= 2) parts[parts.size - 2] else tid
                            }
                        }
                    }
                }

                smcFuture?.let { f ->
                    val (sCode, sBody) = getOrNull(f) ?: return@let
                    if (sCode == 200) {
                        val smcTemp = JSONObject(sBody).getJSONObject("temperature")
                        val sC = smcTemp.optBoolean("celsius", true)
                        fun convObj(o: JSONObject) = JSONObject().apply {
                            put("cpu", if (sC) o.optDouble("cpu") else toC(o.optDouble("cpu")))
                            put("gpu", if (sC) o.optDouble("gpu") else toC(o.optDouble("gpu")))
                            put("memory", if (sC) o.optDouble("memory") else toC(o.optDouble("memory")))
                        }
                        targetObj = convObj(smcTemp.getJSONObject("target"))
                        maxObj = convObj(smcTemp.getJSONObject("max"))
                    }
                }

                val nowSec = System.currentTimeMillis() / 1000L
                val point = Point(
                    nowSec, cpu, gpu, memT, caseT, currentGame,
                    intervalSec = intervalMs / 1000.0
                )
                history?.add(point)
                if (n % 10 == 0) recomputeStats()

                val state = JSONObject().apply {
                    put("online", true)
                    put("updated", nowSec)
                    put("game", currentGame)
                    put("temp", JSONObject().apply {
                        put("cpu", cpu); put("gpu", gpu); put("memory", memT); put("case", caseT)
                    })
                    if (targetObj != null) put("target", targetObj)
                    if (maxObj != null) put("max", maxObj)
                    if (memObj != null) put("mem", memObj)
                    if (cachedStats != null) put("stats", cachedStats)
                    if (cachedGames != null) put("games", cachedGames)
                }
                lastStateJson = state.toString()

                val line1 = "CPU ${cpu.roundToInt()}°C • GPU ${gpu.roundToInt()}°C • " +
                    "Mem ${memT.roundToInt()}°C • ${if (isEn()) "Board" else "Placa"} ${caseT.roundToInt()}°C"
                notifyStatus(line1, currentGame, true)

                maxObj?.let { mx ->
                    if (cpu >= mx.optDouble("cpu") - 5) sendCriticalAlert(if (isEn()) "Critical temperature" else "Temperatura Crítica", if (isEn()) "CPU reached ${cpu.roundToInt()}°C!" else "CPU atingiu ${cpu.roundToInt()}°C!")
                    if (gpu >= mx.optDouble("gpu") - 5) sendCriticalAlert(if (isEn()) "Critical temperature" else "Temperatura Crítica", if (isEn()) "GPU reached ${gpu.roundToInt()}°C!" else "GPU atingiu ${gpu.roundToInt()}°C!")
                }

                // Próximo ciclo: rápido se estiver jogando ou quente, devagar
                // no dashboard com o console frio.
                val playing = currentGame.isNotEmpty() && currentGame != "Dashboard"
                intervalMs = if (playing || cpu >= HOT_THRESHOLD_C || gpu >= HOT_THRESHOLD_C) {
                    POLL_HOT_MS
                } else {
                    POLL_IDLE_MS
                }

                n++
            } catch (e: Exception) {
                fails++
                lastStateJson = JSONObject().apply {
                    put("online", false)
                    put("error", if (isEn()) trServiceError(e.message) else (e.message ?: "Sem resposta do console"))
                }.toString()
                notifyStatus(if (isEn()) "No connection to the console" else "Sem conexão com o console", "", false)

                if (isAuto && fails % 8 == 0) {
                    // Tenta primeiro o último IP conhecido; só varre a rede
                    // se ele não responder mais.
                    val found = NovaClient.discoverConsole(if (base.isEmpty()) null else base)
                    if (found != null && found != base) {
                        prefs.edit().putString("base_url", found).apply()
                    }
                }
            }

            try {
                Thread.sleep(intervalMs)
            } catch (_: InterruptedException) {
                break
            }
        }
    }
}
