package br.app.hxpad.core

/** A run that cannot go on: an access outside mapped memory, a branch out of Thumb state, too many instructions. */
internal open class ThumbFault(message: String) : Exception(message)

/** An instruction the interpreter does not know. Never passed over: whatever the run was for has no answer. */
internal class UnknownInstruction(val pc: Int, val code: String) : ThumbFault("unknown instruction $code at 0x%08x".format(pc))

/**
 * A 32-bit little-endian address space in 4 KiB pages: what is mapped holds bytes, everything else faults. The pages of [ram] are
 * made when first written and read as [fill] until then, and [restore] undoes what [store] wrote to them since the last one.
 */
internal class ThumbMemory(private val ram: LongRange = LongRange.EMPTY, private val fill: Byte = 0) {
    private val pages = HashMap<Int, ByteArray>()
    private val saved = HashMap<Int, ByteArray>()
    private val blank = ByteArray(PAGE) { fill }

    private fun inRam(page: Int) = (page.toLong() shl 12) in ram

    /** The pages that hold [from] until [to], holding zeros (outside [ram]; inside it they are mapped already). */
    fun map(from: Long, to: Long) {
        var at = from and (PAGE - 1L).inv()
        while (at < to) {
            val page = (at ushr 12).toInt()
            if (!inRam(page)) pages.getOrPut(page) { ByteArray(PAGE) }
            at += PAGE
        }
    }

    private fun page(address: Int, write: Boolean): ByteArray {
        val page = address ushr 12
        pages[page]?.let { return it }
        if (!inRam(page)) throw ThumbFault("0x%08x is not mapped".format(address))
        if (!write) return blank
        return blank.copyOf().also { pages[page] = it }
    }

    fun byte(address: Int): Int = page(address, false)[address and (PAGE - 1)].toInt() and 0xFF

    /** [size] bytes as a little-endian number; unaligned as the processor allows it. */
    fun load(address: Int, size: Int): Int {
        var v = 0
        for (i in 0 until size) v = v or (byte(address + i) shl (8 * i))
        return v
    }

    /** A write by the code that runs: undone by [restore] where it is in [ram]. */
    fun store(address: Int, size: Int, value: Int) {
        for (i in 0 until size) {                      // every page must be there before a byte is written
            val a = address + i
            val p = page(a, false)
            if (inRam(a ushr 12) && (a ushr 12) !in saved) saved[a ushr 12] = p.copyOf()
        }
        for (i in 0 until size) page(address + i, true)[(address + i) and (PAGE - 1)] = (value ushr (8 * i)).toByte()
    }

    /** A write from outside the run, which stays. */
    fun put(address: Int, bytes: ByteArray, from: Int = 0, length: Int = bytes.size) {
        var done = 0
        while (done < length) {
            val a = address + done
            val at = a and (PAGE - 1)
            val n = minOf(PAGE - at, length - done)
            bytes.copyInto(page(a, true), at, from + done, from + done + n)
            done += n
        }
    }

    fun get(address: Int, length: Int): ByteArray = ByteArray(length) { byte(address + it).toByte() }

    fun restore() {
        for ((page, was) in saved) pages[page] = was
        saved.clear()
    }

    private companion object { const val PAGE = 4096 }
}

/**
 * The part of a Cortex-M4 that the functions of a firmware's Global Settings menu run (FirmwareSettings), so their answers can be
 * had without the unit: integer Thumb and Thumb-2 with flags and IT blocks. No floating point, no DSP, no system instructions.
 *
 * It refuses what it does not implement ([UnknownInstruction]), and also encodings the architecture leaves unpredictable: a wrong
 * answer is worse than none. ThumbOracleTest runs random instructions of every form accepted here against unicorn.
 *
 * Registers and flags stay from one [run] to the next, as in unicorn.
 */
internal class Thumb(val memory: ThumbMemory) {
    /** r0..r12, sp, lr; r[15] is the address of the instruction about to run (an instruction reading pc gets that plus 4). */
    val r = IntArray(16)
    var n = false
    var z = true           // as unicorn starts
    var c = false
    var v = false
    private var itstate = 0
    private var next = 0
    /** instructions run, over all runs */
    var executed = 0L
        private set
    /** called before each instruction that runs (not one an IT block skips: unicorn's hook does not either) */
    var watch: ((Thumb) -> Unit)? = null

