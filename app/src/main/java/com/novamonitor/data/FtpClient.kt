package com.novamonitor.data

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets

/**
 * Cliente FTP mínimo, sem dependências — só [Socket].
 *
 * Feito para falar com o servidor FTP embutido no dashboard Aurora
 * (Xbox 360), mas segue o protocolo padrão (RFC 959): conectar, logar,
 * modo passivo, listar, baixar e enviar.
 *
 * Todas as operações são bloqueantes: chame fora da thread principal e
 * serialize o acesso (um comando por vez na conexão de controle).
 * O [log] recebe cada comando/resposta para depuração — a senha nunca
 * é registrada.
 */
class FtpClient(private val log: (String) -> Unit = {}) : Closeable {

    // Recusa do servidor (ex.: 550) não é queda de conexão: por isso não
    // estende IOException — quem reconecta só deve agir em erro de rede.
    class FtpException(message: String, val replyCode: Int = -1) : Exception(message)

    /** O usuário cancelou a transferência no meio. */
    class CancelledException : Exception("Transferência cancelada pelo usuário.")

    data class Entry(
        val name: String,
        val isDirectory: Boolean,
        val size: Long,
        val raw: String
    )

    private data class Reply(val code: Int, val text: String)

    private var control: Socket? = null
    private var reader: BufferedReader? = null
    private var writer: BufferedWriter? = null

    var host: String? = null
        private set

    private var port: Int = 21
    private var lastUser: String? = null
    private var lastPassword: String? = null

    val isConnected: Boolean
        get() = control?.isConnected == true && control?.isClosed == false

