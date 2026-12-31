package br.app.hxpad.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The HX Stomp's message transport, as HX Edit and Line 6 Updater speak it on the unit's vendor interface (interface 0: one bulk
 * OUT and one bulk IN endpoint). Learned from the HXtra project's tools (hx_dfu_reboot.py, hx_ctl.py).
 *
 * One message per OUT transfer, zero-padded to a multiple of 4; an IN transfer may hold several, each padded to 4.
 * Transport header, two little-endian words: w0 = type << 28 | ver << 26 | length after the header; w1 = src | dst << 16.
 * Type 2 is a stream's SYN (one more word follows: mtu << 16), type 1 anything else.
 * Stream header, two words: w0 = flags << 24 | seq << 8; w1 = the sender's receive-window edge.
 */
object Wire {
    const val SYN = 0x01
    const val FIN = 0x02
    const val DATA = 0x04
    const val WINDOW = 0x08
    const val HEARTBEAT = 0x10
    const val HEARTBEATS_WANTED = 0x20      // on a SYN

    const val RX_BUFFER = 0x1000            // the receive buffer both ends announce: the first window edge
    const val HEARTBEAT_MS = 1000L          // the unit drops a stream silent for 4 s
    const val HUSH_MS = 5000L               // silent for longer than that, with something to spare: the stream is gone
    // waking a unit whose USB stopped, see Waker
    const val WAKE_STUCK_MS = 1000L         // a write is done in milliseconds
    const val WAKE_QUIET_MS = 1500L         // nothing from a unit that owes an answer: the slowest seen take 1.5 s
    const val WAKE_AGAIN_MS = 1000L
    const val WAKE_FOR_MS = 1500L           // requests one after another until one is answered
    const val WAKE_TIMEOUT_MS = 80          // each: it was back in 0.27 s at most

    class Message(
        val type: Int, val src: Int, val dst: Int, val mtu: Int,
        /** null for a message that is not a stream packet */
        val flags: Int?, val seq: Int, val window: Long, val data: ByteArray,
    )

    private fun words(vararg w: Long): ByteArray {
        val b = ByteBuffer.allocate(4 * w.size).order(ByteOrder.LITTLE_ENDIAN)
        w.forEach { b.putInt(it.toInt()) }
        return b.array()
    }

    fun transportHeader(type: Int, length: Int, src: Int, dst: Int): ByteArray =
        words(((type and 0xF).toLong() shl 28) or (2L shl 26) or (length and 0xFFFF).toLong(),
            (src and 0xFFFF).toLong() or ((dst and 0xFFFF).toLong() shl 16))

    fun streamHeader(flags: Int, seq: Int, window: Long): ByteArray =
        words(((flags and 0xFF).toLong() shl 24) or ((seq and 0xFF).toLong() shl 8), window and 0xFFFFFFFFL)

    fun pad4(b: ByteArray): ByteArray = if (b.size % 4 == 0) b else b.copyOf(b.size + (4 - b.size % 4))

    /** A stream packet from local to remote, ready for one OUT transfer. */
    fun packet(flags: Int, seq: Int, window: Long, local: Int, remote: Int, mtu: Int, data: ByteArray = ByteArray(0)): ByteArray {
        val stream = streamHeader(flags, seq, window)
        val syn = flags and SYN != 0
        val body = (if (syn) words((mtu and 0xFFFF).toLong() shl 16) else ByteArray(0)) + stream + data
        return pad4(transportHeader(if (syn) 2 else 1, body.size, local, remote and 0x3FF) + body)
    }

    /** The messages of one IN transfer. */
    fun parse(buf: ByteArray): List<Message> {
        val out = ArrayList<Message>()
        val b = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        var off = 0
        while (off + 8 <= buf.size) {
            val w0 = b.getInt(off).toLong() and 0xFFFFFFFFL
            val w1 = b.getInt(off + 4).toLong() and 0xFFFFFFFFL
            val type = (w0 shr 28).toInt()
            val len = (w0 and 0xFFFF).toInt()
            if (off + 8 + len > buf.size) throw ProtocolException("truncated message at $off")
            var p = off + 8
            var mtu = 0
            if (type == 2) {
                if (len < 4) throw ProtocolException("SYN without its mtu word")
                mtu = ((b.getInt(p).toLong() and 0xFFFFFFFFL) shr 16).toInt()
                p += 4
            }
            val end = off + 8 + len
            out += if (end - p < 8) {
                Message(type, (w1 and 0xFFFF).toInt(), (w1 shr 16).toInt(), mtu, null, 0, 0, ByteArray(0))
            } else {
                val s0 = b.getInt(p).toLong() and 0xFFFFFFFFL
                val s1 = b.getInt(p + 4).toLong() and 0xFFFFFFFFL
                Message(type, (w1 and 0xFFFF).toInt(), (w1 shr 16).toInt(), mtu,
                    (s0 shr 24).toInt(), ((s0 shr 8) and 0xFF).toInt(), s1, buf.copyOfRange(p + 8, end))
            }
            off += (8 + len + 3) and 3.inv()
        }
        return out
    }
}

/** What the protocol or a preset's document could not do. [limit] marks the ones a user can run into, for the app to say in their language; [number] is what it counts. */
/** [Limit.GONE]: the unit left the cable (pulled, or switched off). */
open class ProtocolException(message: String, val limit: Limit = Limit.NONE, val number: Int = 0) : Exception(message) {
    enum class Limit { NONE, SILENT, GONE, SWITCH_FULL, CONTROLLERS_FULL, COMMANDS_FULL, IR_NOT_SHOWN, BANK_KEPT, NO_SECOND_BANK, HALF_WAY, NOT_KEPT, NO_COPY,
        /** the unit took a question and its answer had not come in time: what was asked about is not known, which is not "nothing there" */
        NOT_ENDED,
        /** the unit went to another preset before the save: nothing was saved */
        LEFT }

    /** The unit is there and this one thing was not done: the session goes on, and the person is told. */
    val goesOn get() = limit == Limit.IR_NOT_SHOWN || limit == Limit.NOT_ENDED || limit == Limit.LEFT || limit == Limit.NO_COPY
}

/** The unit's bulk endpoints, whatever carries them: Android's USB host, libusb on a computer, a wireless bridge. */
interface Link {
    /** wMaxPacketSize of the bulk IN endpoint */
    val mtu: Int

    /** the unit is on another device's USB, and this goes there over the network */
    val overNetwork: Boolean get() = false

    /** One OUT transfer. */
    fun write(data: ByteArray)

    /** One IN transfer of at most mtu bytes; empty when nothing came within the timeout. */
    fun read(timeoutMs: Int): ByteArray

    /**
     * One standard GET_STATUS on endpoint 0, to free a unit whose USB stopped (see Waker): false when it was not answered and
     * another may be. True too where there is no cable on this side, or no unit on it any more. Called while others transfer.
     */
    fun wake(): Boolean = true

    fun close()
}
