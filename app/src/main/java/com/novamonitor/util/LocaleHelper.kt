package com.novamonitor.util

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Idioma do app: "system" (sem override), "pt" ou "en".
 *
 * A escolha fica em "nova_ui"/"lang" e é aplicada envolvendo o Context da
 * Activity em [apply]. O serviço também usa [localized] para as
 * notificações e mensagens de erro.
 */
object LocaleHelper {
    const val PREFS = "nova_ui"
    const val KEY_LANG = "lang"

    fun apply(context: Context): Context {
        val tag = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LANG, null) ?: return context
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }

    /** Context com o idioma escolhido, para quem não passa por [apply] (ex.: o serviço). */
    fun localized(context: Context): Context = apply(context)

    fun save(context: Context, tag: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (tag == null) remove(KEY_LANG) else putString(KEY_LANG, tag)
        }.apply()
    }
}
