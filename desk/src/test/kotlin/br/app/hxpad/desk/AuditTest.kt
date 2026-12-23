package br.app.hxpad.desk

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream

/** The stored presets against a folder of backup files, on the fake unit: what is equal, what differs, what has no file. */
class AuditTest {
    @get:Rule val folder = TemporaryFolder()
    private val unit = FakeUnit(slots = 4).apply {
        store(0, "Same", FakeUnit.sample()); store(1, "Changed", FakeUnit.sample().withTempo(99f)); store(2, "No file", FakeUnit.sample())
    }

    private fun audit(): Pair<Int, String> {
        val out = ByteArrayOutputStream(); val was = System.out
        System.setOut(PrintStream(out, true))
        val s = Session(unit, settleMs = 0)
        val code = try { Audit.run(s, folder.root) } finally { s.close(); System.setOut(was) }
        return code to out.toString()
    }

    private fun file(name: String, p: Preset) = File(folder.root, name).writeBytes(p.encode())

    @Test fun `a slot without a file is counted apart from one that differs`() {
        file("000.hxp", FakeUnit.sample()); file("001.hxp", FakeUnit.sample().withTempo(100f))
        val (code, said) = audit()
        assertEquals(1, code)
        assertTrue(said, said.trim().endsWith("1 of 4 slots as their backup files in everything a player set (1 of them byte for byte); 1 differ; 2 without a backup file (1 of them empty on the unit)"))
    }

    @Test fun `files missing alone are no difference`() {
        file("000.hxp", FakeUnit.sample())
        assertEquals(0, audit().first)
    }

    @Test fun `a folder whose files are named another way is said so, and no slot is called different`() {
        file("000 Same.hxp", FakeUnit.sample())
        val (code, said) = audit()
        assertEquals(2, code)
        assertTrue(said, said.startsWith("no backup files in "))
        assertFalse(said, "of 4 slots" in said)
    }

    @Test fun `a preset gone from the unit is a difference`() {
        file("000.hxp", FakeUnit.sample()); file("003.hxp", FakeUnit.sample())
        val (code, said) = audit()
        assertEquals(1, code)
        assertTrue(said, "003 \"New Preset\": NO DOCUMENT on the unit" in said)
    }
}