    /** Runs from [entry] until pc is [until], at most [limit] instructions. */
    fun run(entry: Int, until: Int, limit: Int) {
        r[15] = entry and 1.inv()
        itstate = 0
        var count = 0
        while (r[15] != until) {
            if (count++ >= limit) throw ThumbFault("more than $limit instructions")
            step()
        }
    }

    /** One instruction. */
    fun step() {
        executed++
        val pc = r[15]
        val first = fetch(pc)
        val long = first ushr 11 >= 0x1D
        val second = if (long) fetch(pc + 2) else 0
        next = pc + if (long) 4 else 2
        val inIt = itstate != 0
        val runs = !inIt || holds(itstate ushr 4)
        if (runs) watch?.invoke(this)
        val last = itstate and 0xF == 0x8
        if (inIt) itstate = if (itstate and 7 == 0) 0 else (itstate and 0xE0) or ((itstate shl 1) and 0x1F)
        // a skipped instruction must still be one that is known
        if (long) wide(first, second, runs, inIt, last) else narrow(first, runs, inIt, last)
        r[15] = next
    }

    private fun fetch(address: Int) = memory.load(address, 2)

    private fun holds(cond: Int): Boolean {
        val yes = when (cond ushr 1) {
            0 -> z
            1 -> c
            2 -> n
            3 -> v
            4 -> c && !z
            5 -> n == v
            6 -> n == v && !z
            else -> return true
        }
        return if (cond and 1 == 1) !yes else yes
    }

    private fun read(i: Int) = if (i == 15) r[15] + 4 else r[i]

    private fun write(i: Int, value: Int) {
        // the two low bits of sp are no one's to set: a processor drops them, unicorn keeps them, and no sound code tries
        if (i == 13 && value and 3 != 0) throw ThumbFault("sp set to 0x%08x".format(value))
        r[i] = value
    }

    /** A branch that takes its state from bit 0 of the address, which must say Thumb. */
    private fun interwork(address: Int) {
        if (address and 1 == 0 || address ushr 28 == 0xF) throw ThumbFault("a branch to 0x%08x".format(address))
        next = address and 1.inv()
    }

    private fun nz(value: Int) { n = value < 0; z = value == 0 }

    private fun add(a: Int, b: Int, carry: Boolean, flags: Boolean): Int {
        val wide = (a.toLong() and 0xFFFFFFFFL) + (b.toLong() and 0xFFFFFFFFL) + if (carry) 1 else 0
        val result = wide.toInt()
        if (flags) {
            nz(result)
            c = wide ushr 32 != 0L
            v = (a xor result) and (b xor result) < 0
        }
        return result
    }

    /** The carry a shift leaves, for the caller to keep when it sets flags. */
    private var shiftCarry = false

    /** kind: 0 lsl, 1 lsr, 2 asr, 3 ror; amount as a register gives it (0..255), 0 leaving value and carry. */
    private fun shift(value: Int, kind: Int, amount: Int): Int {
        shiftCarry = c
        if (amount == 0) return value
        return when (kind) {
            0 -> { shiftCarry = amount <= 32 && (value ushr (32 - amount)) and 1 == 1; if (amount < 32) value shl amount else 0 }
            1 -> { shiftCarry = amount <= 32 && (value ushr (amount - 1)) and 1 == 1; if (amount < 32) value ushr amount else 0 }
            2 -> { shiftCarry = (value shr minOf(amount - 1, 31)) and 1 == 1; value shr minOf(amount, 31) }
            else -> Integer.rotateRight(value, amount and 31).also { shiftCarry = it < 0 }
        }
    }

    /** A shift written into an instruction: an amount of 0 is 32 for lsr and asr, and rrx for ror. */
    private fun shiftBy(value: Int, kind: Int, amount: Int): Int = when {
        amount != 0 || kind == 0 -> shift(value, kind, amount)
        kind == 3 -> { shiftCarry = value and 1 == 1; (value ushr 1) or (if (c) 1 shl 31 else 0) }
        else -> shift(value, kind, 32)
    }

