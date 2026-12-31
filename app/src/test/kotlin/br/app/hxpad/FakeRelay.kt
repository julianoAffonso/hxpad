package br.app.hxpad

import org.json.JSONObject
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * The relay as the app sees it, on 127.0.0.1: the WebSocket it opens and what is said on it (relay/src/app-relay.ts). It says
 * what a test tells it to, so that each state of the app's window can be reached with no relay; RelayEndToEndTest drives the
 * real one.
 */
internal class FakeRelay : AutoCloseable {
    private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
    val url = "http://127.0.0.1:${server.localPort}"
    /** what the app said */
    val got = CopyOnWriteArrayList<JSONObject>()
    /** what an app's connection is answered with in place of the upgrade, when not null */
    @Volatile var refuses: Int? = null
    /** headers and body of that answer */
    @Volatile var says = ""
    @Volatile var page = ""
    /** how many times a connection was tried */
    @Volatile var tried = 0
    /** the secret each connection came with */
    val secrets = CopyOnWriteArrayList<String>()
    @Volatile private var socket: Socket? = null

    init { thread(isDaemon = true) { while (!server.isClosed) runCatching { serve(server.accept()) } } }

    private fun serve(s: Socket) = thread(isDaemon = true) {
        runCatching {
            val input = DataInputStream(s.getInputStream())
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) head.append(input.readUnsignedByte().toChar())
            val out = s.getOutputStream()
            Regex("(?i)authorization: *Bearer (\\S+)").find(head)?.let { secrets += it.groupValues[1] }
            tried++
            refuses?.let { out.write("HTTP/1.1 $it No\r\n${says}Content-Length: ${page.length}\r\nConnection: close\r\n\r\n$page".toByteArray()); out.flush(); s.close(); return@runCatching }
            val key = Regex("(?i)sec-websocket-key: *(\\S+)").find(head)!!.groupValues[1]
            val accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
            out.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray()); out.flush()
            socket = s
            while (true) {
                val op = input.readUnsignedByte() and 15
                val second = input.readUnsignedByte()
                val size = when (val n = second and 127) { 126 -> input.readUnsignedShort(); 127 -> input.readLong().toInt(); else -> n }
                val mask = ByteArray(4).also(input::readFully)
                val data = ByteArray(size).also(input::readFully)
                for (i in data.indices) data[i] = (data[i].toInt() xor mask[i % 4].toInt()).toByte()
                when (op) {
                    1 -> got += JSONObject(String(data))
                    8 -> break
                    9 -> frame(10, data)
                }
            }
            s.close()
        }
    }

    @Synchronized private fun frame(op: Int, data: ByteArray) {
        val out = socket?.getOutputStream() ?: return
        out.write(0x80 or op)
        if (data.size < 126) out.write(data.size) else { out.write(126); out.write(data.size shr 8); out.write(data.size) }
        out.write(data); out.flush()
    }

    fun say(message: JSONObject) = frame(1, message.toString().toByteArray())
    fun say(type: String, with: JSONObject.() -> Unit = {}) = say(JSONObject().put("t", type).apply(with))
    fun said(type: String) = got.filter { it.optString("t") == type }

    override fun close() { runCatching { socket?.close() }; server.close() }
}
