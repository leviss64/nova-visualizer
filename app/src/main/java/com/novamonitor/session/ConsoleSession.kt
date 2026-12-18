package com.novamonitor.session

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import com.novamonitor.R
import com.novamonitor.data.ConsoleDiscovery
import com.novamonitor.data.FtpClient
import com.novamonitor.data.LocalStorage
import com.novamonitor.data.NovaClient
import com.novamonitor.data.SecurePrefs
import com.novamonitor.data.TempbcastSource
import com.novamonitor.service.MonitorService
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** De qual tela veio o último erro, para ele não aparecer na aba errada. */
enum class ErrorScope { CONNECTION, FILES, BACKUP }

/** Estado da conexão com o console (FTP + monitoramento). */
data class ConsoleConn(
    val connected: Boolean = false,
    val ftpConnected: Boolean = false,
    val ftpPaused: Boolean = false,
    val busy: Boolean = false,
    val ip: String = "",
    val error: String? = null,
    val errorScope: ErrorScope? = null,
)

data class FilesState(
    val path: String = "/",
    val items: List<FtpClient.Entry> = emptyList(),
)

/** Progresso de uma transferência/backup/restauração. */
data class ProgressState(
    val title: String,
    val doneBytes: Long = 0,
    val totalBytes: Long = 0,
    val fileIndex: Int = 0,
    val fileCount: Int = 0,
    val current: String = "",
)

data class ProfileItem(val profile: String, val device: String, val path: String)
data class BackupItem(val id: Int, val label: String, val origin: String)
data class ClipboardItem(val path: String, val isDir: Boolean, val isCut: Boolean)

/**
 * Sessão FTP com o Aurora + operações de arquivo e backup.
 *
 * Porta o núcleo do protótipo Nova FTP (já testado no console real) para uma
 * arquitetura reativa: a UI observa StateFlows em vez de receber eventos JSON.
 * Todas as operações de rede rodam num executor de uma thread só (o FTP exige
 * um comando por vez na conexão de controle).
 */
class ConsoleSession(context: Context) {

    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("nova_ftp", Context.MODE_PRIVATE)
    private val secure = SecurePrefs.get(app)
    private val storage = LocalStorage(app)
    private val executor = Executors.newSingleThreadExecutor()

    private var ftp: FtpClient? = null
    @Volatile
    private var currentPath = "/"
    @Volatile private var cancelRequested = false
    private var progressTitle = ""

    val conn = MutableStateFlow(ConsoleConn())
    val files = MutableStateFlow(FilesState())
    val progress = MutableStateFlow<ProgressState?>(null)
    val logs = MutableStateFlow<List<String>>(emptyList())
    val profiles = MutableStateFlow<List<ProfileItem>?>(null)
    val backups = MutableStateFlow<List<BackupItem>?>(null)
    val clipboard = MutableStateFlow<ClipboardItem?>(null)
    val saveFolder = MutableStateFlow(storage.savedFolderName())

    /** Mensagens curtas de sucesso/falha mostradas como snackbar. */
    val messages = MutableStateFlow<String?>(null)

    fun clearMessage() {
        messages.value = null
    }

    // ---- estado / utilidades -------------------------------------------

    fun log(message: String) {
        logs.update { (it + message).takeLast(400) }
    }

    fun clearLogs() {
        logs.value = emptyList()
    }

    /** Grava o registro num arquivo de texto na pasta de salvamento/Download. */
    fun saveLogs() {
        operate {
            val where = storage.saveLog(logs.value.joinToString("\n"))
            log("Log saved to $where")
        }
    }

    /** Guarda a pasta escolhida pelo seletor do Android para downloads/backups. */
    fun setSaveFolder(uri: Uri) {
        try {
            storage.saveFolder(uri)
            saveFolder.value = storage.savedFolderName()
            log("Save folder: ${saveFolder.value ?: uri}")
        } catch (e: Exception) {
            conn.update { it.copy(error = e.message ?: str(R.string.error_folder_access), errorScope = ErrorScope.BACKUP) }
        }
    }

    private fun str(id: Int, vararg args: Any): String =
        if (args.isEmpty()) app.getString(id) else app.getString(id, *args)

    private fun setProgress(done: Long, total: Long, fileIndex: Int, fileCount: Int, current: String) {
        progress.value = ProgressState(progressTitle, done, total, fileIndex, fileCount, current)
    }

