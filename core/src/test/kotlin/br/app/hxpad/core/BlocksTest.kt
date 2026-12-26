package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlocksTest {
    private fun block(model: Int, cab: Int = -1, on: Boolean = true, values: List<Mp> = emptyList(), second: List<Mp> = emptyList()) =
        Preset.Block(0, 2, model, cab, 0, on, values, values.size, second)

    @Test fun `a copied block is its model, its cab, on or off and every value of both, wherever it stood`() {
        val b = block(42, 300, on = false, values = listOf(Mp.F32(0.7f), Mp.Bool(true)), second = listOf(Mp.Int(3)))
        val clip = Blocks.Clip.of(b)
        assertEquals(Blocks.Clip(42, 300, false, listOf(Mp.F32(0.7f), Mp.Bool(true)), listOf(Mp.Int(3))), clip)
        assertEquals(clip, Blocks.Clip.of(b.copy(row = 1, column = 7)))
    }

    @Test fun `a cell that already holds the copied model and cab needs no model set`() {
        val clip = Blocks.Clip.of(block(42, 300))
        assertTrue(clip.sameModel(block(42, 300)))
        assertFalse(clip.sameModel(block(42)))
        assertFalse(clip.sameModel(block(43, 300)))
        assertFalse(clip.sameModel(null))
    }

    @Test fun `a paste sets only the values that differ from what the new block holds`() {
        val held = listOf(Mp.F32(0.5f), Mp.Bool(false), Mp.Int(2), Mp.F32(0.1f))
        val wanted = listOf(Mp.F32(0.5f), Mp.Bool(true), Mp.Int(5), Mp.F32(0.1f))
        assertEquals(listOf(1 to Mp.Bool(true), 2 to Mp.Int(5)), Blocks.changes(held, wanted))
        assertEquals(emptyList<Pair<Int, Mp>>(), Blocks.changes(held, held))
    }

    @Test fun `a whole number keeps the encoding the block has for it`() {
        val held = listOf<Mp>(Mp.Int(2, 0xd2))
        assertEquals(listOf(0 to Mp.Int(5, 0xd2)), Blocks.changes(held, listOf(Mp.Int(5, 0xcc))))
        // the same number in another encoding is no change
        assertEquals(emptyList<Pair<Int, Mp>>(), Blocks.changes(held, listOf(Mp.Int(2, 0xcc))))
    }

    @Test fun `a value of another kind, or one the block has no place for, is left out`() {
        val held = listOf(Mp.F32(0.5f), Mp.Bool(false))
        assertEquals(emptyList<Pair<Int, Mp>>(), Blocks.changes(held, listOf(Mp.Bool(true), Mp.F32(1f), Mp.Int(9))))
        assertEquals(listOf(0 to Mp.F32(0.9f)), Blocks.changes(held, listOf(Mp.F32(0.9f))))
        assertNull(Blocks.typed(Mp.Str("x"), "y"))
        assertNull(Blocks.typed(Mp.F32(0f), Double.NaN))
    }

    @Test fun `the DSP has room when the count, less the block replaced, takes the new one under the limit`() {
        assertTrue(Blocks.fits(counted = 5000, cost = 4000, limit = 9000))
        assertFalse(Blocks.fits(counted = 5000, cost = 4001, limit = 9000))
        assertTrue(Blocks.fits(counted = 9000, cost = 3000, limit = 9500, replaced = 2500))
        assertFalse(Blocks.fits(counted = 9000, cost = 3000, limit = 9000, replaced = 2500))
    }

    @Test fun `a knob name that comes again in a model gets its turn after it`() {
        assertEquals(listOf("Drive", "Level", "Level#2", "Mix", "Level#3"), Blocks.keys(listOf("Drive", "Level", "Level", "Mix", "Level")))
    }

    @Test fun `a default keeps the values with a named knob and survives its stored text`() {
        val keys = listOf("Drive", "Bright", "Mode", "")
        val values = listOf(Mp.F32(0.37f), Mp.Bool(true), Mp.Int(3), Mp.F32(9f), Mp.F32(1f))
        val saved = Blocks.capture(keys, values)
        assertEquals(setOf("Drive", "Bright", "Mode"), saved.keys)
        val back = Blocks.decode(Blocks.encode(saved))
        assertEquals(true, back["Bright"])
        assertEquals(3.0, back["Mode"])
        assertEquals(0.37f, (back["Drive"] as Double).toFloat())
        // applied to a block with other values, it gives exactly the ones saved
        val fresh = listOf(Mp.F32(0.5f), Mp.Bool(false), Mp.Int(0, 0xd2), Mp.F32(9f))
        assertEquals(listOf(0 to Mp.F32(0.37f), 1 to Mp.Bool(true), 2 to Mp.Int(3, 0xd2)), Blocks.apply(keys, back, fresh))
    }

    @Test fun `a default leaves out the knob that picks a slot of the unit, and one saved with it leaves the slot alone`() {
        // an IR block: which IR, then its own values
        val keys = Blocks.defaultKeys(listOf("IR Select", "Low Cut", "High Cut", "Mix"), listOf(true, false, false, false))
        assertEquals(listOf("", "Low Cut", "High Cut", "Mix"), keys)
        val saved = Blocks.capture(keys, listOf(Mp.Int(17), Mp.F32(80f), Mp.F32(8000f), Mp.F32(0.5f)))
        assertEquals(setOf("Low Cut", "High Cut", "Mix"), saved.keys)
        // a default saved before, with slot 17 in it: the new block keeps the slot the unit gave it
        val old = mapOf<String, Any>("IR Select" to 17.0, "Low Cut" to 80.0)
        assertEquals(listOf(1 to Mp.F32(80f)), Blocks.apply(keys, old, listOf(Mp.Int(1), Mp.F32(20f), Mp.F32(8000f), Mp.F32(0.5f))))
        // a name that comes again still gets its turn, slot or not
        assertEquals(listOf("", "Level", "", "Level#2"), Blocks.defaultKeys(listOf("IR Select", "Level", "IR Select", "Level"), listOf(true, false, true, false)))
    }

    private fun ltd12() = Preset.decode(javaClass.getResourceAsStream("/ltd12.hxp")!!.readBytes())
    private fun free(p: Preset) = (Preset.ROW_A + Preset.ROW_B).first { c -> p.blocks.none { it.cell == c } }
    /** A preset with nothing in it but a block of the same model and cab at the cell, with its own values, as the unit has just made it. */
    private fun target(like: Preset.Block, cell: Int, values: List<Mp> = like.values): Preset =
        HlxFixtures.withBlock(HlxFixtures.empty(), cell, like.model, like.secondModel, like.kind, values, like.shown, like.second, on = true)

    @Test fun `a block is copied with its footswitch, what moves its values and each snapshot's on or off and values`() {
        // the repository's preset: cell 7's on/off is FS2's ("Chorus"), cell 5's first value is stepped by FS3 ("Boost")
        var p = ltd12().withController(7, 1, 9, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.25f), "Depth").withController(7, 2, 2, Mp.F32(0.1f), Mp.F32(0.9f), Mp.F32(0.5f), "Mix")
        val depth = p.controllers.single { it.cell == 7 && it.param == 1 }.index
        p = p.withSnapshotValue(1, depth, Mp.F32(0.75f)).withSnapshotState(1, 7, false).withSnapshotState(2, 7, true)
        val on = p.blocks.single { it.cell == 7 }.on
        val clip = Blocks.copy(p, 7, current = 0)!!
        assertEquals(Blocks.Bypass(1, false, "Chorus", clip.bypass!!.colour), clip.bypass)
        assertEquals(0, clip.bypassCc)
        assertEquals(setOf(1 to 9, 2 to 2), clip.moved.map { it.param to it.source }.toSet())
        val moved = clip.moved.single { it.param == 1 }
        assertEquals(listOf<Any>(Mp.F32(0f), Mp.F32(1f)), listOf(moved.min, moved.max))
        assertEquals(listOf(Mp.F32(0.25f) to false, Mp.F32(0.75f) to false), moved.snapshots.take(2))
        // the snapshot that is loaded has the block as it is now; the others, as their records say; one never visited says nothing
        assertEquals(listOf(on, false) + listOf(if (p.snapshots[2].valid) true else null), clip.states.take(3))
        // a value stepped by a footswitch comes with the footswitch's look
        val boost = Blocks.copy(p, 5)!!.moved.single()
        assertEquals(listOf<Any>(5, 0, "Boost"), listOf(boost.source, boost.param, boost.custom))
        // and a block with nothing assigned is the block alone
        assertFalse(Blocks.copy(p, 6)!!.assigned)
        assertNull(Blocks.copy(p, free(p)))
    }

    @Test fun `a paste gives the new block what was assigned to the copy`() {
        var p = ltd12().withController(7, 1, 9, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.25f), "Depth")
        p = p.withSnapshotValue(1, p.controllers.single { it.cell == 7 && it.param == 1 }.index, Mp.F32(0.75f)).withSnapshotState(1, 7, false)
        val b = p.blocks.single { it.cell == 7 }
        val clip = Blocks.copy(p, 7, current = 0)!!
        // into another preset, at another cell, whose second snapshot was visited too
        val to = target(b, 3)
        val a = Blocks.assign(to, 3, clip, "Analog Chorus", 0x0032ff to 0x00040d, current = 0) { _, i -> "knob $i" }
        assertEquals(emptyList<Blocks.NotCarried>(), a.notCarried)
        assertEquals(emptyList<Blocks.Moved>(), a.midi)
        val q = Preset.decode(a.preset.encode())
        val fs = q.switches.single()
        assertEquals(listOf<Any>(1, 1, 3, "Analog Chorus", "Chorus", false), listOf(fs.switch, fs.kind, fs.cell, fs.label, fs.custom, fs.momentary))
        val c = q.controllers.single()
        assertEquals(listOf<Any>(9, 3, 1, Mp.F32(0f), Mp.F32(1f)), listOf(c.source, c.cell, c.param, c.min, c.max))
        assertEquals(Mp.F32(0.75f) to false, q.snapshotValue(1, c.index))
        // each visited snapshot but the loaded one takes the copy's on or off
        assertEquals(listOf(true, true), listOf(to.snapshots[1].valid, to.snapshotStates(1)[3]))
        assertEquals(false, q.snapshotStates(1)[3])
        for (i in 2 until to.snapshots.size) if (to.snapshots[i].valid && clip.states[i] != null) assertEquals(clip.states[i], q.snapshotStates(i)[3])
        assertEquals(to.snapshotStates(0), q.snapshotStates(0))
        // a snapshot the preset never visited is left as it is
        val unvisited = to.snapshots.indexOfFirst { !it.valid }
        if (unvisited > 0) assertEquals(to.snapshotStates(unvisited), Blocks.assign(to, 3, clip.copy(states = List(to.snapshots.size) { false }), "x", 0 to 0, current = 0) { _, _ -> "" }.preset.snapshotStates(unvisited))
        assertEquals(b.on, Blocks.onNow(clip, 0))
        assertEquals(false, Blocks.onNow(clip, 1))
        assertEquals(b.on, Blocks.onNow(clip.copy(states = emptyList()), 1))
        // a copy with nothing assigned changes nothing
        assertTrue(Blocks.assign(to, 3, Blocks.Clip.of(b), "x", 0 to 0) { _, _ -> "" }.preset === to)
    }

    @Test fun `a footswitch that already does something else in the preset is not taken, and that is said`() {
        val p = ltd12()
        val chorus = p.blocks.single { it.cell == 7 }
        val clip = Blocks.copy(p.withController(7, 1, 9, Mp.F32(0f), Mp.F32(1f), Mp.F32(0.25f), "Depth"), 7)!!
        // pasted into the same preset at a free cell: FS2 still turns the first chorus on and off
        val at = free(p)
        val here = HlxFixtures.withBlock(p, at, chorus.model, chorus.secondModel, chorus.kind, chorus.values, chorus.shown, chorus.second)
        val a = Blocks.assign(here, at, clip, "Analog Chorus", 0 to 0) { _, _ -> "Depth" }
        assertEquals(listOf(Blocks.NotCarried(Blocks.What.BYPASS, Blocks.Why.SWITCH_IN_USE, 4)), a.notCarried)
        assertEquals(p.switches, a.preset.switches)
        // what was not on a footswitch came all the same
        assertEquals(9, a.preset.controllers.single { it.cell == at }.source)
        // a value's footswitch is as much in use: cell 5's Boost on FS3, pasted beside itself
        val drive = p.blocks.single { it.cell == 5 }
        val beside = Blocks.assign(HlxFixtures.withBlock(p, at, drive.model, drive.secondModel, drive.kind, drive.values, drive.shown, drive.second), at, Blocks.copy(p, 5)!!, "x", 0 to 0) { _, _ -> "Gain" }
        assertEquals(listOf(Blocks.NotCarried(Blocks.What.VALUE, Blocks.Why.SWITCH_IN_USE, 5, 0, 0, 0)), beside.notCarried)
        assertEquals(p.controllers, beside.preset.controllers)
        // and a footswitch that sends a command is in use too
        val commanded = target(chorus, 3).withCommand(7, 1, listOf(1, 20, 127))
        assertEquals(Blocks.Why.SWITCH_IN_USE, Blocks.assign(commanded, 3, clip, "x", 0 to 0) { _, _ -> "" }.notCarried.single().why)
        // over the block it was copied from, once that block's own assignments are cleared, nothing is in the way
        val over = Blocks.assign(p.withoutAssignments(7), 7, clip, "Analog Chorus", Preset.switchColour("modulation")) { _, _ -> "Depth" }
        assertEquals(emptyList<Blocks.NotCarried>(), over.notCarried)
        assertEquals(1, over.preset.bypassSwitch(7))
    }

    @Test fun `a MIDI CC is left for the unit to make, then given its ends, and one already in use is not taken`() {
        val p = ltd12()
        val chorus = p.blocks.single { it.cell == 7 }
        val copied = HlxFixtures.withMidiCc(p, 7, 1, 11, Mp.F32(0.2f), Mp.F32(0.8f), chorus.values[1])
        val index = copied.controllers.single { it.source == 8 }.index
        val clip = Blocks.copy(copied.withSnapshotValue(1, index, Mp.F32(0.6f)), 7)!!.copy(bypass = null, bypassCc = 21)
        val midi = clip.moved.single()
        assertEquals(listOf<Any>(8, 11, 1, Mp.F32(0.2f), Mp.F32(0.8f)), listOf(midi.source, midi.number, midi.param, midi.min, midi.max))
        val to = target(chorus, 3)
        val a = Blocks.assign(to, 3, clip, "x", 0 to 0) { _, _ -> "" }
        assertEquals(listOf(midi), a.midi)
        assertEquals(21, a.bypassCc)
        assertTrue(a.preset.controllers.isEmpty())
        // the unit makes it over the knob's whole range; the copy's ends and each snapshot's value follow
        val made = HlxFixtures.withMidiCc(a.preset, 3, 1, 11, Mp.F32(0f), Mp.F32(1f), chorus.values[1])
        val (q, not) = Blocks.ranged(made, 3, a.midi)
        assertEquals(emptyList<Blocks.NotCarried>(), not)
        val c = Preset.decode(q.encode()).controllers.single()
        assertEquals(listOf<Any>(8, 11, Mp.F32(0.2f), Mp.F32(0.8f)), listOf(c.source, c.number, c.min, c.max))
        assertEquals(Mp.F32(0.6f) to false, q.snapshotValue(1, c.index))
        // already as the copy had it: nothing to write
        assertTrue(Blocks.ranged(q, 3, a.midi).first === q)
        // the unit did not make it
        assertEquals(listOf(Blocks.NotCarried(Blocks.What.VALUE, Blocks.Why.REFUSED, 8, 11, 0, 1)), Blocks.ranged(a.preset, 3, a.midi).second)
        // a CC the preset already uses, for a value or for an on/off, is not taken
        val busy = Blocks.assign(HlxFixtures.withMidiCc(HlxFixtures.withMidiCc(to, 3, 2, 11, Mp.F32(0f), Mp.F32(1f), chorus.values[2]), 3, 3, 21, Mp.F32(0f), Mp.F32(1f), chorus.values[3]), 3, clip, "x", 0 to 0) { _, _ -> "" }
        assertEquals(listOf(Blocks.Why.CC_IN_USE to Blocks.What.VALUE, Blocks.Why.CC_IN_USE to Blocks.What.BYPASS_CC), busy.notCarried.map { it.why to it.what })
        assertEquals(0, busy.bypassCc)
        // a cab's value cannot be asked for by the unit's command
        val cab = Blocks.assign(to, 3, clip.copy(moved = listOf(midi.copy(part = 1)), second = chorus.values), "x", 0 to 0) { _, _ -> "" }
        assertTrue(cab.midi.isEmpty())
    }

    @Test fun `the copied block survives its stored text, by its model's symbol and its knobs' names`() {
        val symbols = mapOf(42 to "HD2_Drive", 300 to "HD2_Cab")
        val knobs = mapOf(42 to listOf("Drive", "Tone", "Level", "Level#2"), 300 to listOf("Mic", "Distance"))
        val clip = Blocks.Clip(42, 300, false, listOf(Mp.F32(0.37f), Mp.Bool(true), Mp.Int(3, 0xd2), Mp.F32(-12f), Mp.Bool(true)), listOf(Mp.Int(2), Mp.F32(1.5f)),
            Blocks.Bypass(2, true, "Solo \"1\"", 6), 21,
            listOf(Blocks.Moved(0, 0, 5, Mp.F32(0.2f), Mp.F32(0.9f), 0, true, true, "Boost", 3, listOf(Mp.F32(0.3f) to true, null, Mp.F32(0.9f) to false)),
                Blocks.Moved(1, 1, 8, Mp.F32(1f), Mp.F32(6f), 11), Blocks.Moved(0, 4, 9, Mp.Bool(false), Mp.Bool(true))),
            listOf(true, false, null))
        val text = Blocks.encodeClip(clip, symbols::get, knobs::getValue)!!
        assertTrue(text, "HD2_Drive" in text && "\"Level#2\":-12" in text && "\"@4\":true" in text)
        val back = Blocks.decodeClip(text, { s -> symbols.entries.firstOrNull { it.value == s }?.key }, knobs::getValue)!!
        assertEquals(listOf<Any?>(42, 300, false, clip.bypass, 21, clip.states), listOf(back.model, back.cab, back.on, back.bypass, back.bypassCc, back.states))
        // the values are plain now, and go into a block as the same values of its types
        val held = listOf(Mp.F32(0f), Mp.Bool(false), Mp.Int(0, 0xd2), Mp.F32(0f), Mp.Bool(false))
        assertEquals(clip.values.indices.map { it to clip.values[it] }, Blocks.changes(held, back.values))
        assertEquals(listOf(0 to Mp.Int(2), 1 to Mp.F32(1.5f)), Blocks.changes(listOf(Mp.Int(0), Mp.F32(0f)), back.second))
        assertEquals(clip.moved.map { listOf(it.part, it.param, it.source, it.number, it.momentary, it.lit, it.custom, it.colour) },
            back.moved.map { listOf(it.part, it.param, it.source, it.number, it.momentary, it.lit, it.custom, it.colour) })
        assertEquals(Mp.F32(0.2f), Blocks.typed(Mp.F32(0f), back.moved[0].min))
        assertEquals(listOf(Mp.F32(0.3f) to true, null, Mp.F32(0.9f) to false), back.moved[0].snapshots.map { s -> s?.let { Blocks.typed(Mp.F32(0f), it.first)!! to it.second } })
        assertEquals(Mp.Bool(true), Blocks.typed(Mp.Bool(false), back.moved[2].max))
        // a catalog made again, the knobs in another order and one gone: each value still finds its knob, by name
        val again = mapOf(42 to listOf("Bright", "Level", "Drive", "Level#2"), 300 to listOf("Mic", "Distance"))
        val moved = Blocks.decodeClip(text, { s -> symbols.entries.firstOrNull { it.value == s }?.key }, again::getValue)!!
        assertEquals(listOf(null, 3.0, 0.37f.toDouble(), -12.0, true), moved.values)
        assertEquals(listOf(2, 4), moved.moved.filter { it.part == 0 }.map { it.param })
        // a model the catalog no longer has, a text that is no copied block, a model without a symbol: no copied block
        assertNull(Blocks.decodeClip(text, { null }, knobs::getValue))
        assertNull(Blocks.decodeClip(text, { s -> if (s == "HD2_Drive") 42 else null }, knobs::getValue))
        for (bad in listOf("", "[]", "{\"model\": 3}", "{\"model\": \"HD2_Drive\"")) assertNull(bad, Blocks.decodeClip(bad, { 42 }, knobs::getValue))
        assertNull(Blocks.encodeClip(clip, { null }, knobs::getValue))
        // a copy with nothing assigned is stored as the block alone
        val bare = Blocks.decodeClip(Blocks.encodeClip(Blocks.Clip(42, -1, true, listOf(Mp.F32(1f)), emptyList()), symbols::get, knobs::getValue)!!, { 42 }, knobs::getValue)!!
        assertEquals(Blocks.Clip(42, -1, true, listOf(1.0), emptyList()), bare)
    }

    @Test fun `floats of every size read back as the same float`() {
        for (f in listOf(0f, 1f, -12f, 0.1f, 1e-4f, 19.9f, 20100f, 1.17549435e-38f, 3.4028235e38f, -0.33333334f)) {
            val back = Blocks.decode(Blocks.encode(Blocks.capture(listOf("k"), listOf(Mp.F32(f)))))
            assertEquals(f, (back["k"] as Double).toFloat())
        }
    }

    @Test fun `a default follows its knobs by name when the catalog is made again`() {
        val saved = Blocks.capture(listOf("Drive", "Tone", "Level"), listOf(Mp.F32(0.9f), Mp.F32(0.2f), Mp.F32(0.6f)))
        // the new catalog has a knob more, in front, and one gone
        val fresh = listOf(Mp.Bool(false), Mp.F32(0.5f), Mp.F32(0.5f))
        assertEquals(listOf(1 to Mp.F32(0.6f), 2 to Mp.F32(0.9f)), Blocks.apply(listOf("Bright", "Level", "Drive"), saved, fresh))
    }

    @Test fun `a default whose knob changed kind leaves that knob as the unit gave it`() {
        assertEquals(emptyList<Pair<Int, Mp>>(), Blocks.apply(listOf("Mode"), mapOf("Mode" to 2.0), listOf(Mp.Bool(false))))
        assertEquals(emptyList<Pair<Int, Mp>>(), Blocks.apply(listOf("Mode"), mapOf("Mode" to true), listOf(Mp.Int(1))))
    }

    @Test fun `knob names with quotes and odd characters survive the stored text`() {
        val saved = mapOf<String, Any>("1/4\" Out" to true, "A\\B" to 2.0, "Tab\there" to 0.5, "Ganho é" to -3.0)
        val back = Blocks.decode(Blocks.encode(saved))
        assertEquals(saved.keys, back.keys)
        assertEquals(-3.0, back["Ganho é"])
    }

    @Test fun `a stored text that is not a default is no default`() {
        assertEquals(emptyMap<String, Any>(), Blocks.decode(""))
        assertEquals(emptyMap<String, Any>(), Blocks.decode("[1, 2]"))
        assertEquals(emptyMap<String, Any>(), Blocks.decode("{\"Drive\": 0.5"))
        assertEquals(mapOf<String, Any>("Drive" to 0.5), Blocks.decode("{\"Drive\": 0.5, \"Name\": \"x\", \"Bad\": NaN, \"None\": null}"))
    }

    @Test fun `the favourites' shelf keeps the shelves' order and leaves out what the catalog no longer has`() {
        val shelves = listOf("distortion" to listOf("Kinky", "Minotaur", ""), "delay" to listOf("Simple", "Adriatic"))
        assertEquals(listOf("Minotaur", "Adriatic"), Blocks.favourites(shelves, setOf("Adriatic", "Minotaur", "Gone", "")) { it })
        assertEquals(emptyList<String>(), Blocks.favourites(shelves, emptySet()) { it })
        // only the shelves offered (a cab for an amp): a favourite of another shelf is not among them
        assertEquals(listOf("Adriatic"), Blocks.favourites(shelves.drop(1), setOf("Adriatic", "Minotaur")) { it })
    }
}
