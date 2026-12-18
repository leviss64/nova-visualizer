package com.novamonitor.data

import com.novamonitor.model.MonitorError
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/** Erro tipado da API do NOVA, para a UI traduzir com string resources. */
class NovaException(val error: MonitorError, cause: Throwable? = null) : Exception(cause)

/**
 * Cliente HTTP mínimo da API REST do plugin NOVA (Aurora, Xbox 360
 * destravado — RGH, JTAG ou Bad Update).
 *
 * Endpoints usados (porta padrão 9999, HTTP local, autenticação por JWT):
 *  - POST /authenticate (form: username, password) -> {"token": "..."}
 *  - GET  /temperature, /memory, /title, /smc (header Authorization: Bearer)
 */
object NovaClient {

    /**
     * Verifica se a URL responde como a webUI do NOVA (GET / contém
     * "NOVA webUI"). Usado pela descoberta automática.
     */
    fun isNova(baseUrl: String): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("$baseUrl/").openConnection() as HttpURLConnection).apply {
                connectTimeout = 900
                readTimeout = 900
            }
            if (conn.responseCode != 200) return false
            val text = conn.inputStream.bufferedReader().use {
                val buf = CharArray(4096)
                val n = it.read(buf)
                if (n > 0) String(buf, 0, n) else ""
            }
            text.contains("NOVA webUI")
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Descobre o console na rede local.
     *
     * Ordem:
     *  1. tenta primeiro o último endereço que funcionou ([knownBase]), sem
     *     varrer a rede;
     *  2. caso contrário, varre o /24 de cada interface IPv4 ativa (exceto
     *     loopback e link-local), portas 9999 e 80, com 48 threads. O
     *     primeiro endereço que responder como NOVA vence e o resto é
     *     cancelado ([ExecutorCompletionService] + `shutdownNow`).
     *
     * Retorna a base ("http://<ip>:<porta>") ou null se nada for encontrado
     * em até [scanTimeoutMs].
     */
    fun discoverConsole(knownBase: String? = null, scanTimeoutMs: Long = 15_000): String? {
        // 1. Atalho: o último IP conhecido quase sempre ainda é o console.
        if (!knownBase.isNullOrBlank()) {
            val base = knownBase.trim().removeSuffix("/")
            if (isNova(base)) return base
        }

        // 2. Prefixos /24 das interfaces ativas.
        val prefixes = LinkedHashSet<String>()
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (ifc in ifaces) {
                if (!ifc.isUp || ifc.isLoopback) continue
                for (addr in ifc.interfaceAddresses) {
                    val inet = addr.address
                    if (inet is Inet4Address && !inet.isLinkLocalAddress) {
                        val b = inet.address
                        prefixes.add("${b[0].toInt() and 0xFF}.${b[1].toInt() and 0xFF}.${b[2].toInt() and 0xFF}")
                    }
                }
            }
        } catch (_: Exception) {
        }
        if (prefixes.isEmpty()) return null

        val pool = Executors.newFixedThreadPool(48)
        val completion = ExecutorCompletionService<String?>(pool)
        val ports = listOf(9999, 80)
        var submitted = 0
        try {
            for (pre in prefixes) {
                for (i in 1..254) {
                    for (port in ports) {
                        val ip = "$pre.$i"
                        completion.submit(Callable {
                            try {
                                Socket().use { s ->
                                    s.connect(InetSocketAddress(ip, port), 350)
                                }
                                val base = "http://$ip:$port"
                                if (isNova(base)) base else null
                            } catch (_: Exception) {
                                null
                            }
                        })
                        submitted++
                    }
                }
            }

            // Early-exit: devolve o primeiro console encontrado.
            val deadline = System.currentTimeMillis() + scanTimeoutMs
            repeat(submitted) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0) return null
                val future = completion.poll(remaining, TimeUnit.MILLISECONDS)
                    ?: return null
                val found = try {
                    future.get()
                } catch (_: Exception) {
                    null
                }
                if (found != null) return found
            }
            return null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return null
        } finally {
            pool.shutdownNow()
        }
    }

    fun authenticate(baseUrl: String, user: String, pass: String): String {
        var conn: HttpURLConnection? = null
        var ok = false
        try {
            conn = (URL("$baseUrl/authenticate").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4000
                readTimeout = 4000
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            val body = "username=${URLEncoder.encode(user, "UTF-8")}&password=${URLEncoder.encode(pass, "UTF-8")}"
            conn.outputStream.use { it.write(body.toByteArray()) }

            val code = conn.responseCode
            if (code != 200) {
                // Consome o corpo de erro para liberar a conexão.
                runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }
                if (code == 401 || code == 403) {
                    throw NovaException(MonitorError.BadCredentials)
                }
                throw NovaException(MonitorError.Http(code))
            }
            val res = conn.inputStream.bufferedReader().use { it.readText() }
            val token = JSONObject(res).optString("token", "")
            if (token.isEmpty()) throw NovaException(MonitorError.InvalidToken)
            ok = true
            return token
        } finally {
            if (!ok) conn?.disconnect()
        }
    }

    /** GET autenticado simples. Devolve (código HTTP, corpo) — corpo vazio se != 200. */
    fun getJson(baseUrl: String, path: String, token: String): Pair<Int, String> {
        var conn: HttpURLConnection? = null
        var ok = false
        try {
            conn = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3500
                readTimeout = 3500
                setRequestProperty("Authorization", "Bearer $token")
            }
            val code = conn.responseCode
            // Lê também o corpo de erro: sem isso a conexão não volta para o
            // pool keep-alive do servidor do NOVA.
            val stream = if (code == 200) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            ok = true
            return Pair(code, if (code == 200) text else "")
        } finally {
            // disconnect() só quando falhou: no sucesso ele derrubaria a
            // conexão persistente reaproveitada entre as consultas de 1 s.
            if (!ok) conn?.disconnect()
        }
    }

    /**
     * GET autenticado com retry de 401 centralizado: se o token expirou,
     * reautentica uma vez (com [user]/[pass]), chama [onNewToken] com o
     * token novo e repete a requisição. Devolve (código, corpo).
     */
    fun getJsonAuth(
        baseUrl: String,
        path: String,
        user: String,
        pass: String,
        token: String,
        onNewToken: (String) -> Unit
    ): Pair<Int, String> {
        val (code, body) = getJson(baseUrl, path, token)
        if (code != 401) return Pair(code, body)
        val fresh = authenticate(baseUrl, user, pass)
        onNewToken(fresh)
        return getJson(baseUrl, path, fresh)
    }
}