    /**
     * Roda [block] na thread do FTP com estado de ocupado e tratamento de erro
     * centralizado. As operações entram numa fila (uma por vez).
     */
    private fun operate(scope: ErrorScope = ErrorScope.FILES, block: () -> Unit) {
        executor.execute {
            cancelRequested = false
            conn.update { it.copy(busy = true, error = null, errorScope = null) }
            try {
                block()
            } catch (e: FtpClient.CancelledException) {
                log("Cancelled.")
            } catch (e: Exception) {
                android.util.Log.w("NovaSession", "operation failed", e)
                log("Error: ${e.message}")
                conn.update {
                    it.copy(
                        error = e.message ?: str(R.string.error_generic),
                        errorScope = scope,
                    )
                }
            } finally {
                progress.value = null
                conn.update { it.copy(busy = false) }
            }
        }
    }

    // ---- credenciais ----------------------------------------------------

    fun hasSavedLogin(): Boolean = !secure.getString("user", "").isNullOrEmpty()
    fun savedIp(): String = secure.getString("ip_input", "auto") ?: "auto"
    fun savedFtpUser(): String = secure.getString("ftp_user", "xboxftp") ?: "xboxftp"
    fun savedFtpPass(): String = secure.getString("ftp_pass", "xboxftp") ?: "xboxftp"
    fun savedNovaUser(): String = secure.getString("user", "xboxhttp") ?: "xboxhttp"
    fun savedNovaPass(): String = secure.getString("pass", "xboxhttp") ?: "xboxhttp"

    // ---- conexão --------------------------------------------------------