    private fun unknown(vararg code: Int): Nothing = throw UnknownInstruction(r[15], code.joinToString(" ") { "%04x".format(it) })

    /** A 16-bit instruction. */
    private fun narrow(i: Int, runs: Boolean, inIt: Boolean, last: Boolean) {
        val flags = !inIt
        val d = i and 7
        val m3 = (i ushr 3) and 7
        val d8 = (i ushr 8) and 7
        val imm8 = i and 0xFF
        val imm5 = (i ushr 6) and 0x1F
        fun branchEnds() { if (inIt && !last) unknown(i) }
        fun access(load: Boolean, t: Int, address: Int, size: Int, signed: Int = 0) {
            if (!load) memory.store(address, size, r[t])
            else memory.load(address, size).let { r[t] = if (signed == 0) it else (it shl (32 - signed)) shr (32 - signed) }
        }
        fun result(to: Int, value: Int) { r[to] = value; if (flags) nz(value) }
        when {
            i < 0x1800 -> if (runs) {                                        // shift by an immediate
                val kind = i ushr 11
                val value = shiftBy(r[m3], kind, imm5)
                if (flags) c = shiftCarry
                result(d, value)
            }
            i < 0x2000 -> if (runs) {                                        // add, sub: register or 3-bit immediate
                val b = if (i and 0x400 == 0) r[(i ushr 6) and 7] else (i ushr 6) and 7
                r[d] = if (i and 0x200 == 0) add(r[m3], b, false, flags) else add(r[m3], b.inv(), true, flags)
            }
            i < 0x4000 -> if (runs) when ((i ushr 11) and 3) {               // mov, cmp, add, sub: 8-bit immediate
                0 -> result(d8, imm8)
                1 -> add(r[d8], imm8.inv(), true, true)
                2 -> r[d8] = add(r[d8], imm8, false, flags)
                else -> r[d8] = add(r[d8], imm8.inv(), true, flags)
            }
            i < 0x4400 -> if (runs) {                                        // data processing on two low registers
                val a = r[d]
                val b = r[m3]
                fun shifted(kind: Int) { val value = shift(a, kind, b and 0xFF); if (flags) c = shiftCarry; result(d, value) }
                when ((i ushr 6) and 0xF) {
                    0x0 -> result(d, a and b)
                    0x1 -> result(d, a xor b)
                    0x2 -> shifted(0)
                    0x3 -> shifted(1)
                    0x4 -> shifted(2)
                    0x5 -> r[d] = add(a, b, c, flags)
                    0x6 -> r[d] = add(a, b.inv(), c, flags)
                    0x7 -> shifted(3)
                    0x8 -> nz(a and b)
                    0x9 -> r[d] = add(b.inv(), 0, true, flags)
                    0xA -> add(a, b.inv(), true, true)
                    0xB -> add(a, b, false, true)
                    0xC -> result(d, a or b)
                    0xD -> result(d, a * b)
                    0xE -> result(d, a and b.inv())
                    else -> result(d, b.inv())
                }
            }
            i < 0x4700 -> {                                                  // add, cmp, mov with any register
                val op = (i ushr 8) and 3
                val to = d or ((i ushr 4) and 8)
                val m = (i ushr 3) and 0xF
                // a write to pc is a jump this does not take
                if (to == 15 || (op == 1 && (m == 15 || (to < 8 && m < 8)))) unknown(i)
                if (runs) when (op) {
                    0 -> write(to, r[to] + read(m))
                    1 -> add(r[to], r[m].inv(), true, true)
                    else -> write(to, read(m))
                }
            }
            i < 0x4800 -> {                                                  // bx, blx
                val m = (i ushr 3) and 0xF
                val link = i and 0x80 != 0
                if (i and 7 != 0 || (link && m == 15)) unknown(i)
                branchEnds()
                if (runs) {
                    val to = read(m)
                    if (link) r[14] = (r[15] + 2) or 1
                    interwork(to)
                }
            }
            i < 0x5000 -> if (runs) r[d8] = memory.load(((r[15] + 4) and 3.inv()) + 4 * imm8, 4)     // ldr literal
            i < 0x6000 -> if (runs) {                                        // load, store: register offset
                val address = r[m3] + r[(i ushr 6) and 7]
                when ((i ushr 9) and 7) {
                    0 -> access(false, d, address, 4)
                    1 -> access(false, d, address, 2)
                    2 -> access(false, d, address, 1)
                    3 -> access(true, d, address, 1, 8)
                    4 -> access(true, d, address, 4)
                    5 -> access(true, d, address, 2)
                    6 -> access(true, d, address, 1)
                    else -> access(true, d, address, 2, 16)
                }
            }
            i < 0x9000 -> if (runs) {                                        // load, store: immediate offset
                val size = when { i < 0x7000 -> 4; i < 0x8000 -> 1; else -> 2 }
                access(i and 0x800 != 0, d, r[m3] + imm5 * size, size)
            }
            i < 0xA000 -> if (runs) access(i and 0x800 != 0, d8, r[13] + 4 * imm8, 4)                // load, store: sp
            i < 0xB000 -> if (runs) r[d8] = (if (i and 0x800 == 0) (r[15] + 4) and 3.inv() else r[13]) + 4 * imm8   // adr, add sp
            i and 0xFF00 == 0xB000 -> if (runs) write(13, r[13] + (if (i and 0x80 == 0) 4 else -4) * (i and 0x7F))
            i and 0xF500 == 0xB100 -> {                                      // cbz, cbnz
                if (inIt) unknown(i)
                if ((r[d] == 0) == (i and 0x800 == 0)) next = r[15] + 4 + (((i ushr 3) and 0x1F) or ((i ushr 4) and 0x20)) * 2
            }
            i and 0xFF00 == 0xB200 -> if (runs) r[d] = when ((i ushr 6) and 3) {                     // sxth, sxtb, uxth, uxtb
                0 -> r[m3].toShort().toInt()
                1 -> r[m3].toByte().toInt()
                2 -> r[m3] and 0xFFFF
                else -> r[m3] and 0xFF
            }
            i and 0xFE00 == 0xB400 -> {                                      // push
                val list = imm8 or (if (i and 0x100 != 0) 1 shl 14 else 0)
                if (list == 0) unknown(i)
                if (runs) {
                    var at = r[13] - 4 * Integer.bitCount(list)
                    val bottom = at
                    for (k in 0..14) if (list and (1 shl k) != 0) { memory.store(at, 4, r[k]); at += 4 }
                    write(13, bottom)
                }
            }
            i and 0xFE00 == 0xBC00 -> {                                      // pop
                val toPc = i and 0x100 != 0
                if (imm8 == 0 && !toPc) unknown(i)
                if (toPc) branchEnds()
                if (runs) {
                    var at = r[13]
                    for (k in 0..7) if (imm8 and (1 shl k) != 0) { r[k] = memory.load(at, 4); at += 4 }
                    if (toPc) { interwork(memory.load(at, 4)); at += 4 }
                    write(13, at)
                }
            }
            i and 0xFF00 == 0xBF00 -> {                                      // it, nop
                val mask = i and 0xF
                val cond = (i ushr 4) and 0xF
                if (mask == 0) { if (i != 0xBF00) unknown(i) }
                else {
                    if (inIt || cond == 15 || (cond == 14 && Integer.bitCount(mask) != 1)) unknown(i)
                    itstate = imm8
                }
            }
            i and 0xF000 == 0xD000 && i < 0xDE00 -> {                        // b<cond>
                if (inIt) unknown(i)
                if (holds((i ushr 8) and 0xF)) next = r[15] + 4 + imm8.toByte() * 2
            }
            i and 0xF800 == 0xE000 -> {                                      // b
                branchEnds()
                if (runs) next = r[15] + 4 + ((i and 0x7FF) shl 21 shr 20)
            }
            else -> unknown(i)
        }
    }

