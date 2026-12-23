package br.app.hxpad.core

import java.util.zip.CRC32

/**
 * Line 6's updater app of the HX Stomp, as a stand-in, behaving as the disassembly of the one inside the 3.80.0 file shows (and as
 * the real code, run in an emulator, answered the commands in updater-golden.txt). Only the behaviour is here, no code of it.
 *
 * It reads its stream as the unit does: four bytes, of which the fourth is the command, then that command's arguments. A command it
 * does not know, or one that needs an image begun when none is, is ignored without a reply; a chunk that is refused for its order
 * leaves its words unread, to be taken as commands. Faults are what a test asks for: [corrupt] flips a bit of a chunk on its way,
 * [dropAfter] ends the stream, [refuse] makes the unit say no.
 */
class SimulatedUpdater(
    /** what the unit says it has */
    private val imageCount: Int = Installer.IMAGES,
    private val tail: ByteArray = DEVICE_TAIL,
    /** (image, chunk) whose data is changed on its way: the unit then finds a wrong checksum pair */
    private val corrupt: Pair<Int, Int>? = null,
    /** (image, chunk) after whose reply the stream is gone */
    private val dropAfter: Pair<Int, Int>? = null,
    /** the unit answers the handshake of this image with a no */
    private val refuse: Int? = null,
    /** the unit refuses the end of this image (its read-back does not check out) */
    private val refuseEnd: Int? = null,
    /** the unit's storage already holds these images (index to version word and body), as a file has them; the rest is erased */
    installed: Map<Int, Pair<Long, ByteArray>> = emptyMap(),
    /** the unit says this status of an image, whatever it holds */
    private val statusOf: Map<Int, Int> = emptyMap(),
) : Installer.UpdaterChannel {
    companion object {
        val DEVICE_TAIL = byteArrayOf(3, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 3, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0)
        /** the declared size of each image's partition, in sectors */
        val DECLARED = intArrayOf(0x8000, 0x800, 0x400, 0x800, 0x5000, 0x400, 0x8000, 0x800, 0x4000, 0x1202, 0xa0, 0xa0, 0x80400, 0x80400, 0x113a00)
        val CAPABILITIES = intArrayOf(1, 0x1000, 4, 1, 1, 0x2710, 2, 1, 0x2710, 3, 1, 0x1388, 4, 2, 1)
        fun typeOf(i: Int) = when (i) { 0 -> 2; 1 -> 1; else -> 6 }
    }

    /** the command codes taken, in order */
    val taken = ArrayList<Int>()
    /** each partition's bytes as the unit holds them, from the header sector on; empty is erased */
    val store = Array(Installer.IMAGES) { ByteArray(0) }
    /** the images begun, in order */
    val begun = ArrayList<Int>()
    var bootloaderCopied = false
        private set
    var restarted = false
        private set
    /** a chunk bigger than the unit's buffer arrived: the real unit would write past it */
    var overran = false
        private set
    /** a state this does not model came up */
    var unmodelled = false
        private set
    /** the unit refused a chunk for its order and so has words left that it takes as commands */
    var desynced = false
        private set
    /** how many bytes were written into partitions, header zeroings and commits included */
    var writes = 0
        private set
    private var tx = ByteArray(0)
    private var rx = ByteArray(0)
    private var dropped = false
    private val args = IntArray(7)
    private var active: Int? = null
    private var counter = 0
    private var received = 0L
    private val header = ByteArray(16)
    private var pos = 0

    init {
        for ((i, v) in installed) store[i] = word(0x56112603L) + word(v.first) + word(0) + word(v.second.size.toLong()) + ByteArray(496) + v.second
    }

    private fun w(b: ByteArray, i: Int) = RamImage.u32(b, 4 * i)
    private fun word(v: Long) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
    private fun words(vararg v: Int) = v.fold(ByteArray(0)) { a, x -> a + word(x.toLong() and 0xFFFFFFFFL) }
    private fun say(b: ByteArray) { tx += b }

    private fun storeAt(i: Int, at: Int, n: Int): ByteArray = ByteArray(n) { store[i].getOrElse(at + it) { 0xFF.toByte() } }

    private fun put(i: Int, at: Int, data: ByteArray, from: Int = 0, n: Int = data.size - from) {
        if (store[i].size < at + n) store[i] = store[i].copyOf(at + n).also { for (k in store[i].size until at) it[k] = 0xFF.toByte() }
        System.arraycopy(data, from, store[i], at, n)
        writes += n
    }

    // ---------------------------------------------------------------- the channel

    override fun send(data: ByteArray) {
        if (dropped || restarted) return
        rx += data
        while (!restarted && !dropped && rx.size >= 4 && command()) { /* one command after another */ }
    }

    override fun recv(n: Int, timeoutMs: Long): ByteArray {
        if (dropped) throw Installer.ChannelLost("the stream is gone")
        if (tx.size < n) throw Installer.ChannelLost("nothing came in $timeoutMs ms")
        return tx.copyOf(n).also { tx = tx.copyOfRange(n, tx.size) }
    }

    /** what the unit said and nobody read: the golden file's replies */
    fun said(): ByteArray = tx

    // ---------------------------------------------------------------- the unit's reading

    private fun fletcher(b: ByteArray): Pair<Long, Long> {
        val f = Installer.Fletcher()
        var i = 0
        while (i + 4 <= b.size) { f.add(RamImage.u32(b, i)); i += 4 }
        return f.a to f.b
    }

    /** Takes one command from rx, if all of it is there; false when it is not (nothing is taken then). */
    private fun command(): Boolean {
        val c = rx[3].toInt() and 0xFF
        var at = 4
        fun left() = rx.size - at
        fun done(): Boolean { rx = rx.copyOfRange(at, rx.size); return true }
        when (c) {
            1 -> { taken += 1; say(byteArrayOf(1, 4, 4, 4)); return done() }
            2 -> { taken += 2; say(words(0)); return done() }
            3 -> { taken += 3; say(words(imageCount) + tail); return done() }
            4 -> {
                if (left() < 4) return false
                taken += 4
                val id = w(rx.copyOfRange(at, at + 4), 0).toInt(); at += 4
                if (id in 0 until Installer.IMAGES) say(imageInfo(id))       // an id the unit does not have gets no reply
                return done()
            }
            5 -> {
                if (left() < 28) return false
                taken += 5
                for (k in 0 until 7) args[k] = w(rx.copyOfRange(at, at + 28), k).toInt()
                at += 28
                say(if (refuse == args[0]) words(0, 0x1000) + ByteArray(52) else words(*CAPABILITIES))
                return done()
            }
            6 -> {
                taken += 6
                val id = args[0]
                if (id in 0 until Installer.IMAGES) {
                    begun += id
                    store[id] = ByteArray(0)
                    put(id, 0, ByteArray(16))                               // the header's first 16 bytes zeroed: the image is no longer valid
                    active = id; counter = 0; received = 0; pos = 16; header.fill(0)
                    say(words(0))
                }
                return done()
            }
            7 -> {
                val id = active
                if (id == null) { taken += 7; return done() }              // nothing begun: not even its arguments are read
                if (left() < 12) return false
                val head = rx.copyOfRange(at, at + 12)
                if (w(head, 0).toInt() != counter) {                       // refused before the word count and the words are read
                    taken += 7; desynced = true
                    say(words(-2, 0)); at += 12
                    return done()
                }
                if (left() < 16) return false
                val count = RamImage.u32(rx, at + 12).toInt()
                if (left() < 16 + count * 4) return false
                taken += 7
                var body = rx.copyOfRange(at + 16, at + 16 + count * 4)
                at += 16 + count * 4
                if (count > Installer.CHUNK_WORDS) overran = true
                val k = w(head, 0).toInt()
                if (corrupt == id to k) body = body.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
                val (a, b) = fletcher(body)
                if (a != w(head, 1) || b != w(head, 2)) { say(words(-3, 0)); return done() }
                var i = 0
                while (i < body.size) {
                    if (received < 4) System.arraycopy(body, i, header, (received * 4).toInt(), 4)
                    else { put(id, pos, body, i, 4); pos += 4 }
                    received++; i += 4
                }
                counter++
                say(words(0, 0))
                if (dropAfter == id to k) dropped = true
                return done()
            }
            8 -> { taken += 8; active = null; return done() }
            9 -> {
                taken += 9
                val id = active ?: return done()                            // nothing begun: no reply
                active = null
                val f = Installer.Fletcher()
                var i = 0
                while (i < 16) { f.add(RamImage.u32(header, i)); i += 4 }
                val rest = storeAt(id, 16, (args[2] - 4) * 4)
                i = 0
                while (i < rest.size) { f.add(RamImage.u32(rest, i)); i += 4 }
                if (refuseEnd == id || f.a != (args[3].toLong() and 0xFFFFFFFFL) || f.b != (args[4].toLong() and 0xFFFFFFFFL)) { say(words(-5)); return done() }
                put(id, 0, header)                                          // the header goes in last
                if (typeOf(id) == 2 && !appChecks(id)) { say(words(-5)); return done() }
                if (typeOf(id) == 1) bootloaderCopied = true
                say(words(0))
                return done()
            }
            0xA -> {
                if (left() < 4) return false
                val more = RamImage.u32(rx, at) != 0L
                if (more && left() < 8) return false
                at += if (more) 8 else 4
                taken += 0xA
                say(ByteArray(12))
                restarted = true
                return done()
            }
            0xD -> {
                if (left() < 16) return false
                val count = RamImage.u32(rx, at + 12).toInt()
                if (left() < 16 + count * 4) return false
                taken += 0xD
                at += 16 + count * 4
                say(ByteArray(8))
                return done()
            }
            else -> return done()                                          // 0, 0xB, 0xC and the rest: ignored
        }
    }

    private fun imageInfo(id: Int): ByteArray {
        if (typeOf(id) == 1) return words(1, 0, 1, 4, 0, 0, 0)            // the bootloader's answer is always the same
        val h = storeAt(id, 0, 16)
        val status = statusOf[id] ?: when {
            w(h, 0) != 0x56112603L || w(h, 3) == 0L -> 4
            w(h, 3) > DECLARED[id].toLong() * 512 -> 5
            else -> 1
        }
        return words(status, w(h, 1).toInt(), typeOf(id), 4, 0, 0, 0)
    }

    /** The application image's own checks after it is written, as the updater app makes them: magic, kind 2, a CRC that matches. */
    private fun appChecks(id: Int): Boolean {
        val a = storeAt(id, 512, 0x34)
        if (w(a, 0) != 0x230B0C5EL || w(a, 3) != 2L || w(a, 2) == 0L) return false
        val size = w(a, 1).toInt()
        if (size > 0x400000 || size < 0x34) return false
        if (w(a, 10) != 0L) unmodelled = true
        return CRC32().also { it.update(storeAt(id, 512 + 0x34, size - 0x34)) }.value == w(a, 2)
    }
}
