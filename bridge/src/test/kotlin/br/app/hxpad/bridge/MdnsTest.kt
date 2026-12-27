package br.app.hxpad.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress

/** The announcer for a computer with no DNS-SD tool, as packets: nothing is sent. */
class MdnsTest {
    private val address = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 20)) as Inet4Address
    private val service = Mdns.Service("HXpad bridge (sala do João. 2)", "hxpad-abc", address, 4246, listOf("v=1", "id=ABC", "a=192.168.1.20"))
    private fun read(b: ByteArray) = Mdns.read(b)!!

    @Test fun whatIsAnnouncedIsWhatTheOtherSideSees() {
        val seen = Mdns.seen(read(Mdns.announcement(service))).single()
        assertEquals("HXpad bridge (sala do João. 2)", seen.instance)
        assertEquals(4246, seen.port)
        assertEquals(address, seen.address)
        assertEquals(mapOf("v" to "1", "id" to "ABC", "a" to "192.168.1.20"), seen.words)
        assertTrue("a goodbye is nobody there", Mdns.seen(read(Mdns.announcement(service, 0))).isEmpty())
    }

    @Test fun aQuestionForTheTypeIsAnsweredWithEverything() {
        val m = read(Mdns.answer(read(Mdns.query()), service, legacy = false)!!)
        assertEquals(0, m.id)
        assertTrue(m.questions.isEmpty())
        assertEquals(listOf(Mdns.PTR, Mdns.SRV, Mdns.TXT, Mdns.A), m.records.map { it.type })
        assertEquals(1, Mdns.seen(m).size)
    }

    @Test fun aPlainResolverGetsItsOwnIdAndQuestionBack() {
        val m = read(Mdns.answer(read(Mdns.query(id = 7)), service, legacy = true)!!)
        assertEquals(7, m.id)
        assertEquals(listOf(Mdns.Question(Mdns.TYPE, Mdns.PTR)), m.questions)
        assertTrue(m.records.all { it.ttl == 10 })
    }

    @Test fun itsNameAndItsHostAreAnsweredAndOthersAreNot() {
        fun ask(name: List<String>, type: Int): ByteArray? = Mdns.answer(Mdns.Message(0, false, listOf(Mdns.Question(name, type)), emptyList()), service, false)
        assertEquals(listOf(Mdns.SRV, Mdns.TXT, Mdns.A), read(ask(service.name, Mdns.SRV)!!).records.map { it.type })
        assertEquals(listOf(Mdns.A), read(ask(listOf("HXPAD-ABC", "LOCAL"), Mdns.A)!!).records.map { it.type })
        assertNotNull(ask(listOf("_services", "_dns-sd", "_udp", "local"), Mdns.PTR))
        assertNull(ask(listOf("_printer", "_tcp", "local"), Mdns.PTR))
        assertNull(ask(service.target, Mdns.PTR))
        assertNull("another's answer is not a question", Mdns.answer(read(Mdns.announcement(service)), service, false))
    }

    @Test fun aNameHoldsSixtyThreeBytesAndNoLetterIsCutInTwo() {
        val long = "ã".repeat(40)
        assertEquals("ã".repeat(31), Mdns.label(long))
        assertEquals(1, Mdns.seen(read(Mdns.announcement(service.copy(instance = long)))).size)
    }

    @Test fun aBrokenPacketIsNothingAndEnds() {
        val whole = Mdns.announcement(service)
        for (n in 0 until whole.size) Mdns.read(whole, n)
        assertNull(Mdns.read(whole, 20))
        // a name that points at itself
        assertNull(Mdns.read(byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0xC0.toByte(), 12, 0, 12, 0, 1)))
        // a pointer backwards, as answers write them, is read
        val q = byteArrayOf(0, 0, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0, 1, 'a'.code.toByte(), 0, 0, 12, 0, 1, 0xC0.toByte(), 12, 0, 1, 0, 1)
        assertEquals(listOf(listOf("a"), listOf("a")), Mdns.read(q)!!.questions.map { it.name })
    }
}
