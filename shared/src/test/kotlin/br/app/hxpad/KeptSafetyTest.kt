package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.Session
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.SystemRunner
import br.app.hxpad.platform.testApp
import java.io.File
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** The copy kept before a write is there whenever the write takes something away, and stays there. */
@RunWith(SystemRunner::class)
class KeptSafetyTest {
    private val app: Application = testApp()
    private val unit = FakeUnit()
    private var asked = 0
    private val kept = Kept(app, { false }) { asked++ }
    private val session by lazy { Session(unit, 3000, 1, endMs = 500, pendingMs = 100, hushMs = 60_000).also { it.keeper = kept } }
    private val sample = FakeUnit.snapshotSample().withSnapshotVisited(1)
    private val day = 86_400_000L

    init { folder().deleteRecursively() }
    @After fun end() { session.close(); folder().deleteRecursively(); assertEquals("what a unit must never be sent", emptyList<String>(), unit.violations.toList()) }
    private fun folder() = File(app.filesDir, "replaced")
    private fun on(p: Preset): Session { unit.store(3, "Three", p); unit.foot(3); return session }

    // --- what is written over is kept whenever anything of it goes

    private fun keeps(what: String, on: Preset = sample, change: (Session) -> Unit) {
        kept.delete(kept.list()); val s = on(on); val was = unit.stored[3]!!.copyOf()
        change(s); s.save(3, "Three", stay = what)
        assertEquals(what, 1, kept.list().size); assertArrayEquals(what, was, kept.list().single().file.readBytes())
    }

    @Test fun `a save after a change in another snapshot alone keeps what was there`() {
        val cell = sample.blocks.first().cell; val number = sample.controllers.first { it.source == 9 }.index
        keeps("on or off") { s -> s.preset().let { s.write(it.withSnapshotState(1, cell, !it.snapshotStates(1)[cell])) } }
        keeps("a value") { s -> s.write(s.preset().withSnapshotValue(1, number, Mp.F32(0.0625f))) }
        val command = sample.withCommand(0, 2, listOf(10, 20, 0)).withSnapshotCommand(1, 0, listOf(10, 20, 0))
        keeps("a command", command) { s -> s.write(s.preset().withSnapshotCommand(1, 0, listOf(10, 99, 0))) }
        // one never visited before, and made its own
        val new = sample.withSnapshotValid(2, false)
        keeps("a new one", new) { s -> s.write(s.preset().withSnapshotVisited(2).let { it.withSnapshotState(2, cell, !it.snapshotStates(2)[cell]) }) }
    }

    @Test fun `and after a change of the tempo, the impedance or the pad`() {
        keeps("the tempo") { it.setGlobal(FakeUnit.TEMPO, Mp.F32(87.5f)) }
        keeps("the impedance") { s -> s.write(s.preset().withInput(3, false)) }
        keeps("the pad") { s -> s.write(s.preset().let { it.withInput(it.inputImpedance, !it.inputPad) }) }
    }

    @Test fun `snapshots 4 to 9, which no edit buffer shows, are kept unless the unit says that nothing was edited`() {
        unit.hxtra(); unit.moreSnapshots = true
        val six = unit.six(sample, emptyMap(), mapOf(Triple(1, sample.controllers.first { it.source == 9 }.cell, 0) to Mp.F32(0.25f)))
        val s = on(six); s.running()
        s.save(3, "Three", stay = 1); assertEquals("nothing edited", 0, kept.list().size)
        val cell = sample.blocks.first().cell
        keeps("a block in the fifth", six) { it.selectSnapshot(4); it.setOn(cell, !sample.blocks.first().on); it.selectSnapshot(0) }
    }

    @Test fun `a save that takes nothing away keeps nothing`() {
        val s = on(sample)
        s.save(3, "Three", stay = 1); assertEquals("as it was", 0, kept.list().size)
        s.recallSnapshot(1); s.recallSnapshot(0); s.save(3, "Three", stay = 2); assertEquals("snapshots recalled", 0, kept.list().size)
        // one never visited plays on as the one before it, and nothing of it is lost by its mark
        val t = on(sample.withSnapshotValid(2, false)); t.recallSnapshot(2); t.recallSnapshot(0); t.save(3, "Three", stay = 3)
        assertEquals("one visited", 0, kept.list().size)
    }

    @Test fun `a document that did not come is asked about, not taken for an empty position`() {
        val s = on(sample); unit.unended[FakeUnit.LIBRARIAN to 0x04] = 1
        try { s.save(3, "Three", stay = 1); fail("it was saved with no copy") } catch (e: ProtocolException) { assertEquals(ProtocolException.Limit.NO_COPY, e.limit) }
        assertEquals(1, asked); assertTrue(unit.saves.isEmpty())
    }

    // --- little room left

    /** one "now" for the whole test: copies made on a slow disk keep the order of their dates */
    private val today = System.currentTimeMillis()
    private fun old(k: Kept, n: Int, days: Int, bytes: Int = 4) = k.write(Kept.PRESET, n, "P$n", "hxp", ByteArray(bytes) { n.toByte() }).also { it.setLastModified(today - days * day - n * 60_000L) }

    @Test fun `little room left takes no copy away, for that would not make it`() {
        val full = Kept(app, { false }, room = { 10_000_000 }) {}
        for (n in 1..3) old(full, n, 5); for (n in 4..6) old(full, n, 60)
        full.write(Kept.PRESET, 9, "Now", "hxp", byteArrayOf(9))
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 9), full.list().map { it.at }.sorted())
    }

    @Test fun `where the old ones make the room, no more of them go than it takes, and no young one`() {
        val near = Kept(app, { false }, room = { 50L * 1024 * 1024 - 1500 }) {}
        for (n in 1..3) old(kept, n, 5, 1000); for (n in 4..6) old(kept, n, 60, 1000)
        near.write(Kept.PRESET, 9, "Now", "hxp", byteArrayOf(9))
        assertEquals("the two oldest went", listOf(1, 2, 3, 4, 9), near.list().map { it.at }.sorted())
    }

    @Test fun `what a restore or this session just kept is not taken away, whatever its date`() {
        val k = Kept(app, { false }, room = { 50L * 1024 * 1024 - 100 }) {}
        old(k, 1, 60, 200)
        k.newSession(); k.beginGroup()
        old(k, 2, 60, 200)
        k.write(Kept.PRESET, 3, "Now", "hxp", ByteArray(200))
        assertEquals(listOf(2, 3), k.list().map { it.at }.sorted())
    }

    @Test fun `a disk that fills in the middle leaves no half copy, and the one there stays whole`() {
        val whole = ByteArray(300) { it.toByte() }
        kept.write(Kept.PRESET, 3, "Three", "hxp", whole)
        val full = Kept(app, { false }, put = { f, b -> f.writeBytes(b.copyOf(b.size / 2)); throw IOException("No space left on device") }) {}
        for (at in listOf(3, 4)) try { full.write(Kept.PRESET, at, "Three", "hxp", ByteArray(300) { 7 }); fail("the disk is full") } catch (e: IOException) { }
        assertArrayEquals(whole, full.list().single().file.readBytes())
        assertEquals("nothing is left behind", 1, folder().listFiles()!!.size)
        assertNull(full.since(0).firstOrNull())
    }
}
