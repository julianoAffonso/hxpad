package br.app.hxpad.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One stream to a service of the unit, its select-service handshake done: requests as MessagePack maps, answers likewise. */
class Channel(private val streams: Streams, local: Int, remote: Int, private val service: Int, private val timeoutMs: Long = 3000,
              /** asked before each command goes out; what it throws stops the command */
              private val gate: (command: Int) -> Unit = {},
              /** for a unit that is none, whose words are all here once it answered: [drain] ends when nothing came for this long. Null: by the clock */
              private val quietMs: Int? = null) {
    private val stream = streams.stream(local, remote, timeoutMs)
    private var seq = 0
    /** the requests whose last answer had not come when the wait for it was over: it can still come, before the next one's */
    private val unanswered = HashSet<Long>()
    /** what those requests' last answers said, once they came: the newest few */
    private val came = LinkedHashMap<Long, Mp.Map>()
    /** the number of the last request sent */
    val number get() = seq

    init {
        write(header(1, service, 1) + byteArrayOf(service.toByte()))
        val (_, _, body) = readMessage(timeoutMs)
        if (!body.contentEquals(byteArrayOf(service.toByte()))) throw ProtocolException("service $service was not selected")
    }

    private fun header(a: Int, s: Int, length: Int) =
        ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putShort(a.toShort()).putShort(s.toShort()).putInt(length).array()

    private fun write(data: ByteArray) {
        val max = (stream.peerMtu.takeIf { it > 0 } ?: 512) - 16
        var at = 0
        while (at < data.size) {
            val n = minOf(max, data.size - at)
            stream.write(data.copyOfRange(at, at + n), timeoutMs)
            at += n
        }
    }

    private fun readMessage(timeout: Long): Triple<Int, Int, ByteArray> {
        val h = ByteBuffer.wrap(stream.read(8, timeout)).order(ByteOrder.LITTLE_ENDIAN)
        val a = h.short.toInt() and 0xffff
        val s = h.short.toInt() and 0xffff
        val length = h.int
        var body = ByteArray(0)
        while (body.size < length) {
            body += stream.read(minOf(length - body.size, 0x400), timeout)
            stream.windowUpdate()
        }
        if (length == 0) stream.windowUpdate()
        return Triple(a, s, body)
    }

    /**
     * The next answer to the request just sent. The unit puts the request's own number in its answer: one that carries the
     * number of a request given up on (a save that took longer than the wait for its end) is that one's, come late, and is
     * passed over. Taken for this request's, it would put every answer from then on one command behind.
     */
    private fun answer(timeout: Long): Mp.Map {
        unanswered += seq.toLong()
        while (true) {
            val rep = Mp.decode(readMessage(timeout).third).map ?: throw ProtocolException("the answer is not a map")
            val its = rep[SEQ]?.long
            val late = its != null && its != seq.toLong() && its in unanswered
            if (rep[STATUS]?.long != 1L) unanswered -= if (late) its else seq.toLong()
            if (!late) return rep
            keep(its, rep)
        }
    }

    private fun keep(number: Long, rep: Mp.Map) {
        if (rep[STATUS]?.long == 1L) return
        came[number] = rep
        while (came.size > 8) came.remove(came.keys.first())
    }

    /**
     * Whether the last answer of an earlier request, one [request] gave up on, has come since: false while it has not. Throws
     * when it was a refusal.
     */
    fun ended(command: Int, number: Int): Boolean {
        streams.poll(20)
        while (stream.buffered >= 8) {
            val rep = Mp.decode(readMessage(timeoutMs).third).map ?: continue
            rep[SEQ]?.long?.let { if (rep[STATUS]?.long != 1L) unanswered -= it; keep(it, rep) }
        }
        return ok(command, came.remove(number.toLong()) ?: return false).let { true }
    }

    private fun ok(command: Int, rep: Mp.Map): Mp {
        if (rep[STATUS]?.long != 0L) throw RefusedException(command, rep[STATUS]?.long, rep[RESULT]?.map?.get(ERROR)?.long)
        return rep[RESULT] ?: Mp.Nil
    }

    /** The result (key 0x68) of a command, or null when the unit accepted it and its end had not come in [pendingWaitMs] (see [ended]). */
    fun request(command: Int, params: Mp = Mp.Nil, timeout: Long = timeoutMs, pendingWaitMs: Long = 1500): Mp? {
        gate(command)
        seq = (seq + 1) and 0xffff
        val req = Mp.encode(Mp.map(SEQ to Mp.Int(seq.toLong()), CMD to Mp.Int(command.toLong()), PARAMS to params))
        write(header(1, service, req.size) + req)
        var rep = answer(timeout)
        if (rep[STATUS]?.long == 1L) {
            val end = System.nanoTime() / 1_000_000 + pendingWaitMs
            while (System.nanoTime() / 1_000_000 < end && stream.buffered < 8) streams.poll(50)
            if (stream.buffered < 8) return null
            rep = answer(timeout)
        }
        return ok(command, rep)
    }

    /** A command's whole first answer, as it comes (for looking at a command not yet understood). */
    fun raw(command: Int, params: Mp = Mp.Nil, timeout: Long = timeoutMs): Mp {
        seq = (seq + 1) and 0xffff
        val req = Mp.encode(Mp.map(SEQ to Mp.Int(seq.toLong()), CMD to Mp.Int(command.toLong()), PARAMS to params))
        write(header(1, service, req.size) + req)
        return Mp.decode(readMessage(timeout).third)
    }

    /** Every message that arrives within the time, or with [quietMs] until it is quiet: the notify stream's. */
    fun drain(ms: Long): List<Mp> {
        val got = ArrayList<Mp>()
        val end = System.nanoTime() / 1_000_000 + ms
        while (quietMs != null || System.nanoTime() / 1_000_000 < end) {
            if (stream.buffered < 8) { if (!streams.poll(quietMs ?: 50) && quietMs != null) break; continue }
            got += runCatching { Mp.decode(readMessage(timeoutMs).third) }.getOrDefault(Mp.Nil)
        }
        return got
    }

    /** whether a message is here already, unread; asks nothing and waits for nothing */
    val waiting get() = stream.buffered >= 8

    fun close() = stream.close()

    companion object {
        const val SEQ = 0x66L
        const val CMD = 0x64L
        const val PARAMS = 0x65L
        const val STATUS = 0x67L
        const val RESULT = 0x68L
        const val ERROR = 0x6fL
    }
}

/** The unit said "accepted" to a whole preset and holds an empty one: see [Session.write]. */
class NotTakenException(val blocks: Int) : Exception("the unit did not keep the preset: it holds none of its $blocks blocks")

/** The unit said "accepted" to a whole preset and holds the one it had before: see [Session.write]. */
class NotAppliedException : Exception("the unit kept the preset it had: what was written did not take")

/** A preset with blocks was sent and the edit buffer has none: the one thing a dropped preset looks like. */
fun emptied(sent: Preset, held: Preset): Boolean = sent.blocks.isNotEmpty() && held.blocks.isEmpty()

/** A preset that changes something was sent and the edit buffer is as it was before, in everything that was to change. */
fun ignored(before: Preset, sent: Preset, held: Preset): Boolean = differs(before, sent) && !differs(before, held)

/**
 * Whether two presets differ in something a write asks for: blocks, their values, how the rows run, the split and the merge, the ends, what is
 * assigned, the commands, the snapshots' names. Not in what a unit makes its own way on any load (a footswitch's default label
 * and LED, snapshots marked visited, the running tempo, a value its firmware adds after a model's own): a preset that differs
 * from the last one only there was not ignored.
 */
private fun differs(a: Preset, b: Preset): Boolean {
    fun values(x: List<Mp>, y: List<Mp>) = x.zip(y).any { (v, w) -> v != w }
    val blocks = b.blocks.associateBy { it.row to it.column }
    if (a.blocks.size != b.blocks.size || a.blocks.any { x -> blocks[x.row to x.column].let { y ->
            y == null || x.model != y.model || x.secondModel != y.secondModel || x.on != y.on || values(x.values, y.values) || values(x.second, y.second) } }) return true
    if (a.blocks.any { it.row == 1 } && listOf(Preset.SPLIT, Preset.MERGE).any { c -> val x = a.routing(c); val y = b.routing(c)
            x?.model != y?.model || values(x?.values.orEmpty(), y?.values.orEmpty()) || a.routingPosition(c) != b.routingPosition(c) }) return true
    if (a.ownSend != b.ownSend || a.rows != b.rows || a.inputSource != b.inputSource || values(a.endValues(0), b.endValues(0)) || values(a.endValues(9), b.endValues(9))) return true
    if (a.ownSend && a.sendValues != b.sendValues) return true
    fun switches(p: Preset) = p.switches.map { listOf(it.switch, it.kind, it.cell, it.param, it.part, it.custom, it.momentary, it.colour) }.toSet()
    fun controllers(p: Preset) = p.controllers.map { it.copy(index = 0) }.toSet()
    return switches(a) != switches(b) || controllers(a) != controllers(b) || a.commands.filter { it.type != 0 } != b.commands.filter { it.type != 0 } ||
        a.snapshots.map { it.name to it.colour } != b.snapshots.map { it.name to it.colour } ||
        b.blocks.any { a.snapshotFollows(it.cell) != b.snapshotFollows(it.cell) }
}


class RefusedException(val command: Int, val status: Long?, val error: Long?) :
    Exception("command 0x%02x refused: status %s, error %s".format(command, status, error)) {
    /** The unit did not take a model because the preset would count over its DSP limit. */
    val noDsp get() = command == 0x28 && error == NO_DSP

    companion object { const val NO_DSP = -306L }
}

/**
 * A session with a running HX Stomp, as HX Edit holds one: the editor service, the notify service (the unit hangs after some
 * thirty preset writes when nobody reads its notifications) and, when asked for, the librarian.
 */
