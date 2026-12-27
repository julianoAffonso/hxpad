package br.app.hxpad.desktop

import br.app.hxpad.HxViewModel
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.testApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a page or another program hands this one as a link. */
class LinksTest {
    private val model = HxViewModel(testApp())

    @Test fun `a bridge's link is asked about, and connects to nothing by itself`() {
        taken(Uri.parse("hxpad://bridge?a=192.168.1.77:4299&c=" + br.app.hxpad.core.PairingCode.random().text), model)
        assertEquals("192.168.1.77:4299", model.bridgeOffer.value?.address); assertNull(model.bridge)
    }

    @Test fun `links nobody waits for change nothing`() {
        val before = model.state.value.let { it.importing to it.message }
        for (l in listOf("hxpad://tone3000?code=x&tone_id=1&state=made-up", "hxpad://bridge?a=x", "https://hxpad.app.br", "hxpad:", "")) taken(Uri.parse(l), model)
        assertNull(model.bridgeOffer.value); assertEquals(before, model.state.value.let { it.importing to it.message })
    }
}
