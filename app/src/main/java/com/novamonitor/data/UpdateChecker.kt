package com.novamonitor.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/** Uma versão publicada no repositório. */
data class UpdateInfo(val version: String, val notes: String, val apkUrl: String)

class UpdateException(message: String) : Exception(message)

/**
 * Verifica as releases do repositório no GitHub, baixa o APK e abre o
 * instalador do Android. Nada é instalado sem o usuário confirmar.
 */
object UpdateChecker {
    private const val API = "https://api.github.com/repos/leviss64/nova-visualizer/releases/latest"

    fun latest(): UpdateInfo {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "NovaVisualizer")
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            val code = conn.responseCode
            if (code == 404) throw UpdateException("No releases published yet")
            if (code != 200) throw UpdateException("GitHub answered HTTP $code")
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val tag = json.optString("tag_name", "").removePrefix("v").trim()
            if (tag.isEmpty()) throw UpdateException("Release without a version")
            val assets = json.optJSONArray("assets")
            var apk: String? = null
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    if (a.optString("name", "").endsWith(".apk", ignoreCase = true)) {
                        apk = a.optString("browser_download_url", "")
                        break
                    }
                }
            }
            if (apk.isNullOrEmpty()) throw UpdateException("This release has no APK")
            return UpdateInfo(tag, json.optString("body", ""), apk)
        } finally {
            conn?.disconnect()
        }
    }

    fun download(url: String, dest: File, onProgress: (Float) -> Unit) {
        dest.parentFile?.mkdirs()
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "NovaVisualizer")
            }
            if (conn.responseCode != 200) {
                throw UpdateException("Download failed: HTTP ${conn.responseCode}")
            }
            val total = conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { input ->
                dest.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        done += read
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
        } finally {
            conn?.disconnect()
        }
    }

    /** Abre o instalador do Android para o APK baixado. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