class Session(link: Link, private val timeoutMs: Long = 3000,
              /** how long the notify stream is read after a command that makes the unit talk; null: as long as each command asks, a second at least.
               *  More than 0 is for a unit that is none: every reading of that stream then ends once it was quiet for so long */
              private val settleMs: Long? = null,
              /** how long a save or a rename that did not say its end is looked for in its slot, and how long a deleted IR may stay listed */
              private val endMs: Long = 15000, private val goneMs: Long = 15000,
              /** how long the last answer of a save or a rename is waited for after its acknowledgement; null: 4 s and 3 s, as each asks */
              private val pendingMs: Long? = null,
              /** see [Streams.hushed] */
              hushMs: Long = Wire.HUSH_MS) {
    private val quietMs = settleMs?.takeIf { it > 0 }?.toInt()
    private val streams = Streams(link, wakes = true, hushMs = hushMs)
    /** The app was silent for so long that the unit has ended this session: only a new one is answered. */
    val hushed get() = streams.hushed
    private val editor = Channel(streams, 0x1000, 0x03ED, 6, timeoutMs)
    private val notify = Channel(streams, 0x1002, 0x03F0, 4, timeoutMs, quietMs = quietMs)
    private val librarian by lazy { Channel(streams, 0x1001, 0x03EF, 2, timeoutMs) }
    private var librarianOpen = false

    data class Current(val setlist: Int, val preset: Int, val name: String)

    private fun settle(ms: Long) { hear(settleMs ?: maxOf(ms, 1000)) }

    /**
     * What the unit said meanwhile of a value or of a block's on and off, on a firmware with two snapshot banks: there a
     * screen cannot read the edit buffer again at every change (see [preset]), and follows the unit by these instead.
     */
    private val said = ArrayList<Mp>()
    private fun hear(ms: Long): List<Mp> = notify.drain(ms).also { if (banks != null) { said += it; if (said.size > 2000) said.subList(0, said.size - 2000).clear(); if (!keeping) it.forEach(::mine) } }

    /**
     * What was changed in the snapshot of the second bank that plays, since it began to: (cell, part, index) to a value, the
     * part -1 for on and off. With Global Settings > Snapshot Edits on Discard the unit drops a snapshot's unsaved changes
     * when it leaves it, and a read or a write of the edit buffer leaves it (the recall of the first bank and back). So
     * around those ([kept]) the changes are sent again. With Recall, as seen on a unit, they stay and nothing is sent.
     */
    private val own = LinkedHashMap<Triple<Int, Int, Int>, Mp>()
    /** the cells whose block a whole write just took away or replaced: what was changed in the one that was there is nobody's */
    private var replaced = emptySet<Int>()
    private var keeping = false
    private var discards: Boolean? = null
    private fun mine(notice: Mp) {
        val m = notice.map ?: return
        val code = m[0x69]?.long?.toInt()
        if (code == 0x2e) { own.clear(); return }          // another snapshot
        if (banks?.other != true) return
        val inner = m[0x6a]?.map?.get(0x6a)?.map ?: return
        val cell = inner[0x62]?.long?.toInt() ?: return
        if (code == 0x31) inner[0x3b]?.let { own[Triple(cell, -1, 0)] = it }
        if (code == 0x1e) inner[0x77]?.let { own[Triple(cell, inner[0x1a]?.long?.toInt() ?: 0, inner[0x1c]?.long?.toInt() ?: return)] = it }
    }
    private fun <T> kept(work: () -> T): T {
        if (banks?.other != true) return work()
        if (discards == null) discards = (global(SNAPSHOT_EDITS) as? Mp.Int)?.value == 1L
        if (discards != true || own.isEmpty()) return work()
        val mine = LinkedHashMap(own)
        val within = keeping
        keeping = true
        went = null
        try { return work() } finally {
            went?.let { (from, to) -> mine.moved(from, to) }; went = null
            mine.keys.removeAll { it.first in replaced }
            if (banks?.other == true) for ((key, value) in mine) runCatching {
                if (key.second < 0) editor.request(0x29, Mp.map(0x62L to Mp.Int(key.first.toLong()), 0x3bL to value))
                else editor.request(0x1e, Mp.map(0x62L to Mp.Int(key.first.toLong()), 0x1dL to Mp.Bool(true), 0x1aL to Mp.Int(key.second.toLong()), 0x1cL to Mp.Int(key.third.toLong()), 0x77L to value))
            }.onFailure { if (it !is RefusedException) throw it }      // a block that is gone, or another model there now
            notify.drain(settleMs ?: HEARD_MS)
            keeping = within
            own.clear(); own.putAll(mine)
        }
    }
    /** the block [moved] just took to another cell: what was changed in it is the block's, wherever it is */
    private var went: Pair<Int, Int>? = null
    private fun MutableMap<Triple<Int, Int, Int>, Mp>.moved(from: Int, to: Int) =
        filterKeys { it.first == from }.forEach { (key, value) -> remove(key); this[key.copy(first = to)] = value }
    private fun withMine(p: Preset): Preset = own.entries.fold(p) { q, (key, value) ->
        val b = q.blocks.firstOrNull { it.cell == key.first } ?: return@fold if (key.second != 0) q else runCatching { q.withPathValue(key.first, key.third, value) }.getOrDefault(q)
        runCatching { if (key.second < 0) q.withOn(key.first, (value as Mp.Bool).value) else q.withValue(b.row, b.column, key.third, value, key.second) }.getOrDefault(q)
    }
    /** What [hear] kept since it was last asked, oldest first; see [Preset.following]. */
    fun said(): List<Mp> = said.toList().also { said.clear() }
    /** That, left where it is: what came while another command waited for its answer, and nobody has asked for yet. */
    fun unread(): List<Mp> = said.toList()

    /**
     * After a command that the unit answers once it is done, as measured on one with `desk timing` and `desk answers` (a preset or
     * a whole edit buffer in 1.5 s, the others in 0.1 s at most, and nothing changed after the answer): only what it says of it
     * meanwhile is taken in. [there] looks whether it is so, for a unit that answers sooner than it is done; that one gets its second.
     */
    private fun done(there: () -> Boolean = { true }) {
        hear(settleMs ?: HEARD_MS)
        if (!there()) settle(1000)
    }

    /**
     * Whether the unit said something that nobody has read yet: with the answers to other commands, or since, and still in the
     * cable. Asks the unit nothing, and waits a millisecond at most once there is nothing more.
     */
    fun noticed(): Boolean {
        while (!notify.waiting && streams.poll(1)) { /* what had come is handed to its stream */ }
        return notify.waiting
    }

    fun current(): Current {
        val r = editor.request(0x17)?.map ?: throw ProtocolException("no current preset")
        return Current(r[SETLIST]?.long?.toInt() ?: 0, r[PRESET]?.long?.toInt() ?: 0, (r[NAME] as? Mp.Str)?.text?.substringBefore('\u0000') ?: "")
    }

    /** The preset names of a setlist, in order. */
    fun presetNames(setlist: Int = current().setlist): List<String> {
        librarianOpen = true
        val r = librarian.request(0x01, Mp.map(SETLIST to Mp.Int(setlist.toLong())), maxOf(timeoutMs, 5000))?.list ?: emptyList()
        return r.flatMap { e -> e.map?.entries?.map { (_, info) -> (info.map?.get(NAME) as? Mp.Str)?.text?.substringBefore('\u0000') ?: "" } ?: emptyList() }
    }

    fun select(preset: Int, setlist: Int = current().setlist): Current {
        editor.request(0x14, Mp.map(SETLIST to Mp.Int(setlist.toLong()), PRESET to Mp.Int(preset.toLong())), maxOf(timeoutMs, 10000))
        if (banks != null) snapBanks()                 // a loaded preset starts in its first bank
        own.clear()
        forget(); leftAt = null
        done { current().preset == preset }
        return current()
    }

    /**
     * A stored preset into the edit buffer, sure that it is there: a firmware with fewer knobs than the one that saved it
     * answers the selection as done and holds an empty preset. Then the stored document is written instead, as `fit` makes it
     * for this unit; if that is not kept either, [NotTakenException], and nobody saves the empty one over another slot.
     */
    fun load(preset: Int, fit: (Preset) -> Preset = { it }) {
        select(preset)
        val stored = stored(preset)?.let(Preset::decode) ?: return
        if (emptied(stored, preset())) write(fit(stored))
    }

    /**
     * The edit buffer. While a snapshot of the second bank plays ([snapBanks]) HXtra answers the read by recalling the first
     * bank and coming back, and what comes is the first bank's: its snapshots, and its blocks' values and on and off. That is
     * the document a whole write wants ([write]). On its way back the unit says every value and every on and off that differ
     * in the snapshot that plays (seen on a unit, 25/12/2026: a block turned off and a knob moved in snapshot 5 came back
     * so, and were not lost by the read). [asPlayed] waits for those and gives the blocks as they are heard; the snapshots
     * in it are still the first bank's, so it is for a screen, never for a write.
     */
    fun preset(asPlayed: Boolean = false): Preset {
        val other = banks?.other == true
        if (other && asPlayed) { hear(20); said.clear() }       // what was said before the read is older than what it brings
        var dropped = false
        val p = kept {
            dropped = keeping
            val r = editor.request(0x16, timeout = maxOf(timeoutMs, 5000))
            val bytes = (r as? Mp.Str)?.bytes ?: (r as? Mp.Bin)?.bytes ?: throw ProtocolException("the edit buffer did not come")
            val p = Preset.decode(bytes)
            if (other) again()
            if (!other || !asPlayed) return@kept p
            val back = ArrayList<Mp>()
            var got = notify.drain(settleMs ?: BANK_BACK_MS)
            while (got.isNotEmpty() && back.size < 4000) { back += got; got = notify.drain(settleMs ?: 150) }
            p.following(back)
        }
        return if (dropped && other && asPlayed) withMine(p) else p      // what the unit dropped on its way and was sent again
    }

    /**
     * The snapshot banks of HXtra's More Snapshots (its command 0x65, which Line 6's firmware and HX Edit do not have):
     * whether the preset has a second bank, which one plays, the snapshot that plays (0..5: the bank times three and its
     * place in it) and the six names, empty for one never named. A build with nine snapshots gives nine names, and says at
     * key 4 whether the preset has the third bank, or at key 5 where 4 is the colours.
     */
    data class SnapBanks(val second: Boolean, val live: Int, val current: Int, val names: List<String>,
                         /** the LED colours of them all, 0 the unit's own choice; empty on a build that does not give them */
                         val colours: List<Int> = emptyList(),
                         /** the preset has snapshots 7 to 9 */
                         val third: Boolean = false) {
        /** a snapshot of the second bank, or of the third, plays: the edit buffer an editor is given is not what is heard */
        val other get() = live != 0
        /** the preset has snapshots after the first three */
        val more get() = second || third
        /** the build has a third bank to give a preset, whether or not this one has it */
        val nine get() = names.size > 6 || third
        /** snapshot 1..9 by its number less one is one the preset has: asked for another, the unit would make its bank */
        fun has(index: Int) = when (index / 3) { 0 -> true; 1 -> second; 2 -> third; else -> false }
        /** the first snapshot, by its number less one, of the next three this build can give the preset; null when it has them all */
        val toMake: Int? get() = if (!second) 3 else if (nine && !third) 6 else null
    }

    /** What the unit last said of its banks; null on a firmware without them, and before it was asked. */
    @Volatile var banks: SnapBanks? = null
        private set
    /** whether it was asked, so that a firmware that has no such command is not asked again */
    private var banksAsked = false

    private fun banks(answer: Mp?): SnapBanks? = answer?.map?.let { r ->
        SnapBanks((r[0] as? Mp.Bool)?.value ?: false, r[1]?.long?.toInt() ?: 0, r[2]?.long?.toInt() ?: 0,
            r[3]?.list.orEmpty().map { (it as? Mp.Str)?.text?.substringBefore('\u0000') ?: "" }, r[4]?.list.orEmpty().map { it.long?.toInt() ?: 0 },
            (r[4] as? Mp.Bool ?: r[5] as? Mp.Bool)?.value ?: false)
    }.also { banks = it; banksAsked = true }

    /**
     * The snapshot that plays asked for again, after a read that made the unit leave its bank and come back ([preset]). Without it a
     * block turned on or off from then on, here or with a footswitch, is heard but not in the snapshot once it is left; a value is
     * (seen on a unit, 26/12/2026).
     */
    private fun again() {
        // asked first which it is: a whole preset may just have taken the banks away, and a snapshot of one that is gone would be made
        val now = snapBanks()?.takeIf { it.other } ?: return
        banks(editor.request(0x65, Mp.map(0x5cL to Mp.Int(now.current.toLong())), maxOf(timeoutMs, 5000)))
    }

    /** The banks as they are now; null, and never asked again by [select], on a firmware that refuses the command. */
    fun snapBanks(): SnapBanks? = banks(try { editor.request(0x65) } catch (e: RefusedException) { null })

    /**
     * Snapshot 1..6, or 1..9, by its number less one, as HXtra's MIDI CC 69 does: in the bank that plays it is Line 6's own recall, in
     * the other the unit changes bank first. Only for a snapshot that exists: asked for one of a preset without its
     * bank, the unit would make one.
     */
    fun selectSnapshot(index: Int): SnapBanks? {
        if (!keeping) own.clear()
        val r = banks(editor.request(0x65, Mp.map(0x5cL to Mp.Int(index.toLong())), maxOf(timeoutMs, 5000)))
        done()
        return r
    }

    /**
     * The LED colour of a snapshot by its number less one, on a build whose banks command gives the colours
     * ([SnapBanks.colours]): one that does not would take the same request for "play this snapshot". Nothing is selected.
     */
    fun setSnapshotColour(index: Int, colour: Int) {
        if (banks?.colours?.getOrNull(index) == null) throw ProtocolException("this firmware gives an editor no way to a snapshot's colour")
        banks(editor.request(0x65, Mp.map(0x5cL to Mp.Int(index.toLong()), SNAP_COLOUR to Mp.Int(colour.toLong())), maxOf(timeoutMs, 5000)))
        done()
    }

    /**
     * Before the edit buffer is replaced for good, as a restore does: when the loaded preset is one that takes no whole preset
     * ([Preset.keepsOthersOut]), another stored one is selected first, which is what the firmware's own notes say to do. Without
     * it one such preset in a backup would keep out every one after it. The edits in the buffer are lost, as they would be.
     * The same for a loaded preset with HXtra's snapshots 4 to 6 or 7 to 9: a whole write keeps them, and the save would put them
     * into the restored preset (seen on a unit). So the one selected has none of its own; where every slot has them, the
     * write itself says there are none ([write]).
     */
    fun makeWay() {
        val shut = preset().keepsOthersOut
        if (!shut && (banksAsked && banks == null || snapBanks()?.more != true)) return
        val here = current().preset
        fun look(n: Int) = runCatching { stored(n)?.let(Preset::decode).let { Way(it?.keepsOthersOut == true, it?.hasMoreSnapshots == true) } }.getOrElse { if (it is ProtocolException && (it.limit == ProtocolException.Limit.SILENT || it.limit == ProtocolException.Limit.GONE)) throw it; Way(true, true) }
        // a position once found in the way is not read again until it is written; one that was free is looked at before it is used
        fun free(fits: (Way) -> Boolean) = (0 until 126).map { (lastWay + it) % 126 }.firstOrNull { n -> n != here && ways[n].let { it == null || fits(it) } && look(n).also { ways[n] = it }.let(fits) }
        val to = free { !it.shut && !it.more } ?: (if (shut) free { !it.shut } else null) ?: return
        lastWay = to
        select(to)
    }

    /** What a stored preset is for [makeWay]: one that takes no other over it, one with snapshots after the third. */
    private class Way(val shut: Boolean, val more: Boolean)
    private val ways = HashMap<Int, Way>()
    private var lastWay = 0

    /** How many whole presets had to be sent a second time in this session: each was one the unit said yes to and dropped. */
    var rewrites = 0
        private set

    /**
     * Writes the whole edit buffer; nothing is saved to the unit's storage. The unit's answer does not tell whether it kept the
     * preset: a customised firmware's Edit Keep, before its fix of 2026-12-22, could hand the loader a record it drops, and the
     * unit then answers "accepted" and holds an empty preset under the old name. So the edit buffer is read back. An emptied one
     * holds no block for Edit Keep to note, so the same write a second time is kept; if it is not, [NotTakenException], and
     * nobody goes on to save an empty preset over a slot.
     *
     * A customised firmware's More Blocks refuses the write on purpose while the preset the unit holds has a block on the second
     * row and either two blocks in one column (always so above eight) or its rows in series: it keeps HX Edit's copy, which
     * knows one block a column, from taking the second row away. That refusal comes after the "accepted", so it is not seen
     * here, and sending again changes nothing. So the edit buffer is also read first: one that comes back as it was, when
     * something was to change, is a [NotAppliedException], and nobody takes the old preset for the new one, on the screen or
     * in a slot. The commands for one block (its model, a value, on and off, a move to a free cell) are not refused. A preset
     * that the firmware would take with nothing on the second row is then written by a way round ([around]).
     *
     * [whole]: another preset in the place of the loaded one, not an edit of it. Snapshots 4 to 6, and 7 to 9, are then the document's
     * own or none ([SecondBank]). By the firmware's sources a document that says so loses the bank the unit had; the unit is asked
     * after, and where it kept it the preset that was there is put back and this throws. A document that says itself what its
     * second bank is always goes this way.
     *
     * [back]: an edit that is a step back or forward, to a document that was there before.
     */
    fun write(preset: Preset, whole: Boolean = false, back: Boolean = false) {
        returning = back
        try { written(preset, whole) } finally { returning = false }
    }
    private fun written(preset: Preset, whole: Boolean) {
        // a document that has the snapshots after the third says their values by the numbers it has
        val sent = if (preset.hasMoreSnapshots) preset.tidy() else preset.dense()
        if (whole || sent.saysSecondBank) return replace(sent)
        if (banks?.more == true) carrying(sent) else edited(sent)
    }

    /**
     * The snapshots 4 to 9 keep the value of each controller by the controller's number, and a whole write leaves theirs as they
     * are: one taken away gives its number to the next, and there the next then has the value of the one that is gone (seen on
     * a unit, 26/12/2026). So when the numbers of those that stay change, each of these snapshots is played before the write and
     * what it gives them is read, and after it each is given that again; then the one that played plays. A controller new in a
     * number another had, now or before ([old]), starts there as in the document. Nothing more than the write is done otherwise.
     *
     * With Snapshot Edits on Discard the unit would drop the values as each snapshot is left: nothing is tried, and
     * [laterLost] says so, as it does when a value did not stay.
     */
    private fun carrying(sent: Preset) {
        val before = preset()
        val blocks = sent.blocks.map { it.cell }.toSet()
        // the unit may take away itself what is assigned to a block that is not there any more
        val without = sent.controllers.filter { it.cell in Preset.ROW_A + Preset.ROW_B && it.cell !in blocks }.sortedByDescending { it.index }.fold(sent) { p, c -> p.without(c) }
        val had = before.controllers.filter { it.recalled }.map(::key).toSet()
        val moved = (renumbered(before, sent) + renumbered(before, without)).map(::key).toSet()
        if (moved.isEmpty()) { edited(sent, before); leaving(before, without); return returned(without) }
        inLater(before, moved.any { it in had }) { edited(sent) }
    }

    /**
     * [change], and after it the values of the controllers it gave another number, in each of the snapshots 4 to 9: those they had
     * there, [read] before it, or for a new one the document's.
     */
    private fun inLater(before: Preset, read: Boolean, change: () -> Unit) {
        if ((global(SNAPSHOT_EDITS) as? Mp.Int)?.value == 1L) { change(); leaving(before, preset()); lost = true; return }
        val played = banks!!.current
        // the one that plays last: so it is there again with no recall more
        val later = (3 until 9).filter { banks!!.has(it) }.sortedBy { it == played }
        val mine = LinkedHashMap(own)
        var written = false
        try {
            val held = LinkedHashMap<Int, Preset>()
            if (read) for (n in later) { play(n); held[n] = settled() }
            play(played)
            if (played >= 3) own.putAll(mine)
            changed = emptySet()
            change()
            written = true
            mine.keys.removeAll { it.first in changed }
            val now = preset()
            val to = renumbered(before, now)
            leaving(before, now)
            for (c in before.controllers) if (c.recalled && gone.containsKey(key(c)) && held.isNotEmpty()) gone[key(c)] = held.mapNotNull { (n, p) -> value(p, c)?.let { n to it } }.toMap()
            val had = before.controllers.filter { it.recalled }.map(::key).toSet()
            fun wanted(n: Int, c: Preset.Controller) = (if (key(c) in had) held[n]?.let { value(it, c) } else if (returning) gone[key(c)]?.get(n) else null) ?: value(now, c)
            // it was there with values of its own, which nobody read before it went
            if (returning && to.any { c -> key(c) !in had && gone[key(c)].isNullOrEmpty() }) lost = true
            if (to.isNotEmpty()) {
                for (n in later) {
                    play(n)
                    for (c in to) wanted(n, c)?.let { setValue(c.cell, c.param, it, c.part) }
                    notify.drain(settleMs ?: KEPT_MS)          // a value sent just before another snapshot is asked for is not in the one left
                }
                val first = later.first()
                play(first)
                if (preset(asPlayed = true).let { p -> to.any { c -> wanted(first, c).let { v -> v != null && value(p, c) != v } } }) lost = true
                else for (c in to) { left -= c.index; whose -= c.index }
            }
            returned(now)
        } catch (e: RefusedException) { if (!written) throw e; lost = true
        } catch (e: Exception) { if (written || e !is NotAppliedException) lost = true; throw e      // cut in the middle: some have their values, some not
        } finally {
            if (banks?.current != played) try { selectSnapshot(played) } catch (e: RefusedException) { }
            own.clear(); if (played >= 3) own.putAll(mine)
            said.clear()              // what the others were given is not the preset's that plays
        }
    }
    /**
     * The snapshot just played, as it is heard, when its values are to be written: they come after the read, and over a Wi-Fi that
     * stood still may be late. Another question answered says that all that was sent before it is here.
     */
    private fun settled(): Preset {
        val p = preset(asPlayed = true)
        snapBanks()
        val late = notify.drain(settleMs ?: LATE_MS)
        return if (late.isEmpty()) p else p.following(late)
    }
    /** What came back is there again: its number is its own. */
    private fun returned(now: Preset) {
        for (c in now.controllers) if (c.recalled) { gone -= key(c); if (whose[c.index] == key(c)) { whose -= c.index; left -= c.index } }
    }
    private fun play(n: Int) { if (banks?.current != n) selectSnapshot(n) }
    private fun key(c: Preset.Controller) = Triple(c.cell, c.part, c.param)
    private fun value(p: Preset, c: Preset.Controller): Mp? = (if (c.part == 1) p.blocks.firstOrNull { it.cell == c.cell }?.second else p.pathValues(c.cell))?.getOrNull(c.param)
    /** a snapshot gives its value back; what a pedal moves stands where the pedal does */
    private val Preset.Controller.recalled get() = !bypass && source != 1 && source != 2
    /**
     * The controllers of [now] to which the snapshots 4 to 9 would give a value that is not theirs: those with another number than
     * they had, and those new, or a pedal's till now, in a number that was or may have been another's.
     */
    private fun renumbered(before: Preset, now: Preset): List<Preset.Controller> {
        val was = before.controllers.filter { !it.bypass }.associateBy { key(it) }
        val taken = before.controllers.map { it.index }.toSet()
        fun at(p: Preset, cell: Int) = p.blocks.firstOrNull { it.cell == cell }?.let { it.model to it.secondModel }
        // its block was moved, and it has gone with it under the number it had: the same one, with its own values
        fun carried(c: Preset.Controller) = before.controllers.firstOrNull { !it.bypass && it.index == c.index && it.part == c.part && it.param == c.param && it.cell != c.cell &&
            at(before, it.cell) != null && at(before, it.cell) == at(now, c.cell) && at(now, it.cell) != at(before, it.cell) && at(before, c.cell) != at(now, c.cell) }
        return now.controllers.filter { c -> c.recalled && (was[key(c)] ?: carried(c)).let { w ->
            if (w == null) c.index in taken || old(c.index) && !kept(c) else w.index != c.index || !w.recalled && old(c.index) && !kept(c) } }
    }

    /**
     * The numbers in which the snapshots 4 to 9 of the preset in use may still have the value of a controller that is gone, or has
     * gone to a pedal: the firmware takes nothing out of their tables, and gives it to the next one there (seen on a unit,
     * 26/12/2026). Those left free since the preset was loaded are noted as it happens ([leaving]); those it came with are
     * read from the stored preset, once and only when one is asked about. One too many costs time and no more.
     */
    private val left = HashSet<Int>()
    /** whose value each of those is, of the ones left free since the preset was loaded */
    private val whose = HashMap<Int, Triple<Int, Int, Int>>()
    /** the controllers taken away or gone to a pedal since then, with the values they had in each of the snapshots 4 to 9 where those were read; for a step back ([returning]) */
    private val gone = HashMap<Triple<Int, Int, Int>, Map<Int, Mp>>()
    /** the document written is one that was there before: what comes back in it comes back with its own values */
    private var returning = false
    private fun forget() { left.clear(); whose.clear(); gone.clear(); leftRead = false }
    /** the firmware still has, under this number, this controller's own values */
    private fun kept(c: Preset.Controller) = returning && whose[c.index] == key(c)
    /** the position they are of; null: whichever is loaded */
    private var leftAt: Int? = null
    private var leftRead = false
    private fun here() = current().also { c -> if (leftAt != null && leftAt != c.preset) forget(); leftAt = c.preset }
    private fun old(number: Int): Boolean {
        val at = here()
        if (!leftRead) {
            documentTold(at.preset, at.setlist)?.let { d -> runCatching { Preset.decode(d) }.getOrNull() }?.let(::came)
            leftRead = true
        }
        return number in left
    }
    private fun came(p: Preset) { left += SecondBank.numbers(p) - p.controllers.filter { it.recalled }.map { it.index }.toSet() }
    private fun leaving(before: Preset, now: Preset) {
        val has = now.controllers.filter { it.recalled }.map { key(it) to it.index }.toSet()
        val still = now.controllers.filter { !it.bypass }.map { key(it) to it.index }.toSet()
        val free = before.controllers.filter { c -> (key(c) to c.index).let { if (c.recalled) it !in has else c.bypass || it !in still } }
        if (free.isEmpty()) return
        here()
        for (c in free) { left += c.index; if (c.recalled) whose[c.index] = key(c) else whose -= c.index }
        val keys = now.controllers.filter { it.recalled }.map(::key).toSet()
        for (c in free) if (c.recalled && key(c) !in keys) gone[key(c)] = emptyMap()
    }
    private var lost = false
    /** Whether, since it was last asked, a write left snapshots 4 to 9 with values that are not their own ([carrying]). */
    fun laterLost(): Boolean = lost.also { lost = false }

    /** the cells whose block the last edit took away or replaced */
    private var changed = emptySet<Int>()
    private fun edited(preset: Preset, before: Preset? = null) {
        // while a snapshot of HXtra's second bank plays: the document is the first bank's ([preset]), the unit takes it
        // keeping the second bank and plays the first; the snapshot that played is then asked for again
        val played = banks?.takeIf { it.other }?.current
        kept { try { put(preset, edit = true, before) } finally { if (played != null && snapBanks()?.current != played) selectSnapshot(played) } }
        own.keys.removeAll { it.first in replaced }
        changed = replaced
        replaced = emptySet()
    }

    private fun replace(preset: Preset) {
        val had = banks != null && snapBanks()?.more == true
        val was = if (had) preset() else null
        // nothing of what was changed in the snapshot that plays goes on into the other preset
        val mine = LinkedHashMap(own)
        own.clear()
        val played = banks?.takeIf { it.other }?.current
        // an empty key is only for a unit that has a bank to lose
        val sent = if (had && !preset.saysSecondBank) preset.withSecondBank(null) else if (!had && !preset.hasMoreSnapshots) preset.withoutMoreBanks() else preset
        try { put(sent) } catch (e: NotAppliedException) {
            // the way round may have left the snapshot that played ([around])
            if (played != null && snapBanks()?.let { it.current != played && it.has(played) } == true) selectSnapshot(played)
            own.putAll(mine); kept { }; throw e
        } finally { replaced = emptySet() }
        forget(); leftAt = null; came(sent)
        if (banks == null) return
        val now = snapBanks()
        if (was == null || !(now?.second == true && preset.secondBank == null || now?.third == true && preset.thirdBank == null)) return
        put(was)
        throw ProtocolException("the unit kept snapshots of the preset that was loaded", ProtocolException.Limit.BANK_KEPT)
    }

    private fun put(preset: Preset, edit: Boolean = false, before: Preset? = null) {
        try { send(preset, before) } catch (e: NotAppliedException) { if (!(edit && stepped(preset)) && !around(preset, edit)) throw e }
    }

    /**
     * An edit over a preset that More Blocks keeps whole presets out of ([write]), made by the commands for one block, which it
     * does not refuse: blocks that stand in other cells are moved, and what is on and the values are set. Only where that is
     * all there is between the two: the edit buffer is read after it, with what each snapshot keeps, and when it is not [sent]
     * all is taken back and this is false. Nothing is saved.
     */
    private fun stepped(sent: Preset): Boolean {
        val before = preset()
        // what is turned while one of the snapshots after the third plays is that one's, and the document is the first bank's
        val turns = banks?.other != true
        // which of its three the document then says is no choice of anyone's: the unit gives it the place the playing one has in its own bank (seen on a unit, 27/12/2026)
        if (!before.keepsOthersOut || before.rows != sent.rows || turns && before.snapshot != sent.snapshot) return false
        fun what(b: Preset.Block) = b.model to b.secondModel
        val was = before.blocks.associateBy { it.cell }; val goal = sent.blocks.associateBy { it.cell }
        if (was.keys.intersect(goal.keys).any { what(was[it]!!) != what(goal[it]!!) }) return false
        val come = goal.values.filter { it.cell !in was }.toMutableList()
        val moves = was.values.filter { it.cell !in goal }.map { b ->
            val at = come.firstOrNull { what(it) == what(b) && it.values == b.values && it.second == b.second } ?: come.firstOrNull { what(it) == what(b) } ?: return false
            come -= at
            b.cell to at.cell
        }
        if (come.isNotEmpty()) return false
        // what was turned in a later snapshot and is not saved is no part of the first bank's document, and is sent again after ([kept])
        val asked = if (turns) sent else own.keys.filter { it.second >= 0 }.fold(sent) { q, (cell, part, i) ->
            val from = was[cell]; val to = q.blocks.firstOrNull { b -> b.cell == (moves.firstOrNull { it.first == cell }?.second ?: cell) }
            val v = if (from != null) (if (part == 1) from.second else from.values).getOrNull(i) else before.pathValues(cell).getOrNull(i)
            runCatching { if (v == null) q else if (from == null) q.withPathValue(cell, i, v) else if (to == null || what(to) != what(from)) q else q.withValue(to.row, to.column, i, v, part) }.getOrDefault(q) }
        fun set(want: Preset) {
            val now = preset()
            fun each(cell: Int, part: Int, a: List<Mp>, b: List<Mp>) = b.forEachIndexed { i, v -> a.getOrNull(i)?.let { if (it != v && it::class == v::class) setValue(cell, i, v, part) } }
            for (b in want.blocks) {
                val a = now.blocks.firstOrNull { it.cell == b.cell && what(it) == what(b) } ?: continue
                if (a.on != b.on) setOn(b.cell, b.on)
                each(b.cell, 0, a.values, b.values); each(b.cell, 1, a.second, b.second)
            }
            for (c in listOf(0, 9, Preset.SPLIT, Preset.MERGE)) if (now.routing(c)?.model == want.routing(c)?.model) each(c, 0, now.pathValues(c), want.pathValues(c))
        }
        fun same(a: Preset, b: Preset) = !differs(a, b) && !differs(b, a) && b.snapshots.indices.all { n -> n == a.snapshot || !b.snapshots[n].valid ||
            a.heardStates(n) == b.heardStates(n) && given(a, n) == given(b, n) }
        // a block that goes down before the split takes it along, and does not bring it back
        fun ends(want: Preset) {
            val now = preset()
            if (now.blocks.none { it.row == 1 }) return
            for (c in listOf(Preset.SPLIT, Preset.MERGE)) if (now.routingPosition(c) != want.routingPosition(c)) moveEnd(c, want.routingPosition(c))
        }
        var began = false
        try {
            moving(moves) {
                began = true
                ends(sent)
                if (turns) set(sent)
                if (!same(preset(), asked)) throw NotAppliedException()
            }
        } catch (e: Exception) {
            if (e !is NotAppliedException && e !is RefusedException) throw e
            if (began) try { ends(before); if (turns) set(before) } catch (x: RefusedException) { }
            if (differs(preset(), before)) throw ProtocolException("the preset that was there did not come back", ProtocolException.Limit.HALF_WAY)
            return false
        }
        replaced = gone(before, sent)
        return true
    }
    /** What a snapshot gives each value assigned to it, by the value and not by the controller's number. */
    private fun given(p: Preset, snapshot: Int) = p.controllers.filter { it.recalled }.associate { key(it) to p.snapshotValue(snapshot, it.index)?.first }

    /**
     * The way round More Blocks' refusal ([write]) for a preset with neither two blocks in a column nor its rows in series or
     * with a tail, over one that has: nothing is refused while the second row is empty, so the unit is brought there first, by
     * what it does take. Another preset, or one with no second row, goes in two writes, the first without that row and marked
     * as in series, which is a thing the firmware takes; a build that takes nothing at all has the blocks moved to free cells
     * of the first row instead, where there are any. An [edit] that leaves blocks on the second row always goes by moves, and
     * they are moved back: so the blocks keep what is assigned to them, in the snapshots after the third too. With no free cell on
     * the first row to move them to, it goes in the two writes as well, and the later snapshots are put back after ([carrying]). The unit stays on
     * its slot and nothing is saved. False when there is no such way; the preset that was there is then there again.
     */
    private fun around(sent: Preset, edit: Boolean): Boolean {
        val before = preset()
        if (!before.keepsOthersOut || sent.keepsOthersOut) return false
        fun same(a: Preset.Block, b: Preset.Block) = a.cell == b.cell && a.model == b.model && a.secondModel == b.secondModel
        val stays = edit && sent.blocks.any { it.row == 1 } && sent.blocks.all { b -> before.blocks.any { same(it, b) } }
        for (way in if (stays) listOf(::lifted, ::flagged) else listOf(::flagged, ::cleared)) try {
            if (way(before, sent)) { replaced = gone(before, sent); return true }
        } catch (e: Exception) {
            if (e !is NotAppliedException && e !is NotTakenException && e !is RefusedException) throw e
            putBack(before)
        }
        return false
    }

    private fun flagged(before: Preset, sent: Preset): Boolean {
        val upper = sent.withoutOwnKeys().let { p -> p.blocks.filter { it.row == 1 }.fold(p) { q, b -> q.withoutBlock(b.cell) } }
        send(upper.withRows(Preset.SERIAL))
        send(sent)
        return true
    }

    private fun cleared(before: Preset, sent: Preset): Boolean {
        val moves = lift(before) ?: return false
        moving(moves) { send(sent) }
        return true
    }

    private fun lifted(before: Preset, sent: Preset): Boolean {
        val moves = lift(before) ?: return false
        val stay = sent.blocks.map { it.cell }.toSet()
        moving(moves) {
            val held = preset()
            val to = moves.toMap()
            val mid = before.blocks.map { it.cell }.filter { it !in stay }.fold(held) { p, c -> p.withoutBlock(to[c] ?: c) }.withRows(sent.rows)
            if (differs(held, mid)) send(mid)
        }
        for ((from, now) in moves) if (from in stay) moved(now, from)
        if (differs(preset(), sent)) send(sent)
        return true
    }

    /** Where each block that keeps the others out can go, none with another under or over it; null when there is no room. */
    private fun lift(p: Preset): List<Pair<Int, Int>>? {
        val upper = p.blocks.filter { it.row == 0 }.map { it.column }.toSet(); val lower = p.blocks.filter { it.row == 1 }.map { it.column }
        val all = p.rows != Preset.PARALLEL
        val leave = lower.filter { all || it in upper }
        val free = (0..7).filter { it !in upper && (all || it !in lower) }.toMutableList()
        if (free.size < leave.size) return null
        // one that is alone in its column goes straight up
        val own = leave.filter { free.remove(it) }
        return leave.map { c -> Preset.cell(1, c) to Preset.cell(0, if (c in own) c else free.removeAt(0)) }
    }
    /** [work] with those moves made; when it does not come to its end they are taken back. */
    private fun moving(moves: List<Pair<Int, Int>>, work: () -> Unit) {
        val made = ArrayList<Pair<Int, Int>>()
        try { for (m in moves) { moved(m.first, m.second); made += m }; work() } catch (e: Exception) {
            if (e is NotAppliedException || e is RefusedException) for ((from, now) in made.reversed()) try { moved(now, from) } catch (x: RefusedException) { }
            throw e
        }
    }
    /** The preset that was there, after a way that was left half gone. It is one the firmware takes whatever is there now. */
    private fun putBack(before: Preset) {
        if (!differs(preset(), before)) return
        try { send(before) } catch (e: NotAppliedException) { throw ProtocolException("the preset that was there did not come back", ProtocolException.Limit.HALF_WAY)
        } catch (e: NotTakenException) { throw ProtocolException("the preset that was there did not come back", ProtocolException.Limit.HALF_WAY) }
    }

    private fun send(wanted: Preset, was: Preset? = null) {
        val preset = wanted.withRowClosed()
        val before = was ?: preset()
        // Line 6's firmware runs the rows in parallel whatever the document says: that alone is nothing that did not take
        val asked = if (runsRows || preset.rows == before.rows) preset else preset.withRows(before.rows)
        val blob = preset.encode()
        fun out() {
            // HX Edit sends the blob as a MessagePack string, not a bin
            editor.request(0x15, Mp.map(BLOB to Mp.Str(blob, if (blob.size <= 0xffff) 0xda else 0xdb)), maxOf(timeoutMs, 10000))
            done()
        }
        out()
        var held = preset()
        if (emptied(preset, held)) { settle(1000); held = preset() }        // the same: it is not sent again before it had its time
        if (!emptied(preset, held)) {
            if (!ignored(before, asked, held)) { replaced = gone(before, preset); return }
            settle(1000)                 // a unit that answers before it is done has had its time
            if (ignored(before, asked, preset())) throw NotAppliedException()
            replaced = gone(before, preset)
            return
        }
        rewrites++
        out()
        if (emptied(preset, preset())) throw NotTakenException(preset.blocks.size)
        replaced = gone(before, preset)
    }

    /** The cells where the two do not have the same block. */
    private fun gone(before: Preset, now: Preset): Set<Int> {
        fun at(p: Preset) = p.blocks.associate { it.cell to (it.model to it.secondModel) }
        val a = at(before); val b = at(now)
        return (Preset.ROW_A + Preset.ROW_B).filter { a[it] != b[it] }.toSet()
    }

    /** The answer of the "current preset" command as it comes: the unit puts more in it than the name (HX Edit reads its DSP load there). */
    fun currentRaw(): Mp.Map = editor.request(0x17)?.map ?: throw ProtocolException("no current preset")

    /**
     * One value of a block, live (HX Edit's setObjectParam): cell is the block's grid cell, part 0 its model and 1 an amp's cab.
     * The value must be of the type the unit keeps for it (a float as a float32), or the unit refuses it with -3.
     */
    fun setValue(cell: Int, index: Int, value: Mp, part: Int = 0) {
        if (banks?.other == true) own[Triple(cell, part, index)] = value
        editor.request(0x1e, Mp.map(0x62L to Mp.Int(cell.toLong()), 0x1dL to Mp.Bool(true), 0x1aL to Mp.Int(part.toLong()),
            0x1cL to Mp.Int(index.toLong()), 0x77L to value))
    }

    /** A block on or off, live (HX Edit's enableObject). */
    fun setOn(cell: Int, on: Boolean) {
        if (banks?.other == true) own[Triple(cell, -1, 0)] = Mp.Bool(on)
        editor.request(0x29, Mp.map(0x62L to Mp.Int(cell.toLong()), 0x3bL to Mp.Bool(on)))
    }

    /** Whether two presets differ in anything a player sets. */
    fun differ(a: Preset, b: Preset) = differs(a, b)

    /** asked before anything stored is written over or erased */
    var keeper: Keeper? = null

    /** What the unit reported on its notify stream within the time, e.g. a knob turned on the unit itself. */
    fun notifications(ms: Long): List<Mp> = hear(ms)

    /**
     * Moves a block between grid cells, as a drag to a free cell does in HX Edit. Its values go with it into every snapshot, but
     * the snapshots 4 to 9 keep whether it is on by the cell and not by the block (seen on a unit, 26/12/2026): each is
     * played before and after, and where it is not as it was it is set again.
     */
    fun move(from: Int, to: Int) {
        if (banks?.more != true) return moved(from, to)
        if ((global(SNAPSHOT_EDITS) as? Mp.Int)?.value == 1L) { moved(from, to); lost = true; return }
        fun on(cell: Int) = settled().blocks.firstOrNull { it.cell == cell }?.on
        val played = banks!!.current
        val later = (3 until 9).filter { banks!!.has(it) }.sortedBy { it == played }
        val was = HashMap<Int, Boolean>()
        var done = false
        try {
            for (n in later) { play(n); on(from)?.let { was[n] = it } }
            play(played)
            moved(from, to)
            done = true
            val mine = LinkedHashMap(own)
            for (n in later) {
                play(n)
                val w = was[n] ?: continue
                if (on(to) != w) { setOn(to, w); notify.drain(settleMs ?: KEPT_MS) }
            }
            play(played)
            own.clear(); if (played >= 3) own.putAll(mine)
        } catch (e: Exception) {
            if (done) lost = true
            throw e
        } finally { if (banks?.current != played) runCatching { selectSnapshot(played) } }
    }
    /**
     * The blocks just put at those cells, on in the snapshots 4 to 9 too, where a cell keeps whether the block that was there before
     * was on: each snapshot is played, and one that has the new block off gets it on. No document says it, so it is not in a write.
     */
    fun onInLater(cells: Set<Int>) {
        if (cells.isEmpty() || banks?.more != true) return
        if ((global(SNAPSHOT_EDITS) as? Mp.Int)?.value == 1L) { lost = true; return }       // a snapshot left forgets it: nothing holds
        val played = banks!!.current
        val mine = LinkedHashMap(own)
        try {
            for (n in (3 until 9).filter { banks!!.has(it) }.sortedBy { it == played }) {
                play(n)
                val off = settled().blocks.filter { it.cell in cells && !it.on }
                for (b in off) setOn(b.cell, true)
                if (off.isNotEmpty()) notify.drain(settleMs ?: KEPT_MS)
            }
            play(played)
            own.clear(); if (played >= 3) own.putAll(mine)
        } catch (e: Exception) { lost = true; throw e } finally { if (banks?.current != played) runCatching { selectSnapshot(played) } }
    }
    /**
     * The move itself. The unit takes a block's on and off along in the three snapshots of the bank that plays, and in the others leaves it
     * with the cell, so a block that was off in some is on there from then on (seen on a unit with nine, 28/12/2026; kazt81, hxpad issue 7).
     * So while one after the third plays, the first bank plays for the move: the document is that bank's. With three banks the block goes,
     * comes back and goes again, once in each, and all nine keep theirs; with two, [move] puts right what the second lost, where it can.
     */
    private fun moved(from: Int, to: Int) {
        fun go(a: Int, b: Int) = editor.request(0x2b, Mp.map(0x4bL to Mp.Int(a.toLong()), 0x4cL to Mp.Int(b.toLong())), maxOf(timeoutMs, 10000))
        val b = banks?.takeIf { it.other }
        if (b == null) go(from, to)
        else kept {
            try {
                selectSnapshot(0); go(from, to)
                val later = listOf(3..5, 6..8).mapNotNull { bank -> bank.firstOrNull(b::has) }
                if (later.size == 2) { selectSnapshot(later[0]); go(to, from); try { selectSnapshot(later[1]) } finally { go(from, to) } }
                went = from to to
            } finally { if (snapBanks()?.current != b.current) selectSnapshot(b.current) }
        }
        own.moved(from, to)
        done { preset().blocks.any { it.cell == to } }
    }

    /**
     * The split or the merge put before a column, 1 to 9: HX Edit's moveSplit and moveJoin, their field and its range read in
     * firmware 3.80 (0x28e17dd0, 0x28e03ddc). The unit refuses a place it cannot have.
     */
    private fun moveEnd(cell: Int, position: Int) {
        editor.request(if (cell == Preset.SPLIT) 0x2e else 0x2f, Mp.map(0x62L to Mp.Int(position.toLong())), maxOf(timeoutMs, 10000))
        done { preset().routingPosition(cell) == position }
    }

    /**
     * Puts a model in a grid cell (HX Edit's setBlockModel): changes the block's model, or makes a block in an empty cell. With a
     * cab it makes an amp+cab block. The unit fills in the model's default values.
     */
    fun setModel(cell: Int, model: Int, cab: Int = -1) {
        editor.request(0x28, Mp.map(0x62L to Mp.Int(cell.toLong()), 0x64L to Mp.map(23L to Mp.Bool(cab >= 0), 25L to Mp.Int(model.toLong()),
            26L to Mp.Int(cab.toLong()))), maxOf(timeoutMs, 8000))
        own.keys.removeAll { it.first == cell }          // it starts at its model's own values
        done { preset().blocks.any { it.cell == cell && it.model == model } }
    }

    /**
     * Saves the edit buffer to a slot under a name (HX Edit's saveToDevice). A unit may only acknowledge it and not say its end:
     * the slot is then read, and the save is done once it holds the edit buffer under that name. One refused late, or that never
     * shows, is an exception; the command is not sent again.
     */
    fun save(preset: Int, name: String, setlist: Int? = null, /** the editing visit it belongs to ([Keeper.preset]) */ stay: Any? = null,
             /** the position the unit is meant to be on; null: the one it is on as this begins */ from: Int? = null) {
        val open = current()
        if (from != null && open.preset != from) throw left()
        val to = setlist ?: open.setlist
        keeper?.preset(this, to, preset, name, null, stay, null)
        saveNow(preset, name, to, open.preset)
    }
    private fun left() = ProtocolException("the unit is on another preset now: nothing was saved", ProtocolException.Limit.LEFT)

    /**
     * The save itself, of whatever the edit buffer has as it arrives: so the unit is asked right before it whether it is still on
     * [from], for its footswitches and its MIDI take it elsewhere at any moment. What is left between the two is one question's way.
     */
    private fun saveNow(preset: Int, name: String, setlist: Int, from: Int) {
        if (current().preset != from) throw left()
        ways.remove(preset)
        forgetKept(preset, setlist)
        val ended = editor.request(0x47, Mp.map(SETLIST to Mp.Int(setlist.toLong()), PRESET to Mp.Int(preset.toLong()), NAME to Mp.Str(name.take(16) + "\u0000")),
            maxOf(timeoutMs, 10000), pendingMs ?: 4000)
        if (ended == null) {
            val number = editor.number
            val buffer = preset()
            var ran = tempoNow()
            confirm(editor, 0x47, number, "the save") { val runs = tempoNow(); (holds(preset, buffer, setlist, runs?.takeIf { it == ran }) && named(preset, name, setlist)).also { ran = runs } }
        }
        leftAt = preset; leftRead = false          // the edit buffer goes on, here
        settle(1500)
    }

    /**
     * Whether a slot holds [buffer], in everything a player sets ([SamePreset.saved]). [tempo]: what the unit runs at and saves; null
     * where that tells nothing: one tempo for every preset, or one that a clock moves all the time. While a snapshot after the third
     * plays the buffer is the first bank's, and only what every snapshot has is looked at.
     */
    fun holds(preset: Int, buffer: Preset, setlist: Int = 0, tempo: Float? = null): Boolean {
        val held = documentTold(preset, setlist)?.let { runCatching { Preset.decode(it) }.getOrNull() } ?: return false
        if (differs(buffer, held)) return false
        return banks?.other == true || SamePreset.saved(buffer, held, currentRaw()[92]?.long?.toInt() ?: buffer.snapshot, tempo)
    }
    /** The tempo that runs, where a save makes it the preset's own. */
    private fun tempoNow(): Float? = if (global(TEMPO_SELECT)?.long == 2L) null else (global(TEMPO) as? Mp.F32)?.value

    /**
     * Whether all that the edit buffer has over its slot is another snapshot recalled. The unit says "edited" (key 117) for that
     * alone, Line 6's firmware too (kazt81 on stock 3.80, hxpad issue 7, 27/12/2026). True only when each thing that is on and
     * each value is what the slot's document gives that snapshot, and the rest is the document's own; a pedal's value is where
     * the pedal stands. A snapshot never saved plays on as the one before it (seen on a unit, 27/12/2026), so it is one of the
     * saved ones. Anything that cannot be told is false: with snapshots after the third, whose edits no document shows, unless they were [followed]: the caller has seen all that
     * the unit said since it called the preset not edited, and none of it was an edit.
     */
    fun onlyRecalled(followed: Boolean = false, loaded: Preset? = null, kept: Boolean = false, read: Preset? = null): Boolean = overSlot(followed, loaded, kept, read) == null
    /**
     * What [onlyRecalled] found that is no recall, in a few words with nothing of the preset's in them; null when it is one. [loaded]: the edit
     * buffer as it was read when the unit called it not edited. A customised firmware adds knobs of its own after a model's, which a preset
     * saved before it lacks (kazt81, hxpad issue 7, 29/12/2026): those are as they were then, or it is an edit. [kept]: the slot's
     * document as it was read before will do ([slotKept]), for a look that is made again and again while a preset is played.
     * [read]: the edit buffer as the caller just read it, for one that goes on to remember what was compared.
     */
    fun overSlot(followed: Boolean = false, loaded: Preset? = null, kept: Boolean = false, read: Preset? = null): String? {
        if (banks?.more == true && !followed) return "snapshots after the third, not followed"
        val at = current()
        // a preset the firmware opened empty has nothing of its slot's: what it opened as is what an edit would be over
        val slot = (if (kept) slotKept(at.preset, at.setlist) else documentTold(at.preset, at.setlist))?.let { runCatching { Preset.decode(it) }.getOrNull() }?.let { if (loaded != null && emptied(it, loaded)) loaded else it } ?: return "the slot was not read"
        val now = read ?: preset()
        // the unit's own word for which one plays: the document's need not follow a recall
        val n = currentRaw()[92]?.long?.toInt() ?: return "which snapshot plays was not said"
        // one tempo for every preset is no preset's own, and what runs then need not be what any of them has
        val tempo = if (global(TEMPO_SELECT)?.long == 2L) null else (global(TEMPO) as? Mp.F32)?.value ?: return "the tempo was not read"
        // while one after the third plays the document is the first bank's, as one of its three left it
        var why = ""
        for (plays in if (banks?.other == true) slot.snapshots.indices.toList() else listOf(n)) {
            val saved = slot.snapshots.indices.filter { slot.snapshots[it].valid }
            for (from in if (plays in saved) listOf(plays) else saved) why = differsFrom(slot, now, plays, from, tempo, loaded) ?: return null
        }
        return why.ifEmpty { "no snapshot of the slot was ever saved" }
    }
    /** the last slot's document read for a comparison, by (setlist, preset) */
    private var keptSlot: Pair<Pair<Int, Int>, ByteArray>? = null
    private fun slotKept(preset: Int, setlist: Int): ByteArray? = keptSlot?.takeIf { it.first == setlist to preset }?.second
        ?: documentTold(preset, setlist)?.also { keptSlot = (setlist to preset) to it }
    /** Somebody may have written a slot (a save made on the unit itself): the next comparison reads it. */
    fun forgetKept() { keptSlot = null }
    private fun forgetKept(preset: Int, setlist: Int) { if (keptSlot?.first == setlist to preset) keptSlot = null }

    /** What keeps [now] from being [n] playing with what [slot] has for its snapshot [from]; [tempo]: the one that runs, null where it is no preset's. */
    private fun differsFrom(slot: Preset, now: Preset, n: Int, from: Int, tempo: Float?, loaded: Preset?): String? {
        if (differs(now, slot.withCommandsOf(from).withPlayOf(now))) return "the blocks, the path, an assignment, a command or a snapshot's name or colour"
        if (now.inputImpedance != slot.inputImpedance) return "the input's impedance"
        if (now.inputPad != slot.inputPad) return "the input's pad"
        val moved = slot.controllers.filter { !it.bypass }.associateBy { key(it) }
        fun added(cell: Int, part: Int): List<Mp> = if (cell == 0 || cell == 9 || cell == Preset.SPLIT || cell == Preset.MERGE) loaded?.takeIf { it.routing(cell)?.model == now.routing(cell)?.model }?.pathValues(cell).orEmpty()
            else loaded?.blocks?.firstOrNull { o -> o.cell == cell && now.blocks.any { it.cell == cell && it.model == o.model && it.secondModel == o.secondModel } }?.let { if (part == 1) it.second else it.values }.orEmpty()
        fun stands(cell: Int, part: Int, a: List<Mp>, b: List<Mp>) = a.size >= b.size && a.indices.all { i ->
            val c = moved[Triple(cell, part, i)]
            if (c != null && !c.recalled) true else
                a[i] == (if (c != null) slot.snapshotValue(from, c.index)?.first else b.getOrNull(i) ?: added(cell, part).getOrNull(i)) }
        val states = slot.snapshotStates(from)
        val blocks = now.blocks.associateBy { it.cell }
        for (b in slot.blocks) {
            val a = blocks[b.cell] ?: return "the block at cell ${b.cell}"
            // as with a value a pedal moves: on or off by one, it is as the pedal stands
            val pedal = slot.controllers.any { it.bypass && it.cell == b.cell && it.source in 1..2 }
            val its = if (slot.snapshotFollows(b.cell)) states.getOrNull(b.cell) else b.on
            if (!pedal && a.on != its) return "on or off at cell ${b.cell}: plays ${if (a.on) "on" else "off"}, snapshot ${from + 1} has it ${if (its == true) "on" else "off"}" +
                (if (slot.snapshotFollows(b.cell)) "" else ", which the snapshots do not change") + slot.controllers.filter { it.cell == b.cell }.joinToString("") { ", source ${it.source} on ${if (it.bypass) "it" else "value ${it.param + 1}"}" }
            if (!stands(b.cell, 0, a.values, b.values) || !stands(b.cell, 1, a.second, b.second)) return "a value at cell ${b.cell}"
        }
        listOf(0, 9, Preset.SPLIT, Preset.MERGE).firstOrNull { !stands(it, 0, now.pathValues(it), slot.pathValues(it)) }?.let { return "a value at cell $it" }
        // one never saved holds what it had, or what played as it was gone to
        fun kept(m: Int) = if (slot.snapshots[m].valid) listOf(m) else slot.snapshots.indices.filter { it == m || slot.snapshots[it].valid }
        for (m in slot.snapshots.indices) {
            if (tempo != null && now.snapshots[m].tempo != slot.snapshots[m].tempo) return "the tempo of snapshot ${m + 1}"
            if (m != n && kept(m).none { now.heardStates(m) == slot.heardStates(it) }) return "on or off in snapshot ${m + 1}"
            if (m != n && kept(m).none { now.heardStates(m) == slot.heardStates(it) && given(now, m) == given(slot, it) }) return "a value in snapshot ${m + 1}"
            if (!slot.commands.all { now.snapshotCommand(m, it.slot) == slot.snapshotCommand(m, it.slot) }) return "a command in snapshot ${m + 1}"
        }
        if (tempo == null) return null
        val tempos = setOf(slot.tempo, slot.snapshots[from].tempo)
        return if (now.tempo !in tempos) "the preset's tempo" else if (tempo !in tempos) "the tempo that runs" else null
    }

    private fun named(preset: Int, name: String, setlist: Int) = presetNames(setlist).getOrNull(preset)?.trim() == name.take(16).trim()

    /** Waits for the end of a command the unit only acknowledged: its last answer, or [done], what it was to do seen on the unit. */
    private fun confirm(channel: Channel, command: Int, number: Int, what: String, done: () -> Boolean) {
        val end = System.nanoTime() / 1_000_000 + endMs
        while (true) {
            if (channel.ended(command, number) || done()) return
            // looked at once more after the reading, which may have brought it
            if (channel.ended(command, number)) return
            if (System.nanoTime() / 1_000_000 > end) throw ProtocolException("the unit accepted $what, but did not say it ended, and the slot does not show it")
            notify.drain(400)
        }
    }

    fun recallSnapshot(index: Int) {
        editor.request(0x58, Mp.map(0x5cL to Mp.Int(index.toLong())), maxOf(timeoutMs, 5000))
        done()
    }

    fun renameSnapshot(index: Int, name: String) {
        // Line 6's rename counts within the bank that plays, so the snapshots after the third, and any while they play, go by the
        // firmware's own command, which names them all
        if (banks != null && (index >= 3 || banks?.other == true)) {
            banks(editor.request(0x65, Mp.map(0x5cL to Mp.Int(index.toLong()), NAME to Mp.Str(name.take(10))), maxOf(timeoutMs, 5000)))
            done()
            return
        }
        editor.request(0x59, Mp.map(0x5cL to Mp.Int(index.toLong()), NAME to Mp.Str(name.take(10) + "\u0000")), maxOf(timeoutMs, 5000))
    }

    /**
     * A Command Center slot (0..5 Instant, 6..10 FS1..FS5, 11..12 EXP) given a command: HX Edit's command 0x31, found in the
     * stock firmware's registration table (its parser at 0x28e187dc reads the slot under key 0x18, the type under 0x4d and
     * the values under 0x4e; its worker stores the type and then each value from place 0, which is the type again). The unit
     * refuses a type its slot does not offer, and makes the footswitch's own node for an FS slot.
     */
    fun setCommand(slot: Int, type: Int, values: List<Int>) {
        if (Preset.pastSnapshots(type, values)) throw SnapshotCommandException()
        val seven = listOf(type) + values.take(6) + List(6 - minOf(6, values.size)) { 0 }
        editor.request(0x31, Mp.map(0x18L to Mp.Int(slot.toLong()), 0x4dL to Mp.Int(type.toLong()), 0x4eL to Mp.Arr(seven.map { Mp.Int(it.toLong()) })),
            maxOf(timeoutMs, 5000))
        done()
    }

    /**
     * The MIDI CC that turns the block at a cell on and off, or none (0): HX Edit's bypass assignment, command 0x3f. In the
     * stock firmware its worker (0x28e1dd10, shared with 0x25) reads the cell under key 0x62, the controller under 0x4a
     * (8 is MIDI CC, 0 takes the assignment away) and its number under 0x47, and makes or removes the controller itself.
     * (Command 0x40 with the same keys only renumbers an assignment that exists: it does nothing for a block without one.)
     * A customised firmware presses its footswitches FS6..FS10, the ones a held footswitch acts as, through CC 20..24.
     */
    fun setBypassCc(cell: Int, cc: Int) {
        numbered({ p -> p.controllers.firstOrNull { it.bypass && it.cell == cell } }) {
            editor.request(0x3f, Mp.map(0x62L to Mp.Int(cell.toLong()), 0x4aL to Mp.Int(if (cc > 0) 8 else 0), 0x47L to Mp.Int(cc.toLong())), maxOf(timeoutMs, 5000))
            settle(400)
        }
    }

    /**
     * What moves a value of the block at a cell: HX Edit's controller assignment, command 0x25 (the same worker as 0x3f, with
     * the value's index under key 0x1c). `source` is the controller as the preset numbers it (1, 2 EXP; 3..7 FS1..FS5; 8 MIDI
     * CC, with its number; 9 the snapshots; 0 takes the assignment away).
     */
    fun assignController(cell: Int, param: Int, source: Int, number: Int = 0) {
        numbered({ p -> p.controllers.firstOrNull { !it.bypass && it.cell == cell && it.part == 0 && it.param == param } }) {
            editor.request(0x25, Mp.map(0x62L to Mp.Int(cell.toLong()), 0x1dL to Mp.Bool(true), 0x1aL to Mp.Int(0), 0x1cL to Mp.Int(param.toLong()),
                0x4aL to Mp.Int(source.toLong()), 0x47L to Mp.Int(number.toLong())), maxOf(timeoutMs, 5000))
            settle(400)
        }
    }

    /**
     * Before the unit's own command takes an assignment away, or puts another in its place: it leaves its number free, and the
     * snapshots 4 to 6 then give the ones after it another's value (seen on a unit, 26/12/2026). Where the preset has such
     * snapshots and controllers after that one, it goes by a whole write ([carrying]); a preset that takes none keeps to the command.
     * After [command] what it assigned is given the document's value there, where its number may have an old one.
     */
    private fun numbered(which: (Preset) -> Preset.Controller?, command: () -> Unit) {
        if (banks?.more != true) return command()
        var before = preset()
        val c = which(before)
        if (c != null && before.controllers.any { it.index > c.index }) try { write(before.without(c)); before = preset() } catch (e: NotAppliedException) { lost = true }
        command()
        val now = preset()
        if (renumbered(before, now).isEmpty()) leaving(before, now) else inLater(before, false) { }
    }

    fun copySnapshot() { editor.request(0x5a, Mp.map(), maxOf(timeoutMs, 5000)) }
    fun pasteSnapshot() { editor.request(0x5b, Mp.map(), maxOf(timeoutMs, 5000)); settle(400) }

    /**
     * What a customised firmware (HXtra's editor extras, command 0x36) tells beyond HX Edit's protocol: the DSP's measured load in
     * per cent, the input and Main output peaks (linear, 1.0 = 0 dBFS) of the 25 ms windows since the last call, and whether
     * its own settings may be written over USB. Null on a firmware without the command.
     */
    data class Extras(val version: Int, val load: Int?, val input: Float?, val output: Float?, val windows: Long, val writesOwnSettings: Boolean)

    fun extras(): Extras? {
        val r = try { editor.request(0x36)?.map } catch (e: RefusedException) { null } ?: return null
        val flags = r[1]?.long?.toInt() ?: 0
        val peaks = flags and 2 != 0
        return Extras(r[0]?.long?.toInt() ?: 0, r[2]?.long?.toInt()?.takeIf { flags and 1 != 0 },
            (r[3] as? Mp.F32)?.value?.takeIf { peaks }, (r[4] as? Mp.F32)?.value?.takeIf { peaks }, r[5]?.long ?: 0, flags and 4 != 0)
    }

    /** What the unit runs, with the answers that say it: [build] and [extras] are null on a firmware without them. */
    class Running(val build: BuildInfo?, val extras: Extras?, val firmware: Firmware, val banks: SnapBanks? = null)

    /**
     * What the unit runs (see [Firmware]): asked once, as a session starts. Line 6's own firmware is asked two commands and
     * five settings it does not have, and refuses each; nothing is written. A build info that cannot be read is as none.
     * The snapshot banks are asked before the edit buffer is read, of a build that lists them or lists nothing (one that
     * says what it has and does not name them is not asked). The edit buffer is read whichever bank plays: the firmware's
     * version is in it, and the screen has nothing of the preset yet.
     */
    fun running(): Running {
        val build = try { buildInfo() } catch (e: ProtocolException) { null }
        val extras = extras()
        val banks = if (build == null || Firmware.MORE_SNAPSHOTS in build.features) try { snapBanks() } catch (e: ProtocolException) { null } else null
        return Running(build, extras, Firmware.of(build, extras != null, preset(), ownSetting = build == null && extras == null && Firmware.OWN_SETTINGS.any { global(it) != null }), banks)
            .also { runsRows = it.firmware.has(Firmware.MORE_BLOCKS) }
    }

    /** Whether the unit may know of rows in series and of tails ([Preset.rows]), as far as [running] could tell; Line 6's firmware does not. */
    @Volatile var runsRows = true
        private set

    fun firmware(): Firmware = running().firmware

    /** What the unit's customised firmware says it has (HXtra's build info, command 0x50); null on a firmware without the command. */
    fun buildInfo(): BuildInfo? = BuildInfo.parse(try { editor.request(0x50) } catch (e: RefusedException) { null })

    /**
     * A preset as it is stored in a slot, without loading it (the librarian's getPreset), or null for a slot with no document
     * (a deleted one). The bytes are the same document the edit buffer travels as. An answer that did not come throws: it is no
     * position without one, and what would be written there, or kept of it, is not known.
     */
    fun stored(preset: Int, setlist: Int = 0): ByteArray? = document(slotAnswer(preset, setlist) ?: throw notEnded("the document of position $preset"))
    /** The same for a look that decides nothing to write or to keep: null also when the answer did not come. */
    private fun documentTold(preset: Int, setlist: Int): ByteArray? = slotAnswer(preset, setlist)?.let(::document)
    private fun slotAnswer(preset: Int, setlist: Int): Mp? {
        librarianOpen = true
        return librarian.request(0x04, Mp.map(SETLIST to Mp.Int(setlist.toLong()), PRESET to Mp.Int(preset.toLong())), maxOf(timeoutMs, 10000))
    }
    private fun notEnded(what: String) = ProtocolException("the unit took the question and did not give $what", ProtocolException.Limit.NOT_ENDED)

    /** The document in an answer: the answer itself, or the value of one of its keys. */
    private fun document(v: Mp): ByteArray? = when (v) {
        is Mp.Str -> v.bytes.takeIf { it.size > 64 }
        is Mp.Bin -> v.bytes.takeIf { it.size > 64 }
        is Mp.Map -> v.entries.firstNotNullOfOrNull { document(it.second) }
        is Mp.Arr -> v.items.firstNotNullOfOrNull { document(it) }
        else -> null
    }

    /**
     * A document into a slot, the way a paste goes: into the edit buffer, then saved there, the unit staying on that slot. The
     * unit saves its own running tempo, not the document's, so the document's is given to it first (Global Setting 16, put back
     * after). What comes back differs from the document only in what the unit rewrites on any load: a footswitch's default
     * label, snapshots never visited marked as visited, and the values of knobs its firmware adds to a model.
     *
     * NEVER the librarian's command 5 for this. It was tried once on a unit (2026-12-22), with the keys its parser at 0x28e168dc
     * reads: the unit stopped answering on USB, and after a power cycle every slot from 28 up had no document left. They were
     * put back from a backup with this routine.
     */
    fun restore(preset: Int, name: String, document: ByteArray, setlist: Int = current().setlist,
                /** what is there, when the caller has just read it */ was: Keeper.Was? = null,
                /** false only where the caller knows that nothing is lost by it ([Keeper]) */ keep: Boolean = true) {
        val doc = Preset.decode(document)
        if (keep) keeper?.preset(this, setlist, preset, name, document, null, was)
        val before = global(TEMPO)
        makeWay()
        val on = current().preset
        write(doc, whole = true)
        settle(1000)                     // it goes into the storage next: no hurry there
        if (before is Mp.F32) runCatching { setGlobal(TEMPO, Mp.F32(doc.tempo)) }
        var gone = false
        try { saveNow(preset, name, setlist, on) } catch (e: ProtocolException) { gone = e.limit == ProtocolException.Limit.LEFT; throw e
        // the preset it went to meanwhile runs at its own tempo, unless what runs is still this one's
        } finally { if (before is Mp.F32) runCatching { if (!gone || global(TEMPO) == Mp.F32(doc.tempo)) setGlobal(TEMPO, before) } }
        settle(500)
    }

    /** A command not yet understood, sent as it is: its whole first answer and what the notify stream said after it. */
    fun probe(librarianService: Boolean, command: Int, params: Mp): Pair<Mp, List<Mp>> {
        if (librarianService) librarianOpen = true
        val r = (if (librarianService) librarian else editor).raw(command, params, 15000)
        return r to notify.drain(1500)
    }

    /** Gives a stored preset another name (the librarian's setPresetName); its blocks stay as they are. */
    fun rename(preset: Int, name: String, setlist: Int = 0) {
        librarianOpen = true
        forgetKept(preset, setlist)
        librarian.request(0x06, Mp.map(SETLIST to Mp.Int(setlist.toLong()), PRESET to Mp.Int(preset.toLong()), NAME to Mp.Str(name.take(16) + "\u0000")),
            maxOf(timeoutMs, 8000), pendingMs ?: 3000)
            ?: confirm(librarian, 0x06, librarian.number, "the new name") { named(preset, name, setlist) }
        settle(800)
    }

    /** A User IR slot that holds something: its number counted from 0 (the unit shows it from 1) and its name. */
    data class Ir(val slot: Int, val name: String)

    private var irPrepared = false

    /** Once a session, what HX Edit asks before its first IR list: the setlists, the presets, and its "ready". */
    private fun irReady() {
        librarianOpen = true
        if (irPrepared) return
        librarian.request(0x00, Mp.Nil, maxOf(timeoutMs, 5000))
        librarian.request(0x01, Mp.map(SETLIST to Mp.Int(0), 0x65L to Mp.Int(2)), maxOf(timeoutMs, 8000))
        librarian.request(0x70, Mp.Nil, maxOf(timeoutMs, 5000))
        irPrepared = true
    }

    /** The User IR slots in use, for what is written, erased or backed up by them: when the answer did not come this throws, and no slot is known to be free. */
    fun irs(): List<Ir> = irsRead() ?: throw notEnded("its User IR list")

    /** The same, or null when the answer did not come. One that came with no list in it says there is none: whether a unit with no IR gives an empty list or nothing is not known. */
    fun irsRead(): List<Ir>? {
        irReady()
        val r = librarian.request(0x0d, Mp.map(0x65L to Mp.Int(2)), maxOf(timeoutMs, 10000)) ?: return null
        return r.list.orEmpty().mapNotNull { e -> e.map?.let { m -> Ir(m[0x70]?.long?.toInt() ?: return@let null, (m[NAME] as? Mp.Str)?.text?.substringBefore('\u0000').orEmpty()) } }
    }

    /** What HX Edit sends before an IR operation: END, the lists, BEGIN. Without END after the operation the unit stays on "transferring data". */
    private fun irBegin() {
        librarianOpen = true
        runCatching { librarian.request(0xfe, Mp.map(), maxOf(timeoutMs, 5000)) }
        librarian.request(0x00, Mp.Nil, maxOf(timeoutMs, 5000))
        librarian.request(0x01, Mp.map(SETLIST to Mp.Int(0), 0x65L to Mp.Int(2)), maxOf(timeoutMs, 8000))
        librarian.request(0x70, Mp.Nil, maxOf(timeoutMs, 5000))
        librarian.request(0x0d, Mp.map(0x65L to Mp.Int(2)), maxOf(timeoutMs, 10000))
        librarian.request(0xff, Mp.map(), maxOf(timeoutMs, 5000))
    }

    /**
     * One IR operation between BEGIN and END. The END goes whatever happened in between, a refusal or an answer that never came;
     * what went wrong first is what the caller gets, not what the END made of it.
     */
    private fun <T> irTransfer(operation: () -> T): T {
        var first: Throwable? = null
        try {
            irBegin()
            return operation()
        } catch (e: Throwable) {
            first = e
            throw e
        } finally {
            try { librarian.request(0xfe, Mp.map(), maxOf(timeoutMs, 5000)) } catch (e: Exception) { if (first == null) throw e else first.addSuppressed(e) }
        }
    }

    private fun waitIrs(ms: Long, done: (List<Ir>) -> Boolean): Boolean {
        val end = System.nanoTime() / 1_000_000 + ms
        while (System.nanoTime() / 1_000_000 < end) {
            // a list that did not come shows nothing, neither that an IR is there nor that it is gone
            if (irsRead()?.let(done) == true) return true
            notify.drain(400)
        }
        return false
    }

    /**
     * Stores an IR in a slot: 2,048 little-endian float32 samples (a NAM A2 Lite capture travels as one, see Nam). The declared
     * length is never shorter than the data: longer data than declared has wedged a unit until its supply was pulled.
     */
    fun sendIr(slot: Int, name: String, samples: ByteArray) {
        if (samples.size != 4 * 2048 && samples.size != 4 * 1024) throw ProtocolException("an IR is 1,024 or 2,048 samples")
        val clean = name.replace("\u0000", "").trim().take(31).ifEmpty { "IR ${slot + 1}" }
        val there = irs().firstOrNull { it.slot == slot }
        if (there != null) keeper?.ir(this, there, samples)
        if (there?.name?.trim() == clean) {       // the same name there would look finished before the write
            removeIr(slot)
        }
        val sum = irSumOf(samples)
        irTransfer { librarian.request(0x09, Mp.map(0x70L to Mp.Int(slot.toLong()), 0x71L to Mp.Int(sum), NAME to Mp.Str(clean + "\u0000"), 0x72L to Mp.Int(1),
            0x73L to Mp.Int(if (samples.size == 4 * 1024) 2 else 3), 123L to Mp.Bool(false), 124L to Mp.Bool(false), 125L to Mp.Int(0),
            BLOB to Mp.Str(samples, 0xda)), maxOf(timeoutMs, 20000), 4000) }
        if (!waitIrs(30000) { l -> l.any { it.slot == slot && it.name.trim() == clean } })
            throw ProtocolException("the unit took the IR, but slot ${slot + 1} does not show it yet", ProtocolException.Limit.IR_NOT_SHOWN, slot + 1)
    }

    /** An IR as the unit keeps it: mono, 1,024 or 2,048 little-endian float32 samples, as [sendIr] takes them. */
    class IrData(val slot: Int, val name: String, val samples: ByteArray)

    /** What the unit adds up over an IR's samples; two IRs with the same sum are taken for the same. Reads only. */
    fun irSum(slot: Int): Long? = librarian.request(0x0c, Mp.map(0x70L to Mp.Int(slot.toLong())))?.map?.get(0x71)?.long?.and(0xffffffffL)

    /** An IR read back, byte for byte as it was sent. Nothing is changed on the unit. Checked against the unit's own sum. */
    fun readIr(slot: Int): IrData {
        val info = librarian.request(0x0c, Mp.map(0x70L to Mp.Int(slot.toLong())))?.map
        val name = (info?.get(NAME) as? Mp.Str)?.text?.trimEnd('\u0000')?.trim().orEmpty()
        // 1, 2, 3: 512, 1,024 and 2,048 samples
        val size = when (info?.get(0x73)?.long) { 1L -> 512; 2L -> 1024; 3L -> 2048; else -> throw ProtocolException("IR ${slot + 1}: a length that is not known") }
        if (info[0x72]?.long != 1L) throw ProtocolException("IR ${slot + 1}: not a mono IR")
        val data = irTransfer {
            (librarian.request(0x0b, Mp.map(0x70L to Mp.Int(slot.toLong()), 0x65L to Mp.Int(2)), maxOf(timeoutMs, 20000)) as? Mp.Str)?.bytes
        }
        if (data == null || data.size < size * 4) throw ProtocolException("IR ${slot + 1}: ${data?.size ?: 0} bytes came of ${size * 4}")
        if (irSumOf(data) != info[0x71]?.long?.and(0xffffffffL)) throw ProtocolException("IR ${slot + 1}: what came is not what the unit holds")
        // a short one with silence after it, which is the same IR in a length that can be sent
        return IrData(slot, name, data.copyOf(maxOf(size, 1024) * 4))
    }

    /** The sum of an IR's words, as the unit makes it. */
    fun irSumOf(samples: ByteArray): Long {
        val words = ByteBuffer.wrap(samples).order(ByteOrder.LITTLE_ENDIAN)
        var sum = 0L
        while (words.remaining() >= 4) sum = (sum + (words.int.toLong() and 0xffffffffL)) and 0xffffffffL
        return sum
    }

    fun renameIr(slot: Int, name: String) {
        irTransfer { librarian.request(0x0a, Mp.map(0x70L to Mp.Int(slot.toLong()), NAME to Mp.Str(name.replace("\u0000", "").trim().take(31) + "\u0000")), maxOf(timeoutMs, 8000)) }
        notify.drain(750)
    }

    /** Takes an IR out of its slot, and says so when the unit still lists it a while after: what follows would be about the old one. */
    fun deleteIr(slot: Int, /** false only where the caller knows that it is in another slot too ([Keeper]) */ keep: Boolean = true) {
        if (keep) keeper?.let { k -> irs().firstOrNull { it.slot == slot }?.let { k.ir(this, it, null) } }
        removeIr(slot)
    }

    private fun removeIr(slot: Int) {
        irTransfer { librarian.request(0x0f, Mp.map(0x70L to Mp.Int(slot.toLong())), maxOf(timeoutMs, 8000)) }
        if (!waitIrs(goneMs) { l -> l.none { it.slot == slot } }) throw ProtocolException("the unit accepted, but IR ${slot + 1} is still in its slot")
    }

    /** One Global Setting by its ID, or null when the unit has none there. */
    fun global(id: Int): Mp? = try {
        editor.request(0x18, Mp.map(0x76L to Mp.Int(id.toLong())))?.map?.get(0x77)
    } catch (e: RefusedException) { null }

    /** Writes a Global Setting: it holds at once and stays in the unit. The value keeps the type the unit holds. */
    fun setGlobal(id: Int, value: Mp) {
        if (id == SNAPSHOT_EDITS) discards = null
        editor.request(0x19, Mp.map(0x76L to Mp.Int(id.toLong()), 0x77L to value), maxOf(timeoutMs, 5000))
    }

    fun close() {
        runCatching { notify.drain(200) }
        if (librarianOpen) runCatching { librarian.close() }
        runCatching { editor.close() }
        runCatching { notify.close() }
        // the last thing a unit that is gone may refuse; its link is closed all the same, or the next session finds it taken
        try { streams.poll(quietMs ?: 200) } catch (e: Exception) { /* nothing more to hear */ } finally { streams.closeAll() }
    }

    private companion object {
        /** how long what a command says on the notify stream is taken in after its answer */
        const val HEARD_MS = 60L
        /** how long after a value another snapshot may be asked for: sooner, the value is not in the one left (seen on a unit, 26/12/2026) */
        private const val KEPT_MS = 200L
        private const val LATE_MS = 60L
        /** the banks command's key for a snapshot's LED colour */
        const val SNAP_COLOUR = 0x5dL
        /** the Global Setting Snapshot Edits: 0 Recall, 1 Discard */
        const val SNAPSHOT_EDITS = 73
        /** how long after the edit buffer came, with the second bank playing, the unit's way back is waited for */
        const val BANK_BACK_MS = 500L
        /** the Global Setting that holds the tempo a save writes into the preset */
        const val TEMPO = 16
        /** 0 a tempo for each snapshot, 1 for each preset, 2 one for all (settings.json, "Tempo Select") */
        const val TEMPO_SELECT = 14
        const val SETLIST = 0x6bL
        const val PRESET = 0x6cL
        const val NAME = 0x6dL
        const val BLOB = 0x6eL
    }
}