    /** A 32-bit instruction, its two halfwords. */
    private fun wide(a: Int, b: Int, runs: Boolean, inIt: Boolean, last: Boolean) {
        when {
            a and 0xFE00 == 0xEA00 && b and 0x8000 == 0 -> {                 // data processing, shifted register
                val m = b and 0xF
                if (m == 13 || m == 15) unknown(a, b)
                val amount = ((b ushr 10) and 0x1C) or ((b ushr 6) and 3)
                val kind = (b ushr 4) and 3
                dataProcessing(a, b, runs) { shiftBy(r[m], kind, amount) }
            }
            a and 0xF800 == 0xF000 && b and 0x8000 == 0 ->
                if (a and 0x200 == 0) {                                      // data processing, modified immediate
                    val imm12 = ((a and 0x400) shl 1) or ((b ushr 4) and 0x700) or (b and 0xFF)
                    val byte = imm12 and 0xFF
                    if (imm12 and 0xC00 == 0 && imm12 and 0x300 != 0 && byte == 0) unknown(a, b)
                    dataProcessing(a, b, runs) {
                        shiftCarry = c
                        if (imm12 and 0xC00 == 0) when (imm12 ushr 8) {
                            0 -> byte
                            1 -> byte * 0x00010001
                            2 -> byte * 0x01000100
                            else -> byte * 0x01010101
                        } else Integer.rotateRight(0x80 or (imm12 and 0x7F), imm12 ushr 7).also { shiftCarry = it < 0 }
                    }
                } else plainImmediate(a, b, runs)
            a and 0xF800 == 0xF000 -> branch(a, b, runs, inIt, last)
            a and 0xFE00 == 0xF800 -> single(a, b, runs, inIt, last)
            a and 0xFFF0 == 0xFB00 && b and 0xE0 == 0 -> {                   // mul, mla, mls
                val x = a and 0xF
                val t = b ushr 12
                val d = (b ushr 8) and 0xF
                val m = b and 0xF
                val minus = b and 0x10 != 0
                if (d == 13 || d == 15 || x == 13 || x == 15 || m == 13 || m == 15 || t == 13 || (minus && t == 15)) unknown(a, b)
                if (runs) {
                    val product = r[x] * r[m]
                    r[d] = when { minus -> r[t] - product; t == 15 -> product; else -> r[t] + product }
                }
            }
            a and 0xFFF0 == 0xE8D0 && b and 0xFFE0 == 0xF000 -> {            // tbb, tbh
                val x = a and 0xF
                val m = b and 0xF
                val half = b and 0x10 != 0
                if (x == 13 || m == 13 || m == 15 || (inIt && !last)) unknown(a, b)
                if (runs) {
                    val offset = if (half) memory.load(read(x) + 2 * r[m], 2) else memory.load(read(x) + r[m], 1)
                    next = r[15] + 4 + 2 * offset
                }
            }
            else -> unknown(a, b)
        }
    }

