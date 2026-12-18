package com.novamonitor.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/**
 * O Android está deixando o app rodar sem restrição de bateria/Doze?
 *
 * Sem isso o sistema suspende a coleta em segundo plano (o gráfico para de
 * ganhar pontos com a tela apagada), mesmo com o serviço em foreground.
 */
fun Context.isIgnoringBatteryOptimizations(): Boolean {
    val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
    return pm.isIgnoringBatteryOptimizations(packageName)
}

/**
 * Abre o diálogo do Android para o usuário permitir o uso irrestrito de
 * bateria. Se o aparelho não aceitar o pedido direto, cai na tela de
 * otimização de bateria das configurações.
 */
fun Context.requestIgnoreBatteryOptimizations() {
    if (isIgnoringBatteryOptimizations()) return
    val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
        .setData(Uri.parse("package:$packageName"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val opened = runCatching { startActivity(direct) }.isSuccess
    if (!opened) {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