    /** Conecta e lê a saudação do servidor (espera código 220). */
    fun connect(host: String, port: Int = 21, timeoutMs: Int = 10_000) {
        close()
        val socket = Socket()
        socket.connect(InetSocketAddress(host, port), timeoutMs)
        socket.soTimeout = 30_000
        control = socket
        reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
        writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))
        this.host = host
        this.port = port
        val greeting = readReply()
        if (greeting.code != 220) {
            throw FtpException("Saudação inesperada do servidor FTP: ${greeting.text}", greeting.code)
        }
        // UTF-8 nos nomes de arquivo, se o servidor aceitar. Se recusar,
        // segue sem — não é motivo para abortar a conexão.
        runCatching { command("OPTS UTF8 ON") }
    }

    /** Login com usuário e senha (padrão do Aurora: xboxftp / xboxftp). */
    fun login(user: String, password: String) {
        lastUser = user
        lastPassword = password
        val userReply = command("USER $user")
        when (userReply.code) {
            230 -> return // já logado, sem senha
            331 -> {
                val passReply = command("PASS $password")
                if (passReply.code != 230) {
                    throw FtpException("Login recusado: ${passReply.text}", passReply.code)
                }
            }
            else -> throw FtpException("Login recusado: ${userReply.text}", userReply.code)
        }
    }

    /** Modo binário — obrigatório para baixar/enviar arquivos sem corromper. */
    fun setBinary() {
        val reply = command("TYPE I")
        if (reply.code != 200) throw FtpException("TYPE I recusado: ${reply.text}", reply.code)
    }

    fun pwd(): String {
        val reply = command("PWD")
        if (reply.code != 257) throw FtpException("PWD recusado: ${reply.text}", reply.code)
        // Resposta típica: 257 "/Hdd1" is current directory
        val start = reply.text.indexOf('"')
        val end = reply.text.indexOf('"', start + 1)
        return if (start >= 0 && end > start) reply.text.substring(start + 1, end) else "/"
    }


    /**
     * Prepara um caminho para envio ao Aurora.
     *
     * O servidor derruba a conexão se o caminho começar com "/" (foi o
     * primeiro defeito que encontramos), mas sem a barra o caminho é
     * relativo à pasta atual do servidor — então "Hdd1/gueimis" a partir
     * de /Hdd1 vira /Hdd1/Hdd1/gueimis e o servidor responde 550.
     * Voltando à raiz antes de cada comando, o caminho sem barra passa a
     * ser sempre absoluto a partir da raiz, venha de onde vier.
     */
    private fun fromRoot(path: String): String {
        command("CWD /")
        return path.removePrefix("/")
    }

    fun cwd(path: String) {
        // O servidor FTP do Aurora derruba a conexão com caminho absoluto
        // ("/Hdd1"); sem a barra inicial ("Hdd1") ele aceita. Confirmado
        // no console real em 12/12/2026: CWD /Hdd1 -> connection abort.
        val target = if (path == "/") path else fromRoot(path)
        val reply = command("CWD $target")
        if (reply.code != 250) throw FtpException("CWD $target recusado: ${reply.text}", reply.code)
    }

    /**
     * Reconecta e refaz login + modo binário com os dados da última
     * conexão. O servidor do Aurora às vezes encerra a conexão de
     * controle sem avisar; quem chama pode tentar a operação de novo.
     */
    fun reconnect() {
        val h = host ?: throw FtpException("Nunca conectou; nada para reconectar")
        val p = port
        val user = lastUser ?: throw FtpException("Sem login anterior para reconectar")
        val password = lastPassword ?: ""
        log("Reconectando em $h:$p…")
        connect(h, p)
        login(user, password)
        setBinary()
    }

    /**
     * Lista um diretório (ou o atual, se [path] for nulo) via LIST.
     * As linhas brutas vão para o [log] — se o formato do Aurora for
     * diferente do esperado, é lá que a gente descobre.
     */
    fun list(path: String? = null): List<Entry> {
        val data = openDataSocket()
        val cmd = if (path.isNullOrBlank()) "LIST" else "LIST ${fromRoot(path)}"
        val opening = command(cmd)
        if (opening.code != 150 && opening.code != 125) {
            data.close()
            throw FtpException("$cmd recusado: ${opening.text}", opening.code)
        }
        val lines = mutableListOf<String>()
        BufferedReader(InputStreamReader(data.getInputStream(), StandardCharsets.UTF_8)).use { r ->
            while (true) {
                val line = r.readLine() ?: break
                if (line.isNotBlank()) lines.add(line)
            }
        }
        data.close()
        val done = readReply()
        if (done.code != 226 && done.code != 250) {
            throw FtpException("Listagem não concluiu: ${done.text}", done.code)
        }
        lines.forEach { log("  | $it") }
        return lines.mapNotNull { parseListLine(it) }
            .filter { it.name != "." && it.name != ".." }
    }

    /** Tamanho de um arquivo via SIZE, ou nulo se o servidor não suportar. */
    fun size(path: String): Long? {
        val reply = command("SIZE ${fromRoot(path)}")
        if (reply.code != 213) return null
        return reply.text.substringAfter(' ').trim().toLongOrNull()
    }

    /**
     * Baixa [remotePath] escrevendo em [out]. Devolve o total de bytes.
     * [onProgress] recebe o total acumulado a cada bloco.
     */
    fun download(
        remotePath: String,
        out: OutputStream,
        onProgress: ((Long) -> Unit)? = null,
        shouldContinue: () -> Boolean = { true }
    ): Long {
        var data = openDataSocket()
        var opening = command("RETR ${fromRoot(remotePath)}")
        if (opening.code != 150 && opening.code != 125) {
            data.close()
            // Segunda tentativa do jeito clássico: entrar na pasta do
            // arquivo e pedir só pelo nome. Alguns servidores recusam o
            // caminho completo em certos arquivos (ex.: o arquivo do
            // perfil do Xbox 360, "550 Could not open file. Error: 5").
            val parent = remotePath.substringBeforeLast('/', "")
            val name = remotePath.substringAfterLast('/')
            if (parent.isNotEmpty()) {
                log("RETR pelo caminho completo recusado (${opening.text}); tentando entrar na pasta e baixar pelo nome…")
                cwd(parent)
                data = openDataSocket()
                opening = command("RETR $name")
            }
            if (opening.code != 150 && opening.code != 125) {
                data.close()
                throw FtpException("RETR $remotePath recusado: ${opening.text}", opening.code)
            }
        }
        var total = 0L
        val buffer = ByteArray(64 * 1024)
        data.getInputStream().use { input ->
            while (true) {
                if (!shouldContinue()) {
                    data.close()
                    throw CancelledException()
                }
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                total += read
                onProgress?.invoke(total)
            }
        }
        out.flush()
        data.close()
        val done = readReply()
        if (done.code != 226 && done.code != 250) {
            throw FtpException("Download não concluiu: ${done.text}", done.code)
        }
        return total
    }

    /**
     * Envia [input] para [remotePath] (STOR, sobrescreve se existir).
     * Devolve o total de bytes. Escrita no console: usar com cuidado —
     * no backup, a restauração é a única operação que envia arquivos.
     */
    fun upload(
        input: InputStream,
        remotePath: String,
        onProgress: ((Long) -> Unit)? = null,
        shouldContinue: () -> Boolean = { true }
    ): Long {
        val data = openDataSocket()
        val opening = command("STOR ${fromRoot(remotePath)}")
        if (opening.code != 150 && opening.code != 125) {
            data.close()
            throw FtpException("STOR $remotePath recusado: ${opening.text}", opening.code)
        }
        var total = 0L
        val buffer = ByteArray(64 * 1024)
        data.getOutputStream().use { output ->
            while (true) {
                if (!shouldContinue()) {
                    data.close()
                    throw CancelledException()
                }
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                total += read
                onProgress?.invoke(total)
            }
            output.flush()
        }
        data.close()
        val done = readReply()
        if (done.code != 226 && done.code != 250) {
            throw FtpException("Upload não concluiu: ${done.text}", done.code)
        }
        return total
    }

    /** Renomeia/move dentro do console (RNFR + RNTO). */
    fun rename(from: String, to: String) {
        val rnfr = command("RNFR ${fromRoot(from)}")
        if (rnfr.code != 350) {
            throw FtpException("RNFR $from recusado: ${rnfr.text}", rnfr.code)
        }
        val rnto = command("RNTO ${to.removePrefix("/")}")
        if (rnto.code != 250) {
            throw FtpException("RNTO $to recusado: ${rnto.text}", rnto.code)
        }
    }

    /** Apaga um arquivo (DELE). Sem lixeira: apagou, apagou. */
    fun deleteFile(path: String) {
        val reply = command("DELE ${fromRoot(path)}")
        if (reply.code != 250) throw FtpException("DELE $path recusado: ${reply.text}", reply.code)
    }

    /** Remove uma pasta vazia (RMD). */
    fun removeDirectory(path: String) {
        val reply = command("RMD ${fromRoot(path)}")
        if (reply.code != 250) throw FtpException("RMD $path recusado: ${reply.text}", reply.code)
    }

    /** Cria uma pasta (MKD). Se já existir, o servidor recusa — quem chama decide. */
    fun makeDirectory(path: String) {
        val reply = command("MKD ${fromRoot(path)}")
        if (reply.code != 257 && reply.code != 250) {
            throw FtpException("MKD $path recusado: ${reply.text}", reply.code)
        }
    }

    fun quit() {
        runCatching { command("QUIT") }
        close()
    }

    override fun close() {
        runCatching { control?.close() }
        control = null
        reader = null
        writer = null
        host = null
    }

    // ---- internos -------------------------------------------------------

    private fun command(cmd: String): Reply {
        val w = writer ?: throw FtpException("Sem conexão com o servidor FTP")
        log("-> ${if (cmd.startsWith("PASS ")) "PASS ****" else cmd}")
        w.write(cmd)
        w.write("\r\n")
        w.flush()
        return readReply()
    }

    /** Lê uma resposta, tratando o formato multilinha (220-... / 220 ...). */
    private fun readReply(): Reply {
        val r = reader ?: throw FtpException("Sem conexão com o servidor FTP")
        val first = r.readLine() ?: throw FtpException("Servidor FTP encerrou a conexão")
        log("<- $first")
        if (first.length < 4) return Reply(first.take(3).toIntOrNull() ?: -1, first)
        val code = first.take(3).toIntOrNull() ?: -1
        if (first[3] != '-') return Reply(code, first)
        // Multilinha: consome até a linha "<código> " correspondente.
        val text = StringBuilder(first)
        while (true) {
            val line = r.readLine() ?: break
            log("<- $line")
            text.append('\n').append(line)
            if (line.length >= 4 && line.take(3).toIntOrNull() == code && line[3] == ' ') break
        }
        return Reply(code, text.toString())
    }

    /** Modo passivo: pede uma porta ao servidor e conecta nela. */
    private fun openDataSocket(): Socket {
        val reply = command("PASV")
        if (reply.code != 227) throw FtpException("PASV recusado: ${reply.text}", reply.code)
        val numbers = Regex("""(\d+),(\d+),(\d+),(\d+),(\d+),(\d+)""")
            .find(reply.text)?.groupValues
            ?: throw FtpException("Resposta PASV ilegível: ${reply.text}", reply.code)
        val ip = "${numbers[1]}.${numbers[2]}.${numbers[3]}.${numbers[4]}"
        val port = numbers[5].toInt() * 256 + numbers[6].toInt()
        val socket = Socket()
        socket.connect(InetSocketAddress(ip, port), 10_000)
        socket.soTimeout = 60_000
        return socket
    }

    /**
     * Interpreta uma linha do LIST. Cobre o formato Unix (ls -l) e o
     * formato DOS. Se não casar com nenhum, devolve nulo — a linha bruta
     * já foi para o log para a gente ajustar o analisador.
     */
    private fun parseListLine(line: String): Entry? {
        if (line.startsWith("total ", ignoreCase = true)) return null

        // Unix: drwxr-xr-x 2 owner group 4096 Jan 01 2020 Nome Com Espaços
        val unix = Regex(
            """^([d\-l])[rwx\-]{9}\s+\d+\s+\S+\s+\S+\s+(\d+)\s+\w{3}\s+\d{1,2}\s+(?:\d{4}|\d{1,2}:\d{2})\s+(.+)$"""
        ).find(line)
        if (unix != null) {
            val (type, size, name) = unix.destructured
            return Entry(
                name = name.trim().substringBefore(" -> "),
                isDirectory = type == "d",
                size = size.toLongOrNull() ?: -1,
                raw = line
            )
        }

        // DOS: 01-01-20  12:00AM       <DIR>          Pasta
        //      01-01-20  12:00AM              12345 arquivo.txt
        val dos = Regex(
            """^\d{2}-\d{2}-\d{2}\s+\d{1,2}:\d{2}[AP]M\s+(<DIR>|\d+)\s+(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(line)
        if (dos != null) {
            val (sizeOrDir, name) = dos.destructured
            val isDir = sizeOrDir.equals("<DIR>", ignoreCase = true)
            return Entry(
                name = name.trim(),
                isDirectory = isDir,
                size = if (isDir) -1 else sizeOrDir.toLongOrNull() ?: -1,
                raw = line
            )
        }

        log("  ! linha de listagem não reconhecida: $line")
        return null
    }
}
