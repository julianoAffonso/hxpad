package br.app.hxpad.core

/**
 * Snapshots 4 to 6 as HXtra's More Snapshots keeps them in a stored preset: a key of its own (0x64) after the document's
 * last section, with "HX6B", a version, three spare bytes and the second bank's three records as the firmware has them in
 * memory. The first spare byte says whether the preset was saved while one of them played, and then it opens there. What
 * the unit gives as the edit buffer never has the key.
 *
 * A whole write (0x15) with none of the firmware's own keys keeps the second bank the unit has. With any of them it says the
 * whole preset, as a file does: the bank comes from key 0x64 and, where that is not one, there is none.
 *
 * A build with nine snapshots (HXtra's pull request 252, known here from its sources) keeps 7 to 9 the same way under a key of
 * their own ([THIRD], "HX9C"); the spare byte of both then says 1 for 4 to 6 and 2 for 7 to 9. One with six passes that key by
 * and drops it on a save.
 */
object SecondBank {
    const val KEY = 0x64L
    const val THIRD = 0x66L
    const val RECORD = 0x260
    const val SIZE = 8 + 3 * RECORD
    private val HEAD = "HX6B".toByteArray(Charsets.ISO_8859_1) + 1
    private val HEAD_THIRD = "HX9C".toByteArray(Charsets.ISO_8859_1) + 1

    /** the firmware's own keys, each with a bin: 0x64, 0x66, and others a build may have */
    internal fun own(p: Preset) = p.sections.entries.filter { (k, v) -> k is Mp.Int && k.value in 13..0x7f && v is Mp.Bin }

    fun reads(b: ByteArray?) = starts(b, HEAD)
    fun readsThird(b: ByteArray?) = starts(b, HEAD_THIRD)
    private fun starts(b: ByteArray?, head: ByteArray) = b != null && b.size == SIZE && head.indices.all { b[it] == head[it] }

    /**
     * Whether two second banks, or two third ones, hold the same for a player who has [p]: each snapshot's name and colour and, of one that was ever used, the
     * blocks on and off, what the snapshots and the footswitches keep of the values, and the commands' values. Not the mark of the
     * bank that played, nor what is left over in places no longer in use, nor a pedal's position.
     */
    fun same(p: Preset, a: ByteArray?, b: ByteArray?): Boolean {
        fun one(x: ByteArray?) = reads(x) || readsThird(x)
        if (!one(a) || !one(b)) return one(a) == one(b)
        a!!; b!!
        val cells = p.blocks.map { it.cell }
        val values = p.controllers.filter { !it.bypass && it.source != 1 && it.source != 2 }.map { it.index }
        val commands = p.commands.filter { it.type != 0 }.map { it.slot }
        return (0 until 3).all { n ->
            val at = 8 + n * RECORD
            fun entry(d: ByteArray, from: Int, size: Int, places: Int, key: Int, take: Int) =
                (0 until places).map { at + from + it * size }.firstOrNull { d[it].toInt() and 0xff == key }?.let { d.copyOfRange(it, it + take).toList() }
            fun name(d: ByteArray) = if (d[at + NAMED].toInt() == 0) "" else String(d, at + NAME, 11, Charsets.ISO_8859_1).substringBefore('\u0000').trim()
            name(a) == name(b) && a[at + COLOUR] == b[at + COLOUR] && (a[at + USED].toInt() == 0 && b[at + USED].toInt() == 0 || a[at + USED] == b[at + USED] &&
                cells.all { (a[at + it].toInt() == 0) == (b[at + it].toInt() == 0) } &&
                values.all { entry(a, VALUES, 7, 64, it, 7) == entry(b, VALUES, 7, 64, it, 7) } &&
                commands.all { entry(a, COMMANDS, 9, 11, it, 8) == entry(b, COMMANDS, 9, 11, it, 8) })
        }
    }

    /** The numbers of the controllers for which the snapshots after the third of [p] have a value, those of ones that are gone too. */
    fun numbers(p: Preset): Set<Int> = listOfNotNull(p.secondBank, p.thirdBank).flatMap { d ->
        (0 until 3).flatMap { n -> (0 until 64).map { d[8 + n * RECORD + VALUES + it * 7].toInt() } } }.filter { it in 0 until 64 }.toSet()

    // a record's places
    const val VALUES = 0x28
    const val COMMANDS = 0x1e8
    const val USED = 0x24b
    const val NAMED = 0x24c
    const val COLOUR = 0x254
    const val NAME = 0x255
}

/** The second bank this document carries (see [SecondBank]), or null. */
val Preset.secondBank: ByteArray? get() = bank(SecondBank.KEY)?.takeIf(SecondBank::reads)
/** The third one, snapshots 7 to 9, or null. */
val Preset.thirdBank: ByteArray? get() = bank(SecondBank.THIRD)?.takeIf(SecondBank::readsThird)
private fun Preset.bank(key: Long) = (sections[key] as? Mp.Bin)?.bytes

/** Whether this document carries snapshots after the third, in either bank. */
val Preset.hasMoreSnapshots: Boolean get() = secondBank != null || thirdBank != null

/** Whether a whole write of this document says also what its snapshots after the third are to be, none included. */
val Preset.saysSecondBank: Boolean get() = SecondBank.own(this).isNotEmpty()

/** This document saying that its snapshots 4 to 6 are these or, with null, that it has none of them. */
fun Preset.withSecondBank(bank: ByteArray?): Preset = withMoreBanks(bank, thirdBank)

/**
 * This document saying which its snapshots 4 to 6 and 7 to 9 are. A bank left out is one it does not have, for a key of either
 * says the whole preset; with neither, the key of the first is there with nothing in it. They go where the firmware puts
 * them, before its other keys.
 */
fun Preset.withMoreBanks(second: ByteArray?, third: ByteArray?): Preset {
    val rest = withoutMoreBanks(); val own = SecondBank.own(rest)
    val banks = listOfNotNull((Mp.Int(SecondBank.KEY) to Mp.Bin(second ?: ByteArray(0), if (second == null) 0xc4 else 0xc5)).takeIf { second != null || third == null },
        third?.let { Mp.Int(SecondBank.THIRD) to Mp.Bin(it, 0xc5) })
    return Preset(magic, sections.copy(entries = rest.sections.entries.filterNot { it in own } + banks + own))
}

/** This document with no word on its snapshots after the third. */
fun Preset.withoutMoreBanks(): Preset = if (sections[SecondBank.KEY] == null && sections[SecondBank.THIRD] == null) this
    else Preset(magic, sections.copy(entries = sections.entries.filterNot { (k, _) -> (k as? Mp.Int)?.value.let { it == SecondBank.KEY || it == SecondBank.THIRD } }))

/** This document opening in the first bank, whichever played as it was saved. */
fun Preset.openingFirst(): Preset {
    fun first(b: ByteArray?) = b?.copyOf()?.also { it[5] = 0 }
    return if (listOfNotNull(secondBank, thirdBank).all { it[5].toInt() == 0 }) this else withMoreBanks(first(secondBank), first(thirdBank))
}

/** This document without the firmware's own keys, as the unit gives the edit buffer. */
fun Preset.withoutOwnKeys(): Preset = SecondBank.own(this).let { own -> if (own.isEmpty()) this else Preset(magic, sections.copy(entries = sections.entries - own.toSet())) }
