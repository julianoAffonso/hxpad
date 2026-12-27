package br.app.hxpad.bridge

import br.app.hxpad.core.BridgeWire
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

/**
 * DNS-SD over multicast DNS (RFC 6762 and 6763), as much of it as finding a bridge needs, for a system with no tool for it:
 * Windows without Apple's Bonjour. A [Responder] announces one service and answers who asks for it; [browse] is the asking side.
 * Macs and Linux go on with their own tools.
 *
 * Why not Windows' own DnsServiceRegister: it is reached through structures and a callback that nothing but Windows can try, and
 * a mistake in one ends the program; these packets are tried on any system.
 *
 * Left out: probing for a name somebody else has. The host's name carries the pairing's id, which no other bridge has.
 */
object Mdns {
    val GROUP: InetAddress by lazy { InetAddress.getByAddress(byteArrayOf(224.toByte(), 0, 0, 251.toByte())) }
    const val PORT = 5353
    const val A = 1
    const val PTR = 12
    const val TXT = 16
    const val SRV = 33
    private const val ANY = 255
    private const val FLUSH = 0x8000       // a record that is this answerer's alone
    private const val TTL = 120

    val TYPE: List<String> = BridgeWire.SERVICE.split('.') + "local"
    private val SERVICES = listOf("_services", "_dns-sd", "_udp", "local")

    data class Service(val instance: String, val host: String, val address: Inet4Address, val port: Int, val words: List<String>, val type: List<String> = TYPE) {
        val name: List<String> get() = listOf(label(instance)) + type
        val target: List<String> get() = listOf(label(host), "local")
    }

    data class Question(val name: List<String>, val type: Int)
    /** [target] and [port] of an SRV, or the name a PTR points to; [words] of a TXT; [address] of an A */
    data class Record(val name: List<String>, val type: Int, val ttl: Int, val target: List<String> = emptyList(), val port: Int = 0, val words: List<String> = emptyList(), val address: InetAddress? = null)
    data class Message(val id: Int, val response: Boolean, val questions: List<Question>, val records: List<Record>)

    /** A label holds 63 bytes: a longer name is cut between two of its characters. */
    fun label(s: String): String {
        var out = s
        while (out.toByteArray(Charsets.UTF_8).size > 63) out = out.substring(0, out.offsetByCodePoints(out.length, -1))
        return out
    }

    private fun same(a: List<String>, b: List<String>) = a.size == b.size && a.indices.all { a[it].equals(b[it], ignoreCase = true) }

    private fun DataOutputStream.name(labels: List<String>) {
        for (l in labels) { val b = l.toByteArray(Charsets.UTF_8); writeByte(b.size); write(b) }
        writeByte(0)
    }

