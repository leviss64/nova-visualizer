package com.novamonitor

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.novamonitor.data.NovaClient
import com.novamonitor.data.SecurePrefs
import com.novamonitor.service.MonitorService
import com.novamonitor.ui.HTML_UI
import org.json.JSONObject
import java.util.Locale

/**
 * Tela única do app: uma WebView com a interface em [HTML_UI].
 *
 * A UI (HTML/CSS/JS) mora em `ui/HtmlUi.kt` e fala com o Android pela ponte
 * [AppBridge] (`AndroidApp` no JavaScript). A coleta em si vive no
 * [MonitorService]; a rede, em [NovaClient]; o histórico, em HistoryStore.
 */
class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private lateinit var container: FrameLayout
    private var themeMode: String = "system"
    private var isFullscreen = false
    private val uiPrefs by lazy { getSharedPreferences("nova_ui", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
        }

        themeMode = uiPrefs.getString("theme_mode", "system") ?: "system"

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            addJavascriptInterface(AppBridge(), "AndroidApp")
            loadDataWithBaseURL("http://localhost/", HTML_UI, "text/html", "UTF-8", null)
        }
        // O conteúdo vive num container, não direto na janela. No Android 15
        // o sistema impõe edge-to-edge para apps com targetSdk 35 e ignora
        // setDecorFitsSystemWindows(true) — a janela sozinha não empurra o
        // HTML para baixo da barra de status. Com fitsSystemWindows=true, o
        // container recebe os insets (altura da barra de status e da barra
        // de navegação) como padding, e a WebView — que ignora padding na
        // própria view — ocupa só a área visível restante. Quando as barras
        // são escondidas (tela cheia), os insets viram 0 e o conteúdo
        // expande sozinho para a tela toda.
        container = FrameLayout(this).apply {
            fitsSystemWindows = true
        }
        container.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        WindowCompat.setDecorFitsSystemWindows(window, true)
        setContentView(container)
        applyThemeColors()

        val prefs = SecurePrefs.get(this)
        if (prefs.getString("user", "")!!.isNotEmpty()) {
            startMonitorService()
        }
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }

    /** Tema efetivo: o modo salvo (claro/escuro) ou o do sistema. */
    private fun isDarkTheme(): Boolean = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }

    /** Aplica o tema ao lado Android: o fundo do container é o que aparece
     * atrás da barra de status, e a cor dos ícones dela segue o tema. */
    private fun applyThemeColors() {
        val dark = isDarkTheme()
        container.setBackgroundColor(Color.parseColor(if (dark) "#111712" else "#f1f4ee"))
        window.statusBarColor = Color.parseColor(if (dark) "#111712" else "#f1f4ee")
        WindowInsetsControllerCompat(window, window.decorView)
            .isAppearanceLightStatusBars = !dark
    }

    private fun startMonitorService() {
        val intent = Intent(this, MonitorService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    inner class AppBridge {
        @JavascriptInterface
        fun getConfig(): String {
            val p = SecurePrefs.get(this@MainActivity)
            return JSONObject().apply {
                put("ip", p.getString("ip_input", "auto"))
                put("user", p.getString("user", ""))
                put("logged", p.getString("user", "")!!.isNotEmpty())
                put("theme", themeMode)
                put("dark", isDarkTheme())
            }.toString()
        }

        @JavascriptInterface
        fun setThemeMode(mode: String): Boolean {
            themeMode = if (mode == "light" || mode == "dark") mode else "system"
            uiPrefs.edit().putString("theme_mode", themeMode).apply()
            runOnUiThread { applyThemeColors() }
            return isDarkTheme()
        }

        /**
         * Idioma da interface (escolha do botão no topo da WebView). Fica
         * salvo nas preferências "nova_ui" ("lang") e é lido também pelo
         * MonitorService, para a notificação e as mensagens de erro dele
         * usarem o mesmo idioma. O JavaScript já guarda a escolha no
         * localStorage; isto só espelha para o lado Android.
         */
        @JavascriptInterface
        fun setLang(lang: String) {
            uiPrefs.edit().putString("lang", if (lang == "en") "en" else "pt").apply()
        }

        /** Idioma atual do app: escolha salva, ou o idioma do aparelho. */
        private fun appLang(): String {
            val saved = uiPrefs.getString("lang", null)
            if (saved == "en" || saved == "pt") return saved
            return if (Locale.getDefault().language == "pt") "pt" else "en"
        }

        /** Traduz as mensagens de erro conhecidas do login para o inglês. */
        private fun trError(msg: String?): String {
            if (appLang() != "en") return msg ?: "Erro de conexão"
            return when (msg) {
                null -> "Connection error"
                "Erro de conexão" -> "Connection error"
                "Console não encontrado na rede Wi-Fi" -> "Console not found on the Wi-Fi network"
                "Token inválido retornado pelo Nova" -> "Invalid token returned by NOVA"
                "Sem resposta do console" -> "No response from the console"
                "Sem resposta ao ler /temperature" -> "No response reading /temperature"
                else -> msg
            }
        }

        @JavascriptInterface
        fun toggleFullscreen(): Boolean {
            isFullscreen = !isFullscreen
            runOnUiThread {
                val controller = WindowInsetsControllerCompat(window, window.decorView)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (isFullscreen) {
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }
            return isFullscreen
        }

        @JavascriptInterface
        fun login(ipInput: String, user: String, pass: String): String {
            val rawIp = ipInput.trim()
            val isAuto = rawIp.isEmpty() || rawIp.equals("auto", ignoreCase = true)
            return try {
                val targetBase = if (isAuto) {
                    NovaClient.discoverConsole() ?: throw Exception("Console não encontrado na rede Wi-Fi")
                } else {
                    val clean = rawIp.removePrefix("http://").removeSuffix("/")
                    "http://$clean"
                }

                val tok = NovaClient.authenticate(targetBase, user, pass)
                SecurePrefs.get(this@MainActivity).edit()
                    .putString("ip_input", if (isAuto) "auto" else rawIp)
                    .putString("base_url", targetBase)
                    .putBoolean("auto", isAuto)
                    .putString("user", user)
                    .putString("pass", pass)
                    .putString("token", tok)
                    .apply()
                startMonitorService()
                JSONObject().put("ok", true).toString()
            } catch (e: Exception) {
                JSONObject().put("ok", false).put("error", trError(e.message)).toString()
            }
        }

        @JavascriptInterface
        fun logout() {
            SecurePrefs.get(this@MainActivity).edit().clear().apply()
            stopService(Intent(this@MainActivity, MonitorService::class.java))
        }

        @JavascriptInterface
        fun getState(): String = MonitorService.lastStateJson

        @JavascriptInterface
        fun getHistory(win: Long, to: Long, minT: Long, maxN: Int): String {
            return MonitorService.queryHistory(win, to, minT, maxN)
        }
    }
}
