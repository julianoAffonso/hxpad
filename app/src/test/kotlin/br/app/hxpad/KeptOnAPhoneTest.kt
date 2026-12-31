package br.app.hxpad

import br.app.hxpad.platform.kept
import br.app.hxpad.platform.testApp
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** On a phone or tablet nobody can open where the copies are: none is named, and what erases them is said. */
@RunWith(br.app.hxpad.platform.SystemRunner::class)
class KeptOnAPhoneTest {
    private val app = testApp()
    private val vm = HxViewModel(app).quick()

    @Test fun `no folder is named, and uninstalling is said to erase them`() {
        lateinit var assistant: Assistant
        assistant = Assistant(app.kept("assistant"), { by, id -> AssistantTools(vm, { assistant }, by, who = id) }, listOf(0))
        try {
            val o = AssistantTools(vm, { assistant }, "Claude").through("list_kept_copies", JSONObject())
            assertFalse("$o", o.has("folder"))
            assertTrue("$o", "Uninstalling HXpad" in o.getString("how_long"))
        } finally { assistant.close() }
    }
}
