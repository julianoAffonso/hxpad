package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

/**
 * Random instructions of every form [Thumb] accepts, against unicorn (tools/thumb_oracle.py): registers, flags, pc and memory
 * after each. What [Thumb] refuses is not compared: refusing is always safe, a different answer never is.
 *
 * Needs a Python with unicorn: HXTRA_PYTHON, or HXTRA_DIR/.venv. Skipped otherwise. No firmware is involved.
 */
class ThumbOracleTest {
    private val python = System.getenv("HXTRA_PYTHON")
        ?: System.getenv("HXTRA_DIR")?.let { File(it, ".venv/bin/python") }?.takeIf { it.canExecute() }?.path
    private val script = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "tools/thumb_oracle.py") }.first { it.exists() }

    private val code = pattern(0x10000)
    private val data = pattern(0x1000)

    private fun pattern(n: Int) = ByteArray(n) { (it * 7 + (it shr 8) * 13 + 3).toByte() }

    private class Case(val steps: Int, val halves: IntArray, val regs: IntArray, val flags: Int) {
        lateinit var after: IntArray    // pc, r0..r12, sp, lr, flags, crc
        fun text() = halves.joinToString(" ") { "%04x".format(it) } + " regs " + regs.joinToString(",") { "%x".format(it) } + " flags %x".format(flags ushr 28)
    }

    private fun value(random: Random): Int = when (random.nextInt(5)) {
        0 -> DATA + 0x800 + random.nextInt(-0x200, 0x200)
        1 -> DATA + 0x800 + 4 * random.nextInt(-0x80, 0x80)
        2 -> random.nextInt(0, 40)
        3 -> intArrayOf(0, 1, -1, Int.MIN_VALUE, Int.MAX_VALUE, 31, 32, 33, 255, 256)[random.nextInt(10)]
        else -> random.nextInt()
    }

    /** What [Thumb] does with the case, or null when it refuses it or faults. */
    private fun ours(case: Case): IntArray? {
        val memory = ThumbMemory()
        memory.map(CODE.toLong(), CODE + code.size.toLong())
        memory.map(DATA.toLong(), DATA + data.size.toLong())
        memory.put(CODE, code)
        memory.put(DATA, data)
        for ((i, h) in case.halves.withIndex()) memory.put(AT + 2 * i, byteArrayOf(h.toByte(), (h shr 8).toByte()))
        val cpu = Thumb(memory)
        case.regs.copyInto(cpu.r)
        cpu.n = case.flags < 0; cpu.z = case.flags and (1 shl 30) != 0; cpu.c = case.flags and (1 shl 29) != 0; cpu.v = case.flags and (1 shl 28) != 0
        cpu.r[15] = AT
        try {
            if (case.steps == 0) { var left = 20; while (cpu.r[15] != AT + 2 * case.halves.size && left-- > 0) cpu.step() }
            else repeat(case.steps) { cpu.step() }
        } catch (e: ThumbFault) {
            return null
        }
        val flags = (if (cpu.n) 1 shl 31 else 0) or (if (cpu.z) 1 shl 30 else 0) or (if (cpu.c) 1 shl 29 else 0) or (if (cpu.v) 1 shl 28 else 0)
        val crc = java.util.zip.CRC32().also { it.update(memory.get(DATA, data.size)) }.value.toInt()
        return intArrayOf(cpu.r[15]) + cpu.r.copyOf(15) + intArrayOf(flags, crc)
    }

    private fun case(random: Random, steps: Int, halves: IntArray): Case? {
        val regs = IntArray(15) { value(random) }
        regs[13] = (DATA + 0x800 + 4 * random.nextInt(-0x80, 0x80))
        val case = Case(steps, halves, regs, random.nextInt(16) shl 28)
        case.after = ours(case) ?: return null
        return case
    }

    @Test fun randomInstructionsDoWhatUnicornDoes() {
        assumeTrue("no Python with unicorn at HXTRA_PYTHON or HXTRA_DIR", python != null)
        val random = Random(1)
        val cases = ArrayList<Case>()
        // every 16-bit instruction, several times over different registers; IT is tried with what follows it
        for (h in 0 until 0xE800) if (h and 0xFF00 != 0xBF00) repeat(3) { case(random, 1, intArrayOf(h))?.let { cases += it } }
        val narrow = cases.size
        // 32-bit: made until enough are accepted, in each of the spaces decoded
        for ((from, to, wanted) in listOf(Triple(0xEA00, 0xEC00, 40_000), Triple(0xF000, 0xF800, 80_000), Triple(0xF800, 0xFA00, 40_000), Triple(0xFB00, 0xFB10, 5_000), Triple(0xE8D0, 0xE8E0, 3_000))) {
            var made = 0
            while (made < wanted) {
                var second = random.nextInt(0x10000)
                if (from == 0xE8D0) second = 0xF000 or (second and 0x1F)
                if (from == 0xFB00) second = second and 0xFF1F
                if (from == 0xF800 && random.nextBoolean()) second = second and 0xF83F          // the register-offset form
                case(random, 1, intArrayOf(from + random.nextInt(to - from), second))?.let { cases += it; made++ }
            }
        }
        val wide = cases.size - narrow
        // IT blocks: the IT and its instructions, run to the end
        var blocks = 0
        while (blocks < 20_000) {
            val cond = random.nextInt(15)
            val mask = 1 + random.nextInt(15)
            val length = 4 - Integer.numberOfTrailingZeros(mask)
            val halves = arrayListOf(0xBF00 or (cond shl 4) or mask)
            repeat(length) {
                if (random.nextInt(4) == 0) { halves += 0xEA00 + random.nextInt(0x200); halves += random.nextInt(0x8000) }
                else halves += random.nextInt(0x4700)
            }
            case(random, 0, halves.toIntArray())?.let { cases += it; blocks++ }
        }

        val input = File.createTempFile("thumb", ".cases")
        val output = File.createTempFile("thumb", ".results")
        try {
            val bytes = ByteBuffer.allocate(cases.size * CASE).order(ByteOrder.LITTLE_ENDIAN)
            for (c in cases) {
                bytes.putInt(c.steps).putInt(c.halves.size)
                // what follows the code in memory is the window's own pattern, on both sides
                for (i in 0 until 10) bytes.putShort(c.halves.getOrElse(i) { word(AT - CODE + 2 * i) }.toShort())
                c.regs.forEach { bytes.putInt(it) }
                bytes.putInt(c.flags)
            }
            input.writeBytes(bytes.array())
            val p = ProcessBuilder(python, script.path, input.path, output.path).redirectErrorStream(true).start()
            val said = p.inputStream.readBytes().toString(Charsets.UTF_8)
            assertEquals("tools/thumb_oracle.py: $said", 0, p.waitFor())
            val theirs = ByteBuffer.wrap(output.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
            assertEquals(cases.size * 19, theirs.remaining())
            val differ = ArrayList<String>()
            var count = 0
            for (c in cases) {
                val ok = theirs.get()
                val after = IntArray(18).also { theirs.get(it) }
                if (ok == 1 && after.contentEquals(c.after)) continue
                // a branch to nowhere: unicorn fails at once, Thumb at the next fetch
                val to = c.after[0]
                if (ok != 1 && to - CODE !in code.indices && to - DATA !in data.indices) continue
                count++
                if (differ.size < 20) differ += c.text() + if (ok != 1) ": unicorn fails" else
                    ": " + after.indices.filter { after[it] != c.after[it] }.joinToString { "[$it] unicorn %x, here %x".format(after[it], c.after[it]) }
            }
            assertTrue("$count of ${cases.size} differ:\n" + differ.joinToString("\n"), count == 0)
            println("thumb oracle: $narrow 16-bit, $wide 32-bit and $blocks IT-block cases, all as unicorn does them")
        } finally {
            input.delete()
            output.delete()
        }
    }

    private fun word(at: Int) = (code[at].toInt() and 0xFF) or ((code[at + 1].toInt() and 0xFF) shl 8)

    private companion object {
        const val CODE = 0x28000000
        const val AT = 0x28004000
        const val DATA = 0x20000000
        const val CASE = 4 * 2 + 2 * 10 + 4 * 16
    }
}
