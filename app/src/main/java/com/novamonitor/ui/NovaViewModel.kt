package com.novamonitor.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.novamonitor.R
import com.novamonitor.data.HistorySnapshot
import com.novamonitor.data.UiSettings
import com.novamonitor.data.UpdateChecker
import com.novamonitor.data.UpdateInfo
import com.novamonitor.model.Sensor
import com.novamonitor.service.MonitorService
import com.novamonitor.session.ConsoleSession
import com.novamonitor.ui.onboarding.Onboarding
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Estado da verificação/instalação de atualização. */
data class UpdateUi(
    val checking: Boolean = false,
    val checked: Boolean = false,
    val manualChecked: Boolean = false,
    val info: UpdateInfo? = null,
    val error: String? = null,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val ready: File? = null,
)

/**
 * ViewModel único do app: junta a sessão FTP ([ConsoleSession]), o estado do
 * monitoramento ([MonitorService]) e as preferências de interface.
 */
class NovaViewModel(app: Application) : AndroidViewModel(app) {

    val session = ConsoleSession(app)
    private val ui = UiSettings(app)

    val monitorState = MonitorService.state
    val themeMode = ui.themeMode
    val palette = ui.palette
    val amoled = ui.amoled
    val notifications = ui.notifications
    val autoUpdate = ui.autoUpdate
    val dockLabels = ui.dockLabels
    val motion = ui.motion
    val sourceMethod = ui.sourceMethod
    val sensorTargets = ui.targets
    val unit = ui.unit
    val lang = ui.lang
    val historyWindow = ui.historyWindow

    val conn = session.conn
    val files = session.files
    val progress = session.progress
    val logs = session.logs
    val profiles = session.profiles
    val backups = session.backups
    val clipboard = session.clipboard
    val saveFolder = session.saveFolder

    private val _history = MutableStateFlow<HistorySnapshot?>(null)
    val history = _history.asStateFlow()

    private val _historyEnd = MutableStateFlow(0L)
    val historyEnd = _historyEnd.asStateFlow()

    private var historyJob: Job? = null

    private val _cockpit = MutableStateFlow(false)
    val cockpit = _cockpit.asStateFlow()

    private val currentVersion: String = runCatching {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName
    }.getOrNull() ?: "0"

    private val _update = MutableStateFlow(UpdateUi())
    val update = _update.asStateFlow()

    fun setCockpit(value: Boolean) {
        _cockpit.value = value
    }

