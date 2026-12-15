package com.novamonitor.data

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Descoberta automática do console na rede local — o mesmo método do
 * Nova Monitor: procurar a API do NOVA (HTTP, porta 9999) e confirmar
 * pela página "NOVA webUI". Achado o IP do console, o FTP é o mesmo IP
 * trocando a porta 9999 pela 21.
 *
 * Por que não procurar direto a porta 21? Porque o servidor FTP do
 * Aurora pode não responder com o dashboard fora de foco (por exemplo,
 * dentro de um jogo), enquanto o módulo NOVA continua no ar — foi o que
 * aconteceu no teste de 12/12/2026: o Nova Monitor achava o console e a
 * varredura da porta 21, não.
 */
object ConsoleDiscovery {

    /**
     * Procura o console e devolve o IP, ou nulo se não achar.
     * Tenta [lastIp] primeiro (o último que funcionou) e depois varre as
     * sub-redes /24 do celular em paralelo, parando no primeiro que
     * responder como NOVA.
     */
    fun discover(lastIp: String?, log: (String) -> Unit = {}): String? {
        if (!lastIp.isNullOrBlank() && lastIp != "auto") {
            log("Tentando o último IP conhecido: $lastIp")
            if (isNova(lastIp)) {
                log("Console confirmado em $lastIp (NOVA respondeu).")
                checkFtp(lastIp, log)
                return lastIp
            }
            log("$lastIp não respondeu como NOVA; varrendo a rede…")
        }

        val prefixes = localPrefixes()
        if (prefixes.isEmpty()) {
            log("Não consegui descobrir a rede Wi-Fi do celular.")
            return null
        }
        log("Procurando o NOVA (porta 9999) em ${prefixes.joinToString { "$it.1–254" }}…")

        val pool = Executors.newFixedThreadPool(48)
        try {
            val completion = ExecutorCompletionService<String?>(pool)
            var submitted = 0
            for (prefix in prefixes) {
                for (i in 1..254) {
                    val ip = "$prefix.$i"
                    completion.submit(Callable { if (isNova(ip)) ip else null })
                    submitted++
                }
            }
            val deadline = System.currentTimeMillis() + 15_000
            repeat(submitted) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0) return null
                val found = completion.poll(remaining, TimeUnit.MILLISECONDS)?.get()
                if (found != null) {
                    log("Console encontrado em $found (NOVA respondeu na 9999).")
                    checkFtp(found, log)
                    return found
                }
            }
        } finally {
            pool.shutdownNow()
        }
        log("Nenhum console encontrado. O Xbox está ligado, com Aurora + NOVA, na mesma rede Wi-Fi?")
        return null
    }

    /**
     * Verdadeiro se o IP responde como NOVA: HTTP na 9999 (ou 80) com a
     * página contendo "NOVA webUI" — mesmo critério do Nova Monitor.
     */
    private fun isNova(ip: String): Boolean {
        for (port in listOf(9999, 80)) {
            // Pré-checagem rápida por socket: evita esperar o timeout HTTP
            // em cada um dos 254 endereços.
            val open = try {
                Socket().use { it.connect(InetSocketAddress(ip, port), 350) }
                true
            } catch (_: Exception) {
                false
            }
            if (!open) continue

            var conn: HttpURLConnection? = null
            try {
                conn = (URL("http://$ip:$port/").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 900
                    readTimeout = 900
                }
                if (conn.responseCode != 200) continue
                val text = conn.inputStream.bufferedReader().use {
                    val buf = CharArray(4096)
                    val n = it.read(buf)
                    if (n > 0) String(buf, 0, n) else ""
                }
                if (text.contains("NOVA webUI")) return true
            } catch (_: Exception) {
                // tenta a próxima porta
            } finally {
                conn?.disconnect()
            }
        }
        return false
    }

    /** Confere se a porta 21 (FTP) responde no IP achado e avisa no log. */
    private fun checkFtp(ip: String, log: (String) -> Unit) {
        val banner = try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, 21), 800)
                socket.soTimeout = 1_000
                BufferedReader(
                    InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)
                ).readLine()
            }
        } catch (_: Exception) {
            null
        }
        if (banner?.startsWith("220") == true) {
            log("FTP também responde em $ip:21. Pode conectar.")
        } else {
            log("Aviso: o console foi achado, mas o FTP (porta 21) não respondeu. " +
                "Se você estiver dentro de um jogo, volte para a tela do Aurora e tente conectar de novo.")
        }
    }

    /** Prefixos /24 das interfaces IPv4 ativas (Wi-Fi e demais redes locais). */
    private fun localPrefixes(): Set<String> {
        val prefixes = LinkedHashSet<String>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return prefixes
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                for (addr in iface.interfaceAddresses) {
                    val inet = addr.address
                    if (inet is Inet4Address && !inet.isLinkLocalAddress) {
                        val b = inet.address
                        prefixes.add(
                            "${b[0].toInt() and 0xFF}.${b[1].toInt() and 0xFF}.${b[2].toInt() and 0xFF}"
                        )
                    }
                }
            }
        } catch (_: Exception) {
        }
        return prefixes
    }
}
