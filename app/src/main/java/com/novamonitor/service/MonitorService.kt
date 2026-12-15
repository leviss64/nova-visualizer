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
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import com.novamonitor.MainActivity
import com.novamonitor.R
import com.novamonitor.data.HistoryStore
import com.novamonitor.data.NovaClient
import com.novamonitor.data.NovaException
import com.novamonitor.data.Point
import com.novamonitor.data.SecurePrefs
import com.novamonitor.model.GameStat
import com.novamonitor.model.MemoryInfo
import com.novamonitor.model.MinMax
import com.novamonitor.model.MonitorError
import com.novamonitor.model.MonitorState
import com.novamonitor.model.Sensor
import com.novamonitor.model.SensorValues
import com.novamonitor.util.LocaleHelper
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/**
 * Serviço em primeiro plano que monitora o Xbox 360 via API do NOVA.
 *
 * Ciclo:
 *  1. busca /temperature e /memory em paralelo (e /title a cada 3 ciclos,
 *     /smc a cada 20) com um pool de 3 threads;
 *  2. agrega o ponto no [HistoryStore] (detalhe recente + médias por minuto);
 *  3. publica o estado tipado em [state], lido pela UI via StateFlow;
 *  4. atualiza a notificação de status só quando algo relevante mudou.
 *
 * Intervalo adaptativo: 3 s enquanto joga ou está quente, 10 s no dashboard
 * com o console frio.
 */
class MonitorService : Service() {

