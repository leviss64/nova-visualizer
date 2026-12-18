package com.novamonitor.data

import android.content.Context
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Um pacote do tempbcast do DashLaunch (512 bytes). */
data class TempPoint(
    val cpu: Double,
    val gpu: Double,
    val edram: Double,
    val board: Double,
    val pe: String,
    val image: String,
    val titleId: Long,
    val mediaId: Long,
    val boot: Int,
)

/**
 * Fonte de monitoramento via DashLaunch (`tempbcast`): broadcast UDP na porta
 * 7030, a cada `temptime` segundos, com as temperaturas do SMC, o executável e
 * o Title ID do título em execução. Não requer Aurora/NOVA.
 *
 * Layout (dll/tasks/tempbcast.c + ReadMe/templog.py do DashLaunch):
 * `<B 4H B 6x 80s 256s 2L B 151x>` = 512 bytes, little-endian.
 */
object TempbcastSource {
    const val PORT = 7030
    private const val SIZE = 512

    fun parse(data: ByteArray): TempPoint? {
        if (data.size < SIZE) return null
        val b = ByteBuffer.wrap(data, 0, SIZE).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = b.get().toInt() and 0xFF
        if (cmd != 0x07) return null
        val cpu = (b.short.toInt() and 0xFFFF) / 256.0
        val gpu = (b.short.toInt() and 0xFFFF) / 256.0
        val edram = (b.short.toInt() and 0xFFFF) / 256.0
        val board = (b.short.toInt() and 0xFFFF) / 256.0
        b.get() // unk
        b.position(b.position() + 6)
        val pe = readCString(b, 80)
        val image = readCString(b, 256)
        val titleId = b.int.toLong() and 0xFFFFFFFFL
        val mediaId = b.int.toLong() and 0xFFFFFFFFL
        val boot = b.get().toInt() and 0xFF
        return TempPoint(cpu, gpu, edram, board, pe, image, titleId, mediaId, boot)
    }

    private fun readCString(b: ByteBuffer, len: Int): String {
        val raw = ByteArray(len)
        b.get(raw)
        val end = raw.indexOf(0.toByte()).let { if (it < 0) len else it }
        return String(raw, 0, end, Charsets.UTF_8).trim()
    }

    /**
     * Nome do jogo: o pacote não manda o nome, então derivamos da pasta da
     * imagem (`...\forza horizon 1\default.xex` -> "forza horizon 1").
     * No dashboard (Aurora) devolve "Dashboard".
     */
    fun gameName(p: TempPoint): String {
        if (p.pe.equals("Aurora.exe", ignoreCase = true) ||
            p.image.contains("Aurora", ignoreCase = true)
        ) {
            return "Dashboard"
        }
        val parts = p.image.replace('\\', '/').trim('/').split('/')
        return if (parts.size >= 2) parts[parts.size - 2] else p.pe.ifEmpty { "Xbox 360" }
    }

    /**
     * Escuta o broadcast por [timeoutMs] e devolve o IP do console que enviou,
     * ou null. Adquire um MulticastLock para o Wi-Fi entregar broadcasts.
     */
    fun discover(context: Context, timeoutMs: Long = 4000): String? {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = wifi?.createMulticastLock("nova-tempbcast")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        var socket: DatagramSocket? = null
        return try {
            socket = DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(PORT))
                soTimeout = timeoutMs.toInt()
            }
            val buf = ByteArray(1024)
            val packet = DatagramPacket(buf, buf.size)
            socket.receive(packet)
            packet.address?.hostAddress
        } catch (_: Exception) {
            null
        } finally {
            runCatching { socket?.close() }
            runCatching { lock?.release() }
        }
    }
}
