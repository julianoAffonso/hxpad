package br.app.hxpad.core

import java.io.File
import java.io.IOException
import java.nio.file.AccessDeniedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReplaceTest {
    @get:Rule val folder = TemporaryFolder()
    private val new get() = File(folder.root, "a.part"); private val old get() = File(folder.root, "a")

    @Test fun `a new file takes the place of the one there`() {
        old.writeText("old"); new.writeText("new")
        new.takePlaceOf(old)
        assertEquals("new", old.readText()); assertFalse(new.exists())
    }

    @Test fun `a file in use for a moment is waited for, and one that stays in use is said`() {
        var asked = 0
        new.takePlaceOf(old, move = { _, to -> if (++asked < 3) throw AccessDeniedException(to.path) })
        assertEquals(3, asked)
        old.writeText("old")
        assertTrue(runCatching { new.takePlaceOf(old, tries = 2, move = { _, to -> throw AccessDeniedException(to.path) }) }.exceptionOrNull() is IOException)
        assertEquals("old", old.readText())
    }
}
