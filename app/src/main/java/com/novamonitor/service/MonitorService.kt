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
import com.novamonitor.data.TempbcastSource
import com.novamonitor.model.GameStat
import com.novamonitor.model.MemoryInfo
import com.novamonitor.model.MinMax
import com.novamonitor.model.MonitorError
import com.novamonitor.model.MonitorSource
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
 * Intervalo: 1 s por ciclo (um ponto por segundo no histórico); memória e
 * título a cada 5 ciclos, SMC a cada 60.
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

        // Ciclo de coleta: 1 s, para o histórico (CSV) ganhar um ponto por
        // segundo. Memória e título são buscados a cada 5 ciclos e o SMC a
        // cada 60, então a carga no servidor do NOVA fica em ~1 req/s.
        private const val POLL_MS = 1000L
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val fetchPool: ExecutorService = Executors.newFixedThreadPool(3)
    @Volatile private var running = false
    private var maxObj: SensorValues? = null
    private var cachedStats: Map<Sensor, MinMax>? = null
    private var cachedGames: List<GameStat>? = null
    private var currentGame = ""
    /** Última leitura de RAM: só é atualizada quando a consulta roda. */
    private var lastMem: MemoryInfo? = null
    private var lastAlertTime = 0L

    /** Mantém o rádio Wi-Fi ativo com a tela apagada (ver [acquireWifiLock]). */
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null

    /** Mantém a CPU acordada para ler os pacotes (ver [acquireWakeLock]). */
    private var wakeLock: android.os.PowerManager.WakeLock? = null

    // Último conteúdo notificado: a notificação só é reenviada quando muda.
    private var lastNotifiedLine1: String? = null
    private var lastNotifiedLine2: String? = null
    private var lastNotifiedOnline: Boolean? = null

    // Instante do último reenvio da notificação (ver notifyStatus).
    private var lastStatusPost = 0L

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
            acquireWifiLock()
            acquireWakeLock()
            val method = getSharedPreferences("nova_ui", Context.MODE_PRIVATE)
                .getString("source_method", "nova") ?: "nova"
            executor.execute {
                if (method == "dashlaunch") tempbcastLoop() else pollLoop()
            }
        }
        return START_STICKY
    }

    /**
     * Mantém o Wi-Fi ativo enquanto o monitoramento roda: com a tela apagada
     * o aparelho entra em economia de energia e os pacotes (tempbcast ou HTTP
     * do NOVA) param de chegar. O WifiLock não acorda a CPU, só impede o rádio
     * de dormir - o consumo é modesto perto de um WakeLock parcial.
     */
    private fun acquireWifiLock() {
        if (wifiLock?.isHeld == true) return
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
            ?: return
        wifiLock = runCatching {
            wifi.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "nova-monitor").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
    }

    /**
     * Mantém a CPU acordada enquanto monitora. Mesmo com o Wi-Fi ativo, com a
     * tela apagada o aparelho suspende a CPU e os pacotes UDP se perdem antes
     * de o app lê-los. É um WakeLock PARCIAL (a tela continua apagando), com
     * custo de bateria - é o preço de monitorar em segundo plano de verdade.
     */
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(android.os.PowerManager::class.java) ?: return
        wakeLock = runCatching {
            pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "nova-monitor").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
    }

    override fun onDestroy() {
        running = false
        executor.shutdownNow()
        fetchPool.shutdownNow()
        runCatching { wifiLock?.release() }
        wifiLock = null
        runCatching { wakeLock?.release() }
        wakeLock = null
        // A notificação de status também é reenviada por notify() com o
        // MESMO id do startForeground; nesse caso o Android não a remove
        // sozinho ao parar o serviço (ela ficava presa depois de "Sair").
        stopForeground(android.app.Service.STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).apply {
            cancel(1)
            cancel(2)
        }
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
        // O loop pode terminar um ciclo depois do onDestroy (ex.: timeout de
        // 5 s do UDP); sem esta guarda a notificação voltava uma última vez.
        if (!running) return
        if (line1 == lastNotifiedLine1 && line2 == lastNotifiedLine2 && online == lastNotifiedOnline) {
            return
        }
        // Temperaturas mudam a cada segundo; reenviar a notificação nesse
        // ritmo só gasta bateria. Mudança de conexão passa na hora, o resto
        // no máximo a cada 10 s (o próximo ciclo posta o valor mais novo).
        val now = System.currentTimeMillis()
        if (online == lastNotifiedOnline && now - lastStatusPost < 10_000L) return
        lastNotifiedLine1 = line1
        lastNotifiedLine2 = line2
        lastNotifiedOnline = online
        lastStatusPost = now
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(1, buildStatusNotification(line1, line2))
    }

    private fun sendCriticalAlert(title: String, msg: String) {
        if (!running) return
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

    /** Guarda o máximo do SMC lido pelo NOVA para reusar no modo DashLaunch. */
    private fun saveSmcMax(mx: SensorValues) {
        getSharedPreferences("nova_ui", Context.MODE_PRIVATE).edit()
            .putString(
                "smc_max",
                "${mx.cpu},${mx.gpu},${mx.memory},${mx.case}",
            )
            .apply()
    }

    private fun loadSmcMax(): SensorValues? {
        val raw = getSharedPreferences("nova_ui", Context.MODE_PRIVATE)
            .getString("smc_max", null) ?: return null
        val parts = raw.split(',')
        if (parts.size != 4) return null
        fun v(i: Int) = parts[i].toDoubleOrNull() ?: Double.NaN
        return SensorValues(v(0), v(1), v(2), v(3))
    }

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

    /**
     * Loop do modo DashLaunch: escuta o broadcast UDP do tempbcast e alimenta
     * o mesmo estado/histórico/notificações do modo NOVA. Sem FTP, sem memória
     * livre e sem máximo do SMC (a fonte não fornece).
     */
    private fun tempbcastLoop() {
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
        val multicast = wifi?.createMulticastLock("nova-tempbcast")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        var socket: java.net.DatagramSocket? = null
        var lastT: Long? = null
        var packets = 0
        var misses = 0
        // Reaproveita o máximo oficial do SMC lido quando havia Aurora/NOVA.
        val smcMax = loadSmcMax()
        fun openSocket(): Boolean = try {
            socket = java.net.DatagramSocket(null).apply {
                reuseAddress = true
                bind(java.net.InetSocketAddress(TempbcastSource.PORT))
                soTimeout = 5000
            }
            misses = 0
            true
        } catch (_: Exception) {
            socket = null
            false
        }
        try {
            openSocket()
            val buf = ByteArray(1024)
            while (running) {
                if (socket == null && !openSocket()) {
                    Thread.sleep(1000)
                    continue
                }
                val packet = java.net.DatagramPacket(buf, buf.size)
                try {
                    socket?.receive(packet) ?: continue
                } catch (_: java.net.SocketTimeoutException) {
                    misses++
                    _state.value = MonitorState(
                        online = false,
                        starting = false,
                        error = MonitorError.NoConnection,
                        source = MonitorSource.DASHLAUNCH,
                    )
                    notifyStatus(str(R.string.notif_no_connection), "", false)
                    // ~30 s sem pacote: o Wi-Fi pode ter caído ou trocado e
                    // o socket antigo fica mudo; reabre a porta.
                    if (misses >= 6) {
                        runCatching { socket?.close() }
                        socket = null
                    }
                    continue
                } catch (_: Exception) {
                    // Erro de socket: registra, descarta e reabre em seguida.
                    _state.value = MonitorState(
                        online = false,
                        starting = false,
                        error = MonitorError.NoConnection,
                        source = MonitorSource.DASHLAUNCH,
                    )
                    notifyStatus(str(R.string.notif_no_connection), "", false)
                    runCatching { socket?.close() }
                    socket = null
                    Thread.sleep(1000)
                    continue
                }
                misses = 0
                val p = TempbcastSource.parse(packet.data.copyOf(packet.length)) ?: continue
                val nowSec = System.currentTimeMillis() / 1000L
                val game = TempbcastSource.gameName(p)
                val interval = lastT?.let { (nowSec - it).coerceIn(1L, 60L) } ?: 1L
                lastT = nowSec
                history?.add(
                    Point(nowSec, p.cpu, p.gpu, p.edram, p.board, game, intervalSec = interval.toDouble())
                )
                if (resetRequested) {
                    resetRequested = false
                    cachedStats = null
                    cachedGames = null
                    recomputeStats()
                } else if (packets % 30 == 0) {
                    recomputeStats()
                }
                packets++
                _state.value = MonitorState(
                    online = true,
                    starting = false,
                    updatedSec = nowSec,
                    game = game,
                    temps = SensorValues(p.cpu, p.gpu, p.edram, p.board),
                    max = smcMax,
                    stats = cachedStats ?: emptyMap(),
                    games = cachedGames ?: emptyList(),
                    source = MonitorSource.DASHLAUNCH,
                )
                notifyStatus(
                    str(
                        R.string.notif_temps,
                        p.cpu.roundToInt(),
                        p.gpu.roundToInt(),
                        p.edram.roundToInt(),
                        p.board.roundToInt(),
                    ),
                    game,
                    true,
                )
            }
        } catch (_: Exception) {
            _state.value = MonitorState(
                online = false,
                starting = false,
                error = MonitorError.NoConnection,
                source = MonitorSource.DASHLAUNCH,
            )
        } finally {
            runCatching { socket?.close() }
            runCatching { multicast?.release() }
        }
    }

    private fun pollLoop() {
        val prefs = SecurePrefs.get(this)
        var n = 0
        var fails = 0

        while (running) {
            val cycleStart = System.currentTimeMillis()
            var base = prefs.getString("base_url", "") ?: ""
            val isAuto = prefs.getBoolean("auto", false)
            val user = prefs.getString("user", "") ?: ""
            val pass = prefs.getString("pass", "") ?: ""
            val tokenRef = AtomicReference(prefs.getString("token", "") ?: "")

            if (user.isEmpty()) {
                Thread.sleep(POLL_MS)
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
                val memFuture = if (n % 5 == 0) {
                    fetchPool.submit(Callable {
                        NovaClient.getJsonAuth(base, "/memory", user, pass, tokenRef.get(), onNewToken)
                    })
                } else {
                    null
                }
                val titleFuture = if (n % 5 == 0) {
                    fetchPool.submit(Callable {
                        NovaClient.getJsonAuth(base, "/title", user, pass, tokenRef.get(), onNewToken)
                    })
                } else {
                    null
                }
                val smcFuture = if (maxObj == null || n % 60 == 0) {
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

                memFuture?.let { f ->
                    val memResult = getOrNull(f)
                    if (memResult?.first == 200) {
                        val o = JSONObject(memResult.second)
                        val total = o.optLong("total")
                        if (total > 0) {
                            lastMem = MemoryInfo(used = o.optLong("used"), free = o.optLong("free"), total = total)
                        }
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
                        maxObj?.let { saveSmcMax(it) }
                    }
                }

                val nowSec = System.currentTimeMillis() / 1000L
                val point = Point(
                    nowSec, cpu, gpu, memT, caseT, currentGame,
                    intervalSec = POLL_MS / 1000.0
                )
                history?.add(point)
                if (resetRequested) {
                    resetRequested = false
                    cachedStats = null
                    cachedGames = null
                    recomputeStats()
                } else if (n % 30 == 0) {
                    recomputeStats()
                }

                _state.value = MonitorState(
                    online = true,
                    starting = false,
                    updatedSec = nowSec,
                    game = currentGame,
                    temps = SensorValues(cpu, gpu, memT, caseT),
                    max = maxObj,
                    memory = lastMem,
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

            // Um ciclo por segundo: desconta o tempo gasto nas requisições.
            val elapsed = System.currentTimeMillis() - cycleStart
            try {
                Thread.sleep((POLL_MS - elapsed).coerceAtLeast(0L))
            } catch (_: InterruptedException) {
                break
            }
        }
    }
}
