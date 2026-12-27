package br.app.hxpad.bridge

/**
 * A QR code for a short text, drawn in a terminal: bytes, error correction level L, versions 1 to 5 (up to 106 bytes), which is
 * what the bridge's address and pairing code need. ISO/IEC 18004; the layout of the steps follows Project Nayuki's description.
 */
object Qr {
    private val DATA = intArrayOf(19, 34, 55, 80, 108)      // data codewords of versions 1..5 at level L
    private val EC = intArrayOf(7, 10, 15, 20, 26)          // and their error correction codewords, one block each

    /** The modules, true for dark, row by row; null when the text is too long. */
    fun encode(text: String): Array<BooleanArray>? {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val version = (1..5).firstOrNull { bytes.size <= DATA[it - 1] - 2 } ?: return null
        val data = IntArray(DATA[version - 1])
        var bit = 0
        fun put(value: Int, n: Int) { for (i in n - 1 downTo 0) { if ((value shr i) and 1 != 0) data[bit / 8] = data[bit / 8] or (0x80 shr (bit % 8)); bit++ } }
        put(4, 4)                       // byte mode
        put(bytes.size, 8)
        bytes.forEach { put(it.toInt() and 0xFF, 8) }
        for (i in (bit + 4 + 7) / 8 until data.size) data[i] = if ((i - (bit + 4 + 7) / 8) % 2 == 0) 0xEC else 0x11
        val words = data + remainder(data, EC[version - 1])

        val n = 17 + 4 * version
        val dark = Array(n) { BooleanArray(n) }
        val fixed = Array(n) { BooleanArray(n) }
        fun set(x: Int, y: Int, on: Boolean) { if (x in 0 until n && y in 0 until n) { dark[y][x] = on; fixed[y][x] = true } }
        for (i in 0 until n) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }       // timing
        for ((cx, cy) in listOf(3 to 3, n - 4 to 3, 3 to n - 4))                   // finders, with their white borders
            for (dy in -4..4) for (dx in -4..4) set(cx + dx, cy + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)).let { it != 2 && it != 4 })
        if (version > 1) for (dy in -2..2) for (dx in -2..2) set(n - 7 + dx, n - 7 + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)   // alignment
        format(n, 0, ::set)             // keeps the format's place; the real one goes in with the mask

        var i = 0
        var right = n - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (vert in 0 until n) for (j in 0..1) {
                val x = right - j
                val y = if ((right + 1) and 2 == 0) n - 1 - vert else vert
                if (!fixed[y][x] && i < words.size * 8) { dark[y][x] = (words[i / 8] shr (7 - i % 8)) and 1 != 0; i++ }
            }
            right -= 2
        }

        fun masked(mask: Int): Array<BooleanArray> {
            val m = Array(n) { dark[it].copyOf() }
            for (y in 0 until n) for (x in 0 until n) if (!fixed[y][x] && when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> x * y % 2 + x * y % 3 == 0
                    6 -> (x * y % 2 + x * y % 3) % 2 == 0
                    else -> ((x + y) % 2 + x * y % 3) % 2 == 0
                }) m[y][x] = !m[y][x]
            format(n, mask) { x, y, on -> m[y][x] = on }
            return m
        }
        return (0..7).map(::masked).minByOrNull(::penalty)
    }

    /** The 15 format bits (level L and the mask, with their own error correction) in their two places. */
    private fun format(n: Int, mask: Int, set: (Int, Int, Boolean) -> Unit) {
        val data = (1 shl 3) or mask
        var rem = data
        repeat(10) { rem = (rem shl 1) xor ((rem shr 9) * 0x537) }
        val bits = ((data shl 10) or rem) xor 0x5412
        fun b(i: Int) = (bits shr i) and 1 != 0
        for (i in 0..5) set(8, i, b(i))
        set(8, 7, b(6)); set(8, 8, b(7)); set(7, 8, b(8))
        for (i in 9..14) set(14 - i, 8, b(i))
        for (i in 0..7) set(n - 1 - i, 8, b(i))
        for (i in 8..14) set(8, n - 15 + i, b(i))
        set(8, n - 8, true)
    }

    /** Reed-Solomon over GF(256), x^8 + x^4 + x^3 + x^2 + 1: the remainder of the data by the generator of that degree. */
    private fun remainder(data: IntArray, degree: Int): IntArray {
        fun mul(a: Int, b: Int): Int { var z = 0; for (i in 7 downTo 0) { z = (z shl 1) xor ((z shr 7) * 0x11D); z = z xor (((b shr i) and 1) * a) }; return z }
        val gen = IntArray(degree).also { it[degree - 1] = 1 }
        var root = 1
        repeat(degree) {
            for (j in 0 until degree) { gen[j] = mul(gen[j], root); if (j + 1 < degree) gen[j] = gen[j] xor gen[j + 1] }
            root = mul(root, 2)
        }
        val rem = IntArray(degree)
        for (d in data) {
            val factor = d xor rem[0]
            System.arraycopy(rem, 1, rem, 0, degree - 1)
            rem[degree - 1] = 0
            for (j in 0 until degree) rem[j] = rem[j] xor mul(gen[j], factor)
        }
        return rem
    }

    /** How hard a pattern is on a reader, by the standard's four counts; the mask with the least is used. */
    private fun penalty(m: Array<BooleanArray>): Int {
        val n = m.size
        var p = 0
        for (line in 0 until 2 * n) {           // rows, then columns
            fun at(i: Int) = if (line < n) m[line][i] else m[i][line - n]
            var run = 1
            for (i in 1 until n) {
                if (at(i) == at(i - 1)) { run++; if (run == 5) p += 3 else if (run > 5) p++ } else run = 1
            }
            // a finder's 1:1:3:1:1 with four light modules on a side
            for (i in 0..n - 11) {
                val s = (0..10).map { at(i + it) }
                if (s == FINDER_A || s == FINDER_B) p += 40
            }
        }
        for (y in 0 until n - 1) for (x in 0 until n - 1) if (m[y][x] == m[y][x + 1] && m[y][x] == m[y + 1][x] && m[y][x] == m[y + 1][x + 1]) p += 3
        val darks = m.sumOf { row -> row.count { it } }
        p += 10 * (kotlin.math.abs(darks * 20 - n * n * 10) / (n * n))
        return p
    }

    private val FINDER_A = listOf(true, false, true, true, true, false, true, false, false, false, false)
    private val FINDER_B = FINDER_A.reversed()

    /** The code as lines of text, two modules to a character's height, dark on light whatever the terminal's colours. */
    fun terminal(modules: Array<BooleanArray>, quiet: Int = 3): List<String> {
        val n = modules.size
        fun dark(x: Int, y: Int) = x in 0 until n && y in 0 until n && modules[y][x]
        return (-quiet until n + quiet step 2).map { y ->
            "\u001b[30;107m" + (-quiet until n + quiet).joinToString("") { x ->
                when {
                    dark(x, y) && dark(x, y + 1) -> "█"
                    dark(x, y) -> "▀"
                    dark(x, y + 1) -> "▄"
                    else -> " "
                }
            } + "\u001b[0m"
        }
    }
}
