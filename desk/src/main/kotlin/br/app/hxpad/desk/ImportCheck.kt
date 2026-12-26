package br.app.hxpad.desk

import br.app.hxpad.core.Preset
import br.app.hxpad.core.SecondBank
import br.app.hxpad.core.Session
import br.app.hxpad.core.secondBank

/**
 * `importcheck`: what becomes of HXtra's snapshots 4 to 6 as a preset is put in the place of another, on a real unit: opened
 * from a file, saved and restored. It works in slot 125, the test slot, and in no other, and puts back there what it held.
 */
object ImportCheck {
    private const val SLOT = 125

    /** How many steps were not as they should be. */
    fun run(s: Session): Int {
        val at = s.current()
        if (at.preset != SLOT) { println("only on preset $SLOT: the unit is on ${at.preset}"); return 1 }
        if (s.snapBanks() == null) { println("this firmware has no snapshots 4 to 6"); return 1 }
        val was = s.stored(SLOT) ?: run { println("slot $SLOT could not be read"); return 1 }
        if (Preset.decode(was).blocks.isNotEmpty()) { println("slot $SLOT is not empty: nothing done"); return 1 }
        var bad = 0
        fun ok(what: String, good: Boolean, more: String = "") { if (!good) bad++; println("  ${if (good) "ok   " else "WRONG"} $what${if (more.isEmpty()) "" else "  ($more)"}") }
        fun six() = s.snapBanks()!!.second
        fun step(what: String, work: () -> Unit) = try { work() } catch (e: Exception) { ok(what, false, "${e.javaClass.simpleName}: ${e.message}") }
        fun same(a: Preset, b: Preset) = a.blocks == b.blocks
        try {
            s.setModel(1, 553)       // Alpaca Rouge, mono
            s.setOn(1, true)
            val plain = s.preset()
            ok("a preset with one block and three snapshots", plain.blocks.size == 1 && !six(), "${plain.blocks.size} block, 4 to 6: ${six()}")

            fun makeSix() { s.selectSnapshot(4); s.setOn(1, false) }
            step("opened while snapshot 5 plays") {
                makeSix()
                ok("snapshots 4 to 6 are there", six())
                s.write(plain, whole = true)
                val b = s.snapBanks()!!
                ok("a preset without them opened while snapshot 5 plays: they are gone", !b.second && b.current < 3, "4 to 6: ${b.second}, snapshot ${b.current + 1}")
                ok("its block is as in the file, and the unit still on $SLOT", same(s.preset(), plain) && s.current().preset == SLOT)
            }
            step("opened while snapshot 1 plays") {
                makeSix(); s.selectSnapshot(0)
                s.write(plain, whole = true)
                ok("the same while snapshot 1 plays", !six() && same(s.preset(), plain))
            }
            step("edited") {
                makeSix(); s.selectSnapshot(0)
                s.write(s.preset())
                ok("an edit of the loaded preset keeps them", six())
            }
            var full: ByteArray? = null
            step("saved") {
                s.save(SLOT, at.name)
                full = s.stored(SLOT)
                ok("a saved preset carries them", full?.let(Preset::decode)?.secondBank != null)
            }
            val doc = full
            if (doc != null) step("with six opened") {
                s.write(plain, whole = true)
                s.write(Preset.decode(doc), whole = true)
                ok("a preset with six opened: they came", six())
                s.selectSnapshot(4)
                ok("and snapshot 5 has the block off, as it was made", s.preset(asPlayed = true).blocks.single().on == false)
                s.write(plain, whole = true)
                s.save(SLOT, at.name)
                ok("opened without them and saved: the slot has none", s.stored(SLOT)!!.let(Preset::decode).secondBank == null)
                s.restore(SLOT, at.name, doc)
                val back = Preset.decode(s.stored(SLOT)!!)
                ok("restored with six: the slot has the same ones", SecondBank.same(back, back.secondBank, Preset.decode(doc).secondBank) && back.secondBank != null)
            }
        } catch (e: Exception) { ok("the check itself", false, "${e.javaClass.simpleName}: ${e.message}") } finally {
            step("put back") {
                s.restore(SLOT, at.name, was)
                s.select(SLOT)
                val now = Preset.decode(s.stored(SLOT)!!)
                ok("slot $SLOT is as it was: empty, with no snapshots 4 to 6", now.blocks.isEmpty() && now.secondBank == null && !six())
            }
        }
        println(if (bad == 0) "all as it should be" else "$bad not as it should be")
        return bad
    }
}