    /** Busca a release mais nova no GitHub (silencioso no boot). */
    fun checkUpdate(manual: Boolean = false) {
        val state = _update.value
        if (state.checking || state.downloading) return
        _update.update { it.copy(checking = true, error = null, manualChecked = manual) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val info = UpdateChecker.latest()
                    if (Onboarding.compareVersions(info.version, currentVersion) > 0) info else null
                }
            }
            result.onSuccess { info ->
                _update.update { it.copy(checking = false, checked = true, info = info) }
            }.onFailure { e ->
                _update.update { it.copy(checking = false, checked = true, error = e.message ?: "Error") }
            }
        }
    }

    fun downloadUpdate() {
        val info = _update.value.info ?: return
        if (_update.value.downloading) return
        _update.update { it.copy(downloading = true, progress = 0f, error = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(getApplication<Application>().cacheDir, "updates").apply { mkdirs() }
                    val file = File(dir, "nova-visualizer-${info.version}.apk")
                    UpdateChecker.download(info.apkUrl, file) { p ->
                        _update.update { it.copy(progress = p) }
                    }
                    file
                }
            }
            result.onSuccess { file ->
                _update.update { it.copy(downloading = false, progress = 1f, ready = file) }
            }.onFailure { e ->
                _update.update { it.copy(downloading = false, error = e.message) }
            }
        }
    }

    fun installUpdate() {
        val file = _update.value.ready ?: return
        UpdateChecker.install(getApplication(), file)
    }

    private val _welcomeRequested = MutableStateFlow(false)
    val welcomeRequested = _welcomeRequested.asStateFlow()

    fun requestWelcome() {
        _welcomeRequested.value = true
    }

    fun consumeWelcome() {
        _welcomeRequested.value = false
    }

    init {
        // Entrada automática quando já existe login salvo.
        if (session.hasSavedLogin()) {
            session.connect(
                session.savedIp(),
                session.savedFtpUser(),
                session.savedFtpPass(),
                session.savedNovaUser(),
                session.savedNovaPass(),
                saveCredentials = true,
            )
        }
        // Pausa o FTP enquanto um jogo roda e reconecta ao voltar ao Dashboard.
        viewModelScope.launch {
            MonitorService.state
                .map { it.game }
                .distinctUntilChanged()
                .collect { game ->
                    session.onGameChanged(game.isNotEmpty() && game != "Dashboard")
                }
        }
        // Confere atualização no repositório ao abrir (se a opção estiver ligada).
        if (ui.autoUpdate.value) checkUpdate()
    }

    fun connect(ip: String, ftpUser: String, ftpPass: String, novaUser: String, novaPass: String, save: Boolean) =
        session.connect(ip, ftpUser, ftpPass, novaUser, novaPass, save)

    fun disconnect() = session.disconnect()

    fun logout() {
        session.logout()
        _history.value = null
        _historyEnd.value = 0L
    }

    fun setSaveFolder(uri: Uri) = session.setSaveFolder(uri)

    fun clearLogs() = session.clearLogs()

    fun cancel() = session.cancel()

    fun setThemeMode(value: String) = ui.setThemeMode(value)

    fun setPalette(value: String) = ui.setPalette(value)

    fun setAmoled(value: Boolean) = ui.setAmoled(value)

    fun setNotifications(value: Boolean) {
        ui.setNotifications(value)
        session.setMonitoringEnabled(value)
    }

    fun setAutoUpdate(value: Boolean) {
        ui.setAutoUpdate(value)
        if (value && _update.value.info == null && !_update.value.checking) checkUpdate()
    }

    fun setDockLabels(value: Boolean) = ui.setDockLabels(value)

    fun setMotion(value: String) = ui.setMotion(value)

    /** Troca a fonte do monitoramento (vale na próxima conexão). */
    fun setSourceMethod(value: String) = ui.setSourceMethod(value)

    /** Alvo de temperatura do componente (só no app, não no console). */
    fun setSensorTarget(sensor: Sensor, value: Double?) = ui.setTarget(sensor, value)


    /** Apaga o ranking de jogos mantendo o histórico de temperaturas. */
    fun clearGames() {
        MonitorService.clearGames()
        session.messages.value = getApplication<Application>().getString(R.string.games_cleared)
    }

    fun setUnit(value: String) = ui.setUnit(value)

    fun setLang(value: String?) = ui.setLang(value)

    fun setHistoryWindow(value: Long) {
        ui.setHistoryWindow(value)
        loadHistory()
    }

    /** Apaga o histórico de temperaturas (com confirmação na tela). */
    fun clearHistory() {
        MonitorService.clearHistory()
        _history.value = null
        session.messages.value = getApplication<Application>().getString(R.string.history_cleared)
    }

    fun loadHistory() {
        val store = MonitorService.historyStore() ?: return
        val win = historyWindow.value
        val end = _historyEnd.value
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                store.queryHistory(win, end, 0, 1200)
            }
            _history.value = snapshot
        }
    }

    /** Anda [deltaSec] segundos no gráfico (negativo = para o passado). */
    fun panHistory(deltaSec: Long) {
        val snapshot = _history.value ?: return
        val now = snapshot.now
        val win = historyWindow.value
        val base = if (_historyEnd.value == 0L) now else _historyEnd.value
        // Não passa do ponto mais antigo: a janela ainda mostra o primeiro ponto.
        val oldest = (snapshot.first + win).coerceAtMost(now)
        val next = (base + deltaSec).coerceIn(oldest, now)
        _historyEnd.value = if (next >= now - 1) 0L else next
        loadHistory()
    }

    /** Anda meia janela para trás/adiante no gráfico. */
    fun shiftHistory(direction: Int) {
        panHistory(direction * (historyWindow.value / 2))
    }

    fun goLive() {
        _historyEnd.value = 0L
        loadHistory()
    }
}
