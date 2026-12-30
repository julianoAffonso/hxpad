package br.app.hxpad.core

/**
 * The reliable streams of one link. HX Edit keeps three open (editor, librarian, notify); every message read from the link
 * goes to the stream it is for, and every open stream keeps its heartbeat, whichever stream is being waited on.
 */
class Streams(val link: Link, /** for the running unit alone: nothing of a firmware's install is added to */ wakes: Boolean = false,
              private val hushMs: Long = Wire.HUSH_MS, private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val open = ArrayList<Stream>()
    private val waker = if (wakes) Waker(link) else null
    private var heard = now()

    /** An answer owed since [since], and nothing at all from the unit for too long: see [Waker]. */
    private fun rouse(since: Long) { if (now() - maxOf(heard, since) >= Wire.WAKE_QUIET_MS) waker?.poke() }

    /**
     * An open stream went so long without a word from this side that the unit has dropped it: the app was held by the system
     * (another app in front, the screen off). What is asked from then on has no answer, and the unit is not to blame.
     */
    var hushed = false
        private set

    inner class Stream(val local: Int, val remote: Int) {
        private var txSeq = 1
        private var rxSeq: Int? = null
        private var consumed = 0L
        private var sent = 0L
        private var peerWindow = 0L
        var peerMtu = 0
            private set
        private var rx = ByteArray(0)
        private var lastTx = now()
        val connected get() = rxSeq != null
        val buffered get() = rx.size

        internal fun send(flags: Int, data: ByteArray = ByteArray(0)) {
            val packet = Wire.packet(flags, txSeq, Wire.RX_BUFFER + consumed, local, remote, link.mtu, data)
            waker?.watching { link.write(packet) } ?: link.write(packet)
            txSeq = (txSeq + 1) and 0xFF
            sent += data.size
            lastTx = now()
        }

        internal fun mine(m: Wire.Message) = m.flags != null && (m.src and 0xFF) == (remote and 0xFF) && m.dst == local

        internal fun handle(m: Wire.Message) {
            val f = m.flags ?: return
            if (f and Wire.SYN != 0) {
                if (rxSeq != null) throw ProtocolException("a second SYN from the unit")
                rxSeq = m.seq
                peerMtu = m.mtu
                peerWindow = m.window
                return
            }
            val last = rxSeq ?: throw ProtocolException("a packet before the unit's SYN")
            if (((m.seq - last) and 0xFF) != 1) throw ProtocolException("sequence gap: ${m.seq} after $last")
            rxSeq = m.seq
            if (f and (Wire.DATA or Wire.WINDOW) != 0) {
                peerWindow = m.window
                if (f and Wire.DATA != 0 && m.data.isNotEmpty()) rx += m.data
            }
            if (f and Wire.FIN != 0) throw ProtocolException("the unit closed the stream")
        }

        internal val hush get() = if (connected) now() - lastTx else 0L

        internal fun beat() {
            if (connected && now() - lastTx >= Wire.HEARTBEAT_MS) send(Wire.HEARTBEAT)
        }

        fun connect(timeoutMs: Long) {
            send(Wire.SYN or Wire.HEARTBEATS_WANTED)
            val from = now()
            val end = from + timeoutMs
            while (!connected) {
                if (now() > end) throw ProtocolException("no SYN from the unit in $timeoutMs ms", ProtocolException.Limit.SILENT)
                poll()
                rouse(from)
            }
            open += this
        }

        fun write(data: ByteArray, timeoutMs: Long) {
            val from = now()
            val end = from + timeoutMs
            while (sent + data.size > peerWindow) {
                if (now() > end) throw ProtocolException("the unit's window stayed closed for $timeoutMs ms", ProtocolException.Limit.SILENT)
                poll()
                rouse(from)
            }
            send(Wire.DATA, data)
        }

        fun read(n: Int, timeoutMs: Long): ByteArray {
            val from = now()
            val end = from + timeoutMs
            // the clock also runs while the system holds the app: what came meanwhile is read before giving up
            var more = LATE_READS
            while (rx.size < n) {
                val late = now() > end
                if (late && more-- == 0) throw ProtocolException("${rx.size} of $n bytes after $timeoutMs ms", ProtocolException.Limit.SILENT)
                if (!poll() && late) more = 0
                if (rx.size < n) rouse(from)
            }
            val out = rx.copyOf(n)
            rx = rx.copyOfRange(n, rx.size)
            consumed += n
            return out
        }

        /** Tells the unit how much was read, so it may send more. */
        fun windowUpdate() = send(Wire.WINDOW)

        fun close() {
            open -= this
            runCatching { send(Wire.FIN) }
        }
    }

    /** One IN transfer, its messages handed to their streams, and the heartbeats due. True when something came. */
    fun poll(timeoutMs: Int = 100): Boolean {
        val b = link.read(timeoutMs)
        if (b.isNotEmpty()) heard = now()
        if (open.any { it.hush >= hushMs }) hushed = true
        if (b.isNotEmpty()) for (m in Wire.parse(b)) (open.firstOrNull { it.mine(m) } ?: pending)?.takeIf { it.mine(m) }?.handle(m)
        open.forEach { it.beat() }
        return b.isNotEmpty()
    }

    // the stream whose SYN is out: not in `open` until the unit answers
    private var pending: Stream? = null

    fun stream(local: Int, remote: Int, timeoutMs: Long): Stream {
        // the unit keeps a stream that was not closed until its heartbeat timeout (about 4 s) and ignores a new SYN meanwhile
        var last: ProtocolException? = null
        repeat(4) {
            val s = Stream(local, remote)
            pending = s
            try {
                s.connect(timeoutMs)
                pending = null
                return s
            } catch (e: ProtocolException) {
                last = e
            }
        }
        pending = null
        throw last!!
    }

    fun closeAll() {
        open.toList().forEach { it.close() }
        link.close()
    }

    private companion object {
        /** how many transfers that were already here are read once an answer's time is over */
        const val LATE_READS = 50
    }
}
