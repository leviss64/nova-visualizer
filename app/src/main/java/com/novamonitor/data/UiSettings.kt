package com.novamonitor.data

import android.content.Context
import com.novamonitor.model.Sensor
import com.novamonitor.util.LocaleHelper
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Preferências da interface (tema, Material You, unidade, idioma e janela do
 * gráfico). Ficam em "nova_ui" e são expostas como StateFlow para a UI reagir
 * na hora, sem recriar a Activity a cada mudança.
 */
class UiSettings(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("nova_ui", Context.MODE_PRIVATE)

    val themeMode = MutableStateFlow(prefs.getString("theme_mode", "system") ?: "system")
    val palette = MutableStateFlow(prefs.getString("palette", "nova") ?: "nova")
    val amoled = MutableStateFlow(prefs.getBoolean("amoled", false))
    val notifications = MutableStateFlow(prefs.getBoolean("monitor_notifications", true))
    val autoUpdate = MutableStateFlow(prefs.getBoolean("auto_update", true))
    val dockLabels = MutableStateFlow(prefs.getBoolean("dock_labels", true))
    val motion = MutableStateFlow(prefs.getString("motion", "full") ?: "full")
    /** Fonte do monitoramento: "nova" (Aurora) ou "dashlaunch" (tempbcast). */
    val sourceMethod = MutableStateFlow(prefs.getString("source_method", "nova") ?: "nova")
    /** Alvos definidos pelo usuário, em °C: "CPU=65.0,GPU=80.0". */
    val targets = MutableStateFlow(prefs.getString("sensor_targets", "") ?: "")
    val unit = MutableStateFlow(prefs.getString("unit", "c") ?: "c")
    val lang = MutableStateFlow(prefs.getString(LocaleHelper.KEY_LANG, null))
    val historyWindow = MutableStateFlow(prefs.getLong("history_window", 900L))

    fun setThemeMode(value: String) {
        prefs.edit().putString("theme_mode", value).apply()
        themeMode.value = value
    }

    fun setPalette(value: String) {
        prefs.edit().putString("palette", value).apply()
        palette.value = value
    }

    fun setAmoled(value: Boolean) {
        prefs.edit().putBoolean("amoled", value).apply()
        amoled.value = value
    }

    fun setNotifications(value: Boolean) {
        prefs.edit().putBoolean("monitor_notifications", value).apply()
        notifications.value = value
    }

    fun setAutoUpdate(value: Boolean) {
        prefs.edit().putBoolean("auto_update", value).apply()
        autoUpdate.value = value
    }

    fun setDockLabels(value: Boolean) {
        prefs.edit().putBoolean("dock_labels", value).apply()
        dockLabels.value = value
    }

    fun setMotion(value: String) {
        prefs.edit().putString("motion", value).apply()
        motion.value = value
    }

    fun setSourceMethod(value: String) {
        prefs.edit().putString("source_method", value).apply()
        sourceMethod.value = value
    }


    fun setTarget(sensor: Sensor, value: Double?) {
        val current = parseTargets(targets.value).toMutableMap()
        if (value == null) current.remove(sensor) else current[sensor] = value
        val raw = current.entries.joinToString(",") { "${it.key.name}=${it.value}" }
        prefs.edit().putString("sensor_targets", raw).apply()
        targets.value = raw
    }

    companion object {
        /** Lê "CPU=65.0,GPU=80.0" no mapa por sensor. */
        fun parseTargets(raw: String): Map<Sensor, Double> =
            raw.split(',')
                .mapNotNull { part ->
                    val value = part.substringAfter('=', "").toDoubleOrNull() ?: return@mapNotNull null
                    val sensor = Sensor.entries.firstOrNull { it.name == part.substringBefore('=') }
                    sensor?.let { it to value }
                }
                .toMap()
    }

    fun setUnit(value: String) {
        prefs.edit().putString("unit", value).apply()
        unit.value = value
    }

    fun setLang(value: String?) {
        LocaleHelper.save(appContext, value)
        lang.value = value
    }

    fun setHistoryWindow(value: Long) {
        prefs.edit().putLong("history_window", value).apply()
        historyWindow.value = value
    }
}