    private fun DataOutputStream.record(name: List<String>, type: Int, flush: Boolean, ttl: Int, data: DataOutputStream.() -> Unit) {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).data()
        name(name); writeShort(type); writeShort(if (flush) 1 or FLUSH else 1); writeInt(ttl); writeShort(bytes.size()); write(bytes.toByteArray())
    }

    private fun DataOutputStream.ptr(from: List<String>, to: List<String>, ttl: Int) = record(from, PTR, false, ttl) { name(to) }
    private fun DataOutputStream.srv(s: Service, ttl: Int, flush: Boolean = true) = record(s.name, SRV, flush, ttl) { writeShort(0); writeShort(0); writeShort(s.port); name(s.target) }
    private fun DataOutputStream.txt(s: Service, ttl: Int, flush: Boolean = true) = record(s.name, TXT, flush, ttl) { for (w in s.words) { val b = w.toByteArray(Charsets.UTF_8).let { it.copyOf(minOf(it.size, 255)) }; writeByte(b.size); write(b) } }
    private fun DataOutputStream.a(s: Service, ttl: Int, flush: Boolean = true) = record(s.target, A, flush, ttl) { write(s.address.address) }

    private fun message(id: Int, flags: Int, questions: List<Question>, answers: Int, extra: Int, body: DataOutputStream.() -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeShort(id); writeShort(flags); writeShort(questions.size); writeShort(answers); writeShort(0); writeShort(extra)
            for (q in questions) { name(q.name); writeShort(q.type); writeShort(1) }
            body()
        }
        return bytes.toByteArray()
    }

    /** What is said unasked: everything of the service; with [ttl] 0, that it is leaving. */
    fun announcement(s: Service, ttl: Int = TTL): ByteArray = message(0, 0x8400, emptyList(), 4, 0) { ptr(s.type, s.name, ttl); srv(s, ttl); txt(s, ttl); a(s, ttl) }

    /**
     * The answer to [query], or null when it asks nothing of this service. [legacy]: it came from a port that is not mDNS's, so
     * the asker is a plain resolver, which is answered with its own id and questions, short lives and no flush bit (RFC 6762, 6.7).
     */
    fun answer(query: Message, s: Service, legacy: Boolean): ByteArray? {
        if (query.response) return null
        var type = false; var services = false; var instance = false; var host = false
        for (q in query.questions) {
            if ((q.type == PTR || q.type == ANY) && same(q.name, s.type)) type = true
            if ((q.type == PTR || q.type == ANY) && same(q.name, SERVICES)) services = true
            if ((q.type == SRV || q.type == TXT || q.type == ANY) && same(q.name, s.name)) instance = true
            if ((q.type == A || q.type == ANY) && same(q.name, s.target)) host = true
        }
        if (!type && !services && !instance && !host) return null
        val answers = (if (type) 1 else 0) + (if (services) 1 else 0) + (if (instance) 2 else 0) + (if (host) 1 else 0)
        val extra = (if (type && !instance) 2 else 0) + (if ((type || instance) && !host) 1 else 0)
        val ttl = if (legacy) 10 else TTL
        return message(if (legacy) query.id else 0, 0x8400, if (legacy) query.questions else emptyList(), answers, extra) {
            if (type) ptr(s.type, s.name, ttl)
            if (services) ptr(SERVICES, s.type, ttl)
            val flush = !legacy
            if (instance) { srv(s, ttl, flush); txt(s, ttl, flush) }
            if (host) a(s, ttl, flush)
            if (type && !instance) { srv(s, ttl, flush); txt(s, ttl, flush) }
            if ((type || instance) && !host) a(s, ttl, flush)
        }
    }

    /** Who of [type] is there? */
    fun query(type: List<String> = TYPE, id: Int = 0): ByteArray = message(id, 0, listOf(Question(type, PTR)), 0, 0) {}

    /** A packet read; null for one that is not whole or not DNS. */
    fun read(data: ByteArray, length: Int = data.size): Message? = runCatching {
        fun u8(at: Int): Int { if (at >= length) throw IOException("short"); return data[at].toInt() and 0xFF }
        fun u16(at: Int) = u8(at) shl 8 or u8(at + 1)
        /** the name at [from], and where what follows it begins; a pointer may only go back, so it ends */
        fun name(from: Int): Pair<List<String>, Int> {
            val labels = ArrayList<String>(); var at = from; var end = -1; var limit = from
            while (true) {
                val n = u8(at)
                if (n == 0) { at++; break }
                if (n >= 0xC0) {
                    val to = (n and 0x3F) shl 8 or u8(at + 1)
                    if (to >= limit) throw IOException("a pointer forward")
                    if (end < 0) end = at + 2
                    at = to; limit = to; continue
                }
                if (n > 63 || at + 1 + n > length || labels.size > 32) throw IOException("a bad label")
                labels += String(data, at + 1, n, Charsets.UTF_8); at += 1 + n
            }
            return labels to if (end < 0) at else end
        }
        val id = u16(0); val flags = u16(2)
        var at = 12
        val questions = ArrayList<Question>()
        repeat(u16(4)) { val (n, next) = name(at); questions += Question(n, u16(next)); u16(next + 2); at = next + 4 }
        val records = ArrayList<Record>()
        repeat(u16(6) + u16(8) + u16(10)) {
            val (n, next) = name(at)
            val type = u16(next); val ttl = u16(next + 4) shl 16 or u16(next + 6); val size = u16(next + 8)
            val from = next + 10
            if (from + size > length) throw IOException("short")
            records += when (type) {
                PTR -> Record(n, type, ttl, target = name(from).first)
                SRV -> Record(n, type, ttl, target = name(from + 6).first, port = u16(from + 4))
                TXT -> Record(n, type, ttl, words = buildList { var w = from; while (w < from + size) { val l = u8(w); if (w + 1 + l > from + size) break; add(String(data, w + 1, l, Charsets.UTF_8)); w += 1 + l } })
                A -> Record(n, type, ttl, address = if (size == 4) InetAddress.getByAddress(data.copyOfRange(from, from + 4)) else null)
                else -> Record(n, type, ttl)
            }
            at = from + size
        }
        Message(id, flags and 0x8000 != 0, questions, records)
    }.getOrNull()

    /** A service as an answer tells it. [words] are the TXT's `key=value`. */
    data class Seen(val instance: String, val port: Int, val address: InetAddress?, val words: Map<String, String>)

    fun seen(m: Message, type: List<String> = TYPE): List<Seen> {
        if (!m.response) return emptyList()
        return m.records.filter { it.type == PTR && it.ttl > 0 && same(it.name, type) && it.target.size == type.size + 1 }.mapNotNull { p ->
            val srv = m.records.firstOrNull { it.type == SRV && same(it.name, p.target) } ?: return@mapNotNull null
            val words = m.records.firstOrNull { it.type == TXT && same(it.name, p.target) }?.words.orEmpty()
            Seen(p.target.first(), srv.port, m.records.firstOrNull { it.type == A && same(it.name, srv.target) }?.address,
                words.filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') })
        }
    }

    private fun socket(port: Int, on: InetAddress): MulticastSocket {
        val s = MulticastSocket(null as java.net.SocketAddress?)
        try {
            s.reuseAddress = true       // the system's own resolver has mDNS's port too
            s.bind(InetSocketAddress(port))
            NetworkInterface.getByInetAddress(on)?.let { s.networkInterface = it }
            s.timeToLive = 255
            return s
        } catch (e: Exception) { s.close(); throw e }
    }

    /** Asks on the network of [from] and gives what answers within [waitMs]. Asked from a port of its own, answered to it. */
    fun browse(from: InetAddress, waitMs: Int = 1500, type: List<String> = TYPE): List<Seen> = socket(0, from).use { s ->
        val q = query(type, 1)
        s.send(DatagramPacket(q, q.size, GROUP, PORT))
        val out = LinkedHashMap<String, Seen>()
        val end = System.nanoTime() + waitMs * 1_000_000L
        val buf = ByteArray(9000)
        while (true) {
            val left = ((end - System.nanoTime()) / 1_000_000).toInt()
            if (left <= 0) break
            s.soTimeout = left
            val p = DatagramPacket(buf, buf.size)
            try { s.receive(p) } catch (e: SocketTimeoutException) { break }
            read(p.data, p.length)?.let { m -> seen(m, type).forEach { out[it.instance] = it } }
        }
        out.values.toList()
    }

    /** Announces [service] on the network of its address until closed. */
    class Responder(private val service: Service) : AutoCloseable {
        private val socket = socket(PORT, service.address).also {
            try { it.joinGroup(InetSocketAddress(GROUP, PORT), NetworkInterface.getByInetAddress(service.address)) } catch (e: Exception) { it.close(); throw e }
        }
        @Volatile private var closed = false

        init {
            thread(name = "hx-mdns", isDaemon = true) {
                val buf = ByteArray(9000)
                while (!closed) {
                    try {
                        val p = DatagramPacket(buf, buf.size)
                        socket.receive(p)
                        val q = read(p.data, p.length) ?: continue
                        val legacy = p.port != PORT
                        val out = answer(q, service, legacy) ?: continue
                        socket.send(if (legacy) DatagramPacket(out, out.size, p.address, p.port) else DatagramPacket(out, out.size, GROUP, PORT))
                    } catch (e: IOException) {
                        if (!closed) Thread.sleep(500)      // the network went for a moment
                    }
                }
            }
            // said twice, a second apart: one packet may be lost
            thread(name = "hx-mdns-hello", isDaemon = true) { repeat(2) { if (!closed) say(announcement(service)); Thread.sleep(1000) } }
        }

        private fun say(data: ByteArray) { runCatching { socket.send(DatagramPacket(data, data.size, GROUP, PORT)) } }

        override fun close() {
            if (closed) return
            closed = true
            say(announcement(service, 0))
            socket.close()
        }
    }
}