    /** The operations both forms of a second operand share; [operand] also leaves [shiftCarry]. */
    private inline fun dataProcessing(a: Int, b: Int, runs: Boolean, operand: () -> Int) {
        val op = (a ushr 5) and 0xF
        val s = a and 0x10 != 0
        val x = a and 0xF
        val d = (b ushr 8) and 0xF
        val logical = op <= 4
        val arithmetic = op == 8 || op == 10 || op == 11 || op == 13 || op == 14
        if (!logical && !arithmetic) unknown(a, b)
        val test = d == 15 && s && (op == 0 || op == 4 || op == 8 || op == 13)      // tst, teq, cmn, cmp
        val move = x == 15 && (op == 2 || op == 3)                                  // mov, mvn
        val sp = x == 13 && (op == 8 || op == 13)
        if (d == 13 || (d == 15 && !test) || (x == 13 && !sp) || (x == 15 && !move)) unknown(a, b)
        if (!runs) return
        val m = operand()
        val first = if (move) 0 else r[x]
        val value = when (op) {
            0 -> first and m
            1 -> first and m.inv()
            2 -> first or m
            3 -> first or m.inv()
            4 -> first xor m
            8 -> add(first, m, false, s)
            10 -> add(first, m, c, s)
            11 -> add(first, m.inv(), c, s)
            13 -> add(first, m.inv(), true, s)
            else -> add(first.inv(), m, true, s)
        }
        if (logical && s) { nz(value); c = shiftCarry }
        if (!test) r[d] = value
    }