    companion object {
        private val _state = MutableStateFlow(MonitorState())
        val state: StateFlow<MonitorState> = _state.asStateFlow()

        @Volatile
        private var history: HistoryStore? = null

        /** Histórico compartilhado com a UI (gráfico e estatísticas). */
        fun historyStore(): HistoryStore? = history

        /** Apaga o histórico de temperaturas e o que a UI mostra dele. */
        fun clearHistory() {
            history?.clearAll()
            resetRequested = true
            _state.update { it.copy(stats = emptyMap(), games = emptyList()) }
        }

        /** Apaga só o ranking de jogos. */
        fun clearGames() {
            history?.clearGames()
            resetRequested = true
            _state.update { it.copy(games = emptyList()) }
        }

        /** O pollLoop zera os caches de estatísticas assim que pode. */
        @Volatile
        private var resetRequested = false

        const val CH_STATUS = "nova_status_v2"
        const val CH_ALERT = "nova_alert_v2"

        // Canais das notificações antigas (silenciosas/da WebView), removidos
        // quando os canais padrão são criados.
        private val CH_OLD = listOf("nova_status_live", "nova_status", "nova_alert")

        private const val POLL_HOT_MS = 3000L
        private const val POLL_IDLE_MS = 10000L
        private const val HOT_THRESHOLD_C = 65.0
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val fetchPool: ExecutorService = Executors.newFixedThreadPool(3)
    @Volatile private var running = false
    private var maxObj: SensorValues? = null
    private var cachedStats: Map<Sensor, MinMax>? = null
    private var cachedGames: List<GameStat>? = null
    private var currentGame = ""
    private var lastAlertTime = 0L

    // Último conteúdo notificado: a notificação só é reenviada quando muda.
    private var lastNotifiedLine1: String? = null
    private var lastNotifiedLine2: String? = null
    private var lastNotifiedOnline: Boolean? = null

    /** Context com o idioma escolhido no app, para textos da notificação. */
    private fun loc(): Context = LocaleHelper.localized(this)

    private fun str(@StringRes id: Int, vararg args: Any): String {
        val ctx = loc()
        return if (args.isEmpty()) ctx.getString(id) else ctx.getString(id, *args)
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
        // Desligar as notificações no app encerra o monitoramento: um serviço
        // em primeiro plano é obrigado pelo Android a manter uma notificação.
        val enabled = getSharedPreferences("nova_ui", Context.MODE_PRIVATE)
            .getBoolean("monitor_notifications", true)
        if (!enabled) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notif = buildStatusNotification(str(R.string.notif_connecting), "")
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
            CH_OLD.forEach(nm::deleteNotificationChannel)
            nm.createNotificationChannel(
                // Notificação padrão: importância DEFAULT, com o som padrão
                // do sistema. O alerta crítico tem um canal HIGH próprio.
                NotificationChannel(
                    CH_STATUS,
                    str(R.string.notif_channel_status),
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(
                    CH_ALERT,
                    str(R.string.notif_channel_alert),
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }
    }

    /**
     * Notificação padrão do sistema: título fixo "Nova Monitor" e texto com
     * as temperaturas. O jogo atual aparece como segunda linha quando a
     * notificação é expandida.
     */
    private fun buildStatusNotification(text: String, detail: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CH_STATUS)
            .setContentTitle("Nova Visualizer")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notificacao)
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        if (detail.isNotEmpty()) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText("$text\n$detail"))
        }
        return builder.build()
    }

    /** Reenvia a notificação só quando há mudança relevante. */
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
            .setSmallIcon(R.drawable.ic_notificacao)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        nm.notify(2, n)
    }

    private fun toC(f: Double) = (f - 32.0) / 1.8

    private fun recomputeStats() {
        val snap = history?.computeStats() ?: return
        cachedStats = snap.minMax
        cachedGames = snap.games
    }

    private fun <T> getOrNull(future: Future<T>): T? {
        return try {
            future.get(5, TimeUnit.SECONDS)
        } catch (_: Exception) {
            future.cancel(true)
            null
        }
    }

    /** Lê um objeto {cpu,gpu,memory[,case]} do SMC convertendo para °C quando preciso. */
    private fun smcValues(o: JSONObject, celsius: Boolean): SensorValues {
        fun v(key: String): Double {
            if (!o.has(key)) return Double.NaN
            val raw = o.optDouble(key)
            return if (celsius) raw else toC(raw)
        }
        return SensorValues(v("cpu"), v("gpu"), v("memory"), v("case"))
    }

    private fun pollLoop() {
        val prefs = SecurePrefs.get(this)
        var n = 0
        var fails = 0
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
                _state.value = MonitorState(starting = false, error = MonitorError.Searching)
                notifyStatus(str(R.string.notif_searching), "", false)
                Thread.sleep(4000)
                continue
            }

            try {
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
                val smcFuture = if (maxObj == null || n % 20 == 0) {
                    fetchPool.submit(Callable {
                        NovaClient.getJsonAuth(base, "/smc", user, pass, tokenRef.get(), onNewToken)
                    })
                } else {
                    null
                }

                val (code, body) = getOrNull(tempFuture)
                    ?: throw NovaException(MonitorError.NoResponse)
                if (code != 200) throw NovaException(MonitorError.Http(code))
                fails = 0

                val tj = JSONObject(body)
                val isC = tj.optBoolean("celsius", true)
                fun norm(v: Double) = if (isC) v else toC(v)

                val cpu = norm(tj.optDouble("cpu"))
                val gpu = norm(tj.optDouble("gpu"))
                val memT = norm(tj.optDouble("memory"))
                val caseT = norm(tj.optDouble("case"))

                var memObj: MemoryInfo? = null
                val memResult = getOrNull(memFuture)
                if (memResult?.first == 200) {
                    val o = JSONObject(memResult.second)
                    val total = o.optLong("total")
                    if (total > 0) {
                        memObj = MemoryInfo(used = o.optLong("used"), free = o.optLong("free"), total = total)
                    }
                }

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
                        maxObj = smcValues(smcTemp.getJSONObject("max"), sC)
                    }
                }

                val nowSec = System.currentTimeMillis() / 1000L
                val point = Point(
                    nowSec, cpu, gpu, memT, caseT, currentGame,
                    intervalSec = intervalMs / 1000.0
                )
                history?.add(point)
                if (resetRequested) {
                    resetRequested = false
                    cachedStats = null
                    cachedGames = null
                    recomputeStats()
                } else if (n % 10 == 0) {
                    recomputeStats()
                }

                _state.value = MonitorState(
                    online = true,
                    starting = false,
                    updatedSec = nowSec,
                    game = currentGame,
                    temps = SensorValues(cpu, gpu, memT, caseT),
                    max = maxObj,
                    memory = memObj,
                    stats = cachedStats ?: emptyMap(),
                    games = cachedGames ?: emptyList(),
                )

                val line1 = str(
                    R.string.notif_temps,
                    cpu.roundToInt(),
                    gpu.roundToInt(),
                    memT.roundToInt(),
                    caseT.roundToInt()
                )
                notifyStatus(line1, currentGame, true)

                maxObj?.let { mx ->
                    if (mx.cpu.isFinite() && cpu >= mx.cpu - 5) {
                        sendCriticalAlert(
                            str(R.string.notif_critical_title),
                            str(R.string.notif_cpu_reached, cpu.roundToInt())
                        )
                    }
                    if (mx.gpu.isFinite() && gpu >= mx.gpu - 5) {
                        sendCriticalAlert(
                            str(R.string.notif_critical_title),
                            str(R.string.notif_gpu_reached, gpu.roundToInt())
                        )
                    }
                }

                val playing = currentGame.isNotEmpty() && currentGame != "Dashboard"
                intervalMs = if (playing || cpu >= HOT_THRESHOLD_C || gpu >= HOT_THRESHOLD_C) {
                    POLL_HOT_MS
                } else {
                    POLL_IDLE_MS
                }

                n++
            } catch (e: Exception) {
                fails++
                val error = (e as? NovaException)?.error ?: MonitorError.NoResponse
                _state.value = MonitorState(online = false, starting = false, error = error)
                notifyStatus(str(R.string.notif_no_connection), "", false)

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
