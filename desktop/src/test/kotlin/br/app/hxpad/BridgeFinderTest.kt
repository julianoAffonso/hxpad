package br.app.hxpad

import br.app.hxpad.BridgeFinder.Found
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BridgeFinderTest {
    // as macOS 27's dns-sd printed it on 27/12/2026, a bridge announced for the test
    private val zone = """
        lb._dns-sd._udp                                 PTR     @

        ; In the list of services below, the SRV records will typically reference dot-local Multicast DNS names.
        _hxpad._tcp                                     PTR     HXpad\032teste\032(sala)._hxpad._tcp
        HXpad\032teste\032(sala)._hxpad._tcp            SRV     0 0 4299 Mac-mini.local. ; Replace with unicast FQDN of target host
        HXpad\032teste\032(sala)._hxpad._tcp            TXT     "v=1" "id=ABC123" "a=192.168.1.77"
    """.trimIndent()

    @Test fun `what macOS's tool prints is read`() {
        val z = BridgeFinder.Zone()
        assertEquals(listOf(Found("HXpad teste (sala)", "192.168.1.77", 4299, "ABC123")), zone.lines().mapNotNull(z::read))
    }

    @Test fun `words before their port, or with no address, are no bridge`() {
        val z = BridgeFinder.Zone()
        assertNull(z.read("""a._hxpad._tcp TXT "v=1" "a=10.0.0.2""""))
        z.read("a._hxpad._tcp SRV 0 0 4246 x.local.")
        assertNull(z.read("""a._hxpad._tcp TXT "v=1""""))
        assertNull(z.read("""a._hxpad._tcp TXT "a=no such place""""))
    }

    // the form avahi-browse(1) gives for --parsable; not yet seen from a Linux of ours
    @Test fun `what Linux's tool prints is read`() {
        assertEquals(Found("HXpad (est\u00FAdio; 2)", "192.168.1.9", 4246, "ab12"),
            BridgeFinder.avahi("""=;wlan0;IPv4;HXpad\032\040est\195\186dio\059\0322\041;_hxpad._tcp;local;mac.local;192.168.1.9;4246;"a=192.168.1.9" "id=ab12" "v=1""""))
        assertEquals("192.168.1.5", BridgeFinder.avahi("""=;eth0;IPv4;x;_hxpad._tcp;local;m.local;192.168.1.5;4246;"v=1"""")?.host)
        assertNull(BridgeFinder.avahi("+;wlan0;IPv4;HXpad;_hxpad._tcp;local"))
        assertNull(BridgeFinder.avahi("""=;eth0;IPv6;x;_hxpad._tcp;local;m.local;fe80::1;4246;"v=1""""))
    }

    @Test fun `a name's own bytes come back`() { assertEquals("a.b\\é 5", BridgeFinder.plain("""a\.b\\\195\169\0325""")) }
}
