package br.app.hxpad.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The interpreter on small hand-assembled programs (clang -target thumbv7em-none-eabi). ThumbOracleTest holds it against unicorn. */
class ThumbTest {
    private val end = 0x1000
    private val code = 0x20000000
    private val data = 0x20001000

    private fun machine(hex: String, ram: ThumbMemory = ThumbMemory()): Thumb {
        ram.map(code.toLong(), data + 0x1000L)
        ram.put(code, hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
        return Thumb(ram)
    }

    private fun Thumb.call(vararg args: Int): Thumb {
        args.copyInto(r)
        r[13] = data + 0x800
        r[14] = end or 1
        run(code, end, 1000)
        return this
    }

    @Test fun aLoopWithFlags() {
        assertEquals(55, machine("002040180139fcd17047").call(0, 10).r[0])
    }

    @Test fun anItBlock() {
        val program = "05288cbf012102217047"     // cmp r0,#5; ite hi; movhi r1,#1; movls r1,#2
        assertEquals(1, machine(program).call(6).r[1])
        assertEquals(2, machine(program).call(5).r[1])
    }

    @Test fun callsTheStackAndWideValues() {
        val cpu = machine("10b500f008f8054c4bf6ef62cdf6ad6200fb004310bd00eb0000704778563412").call(3)
        assertEquals(6, cpu.r[0])
        assertEquals(0xdeadbeef.toInt(), cpu.r[2])
        assertEquals(36 + 0x12345678, cpu.r[3])
        assertEquals(0, cpu.r[4])                   // popped back
        assertEquals(data + 0x800, cpu.r[13])
    }

    @Test fun aTableBranch() {
        val program = "dfe800f001030a21704714217047"
        assertEquals(10, machine(program).call(0).r[1])
        assertEquals(20, machine(program).call(1).r[1])
    }

    @Test fun shiftedOperandsAndAddressing() {
        val cpu = machine("40ea00214a08a2f10103dcb245f8041b85f8001055f8046d7047").call(0x81, 0, 0, 0, 0, data)
        assertEquals(0x8181, cpu.r[1])
        assertEquals(0x40C0, cpu.r[2])
        assertEquals(0x40BF, cpu.r[3])
        assertEquals(0xBF, cpu.r[4])
        assertEquals(0x8181, cpu.r[6])
        assertEquals(data, cpu.r[5])
        assertArrayEquals(byteArrayOf(0x81.toByte(), 0x81.toByte(), 0, 0, 0x81.toByte()), cpu.memory.get(data, 5))
    }

    @Test fun whatTheCodeWroteInRamIsUndoneAndTheFillReadsBack() {
        val ram = ThumbMemory(0x28000000L until 0x28010000L, 0xA5.toByte())
        assertEquals(0xA5A5A5A5.toInt(), ram.load(0x28000000, 4))
        ram.store(0x28000FFE, 4, 0x01020304)                          // across two pages
        assertEquals(0x01020304, ram.load(0x28000FFE, 4))
        ram.restore()
        assertEquals(0xA5A5A5A5.toInt(), ram.load(0x28000FFE, 4))
        ram.put(0x28000000, byteArrayOf(7))                           // from outside: stays
        ram.restore()
        assertEquals(7, ram.byte(0x28000000))
        assertThrows(ThumbFault::class.java) { ram.load(0x30000000, 1) }
        assertThrows(ThumbFault::class.java) { ram.store(0x2800FFFE, 4, 0) }
        assertEquals(0xA5, ram.byte(0x2800FFFF))                      // nothing of a write that faults is written
    }

    @Test fun whatItDoesNotKnowStopsTheRun() {
        for (program in listOf("30ee000a7047",          // vadd.f32
                               "d0e900017047",          // ldrd
                               "72b67047",              // cpsid i
                               "08bf30ee000a7047"))     // the same, skipped by an IT block
            assertThrows(program, UnknownInstruction::class.java) { machine(program).call(1) }
        assertThrows(ThumbFault::class.java) { machine("00207047").call().run(0x30000000, end, 10) }     // runs from nowhere
        assertThrows(ThumbFault::class.java) { machine("fee7").call() }                                  // for ever
        assertThrows(ThumbFault::class.java) { machine("0047").call(0x2000) }                            // bx to an even address
    }
}
