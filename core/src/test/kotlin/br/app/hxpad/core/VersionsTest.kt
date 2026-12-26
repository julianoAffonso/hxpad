package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionsTest {
    private val file = """{"versionCode": 130, "versionName": "0.1.130 (abc1234)", "notes": [
        {"versionCode": 130, "versionName": "0.1.130", "en": ["A whole backup goes back into the unit."], "pt": ["Um backup inteiro volta para o aparelho."]},
        {"versionCode": 121, "versionName": "0.1.121", "en": ["Presets open from HX Edit files.", "IRs can be renamed."], "pt": ["Presets abrem de arquivos do HX Edit.", "IRs podem ser renomeados."]},
        {"versionCode": 110, "versionName": "0.1.110", "en": ["First version."], "pt": ["Primeira versão."]}]}"""

    @Test fun `the published file gives the version and each version's notes in both languages`() {
        val p = PublishedVersion.parse(file)
        assertEquals(130L to "0.1.130 (abc1234)", p.versionCode to p.versionName)
        assertEquals(listOf(130L, 121L, 110L), p.notes.map { it.versionCode })
        assertEquals(listOf("Presets open from HX Edit files.", "IRs can be renamed."), p.notes[1].en)
        assertEquals("Um backup inteiro volta para o aparelho.", p.notes[0].pt.single())
    }

    @Test fun `someone who skipped versions sees what each one brought, and nothing already seen`() {
        val p = PublishedVersion.parse(file)
        assertEquals(listOf(130L, 121L), p.notesSince(110).map { it.versionCode })
        assertEquals(listOf(130L), p.notesSince(121).map { it.versionCode })
        assertEquals(emptyList<Long>(), p.notesSince(130).map { it.versionCode })
    }

    @Test fun `a file without notes is still a version`() {
        val p = PublishedVersion.parse("""{"versionCode": 7, "versionName": "0.1.7"}""")
        assertEquals(7L, p.versionCode)
        assertTrue(p.notes.isEmpty())
    }

    @Test fun `what is not the published file is refused`() {
        for (bad in listOf("<html>Not Found</html>", "[]", """{"versionName": "x"}""", """{"versionCode": 3}""", """{"versionCode": 130, "versionName": "0.1."""))
            assertTrue(bad, runCatching { PublishedVersion.parse(bad) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun `the install goes by session only from Android 12, once the source is allowed, and not after a session failed`() {
        assertEquals(InstallPlan.NEEDS_SOURCE_PERMISSION, InstallPlan.choose(34, canInstall = false))
        assertEquals(InstallPlan.NEEDS_SOURCE_PERMISSION, InstallPlan.choose(28, canInstall = false, sessionFailed = true))
        assertEquals(InstallPlan.SESSION, InstallPlan.choose(31, canInstall = true))
        assertEquals(InstallPlan.SCREEN, InstallPlan.choose(30, canInstall = true))
        assertEquals(InstallPlan.SCREEN, InstallPlan.choose(34, canInstall = true, sessionFailed = true))
    }

    @Test fun `a bridge is older by its numbers, and one that never told its version is older than any`() {
        assertTrue(BridgeVersion.newer("0.1.350", "0.1.343"))
        assertTrue("as numbers, not as text", BridgeVersion.newer("0.1.1000", "0.1.999"))
        assertTrue(BridgeVersion.newer("0.2.1", "0.1.999"))
        assertTrue(BridgeVersion.newer("0.1.350", ""))
        for (same in listOf("0.1.350", "0.1.351", "1.0.0", "development")) assertFalse(same, BridgeVersion.newer("0.1.350", same))
        for (none in listOf("", "latest", "<html>", "0.1.x")) { assertFalse(none, BridgeVersion.newer(none, "0.1.1")); assertFalse(none, BridgeVersion.newer(none, "")) }
    }
}