    /** addw, subw, movw, movt, adr. */
    private fun plainImmediate(a: Int, b: Int, runs: Boolean) {
        val op = (a ushr 4) and 0x1F
        val x = a and 0xF
        val d = (b ushr 8) and 0xF
        val imm12 = ((a and 0x400) shl 1) or ((b ushr 4) and 0x700) or (b and 0xFF)
        if (d == 13 || d == 15) unknown(a, b)
        val base = if (x == 15) (r[15] + 4) and 3.inv() else r[x]
        val value = when (op) {
            0x00 -> base + imm12
            0x0A -> base - imm12
            0x04 -> (x shl 12) or imm12
            0x0C -> (r[d] and 0xFFFF) or (((x shl 12) or imm12) shl 16)
            else -> unknown(a, b)
        }
        if (runs) r[d] = value
    }

    /** b<cond>.w, b.w, bl. */
    private fun branch(a: Int, b: Int, runs: Boolean, inIt: Boolean, last: Boolean) {
        val s = (a ushr 10) and 1
        val j1 = (b ushr 13) and 1
        val j2 = (b ushr 11) and 1
        val low = (b and 0x7FF) shl 1
        val far = ((s shl 24) or (((j1 xor s) xor 1) shl 23) or (((j2 xor s) xor 1) shl 22) or ((a and 0x3FF) shl 12) or low) shl 7 shr 7
        when (b and 0xD000) {
            0x8000 -> {
                val cond = (a ushr 6) and 0xF
                if (cond >= 14 || inIt) unknown(a, b)
                val offset = ((s shl 20) or (j2 shl 19) or (j1 shl 18) or ((a and 0x3F) shl 12) or low) shl 11 shr 11
                if (holds(cond)) next = r[15] + 4 + offset
            }
            0x9000 -> { if (inIt && !last) unknown(a, b); if (runs) next = r[15] + 4 + far }
            0xD000 -> {
                if (inIt && !last) unknown(a, b)
                if (runs) { r[14] = (r[15] + 4) or 1; next = r[15] + 4 + far }
            }
            else -> unknown(a, b)
        }
    }

    /** One register loaded or stored: ldr, str and their byte, halfword and signed forms. */
    private fun single(a: Int, b: Int, runs: Boolean, inIt: Boolean, last: Boolean) {
        val signed = a and 0x100 != 0
        val size = 1 shl ((a ushr 5) and 3)
        val load = a and 0x10 != 0
        val x = a and 0xF
        val t = b ushr 12
        if (size > 4 || (signed && (!load || size == 4)) || t == 13 || (t == 15 && !(load && size == 4)) || (x == 15 && !load)) unknown(a, b)
        var address: Int
        var writeBack: Int? = null
        if (x == 15) {
            val base = (r[15] + 4) and 3.inv()
            address = if (a and 0x80 != 0) base + (b and 0xFFF) else base - (b and 0xFFF)
        } else if (a and 0x80 != 0) {
            address = r[x] + (b and 0xFFF)
        } else if (b and 0x800 != 0) {
            val index = b and 0x400 != 0
            val up = b and 0x200 != 0
            val write = b and 0x100 != 0
            // neither is undefined, index and up without writing back are the unprivileged forms
            if ((!index && !write) || (index && up && !write) || (write && x == t)) unknown(a, b)
            val moved = if (up) r[x] + (b and 0xFF) else r[x] - (b and 0xFF)
            address = if (index) moved else r[x]
            if (write) writeBack = moved
        } else {
            val m = b and 0xF
            if (b and 0x7C0 != 0 || m == 13 || m == 15) unknown(a, b)
            address = r[x] + (r[m] shl ((b ushr 4) and 3))
        }
        if (t == 15 && inIt && !last) unknown(a, b)
        if (!runs) return
        if (!load) memory.store(address, size, r[t])
        else {
            var value = memory.load(address, size)
            if (signed) value = (value shl (32 - 8 * size)) shr (32 - 8 * size)
            if (t == 15) interwork(value) else r[t] = value
        }
        writeBack?.let { write(x, it) }
    }
}