    fun connect(
        ipInput: String,
        ftpUser: String,
        ftpPass: String,
        novaUser: String,
        novaPass: String,
        saveCredentials: Boolean,
    ) {
        if (conn.value.busy) return
        conn.update { it.copy(busy = true, error = null) }
        executor.execute {
            try {
                val caps = (app.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager)
                    ?.let { cm -> cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } }
                val method = app.getSharedPreferences("nova_ui", Context.MODE_PRIVATE)
                    .getString("source_method", "nova") ?: "nova"
                if (method == "dashlaunch") {
                    if (caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) != true) {
                        throw Exception(str(R.string.error_no_network))
                    }
                } else if (caps == null) {
                    throw Exception(str(R.string.error_no_network))
                }
                if (method == "dashlaunch") {
                    // Fonte DashLaunch: só escuta o broadcast UDP, sem NOVA/FTP.
                    val ip = if (ipInput.isBlank() || ipInput.equals("auto", ignoreCase = true)) {
                        TempbcastSource.discover(app)
                            ?: throw Exception(str(R.string.error_tempbcast_not_found))
                    } else {
                        ipInput.trim()
                    }
                    prefs.edit().putString(KEY_IP, ip).apply()
                    secure.edit().putString("ip_input", ip).apply()
                    startMonitoring()
                    conn.value = ConsoleConn(
                        connected = true,
                        ftpConnected = false,
                        ftpPaused = false,
                        busy = false,
                        ip = ip,
                    )
                    log("Escutando tempbcast do DashLaunch em $ip (aguardando pacotes)…")
                    return@execute
                }

                val ip = if (ipInput.isBlank() || ipInput.equals("auto", ignoreCase = true)) {
                    ConsoleDiscovery.discover(prefs.getString(KEY_IP, null)) { log(it) }
                        ?: throw Exception(str(R.string.error_console_not_found))
                } else {
                    ipInput.trim()
                }

                // O NOVA responde mesmo com um jogo rodando; o FTP do Aurora,
                // não. Nesse caso a conexão vale para monitorar.
                var novaOk = false
                var playing = false
                try {
                    val base = "http://$ip:9999"
                    val token = NovaClient.authenticate(base, novaUser, novaPass)
                    novaOk = true
                    val (code, body) = NovaClient.getJsonAuth(base, "/title", novaUser, novaPass, token) {}
                    if (code == 200) {
                        val raw = body.trim()
                        val title = if (raw.startsWith("[")) {
                            org.json.JSONArray(raw).optJSONObject(0)
                        } else {
                            org.json.JSONObject(raw)
                        }
                        val path = title?.optString("path", "") ?: ""
                        val tid = title?.optString("titleid", "") ?: ""
                        playing = path.isNotBlank() &&
                            !path.lowercase().contains("aurora") &&
                            !tid.equals("0xFFFE07D1", true)
                    }
                } catch (_: Exception) {
                }

                var client: FtpClient? = null
                var paused = false
                if (playing) {
                    paused = true
                    log(str(R.string.files_game_running))
                } else {
                    try {
                        val c = FtpClient { log(it) }
                        log("Connecting to $ip:21…")
                        c.connect(ip)
                        c.login(ftpUser, ftpPass)
                        c.setBinary()
                        client = c
                        currentPath = c.pwd()
                    } catch (e: Exception) {
                        if (!novaOk) throw e
                        paused = true
                        log("FTP did not answer (${e.message}). Monitoring only.")
                    }
                }
                ftp = client

                prefs.edit().putString(KEY_IP, ip).apply()
                secure.edit()
                    .putString("ip_input", ip)
                    .putString("base_url", "http://$ip:9999")
                    .putBoolean("auto", false)
                    .putString("user", novaUser)
                    .putString("pass", novaPass)
                    .apply()
                if (saveCredentials) {
                    secure.edit().putString("ftp_user", ftpUser).putString("ftp_pass", ftpPass).apply()
                }

                startMonitoring()
                conn.value = ConsoleConn(
                    connected = true,
                    ftpConnected = client != null,
                    ftpPaused = paused,
                    busy = false,
                    ip = ip,
                )
                log("Connected to $ip.")
                if (client != null) listInternal(currentPath)
            } catch (e: Exception) {
                log("Error: ${e.message}")
                conn.update { it.copy(busy = false, error = e.message ?: str(R.string.error_generic), errorScope = ErrorScope.CONNECTION) }
            }
        }
    }

    fun disconnect() {
        // Para o serviço ANTES de qualquer limpeza demorada: o ftp.quit()
        // pode bloquear por segundos e, se o processo morresse nesse meio,
        // o serviço sticky voltava sozinho com a notificação.
        app.stopService(Intent(app, MonitorService::class.java))
        executor.execute {
            runCatching { ftp?.quit() }
            ftp = null
            currentPath = "/"
            files.value = FilesState()
            conn.value = ConsoleConn()
            log("Disconnected.")
        }
    }

    /** Tenta abrir o FTP de novo (ex.: depois que o jogo fechou e o Aurora voltou). */
    fun retryFtp() {
        executor.execute {
            val ip = conn.value.ip
            if (ip.isEmpty()) return@execute
            val user = secure.getString("ftp_user", "xboxftp") ?: "xboxftp"
            val pass = secure.getString("ftp_pass", "xboxftp") ?: "xboxftp"
            try {
                conn.update { it.copy(busy = true, error = null) }
                val c = FtpClient { log(it) }
                c.connect(ip)
                c.login(user, pass)
                c.setBinary()
                ftp = c
                currentPath = c.pwd()
                conn.update { it.copy(ftpConnected = true, ftpPaused = false, busy = false) }
                listInternal(currentPath)
            } catch (e: Exception) {
                conn.update { it.copy(busy = false, error = e.message ?: str(R.string.error_no_response), errorScope = ErrorScope.FILES) }
            }
        }
    }

    /** Desconecta e apaga as credenciais salvas. */
    fun logout() {
        secure.edit().clear().apply()
        disconnect()
    }

    private fun startMonitoring() {
        if (!app.getSharedPreferences("nova_ui", Context.MODE_PRIVATE)
                .getBoolean("monitor_notifications", true)
        ) return
        ContextCompat.startForegroundService(
            app,
            Intent(app, MonitorService::class.java),
        )
    }

    /** Liga/desliga o monitoramento (a notificação de serviço é obrigatória). */
    fun setMonitoringEnabled(enabled: Boolean) {
        if (!enabled) {
            app.stopService(Intent(app, MonitorService::class.java))
        } else if (conn.value.connected) {
            startMonitoring()
        }
    }

    /**
     * O Aurora pausa o FTP enquanto um jogo roda. Ao entrar num jogo,
     * fechamos a conexão; ao voltar ao Dashboard, tentamos reconectar.
     */
    fun onGameChanged(playing: Boolean) {
        // No modo DashLaunch não existe FTP para pausar.
        if (app.getSharedPreferences("nova_ui", Context.MODE_PRIVATE)
                .getString("source_method", "nova") == "dashlaunch"
        ) return
        if (playing) {
            if (conn.value.ftpPaused) return
            executor.execute {
                runCatching { ftp?.quit() }
                ftp = null
                currentPath = "/"
                files.value = FilesState()
                conn.update { it.copy(ftpConnected = false, ftpPaused = true) }
                log("Game running: FTP paused.")
            }
        } else if (conn.value.ftpPaused) {
            retryFtp()
        }
    }

    // ---- navegação / listagem -------------------------------------------

    fun list(path: String) = operate { withReconnect { listInternal(path) } }

    fun refresh() = list(currentPath)

    fun goUp() {
        // Usa o caminho que a UI mostra (StateFlow, thread-safe) em vez do
        // campo interno, e descarta barra final: o servidor do Aurora
        // responde PWD como "/Hdd1/Content/".
        val path = files.value.path.let { if (it.length > 1) it.trimEnd('/') else it }
        val parent = if (path == "/") "/" else {
            path.substringBeforeLast('/').ifEmpty { "/" }
        }
        android.util.Log.d("NovaSession", "goUp: ui=$path parent=$parent")
        list(parent)
    }

    private fun listInternal(path: String) {
        val client = ftp ?: throw Exception(str(R.string.error_not_connected))
        client.cwd(path)
        // O PWD do servidor do Aurora vem com barra no final ("/Hdd1/Content/");
        // normaliza para o caminho não ter barra sobrando (exceto a raiz).
        currentPath = client.pwd().let { p -> if (p.length > 1) p.trimEnd('/') else p }
        val entries = client.list()
            .sortedWith(
                compareByDescending<FtpClient.Entry> { it.isDirectory }
                    .thenBy { it.name.lowercase() }
            )
        android.util.Log.d("NovaSession", "listInternal($path) => $currentPath, ${entries.size} entries")
        files.value = FilesState(currentPath, entries)
    }

    // ---- operações de arquivo -------------------------------------------

    fun download(entry: FtpClient.Entry) {
        operate { withReconnect { downloadInternal(joinPath(currentPath, entry.name)) } }
    }

    fun newFolder(name: String) {
        if (name.isBlank()) return
        operate {
            withReconnect {
                val client = ftp ?: throw Exception(str(R.string.error_not_connected))
                client.makeDirectory(joinPath(currentPath, name.trim()))
                listInternal(currentPath)
            }
        }
    }

    fun rename(path: String, newName: String) {
        if (newName.isBlank()) return
        operate {
            withReconnect {
                val client = ftp ?: throw Exception(str(R.string.error_not_connected))
                val parent = path.substringBeforeLast('/', "")
                client.rename(path, joinPath(parent.ifEmpty { "/" }, newName.trim()))
                listInternal(currentPath)
            }
        }
    }

    fun delete(path: String, isDir: Boolean) {
        val name = path.substringAfterLast('/')
        operate {
            try {
                withReconnect {
                    val client = ftp ?: throw Exception(str(R.string.error_not_connected))
                    deleteRecursive(client, path, isDir)
                    listInternal(currentPath)
                }
                messages.value = str(R.string.deleted_ok, name)
            } catch (e: Exception) {
                messages.value = str(R.string.delete_failed, e.message ?: "")
                throw e
            }
        }
    }

    fun copyToClipboard(path: String, isDir: Boolean, cut: Boolean) {
        clipboard.value = ClipboardItem(path, isDir, cut)
        log(if (cut) "Marked to move: $path" else "Copied: $path")
    }

    /** Cola o item recortado/copiado na pasta atual. */
    fun paste() {
        val clip = clipboard.value ?: return
        val destDir = currentPath
        operate {
            withReconnect {
                val client = ftp ?: throw Exception(str(R.string.error_not_connected))
                val dest = joinPath(destDir, clip.path.substringAfterLast('/'))
                log("Pasting ${clip.path} → $dest")
                if (clip.isCut) {
                    try {
                        client.rename(clip.path, dest)
                    } catch (e: Exception) {
                        log("Direct rename refused (${e.message}); copying and deleting the source…")
                        copyRecursive(client, clip.path, dest, clip.isDir)
                        deleteRecursive(client, clip.path, clip.isDir)
                    }
                } else {
                    copyRecursive(client, clip.path, dest, clip.isDir)
                }
                clipboard.value = null
                listInternal(currentPath)
            }
        }
    }

    /** Envia arquivos escolhidos no seletor do Android para a pasta atual. */
    fun upload(uris: List<Uri>) {
        if (uris.isEmpty()) return
        progressTitle = str(R.string.transfer_uploading)
        operate {
            withReconnect {
                val client = ftp ?: throw Exception(str(R.string.error_not_connected))
                var count = 0
                for ((index, uri) in uris.withIndex()) {
                    if (cancelRequested) throw FtpClient.CancelledException()
                    val name = displayName(uri) ?: "upload-${index + 1}"
                    val size = sizeOf(uri)
                    setProgress(0, size, index, uris.size, name)
                    val input = app.contentResolver.openInputStream(uri)
                        ?: throw Exception("Could not read $name")
                    input.use {
                        client.upload(
                            it,
                            joinPath(currentPath, name),
                            onProgress = { done -> setProgress(done, size, index, uris.size, name) },
                            shouldContinue = { !cancelRequested },
                        )
                    }
                    count++
                }
                log(str(R.string.upload_done, count))
                listInternal(currentPath)
            }
        }
    }

    private fun displayName(uri: Uri): String? =
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun sizeOf(uri: Uri): Long =
        app.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L } ?: 0L

    fun cancel() {
        cancelRequested = true
        log("Cancellation requested…")
    }

    // ---- backup ---------------------------------------------------------

    fun findProfiles() {
        profiles.value = null
        operate(ErrorScope.BACKUP) {
            withReconnect {
                val client = ftp ?: throw Exception(str(R.string.error_not_connected))
                log("Looking for profiles on the devices…")
                client.cwd("/")
                val devices = client.list().filter { it.isDirectory }
                val found = mutableListOf<ProfileItem>()
                for (device in devices) {
                    val contentPath = "/${device.name}/Content"
                    val entries = try {
                        client.cwd(contentPath)
                        client.list().filter { it.isDirectory }
                    } catch (_: Exception) {
                        continue
                    }
                    for (profile in entries) {
                        val name = profile.name
                        if (name.matches(Regex("[0-9A-Fa-f]{16}")) && name.any { it != '0' }) {
                            found.add(ProfileItem(name, device.name, "$contentPath/$name"))
                            log("Profile found: $contentPath/$name")
                        }
                    }
                }
                client.cwd(currentPath)
                if (found.isEmpty()) throw Exception(str(R.string.error_no_profiles))
                profiles.value = found
            }
        }
    }

    fun startBackups(paths: List<String>) {
        if (paths.isEmpty()) return
        progressTitle = str(R.string.backup_progress_title)
        operate(ErrorScope.BACKUP) {
            try {
                withReconnect {
                    for ((index, path) in paths.withIndex()) {
                        if (cancelRequested) throw FtpClient.CancelledException()
                        if (paths.size > 1) log("Backup ${index + 1}/${paths.size}: $path")
                        backupInternal(path)
                    }
                }
                log(str(R.string.backup_done))
                // A lista de backups na tela é atualizada sozinha.
                collectBackups()
                backups.value = foundBackups.map { BackupItem(it.id, it.label, it.origin) }
            } catch (e: FtpClient.CancelledException) {
                log("Backup cancelled. Files already downloaded stayed in the backup folder.")
                runCatching { ftp?.reconnect() }
            }
        }
    }

    private fun scanBackup(client: FtpClient, dir: String, base: String, out: MutableList<BackupFile>) {
        client.cwd(dir)
        for (entry in client.list()) {
            val path = joinPath(dir, entry.name)
            if (entry.isDirectory) {
                scanBackup(client, path, base, out)
            } else {
                out.add(BackupFile(path, path.removePrefix("$base/"), entry.size.coerceAtLeast(0)))
            }
        }
    }

    private fun backupInternal(profilePath: String) {
        val client = ftp ?: throw Exception(str(R.string.error_not_connected))
        val profile = profilePath.substringAfterLast('/')
        log("Mapping $profilePath…")
        val files = mutableListOf<BackupFile>()
        scanBackup(client, profilePath, profilePath, files)
        val totalBytes = files.sumOf { it.size }
        log("Backup of $profile: ${files.size} files, $totalBytes bytes.")

        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val backupName = "NovaFTP-Backup-$stamp"
        val dest = LocalStorage(app).BackupDestination(backupName, profile)
        log("Destination: ${dest.description}")

        val manifest = StringBuilder()
        manifest.appendLine("# Backup Nova FTP — profile $profile")
        manifest.appendLine("# Console origin: $profilePath")
        manifest.appendLine("# Date: ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())}")
        manifest.appendLine("# Format: sha256  size  path")

        // Arquivos já salvos em backups anteriores desta origem são pulados.
        collectBackups()
        val alreadySaved = mutableMapOf<String, Triple<String, Long, FoundBackup>>()
        for (existing in foundBackups.filter { it.origin == profilePath }) {
            for (line in existing.manifestText.lineSequence()) {
                if (line.isBlank() || line.startsWith("#")) continue
                val parts = line.split(Regex("\\s+"), limit = 3)
                if (parts.size == 3) {
                    alreadySaved[parts[2]] = Triple(parts[0], parts[1].toLongOrNull() ?: -1, existing)
                }
            }
        }

        var doneBytes = 0L
        var ok = 0
        var skipped = 0
        val failures = mutableListOf<String>()
        for ((index, file) in files.withIndex()) {
            if (cancelRequested) throw FtpClient.CancelledException()
            setProgress(doneBytes, totalBytes, index, files.size, file.relativePath)
            val previous = alreadySaved[file.relativePath]
            if (previous != null && previous.second == file.size &&
                previous.third.fileSize(file.relativePath) == file.size
            ) {
                skipped++
                ok++
                doneBytes += file.size
                manifest.appendLine("${previous.first}  ${file.size}  ${file.relativePath}")
                log("Already saved, skipping: ${file.relativePath}")
                continue
            }
            var discard: () -> Unit = {}
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                val (rawOut, reopen, discardFile) = dest.open(file.relativePath)
                discard = discardFile
                val written = rawOut.use { out ->
                    val hashingOut = object : java.io.FilterOutputStream(out) {
                        override fun write(b: ByteArray, off: Int, len: Int) {
                            digest.update(b, off, len)
                            super.write(b, off, len)
                        }
                    }
                    client.download(
                        file.remotePath, hashingOut,
                        { partial -> setProgress(doneBytes + partial, totalBytes, index, files.size, file.relativePath) },
                        { !cancelRequested },
                    )
                }
                val originalHash = digest.digest().joinToString("") { "%02x".format(it) }
                val savedHash = storage.sha256Of(reopen())
                if (savedHash == originalHash) {
                    ok++
                    manifest.appendLine("$originalHash  $written  ${file.relativePath}")
                } else {
                    discard()
                    failures.add("${file.relativePath} (hash mismatch)")
                    manifest.appendLine("# FAILED hash mismatch: ${file.relativePath}")
                    log("HASH MISMATCH: ${file.relativePath}")
                }
                doneBytes += written
            } catch (e: FtpClient.CancelledException) {
                throw e
            } catch (e: Exception) {
                runCatching { discard() }
                failures.add("${file.relativePath} (${e.message})")
                manifest.appendLine("# FAILED: ${file.relativePath} — ${e.message}")
                log("Failed: ${file.relativePath} — ${e.message}")
            }
        }
        setProgress(totalBytes, totalBytes, files.size, files.size, "Done")

        runCatching {
            val (manifestOut, _, _) = dest.open("_backup-manifest.txt")
            manifestOut.use { it.write(manifest.toString().toByteArray(Charsets.UTF_8)) }
        }

        log("Backup finished: $ok of ${files.size} files verified (hash checked)" +
            if (skipped > 0) ", $skipped already saved and skipped." else ".")
        if (failures.isNotEmpty()) {
            log("Failures (${failures.size}):")
            failures.forEach { log("  - $it") }
        }
        log("Stored at: ${dest.description}")
        client.cwd(currentPath)
    }

    // ---- backups guardados no celular -----------------------------------

    private inner class FoundBackup(
        val id: Int,
        val label: String,
        val origin: String,
        val manifestText: String,
        val openFile: (String) -> InputStream?,
        val fileSize: (String) -> Long?,
        val deleteAll: () -> Int,
    )

    private val foundBackups = mutableListOf<FoundBackup>()

    fun findBackups() {
        backups.value = null
        operate(ErrorScope.BACKUP) {
            log("Looking for backups…")
            collectBackups()
            if (foundBackups.isEmpty()) throw Exception(str(R.string.error_no_backups))
            backups.value = foundBackups.map { BackupItem(it.id, it.label, it.origin) }
        }
    }

    private fun collectBackups() {
        foundBackups.clear()
        scanDownloadBackups()
        scanChosenFolderBackups()
    }

    private fun manifestOrigin(text: String): String? =
        text.lineSequence()
            .firstOrNull { it.startsWith("# Origem no console:") || it.startsWith("# Console origin:") }
            ?.substringAfter(":")?.trim()

    private fun scanDownloadBackups() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val resolver = app.contentResolver
        val projection = arrayOf(
            android.provider.MediaStore.Downloads._ID,
            android.provider.MediaStore.Downloads.DISPLAY_NAME,
            android.provider.MediaStore.Downloads.RELATIVE_PATH,
        )
        val selection = "${android.provider.MediaStore.Downloads.DISPLAY_NAME} = ? AND " +
            "${android.provider.MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
        for (pattern in listOf(
            "Download/Nova_Backup/profile-save/NovaFTP-Backup-%",
            "Download/NovaFTP-Backup-%",
        )) {
            val args = arrayOf("_backup-manifest.txt", pattern)
            resolver.query(
                android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val relativeDir = cursor.getString(2)?.trimEnd('/') ?: continue
                    val uri = android.content.ContentUris.withAppendedId(
                        android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, id
                    )
                    val text = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: continue
                    val origin = manifestOrigin(text) ?: continue
                    val label = relativeDir.removePrefix("Download/")
                    foundBackups.add(
                        FoundBackup(
                            foundBackups.size, label, origin, text,
                            { rel -> storage.openDownloadFile(relativeDir, rel) },
                            { rel -> storage.downloadFileSize(relativeDir, rel) },
                            { storage.deleteDownloadBackup(relativeDir) },
                        )
                    )
                    log("Backup found: $label → $origin")
                }
            }
        }
    }

    private fun scanChosenFolderBackups() {
        val folderUri = storage.savedFolderUri() ?: return
        val tree = androidx.documentfile.provider.DocumentFile.fromTreeUri(app, folderUri) ?: return
        val resolver = app.contentResolver
        val roots = mutableListOf<androidx.documentfile.provider.DocumentFile>()
        tree.findFile("Nova_Backup")?.findFile("profile-save")?.let { roots.add(it) }
        roots.add(tree)
        for (root in roots) {
            for (backupDir in root.listFiles().filter {
                it.isDirectory && (it.name?.startsWith("NovaFTP-Backup-") == true)
            }) {
                for (profileDir in backupDir.listFiles().filter { it.isDirectory }) {
                    val manifest = profileDir.findFile("_backup-manifest.txt") ?: continue
                    val text = resolver.openInputStream(manifest.uri)
                        ?.bufferedReader()?.use { it.readText() } ?: continue
                    val origin = manifestOrigin(text) ?: continue
                    val label = "${backupDir.name}/${profileDir.name}"
                    fun locate(relativePath: String): androidx.documentfile.provider.DocumentFile? {
                        var dir: androidx.documentfile.provider.DocumentFile = profileDir
                        val parts = relativePath.split('/')
                        for (part in parts.dropLast(1)) {
                            dir = dir.findFile(part) ?: return null
                        }
                        return dir.findFile(parts.last())
                    }
                    foundBackups.add(
                        FoundBackup(
                            foundBackups.size, label, origin, text,
                            { rel -> locate(rel)?.let { resolver.openInputStream(it.uri) } },
                            { rel -> locate(rel)?.length() },
                            {
                                fun deleteTree(doc: androidx.documentfile.provider.DocumentFile): Int {
                                    var n = 0
                                    if (doc.isDirectory) doc.listFiles().forEach { n += deleteTree(it) }
                                    if (doc.delete()) n++
                                    return n
                                }
                                deleteTree(profileDir)
                            },
                        )
                    )
                    log("Backup found: $label → $origin")
                }
            }
        }
    }

    fun deleteBackup(id: Int) {
        operate(ErrorScope.BACKUP) {
            try {
                val backup = foundBackups.firstOrNull { it.id == id }
                    ?: throw Exception(str(R.string.error_backup_not_found))
                val removed = backup.deleteAll()
                log("Backup deleted: ${backup.label} ($removed files).")
                collectBackups()
                backups.value = foundBackups.map { BackupItem(it.id, it.label, it.origin) }
                messages.value = str(R.string.deleted_ok, backup.label)
            } catch (e: Exception) {
                messages.value = str(R.string.delete_failed, e.message ?: "")
                throw e
            }
        }
    }

    fun restoreBackup(id: Int) {
        progressTitle = str(R.string.restore_progress_title)
        operate(ErrorScope.BACKUP) {
            val backup = foundBackups.firstOrNull { it.id == id }
                ?: throw Exception(str(R.string.error_backup_not_found))
            try {
                withReconnect { restoreInternal(backup) }
                log(str(R.string.restore_done))
            } catch (e: FtpClient.CancelledException) {
                log("Restore cancelled. Files already sent stayed on the console.")
                runCatching { ftp?.reconnect() }
            }
        }
    }

    private fun restoreInternal(backup: FoundBackup) {
        val client = ftp ?: throw Exception(str(R.string.error_not_connected))
        val entries = backup.manifestText.lineSequence()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .mapNotNull { line ->
                val parts = line.split(Regex("\\s+"), limit = 3)
                if (parts.size == 3) RestoreEntry(parts[0], parts[1].toLongOrNull() ?: 0, parts[2]) else null
            }
            .toList()
        val totalBytes = entries.sumOf { it.size } * 2
        log("Restoring ${backup.label}: ${entries.size} files to ${backup.origin}")

        var doneBytes = 0L
        var ok = 0
        val failures = mutableListOf<String>()
        for ((index, entry) in entries.withIndex()) {
            if (cancelRequested) throw FtpClient.CancelledException()
            setProgress(doneBytes, totalBytes, index, entries.size, entry.relativePath)
            try {
                val localHash = backup.openFile(entry.relativePath)?.let { storage.sha256Of(it) }
                    ?: throw Exception("file not found on the phone")
                if (localHash != entry.hash) {
                    throw Exception("local hash does not match the manifest; not sent")
                }
                val remotePath = joinPath(backup.origin, entry.relativePath)
                ensureRemoteDirs(client, remotePath.substringBeforeLast('/'))
                val input = backup.openFile(entry.relativePath)
                    ?: throw Exception("file not found on the phone")
                input.use {
                    client.upload(
                        it, remotePath,
                        { partial -> setProgress(doneBytes + partial, totalBytes, index, entries.size, entry.relativePath) },
                        { !cancelRequested },
                    )
                }
                doneBytes += entry.size
                // Verificação: baixa de volta só para o hash.
                try {
                    val digest = MessageDigest.getInstance("SHA-256")
                    val sink = object : OutputStream() {
                        override fun write(b: Int) {
                            digest.update(b.toByte())
                        }

                        override fun write(b: ByteArray, off: Int, len: Int) {
                            digest.update(b, off, len)
                        }
                    }
                    client.download(
                        remotePath, sink,
                        { partial -> setProgress(doneBytes + partial, totalBytes, index, entries.size, entry.relativePath) },
                        { !cancelRequested },
                    )
                    val remoteHash = digest.digest().joinToString("") { "%02x".format(it) }
                    if (remoteHash != entry.hash) {
                        throw Exception("hash on the console does not match after sending")
                    }
                    ok++
                } catch (e: FtpClient.CancelledException) {
                    throw e
                } catch (e: Exception) {
                    log("Sent, but could not verify ${entry.relativePath}: ${e.message}")
                    ok++
                }
                doneBytes += entry.size
            } catch (e: FtpClient.CancelledException) {
                throw e
            } catch (e: Exception) {
                failures.add("${entry.relativePath} (${e.message})")
                log("Failed: ${entry.relativePath} — ${e.message}")
                doneBytes += entry.size * 2
            }
        }
        setProgress(totalBytes, totalBytes, entries.size, entries.size, "Done")
        log("Restore finished: $ok of ${entries.size} files in ${backup.origin}.")
        if (failures.isNotEmpty()) {
            log("Failures (${failures.size}):")
            failures.forEach { log("  - $it") }
        }
        client.cwd(currentPath)
    }

    private fun ensureRemoteDirs(client: FtpClient, dirPath: String) {
        var current = ""
        for (part in dirPath.trim('/').split('/')) {
            current += "/$part"
            runCatching { client.makeDirectory(current) }
        }
    }

    // ---- download -------------------------------------------------------

    private fun downloadInternal(remotePath: String) {
        val client = ftp ?: throw Exception(str(R.string.error_not_connected))
        val name = remotePath.substringAfterLast('/')
        log("Downloading $remotePath…")
        progressTitle = str(R.string.transfer_downloading)
        setProgress(0, 0, 0, 1, name)

        val handle = storage.openDownload(name)
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = handle.out.use { rawOut ->
            val hashingOut = object : java.io.FilterOutputStream(rawOut) {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    digest.update(b, off, len)
                    super.write(b, off, len)
                }
            }
            client.download(
                remotePath, hashingOut,
                onProgress = { total -> setProgress(total, 0, 0, 1, name) },
                shouldContinue = { !cancelRequested },
            )
        }
        storage.finishDownload(handle)
        val sha = digest.digest().joinToString("") { "%02x".format(it) }
        log("Saved ${handle.displayPath} ($bytes bytes, sha256 ${sha.take(12)}…).")
    }

    // ---- internos -------------------------------------------------------

    private fun joinPath(dir: String, name: String): String =
        (if (dir.endsWith("/")) dir else "$dir/") + name

    /**
     * Copia arquivo ou pasta dentro do console. O FTP não tem cópia no
     * servidor, então cada arquivo desce para um temporário no celular e
     * sobe de novo para o destino.
     */
    private fun copyRecursive(client: FtpClient, source: String, dest: String, isDir: Boolean) {
        if (!isDir) {
            val temp = File.createTempFile("novamonitor-", ".tmp", app.cacheDir)
            try {
                FileOutputStream(temp).use { client.download(source, it) }
                FileInputStream(temp).use { client.upload(it, dest) }
            } finally {
                temp.delete()
            }
            return
        }
        runCatching { client.makeDirectory(dest) }
        client.cwd(source)
        val entries = client.list()
        for (entry in entries) {
            copyRecursive(client, joinPath(source, entry.name), joinPath(dest, entry.name), entry.isDirectory)
        }
        client.cwd(currentPath)
    }

    private fun deleteRecursive(client: FtpClient, path: String, isDir: Boolean) {
        if (!isDir) {
            client.deleteFile(path)
            return
        }
        client.cwd(path)
        val entries = client.list()
        for (entry in entries) {
            deleteRecursive(client, joinPath(path, entry.name), entry.isDirectory)
        }
        client.cwd(currentPath)
        client.removeDirectory(path)
    }

    /**
     * Executa [block] e, se a conexão cair no meio (o servidor do Aurora
     * encerra a conexão de controle sem avisar em alguns comandos),
     * reconecta uma vez e tenta de novo.
     */
    private fun <T> withReconnect(block: () -> T): T {
        return try {
            block()
        } catch (e: IOException) {
            val client = ftp ?: throw e
            log("Connection dropped (${e.message}). Reconnecting…")
            client.reconnect()
            runCatching { client.cwd(currentPath) }
            block()
        }
    }

    private data class BackupFile(val remotePath: String, val relativePath: String, val size: Long)
    private data class RestoreEntry(val hash: String, val size: Long, val relativePath: String)

    companion object {
        private const val KEY_IP = "last_ip"
    }
}
