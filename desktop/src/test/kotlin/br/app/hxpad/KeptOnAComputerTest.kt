package br.app.hxpad

import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** On a computer the copies are files the person can open: the folder is told, and they outlive the program. */
@RunWith(br.app.hxpad.platform.SystemRunner::class)
class KeptOnAComputerTest {
    private val app = testApp()
    private val vm = HxViewModel(app).quick()

    @Test fun `the folder is told, and removing the program leaves them`() {
        lateinit var assistant: Assistant
        assistant = Assistant(app.kept("assistant"), { by, id -> AssistantTools(vm, { assistant }, by, who = id) }, listOf(0))
        try {
            val o = AssistantTools(vm, { assistant }, "Claude").through("list_kept_copies", JSONObject())
            assertTrue("$o", o.getString("folder").endsWith("replaced"))
            assertTrue("$o", "leaves them" in o.getString("how_long"))
        } finally { assistant.close() }
    }
}
