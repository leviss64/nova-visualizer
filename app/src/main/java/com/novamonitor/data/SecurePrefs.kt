package com.novamonitor.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Acesso às preferências do app (IP, usuário, senha e token do NOVA).
 *
 * Antes, tudo ficava em texto claro num SharedPreferences comum ("nova_prefs").
 * Agora as credenciais vão para um [EncryptedSharedPreferences] (AES256, chaves
 * guardadas no Android Keystore), com migração automática dos valores antigos:
 * na primeira leitura após a atualização, os valores do arquivo antigo são
 * copiados para o arquivo criptografado e o antigo é apagado.
 *
 * Fallback: se o Keystore/EncryptedSharedPreferences não estiver disponível
 * (ex.: dispositivo sem Keystore funcional), usa o SharedPreferences comum de
 * antes — o app continua funcionando, apenas sem a criptografia. Os nomes das
 * chaves ("ip_input", "base_url", "auto", "user", "pass", "token") são os
 * mesmos de antes, então nenhum login salvo é perdido.
 */
object SecurePrefs {
    private const val TAG = "SecurePrefs"
    private const val LEGACY_NAME = "nova_prefs"
    private const val ENCRYPTED_NAME = "nova_prefs_enc"
    private const val KEY_MIGRATED = "migrated_to_encrypted"

    @Volatile
    private var cached: SharedPreferences? = null

    @Volatile
    private var encryptionUnavailable = false

    fun get(context: Context): SharedPreferences {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val prefs = create(context.applicationContext)
            cached = prefs
            return prefs
        }
    }

    private fun create(context: Context): SharedPreferences {
        if (!encryptionUnavailable) {
            try {
                val masterKey = MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                val encrypted = EncryptedSharedPreferences.create(
                    context,
                    ENCRYPTED_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
                migrateLegacy(context, encrypted)
                return encrypted
            } catch (e: Exception) {
                // Keystore indisponível ou corrompido: não trava o app, usa o
                // armazenamento comum e registra o motivo no log.
                Log.w(TAG, "EncryptedSharedPreferences indisponível, usando prefs comuns", e)
                encryptionUnavailable = true
            }
        }
        return context.getSharedPreferences(LEGACY_NAME, Context.MODE_PRIVATE)
    }

    /**
     * Copia uma única vez os valores do arquivo antigo ("nova_prefs") para o
     * criptografado e apaga o antigo. As chaves e os tipos são preservados.
     */
    private fun migrateLegacy(context: Context, encrypted: SharedPreferences) {
        if (encrypted.getBoolean(KEY_MIGRATED, false)) return
        val legacy = context.getSharedPreferences(LEGACY_NAME, Context.MODE_PRIVATE)
        val values = legacy.all
        if (values.isEmpty()) {
            encrypted.edit().putBoolean(KEY_MIGRATED, true).apply()
            return
        }
        val editor = encrypted.edit()
        for ((key, value) in values) {
            when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> @Suppress("UNCHECKED_CAST")
                editor.putStringSet(key, value as Set<String>)
            }
        }
        editor.putBoolean(KEY_MIGRATED, true).apply()
        legacy.edit().clear().apply()
        Log.i(TAG, "Preferências migradas para armazenamento criptografado")
    }
}
