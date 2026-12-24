package br.app.hxpad.core

import br.app.hxpad.core.Installer.InstallException
import br.app.hxpad.core.Installer.Kind
import br.app.hxpad.core.Installer.Step
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream

/** The installer against a made-up updater app that behaves as Line 6's does (SimulatedUpdater), and made-up files. */
class InstallerTest {
    private val fx = InstallerFixtures
    private val file = fx.hxf()
    private fun plan(bytes: ByteArray = file, baseline: ByteArray? = null) =
        Installer.plan({ ByteArrayInputStream(bytes) }, "the test file", baseline?.let { b -> { ByteArrayInputStream(b) } })

    private fun refused(kind: Kind, step: Step = Step.FILE, block: () -> Any?): InstallException {
        try { block() } catch (e: InstallException) { assertEquals(e.message, kind, e.kind); assertEquals(e.message, step, e.step); return e }
        fail("not refused: $kind")
        throw AssertionError()
    }

    // ---- the file

    @Test fun `a file is read through and its fifteen images told apart, the bootloader from the fourteen that can be sent`() {
        val p = plan()
        assertEquals(RamImage.HX_STOMP, p.product)
        assertEquals(15, p.headers.size)
        assertEquals((0 until 15).toList(), p.headers.map { it.index })
        assertEquals(14, p.images.size)
        assertEquals(listOf(0) + (2 until 15), p.images.map { it.index })
        assertEquals(1, p.bootloader.index)
        assertEquals(Installer.BOOT_TYPE, p.bootloader.type)
        assertEquals(0x02990963L, p.bootloader.version)
        assertEquals(fx.updater().size, p.updater.size)
        assertTrue(p.describe().any { it.contains("NEVER SENT") && it.contains("image 1") })
        assertEquals(2, p.images.first { it.index == 9 }.header.chunks)
    }

    @Test fun `the chunks of an image are its words, little-endian, 4096 at most, each with its own checksum pair`() {
        val p = plan()
        val img = p.images.first { it.index == 9 }
        val all = java.io.ByteArrayOutputStream()
        var n = 0
        Installer.chunks(p, img) { c ->
            assertEquals(n++, c.index)
            assertTrue(c.words in 1..Installer.CHUNK_WORDS)
            assertEquals(c.words * 4, c.data.size)
            val f = Installer.Fletcher().also { it.addBe(Installer.swap(c.data)) }
            assertEquals(f.a to f.b, c.a to c.b)
            all.write(c.data)
        }
        assertEquals(2, n)
        assertArrayEquals(Installer.swap(fx.body(fx.images()[9])), all.toByteArray())
    }

    @Test fun `a file for another product is refused, the XL's too`() {
        refused(Kind.WRONG_PRODUCT) { plan(fx.hxf(product = RamImage.HX_STOMP_XL)) }
        refused(Kind.WRONG_PRODUCT) { plan(fx.hxf(product = 0x0007)) }
        refused(Kind.WRONG_PRODUCT) { plan(fx.hxf(updater = fx.updater("P36Updater"))) }
    }

    @Test fun `what is not an hxf, or is cut short, is refused`() {
        refused(Kind.BAD_FILE) { plan("not firmware at all, but long enough".toByteArray()) }
        refused(Kind.DAMAGED_FILE) { plan(ByteArray(0)) }
        refused(Kind.DAMAGED_FILE) { plan(file.copyOf(file.size / 2)) }
        refused(Kind.DAMAGED_FILE) { plan(file.copyOf(60)) }
    }

    @Test fun `an archive of another count of images is refused`() {
        refused(Kind.WRONG_IMAGE_COUNT) { plan(fx.hxf(fx.images().take(14))) }
        refused(Kind.WRONG_IMAGE_COUNT) { plan(fx.hxf(fx.images() + fx.images()[2])) }
    }

    @Test fun `every checksum is held against the file`() {
        // a bit of a payload changed after the entry's checksum pair was made
        refused(Kind.DAMAGED_FILE) { plan(fx.hxf(tamper = { a -> a.copyOf().also { it[a.size - 100] = (it[a.size - 100].toInt() xor 1).toByte() } })) }
        // an image's header CRC wrong, its checksum pair right
        val crc = refused(Kind.DAMAGED_FILE) { plan(fx.hxf(wrongCrc = 5)) }
        assertEquals(5, crc.image)
        // the container's MD5
        refused(Kind.DAMAGED_FILE) { plan(fx.hxf(badMd5 = true)) }
        // the zlib stream's own check
        val bad = file.copyOf().also { it[it.size - 2] = (it[it.size - 2].toInt() xor 0x55).toByte() }
        refused(Kind.DAMAGED_FILE) { plan(bad) }
    }

    @Test fun `a layout this does not know is refused`() {
        refused(Kind.DAMAGED_FILE) { plan(fx.hxf(fx.images().mapIndexed { i, im -> if (i == 1) InstallerFixtures.Image(6, im.payload) else im })) }
        refused(Kind.DAMAGED_FILE) { plan(fx.hxf(fx.images().mapIndexed { i, im -> if (i == 0) InstallerFixtures.Image(6, im.payload) else im })) }
        refused(Kind.DAMAGED_FILE) { plan(fx.hxf(fx.images().mapIndexed { i, im -> if (i == 10) InstallerFixtures.Image(6, ByteArray(100 * 1024)) else im })) }       // bigger than its place
        refused(Kind.BAD_FILE) { plan(fx.hxf(updater = ByteArray(2000))) }
    }

    // ---- the hard rule

    @Test fun `the bootloader cannot be made a sendable image, by index or by type`() {
        val p = plan()
        val boot = p.bootloader
        for (h in listOf(boot, boot.copy(index = 5), boot.copy(type = 6), p.headers[0].copy(index = 1))) {
            try { Installer.Sendable(h); fail("made: $h") } catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("bootloader")) }
        }
        assertTrue(p.images.none { it.header.type == Installer.BOOT_TYPE || it.index == Installer.BOOT_INDEX })
        assertTrue(p.images.all { it.header in p.headers })
    }

    @Test fun `the sender refuses the bootloader again, sends nothing, and is stopped for good`() {
        val sim = SimulatedUpdater()
        val u = Installer.Updater(sim)
        val boot = plan().bootloader
        for (h in listOf(boot, boot.copy(index = 7), boot.copy(type = 6))) {
            val e = refused(Kind.BOOTLOADER_REFUSED, Step.BEGIN) { Installer.Updater(sim).begin(h) }
            assertEquals(h.index, e.image)
        }
        assertEquals("nothing went out", emptyList<Int>(), sim.taken)
        refused(Kind.BOOTLOADER_REFUSED, Step.BEGIN) { u.begin(boot) }
        refused(Kind.STOPPED, Step.PROTOCOL) { u.protocolInfo() }
        assertEquals(emptyList<Int>(), sim.taken)
    }

    @Test fun `a whole install never begins, writes or copies the bootloader`() {
        val sim = SimulatedUpdater()
        val r = Installer.write(sim, plan())
        assertFalse(1 in sim.begun)
        assertFalse(sim.bootloaderCopied)
        assertEquals(emptyList<Int>(), sim.store[1].toList())
        assertEquals((listOf(0) + (2 until 15)).sorted(), sim.begun.sorted())
        assertEquals(r.sent, sim.begun)
        assertTrue(sim.restarted)
        assertFalse(sim.overran)
        assertFalse(sim.unmodelled)
    }

    @Test fun `even a file that differs only in its bootloader leaves it alone`() {
        val other = fx.images().mapIndexed { i, im -> if (i == 1) InstallerFixtures.Image(1, RamFixtures.pattern(2048, 200), 0x03000000) else im }
        val p = plan(fx.hxf(other), baseline = file)
        assertEquals((0 until 15).toSet() - 1, p.unchanged)
        val sim = SimulatedUpdater(installed = installedFrom(file, p))
        val r = Installer.write(sim, p)
        assertEquals("nothing differs but the bootloader: nothing is written", emptyList<Int>(), r.sent)
        assertFalse(sim.bootloaderCopied)
        assertFalse(1 in sim.begun)
        assertEquals(0, sim.writes)
    }

    // ---- the read-only modes

    @Test fun `a probe sends only the commands that read`() {
        val sim = SimulatedUpdater()
        val pr = Installer.probe(sim)
        assertEquals(listOf(1, 3) + List(15) { 4 }, sim.taken)
        assertEquals(0, sim.writes)
        assertFalse(sim.restarted)
        assertEquals(listOf(1, 4, 4, 4), pr.protocol)
        assertEquals(15, pr.imageCount)
        assertEquals(15, pr.images.size)
        assertEquals("the bootloader always answers the same", DeviceImageOf(1, 1, 0, 1), pr.images[1].let { DeviceImageOf(it.index, it.status, it.version, it.type) })
        assertTrue((listOf(0) + (2 until 15)).all { pr.images[it].status == 4 && pr.images[it].version == 0xFFFFFFFFL })
        assertTrue(pr.describe().isNotEmpty())
        for (c in Installer.Command.values()) assertEquals(c.name, c in setOf(Installer.Command.PROTOCOL, Installer.Command.DEVICE_INFO, Installer.Command.IMAGE_INFO), c.readOnly)
        assertTrue(sim.taken.all { it in setOf(1, 3, 4) })
    }

    private data class DeviceImageOf(val index: Int, val status: Int, val version: Long, val type: Int)

    @Test fun `a dry run asks what it needs and says what it would send, writing nothing`() {
        val sim = SimulatedUpdater()
        val r = Installer.write(sim, plan(), Installer.Options(dryRun = true))
        assertEquals(listOf(1, 3) + List(14) { 4 }, sim.taken)
        assertEquals(listOf(0) + (2 until 15), r.wouldSend)
        assertTrue(r.sent.isEmpty())
        assertFalse(r.restarted)
        assertEquals(0, sim.writes)
        assertTrue(r.decisions.all { it.why == Installer.Why.UNIT_NOT_OK })
    }

    // ---- the install

    private fun installedFrom(bytes: ByteArray, p: Installer.Plan): Map<Int, Pair<Long, ByteArray>> =
        p.headers.filter { it.index != 1 }.associate { it.index to (it.version to ByteArray(64)) }

    @Test fun `every image arrives as the file has it, in the file's order when the unit holds none fine`() {
        val sim = SimulatedUpdater()
        val p = plan()
        val progress = ArrayList<Installer.Progress>()
        val r = Installer.write(sim, p) { progress += it }
        assertEquals(listOf(1, 3, 2) + List(14) { 4 }, sim.taken.take(17))
        assertEquals(listOf(0) + (2 until 15), r.sent)
        for (img in p.images) {
            val expected = Installer.swap(fx.body(fx.images()[img.index]))
            assertArrayEquals("image ${img.index}", expected, sim.store[img.index])
        }
        assertEquals(0xA, sim.taken.last())
        assertTrue(r.restarted)
        assertTrue(progress.last().step == Step.EXIT)
        assertEquals(p.bytes, progress.last().bytesTotal)
        assertEquals(p.bytes, progress.last().bytesDone)
        assertTrue(progress.map { it.bytesDone }.zipWithNext().all { (a, b) -> a <= b })
    }

    @Test fun `images the unit reports damaged go first`() {
        val sim = SimulatedUpdater(installed = installedFrom(file, plan()), statusOf = mapOf(4 to 5, 11 to 4))
        val r = Installer.write(sim, plan())
        assertEquals("image 4 always reads as too long: it is not damaged", 11, r.sent.first())
        assertEquals(14, r.sent.size)
    }

    @Test fun `only what differs from the baseline, or what the unit does not hold fine, is sent`() {
        val changed = fx.images().mapIndexed { i, im -> if (i == 9) InstallerFixtures.Image(6, RamFixtures.pattern(5000, 77), 0x03800001) else im }
        val newer = fx.hxf(changed)
        val p = plan(newer, baseline = file)
        assertEquals((0 until 15).toSet() - 9 - 1, p.unchanged)
        val sim = SimulatedUpdater(installed = installedFrom(file, p), statusOf = mapOf(6 to 4))
        val r = Installer.write(sim, p)
        assertEquals("the damaged one first, then the one that differs", listOf(6, 9), r.sent)
        assertEquals(setOf(Installer.Why.UNIT_NOT_OK, Installer.Why.DIFFERS), r.decisions.mapNotNull { it.why }.toSet())
        // a unit that holds another version than the baseline says is written anyway
        val odd = SimulatedUpdater(installed = installedFrom(file, p).toMutableMap().also { it[3] = 0x03000000L to ByteArray(64) })
        assertEquals(listOf(3, 9), Installer.write(odd, p).sent)
        // image 4 told as too long, as every unit tells it, is not sent again when it is the baseline's
        val normal = SimulatedUpdater(installed = installedFrom(file, p), statusOf = mapOf(4 to 5))
        assertEquals(listOf(9), Installer.write(normal, p).sent)
        assertEquals("nor anything of the others touched", setOf(9), normal.begun.toSet())
        // force sends all
        val all = SimulatedUpdater(installed = installedFrom(file, p))
        assertEquals(14, Installer.write(all, p, Installer.Options(force = true)).sent.size)
    }

    // ---- failures: one answer, then nothing more

    private fun failing(sim: SimulatedUpdater, options: Installer.Options = Installer.Options(), p: Installer.Plan = plan()): InstallException {
        try { Installer.write(sim, p, options) } catch (e: InstallException) { return e }
        fail("it did not stop")
        throw AssertionError()
    }

    @Test fun `a refused begin stops the install, with nothing after it and the way back told`() {
        val sim = SimulatedUpdater(refuse = 6)
        val e = failing(sim)
        assertEquals(Kind.REFUSED, e.kind); assertEquals(Step.HANDSHAKE, e.step); assertEquals(6, e.image)
        assertEquals("only the handshake of image 6 was the last command", 5, sim.taken.last())
        assertEquals("the images before it were begun, not it", listOf(0, 2, 3, 4, 5), sim.begun)
        assertTrue(e.wrote)
        assertTrue(e.advice.contains("Page Right"))
        assertFalse(sim.restarted)
    }

    @Test fun `a refused begin of the first image wrote nothing`() {
        val sim = SimulatedUpdater(refuse = 0)
        val e = failing(sim)
        assertFalse(e.wrote)
        assertEquals(0, sim.writes)
        assertTrue(e.advice.contains("Nothing was written") && e.advice.contains("Page Right"))
    }

    @Test fun `a chunk that arrives wrong is refused once and never sent again`() {
        val sim = SimulatedUpdater(corrupt = 9 to 1)
        val e = failing(sim)
        assertEquals(Kind.REFUSED, e.kind); assertEquals(Step.CHUNK, e.step); assertEquals(9, e.image); assertEquals(-3, e.code)
        assertEquals(7, sim.taken.last())
        assertEquals("the second chunk of image 9 went once, and the end was not asked", listOf(7, 7), sim.taken.takeLastWhile { it != 6 })
        assertFalse(sim.restarted)
        assertFalse(sim.desynced)
        assertTrue(e.advice.contains("Page Right"))
    }

    @Test fun `an end the unit refuses stops the install before the restart`() {
        val sim = SimulatedUpdater(refuseEnd = 3)
        val e = failing(sim)
        assertEquals(Kind.REFUSED, e.kind); assertEquals(Step.END, e.step); assertEquals(3, e.image); assertEquals(-5, e.code)
        assertEquals(9, sim.taken.last())
        assertFalse(sim.restarted)
        assertEquals("the images after it were not begun", listOf(0, 2, 3), sim.begun)
    }

    @Test fun `a stream that goes mid-image is told, and nothing is retried`() {
        val sim = SimulatedUpdater(dropAfter = 9 to 0)
        val e = failing(sim)
        assertEquals(Kind.DROPPED, e.kind); assertEquals(Step.CHUNK, e.step); assertEquals(9, e.image)
        assertTrue(e.wrote)
        assertTrue(e.advice.contains("Page Right") && e.advice.contains("half written"))
        assertEquals("the stream went after the first chunk's reply: the second was not taken", listOf(7), sim.taken.takeLastWhile { it != 6 })
        assertEquals("the image was cut: its header stays zero", List(16) { 0.toByte() }, sim.store[9].take(16))
    }

    @Test fun `a unit with another count of images is refused before any write`() {
        val sim = SimulatedUpdater(imageCount = 14)
        val e = failing(sim)
        assertEquals(Kind.WRONG_IMAGE_COUNT, e.kind); assertEquals(Step.DEVICE_INFO, e.step)
        assertEquals(listOf(1, 3), sim.taken)
        assertFalse(e.wrote)
        assertEquals(Kind.WRONG_IMAGE_COUNT, runCatching { Installer.probe(SimulatedUpdater(imageCount = 16)) }.exceptionOrNull().let { (it as InstallException).kind })
    }

    @Test fun `a device info that is not the HX Stomp's updater app is refused before any write`() {
        val sim = SimulatedUpdater(tail = ByteArray(32))
        val e = failing(sim)
        assertEquals(Kind.UNEXPECTED_REPLY, e.kind); assertEquals(Step.DEVICE_INFO, e.step)
        assertEquals(listOf(1, 3), sim.taken)
    }

    @Test fun `an unknown protocol is refused at the first answer`() {
        val odd = object : Installer.UpdaterChannel {
            val sent = ArrayList<Int>()
            override fun send(data: ByteArray) { sent += data[3].toInt() }
            override fun recv(n: Int, timeoutMs: Long) = byteArrayOf(2, 4, 4, 4)
        }
        val e = try { Installer.write(odd, plan()); null } catch (e: InstallException) { e }
        assertEquals(Kind.UNEXPECTED_REPLY, e?.kind); assertEquals(Step.PROTOCOL, e?.step)
        assertEquals(listOf(1), odd.sent)
    }

    @Test fun `a unit that says nothing is a dropped stream`() {
        val sim = SimulatedUpdater(dropAfter = 0 to 0)
        val silent = object : Installer.UpdaterChannel {
            override fun send(data: ByteArray) {}
            override fun recv(n: Int, timeoutMs: Long): ByteArray = throw Installer.ChannelLost("nothing came")
        }
        val e = try { Installer.probe(silent); null } catch (e: InstallException) { e }
        assertEquals(Kind.DROPPED, e?.kind); assertEquals(Step.PROTOCOL, e?.step)
        assertNotNull(sim)
    }

    @Test fun `after any failure the updater sends nothing more, however it is asked`() {
        val sim = SimulatedUpdater(refuse = 6)
        val u = Installer.Updater(sim)
        u.protocolInfo(); u.deviceInfo(); u.enterUpdateMode()
        val p = plan()
        val six = p.headers[6]
        refused(Kind.REFUSED, Step.HANDSHAKE) { u.begin(six) }
        val sent = sim.taken.toList()
        refused(Kind.STOPPED, Step.BEGIN) { u.begin(six) }
        refused(Kind.STOPPED, Step.CHUNK) { u.chunk(6, Installer.Chunk(0, 1, 0, 0, ByteArray(4))) }
        refused(Kind.STOPPED, Step.END) { u.end(6) }
        refused(Kind.STOPPED, Step.EXIT) { u.exit() }
        refused(Kind.STOPPED, Step.IMAGE_INFO) { u.imageInfo(2) }
        assertEquals(sent, sim.taken)
    }

    @Test fun `a chunk over the unit's buffer is never sent`() {
        val sim = SimulatedUpdater()
        val u = Installer.Updater(sim)
        refused(Kind.BAD_FILE, Step.CHUNK) { u.chunk(9, Installer.Chunk(0, Installer.CHUNK_WORDS + 1, 0, 0, ByteArray(4 * (Installer.CHUNK_WORDS + 1)))) }
        assertEquals(emptyList<Int>(), sim.taken)
        assertFalse(SimulatedUpdater().also { Installer.write(it, plan()) }.overran)
    }

    @Test fun `giving up is obeyed until the first image is begun, and never after it`() {
        // asked at every point there is, one after another: either nothing at all is written or everything is
        var stopped = 0
        for (point in 1..200) {
            val sim = SimulatedUpdater()
            var asked = 0
            val end = runCatching { Installer.write(sim, plan(), Installer.Options(cancelled = { ++asked >= point })) }
            if (asked < point) break
            val e = end.exceptionOrNull() as InstallException
            assertEquals(Kind.CANCELLED, e.kind); assertEquals(Step.STOPPED, e.step)
            assertFalse(e.wrote)
            assertEquals("given up at look $point", emptyList<Int>(), sim.begun)
            assertEquals(0, sim.writes)
            assertTrue(sim.taken.none { it >= 5 })
            stopped++
        }
        assertEquals("before entering, before each image's info, before the first begin", 1 + 14 + 1, stopped)
    }

    @Test fun `giving up once an image is begun changes nothing of what is sent`() {
        val whole = SimulatedUpdater().also { Installer.write(it, plan()) }
        val sim = SimulatedUpdater()
        val r = Installer.write(sim, plan(), Installer.Options(cancelled = { sim.begun.isNotEmpty() }))
        assertEquals(whole.taken, sim.taken)
        assertEquals(14, r.sent.size)
        assertTrue(sim.restarted)
    }

    @Test fun `a chunk out of order would leave words to be read as commands, and the installer never sends one`() {
        val sim = SimulatedUpdater()
        sim.send(byteArrayOf(0xAA.toByte(), 0, 0, 5) + ByteArray(28))         // a handshake for image 0
        sim.send(byteArrayOf(0xAA.toByte(), 0, 0, 6))
        sim.send(byteArrayOf(0xAA.toByte(), 0, 0, 7, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
        assertTrue(sim.desynced)
        assertFalse(SimulatedUpdater().also { Installer.write(it, plan()) }.desynced)
    }

    // ---- the real updater's replies

    @Test fun `the stand-in answers as the real updater code did in an emulator`() {
        val text = javaClass.getResource("/updater-golden.txt")!!.readText().lines()
        var name = ""
        var sent = ByteArray(0)
        var said = ByteArray(0)
        var n = 0
        fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
        for (l in text) {
            when {
                l.startsWith("# ") && !l.startsWith("# Replies") -> name = l.drop(2)
                l.startsWith("> ") -> sent = hex(l.drop(2))
                l.startsWith("< ") -> said = hex(l.drop(2))
                l.startsWith("! ") -> {
                    val sim = SimulatedUpdater()
                    sim.send(sent)
                    assertEquals(name, said.joinToString("") { "%02x".format(it) }, sim.said().joinToString("") { "%02x".format(it) })
                    val spifi = Regex("spifi=(\\d+)").find(l)!!.groupValues[1].toInt()
                    assertEquals("$name: the bootloader copy", spifi > 0, sim.bootloaderCopied)
                    assertEquals("$name: the restart", l.endsWith("reset=yes"), sim.restarted)
                    assertFalse(name, sim.unmodelled)
                    n++
                }
            }
        }
        assertTrue("$n scenarios", n >= 12)
    }

    // ---- the message stream and the whole run

    @Test fun `the updater's command stream opens as the update service does, and carries commands over a unit's stream`() {
        val unit = RamFixtures.Stomp()
        val channel = Installer.open(unit) { unit.clock }
        assertEquals(listOf(1, 4, 4, 4), Installer.Updater(channel).protocolInfo())
        assertTrue(unit.sent.size >= 5)
    }

    private class Bench(val present: Set<RamRun.UsbId>, val updater: Boolean = false) : Installer.Host {
        var opened = 0
        override fun present(id: RamRun.UsbId) = id in present
        override fun unit(id: RamRun.UsbId): Link { opened++; throw IllegalStateException("must not open") }
        override fun control(id: RamRun.UsbId): ControlPort { opened++; throw IllegalStateException("must not open") }
        override fun updaterPresent() = updater
        override fun updater(): Link { opened++; throw IllegalStateException("must not open") }
    }

    @Test fun `a run refuses a unit that is not there, and a file for the other unit, before it opens anything`() {
        val none = Bench(emptySet())
        refused(Kind.DROPPED, Step.ENTER) { Installer.install(none, plan()) }
        val xl = Bench(setOf(RamRun.UNIT_XL))
        refused(Kind.WRONG_PRODUCT, Step.ENTER) { Installer.install(xl, plan()) }
        assertEquals(0, none.opened + xl.opened)
    }

    /** A unit's three USB devices in one, over which the whole run goes; [at] is told of each step it takes, by name. */
    private class Whole(val at: (String) -> Unit) : Installer.Host {
        private val running = RamFixtures.Stomp()
        private val loader = RamFixtures.Dfu()
        val sim = SimulatedUpdater()
        val updater = Updating(sim)
        private var clock = 0L
        var stage = 1
        private var showsAt = 0L
        /** the next device shows two seconds after the last one left */
        private fun shows(n: Int): Boolean {
            if (stage == n) return true
            val left = when (stage) { 1 -> running.entered; 2 -> loader.started; 3 -> sim.restarted; else -> false }
            if (!left || n != stage % 3 + 1) return false
            if (showsAt == 0L) { showsAt = clock + 2000; at("wait $n") }
            if (clock < showsAt) return false
            showsAt = 0; stage = n
            return true
        }
        override fun present(id: RamRun.UsbId) = when (id) { RamRun.UNIT -> shows(1); RamRun.DFU -> shows(2); else -> false }
        override fun updaterPresent() = stage == 3 && !sim.restarted || stage == 2 && shows(3)
        override fun unit(id: RamRun.UsbId): Link { at("unit"); return running }
        override fun control(id: RamRun.UsbId): ControlPort { at("control"); return loader }
        override fun updater(): Link { at("updater"); return updater }
        override fun sleep(ms: Long) { clock += ms }
        override fun now(): Long { clock += 5; return clock }
        val asked get() = running.entered
        val loaded get() = loader.started
    }

    /** The updater app's stream, its handshake done as RamFixtures.Stomp does it, and its commands answered by [sim]. */
    private class Updating(val sim: SimulatedUpdater) : Link {
        override val mtu = 512
        private val queue = ArrayDeque<ByteArray>()
        private var seq = 0
        private var consumed = 0L
        private var rx = ByteArray(0)
        private var stage = 0
        private fun queue(flags: Int, data: ByteArray = ByteArray(0)) {
            val syn = flags and Wire.SYN != 0
            val body = (if (syn) RamFixtures.le(0x200L shl 16) else ByteArray(0)) + Wire.streamHeader(flags, seq, Wire.RX_BUFFER + consumed) + data
            seq = (seq + 1) and 0xFF
            queue += Wire.pad4(Wire.transportHeader(if (syn) 2 else 1, body.size, 0x03EF, 0x1001) + body)
        }
        override fun read(timeoutMs: Int): ByteArray = queue.removeFirstOrNull() ?: ByteArray(0)
        override fun write(data: ByteArray) {
            for (m in Wire.parse(data)) {
                val flags = m.flags ?: continue
                if (flags and Wire.SYN != 0) { queue(Wire.SYN); continue }
                if (flags and Wire.DATA == 0 || m.data.isEmpty()) continue
                consumed += m.data.size
                rx += m.data
                if (stage == 0 && rx.size >= 9) { rx = rx.copyOfRange(9, rx.size); stage = 1 }
                if (stage == 1 && rx.size >= 10) { queue(Wire.DATA, byteArrayOf(0, 0, 3, 0, 2, 0, 0, 0) + rx.copyOfRange(8, 10)); rx = rx.copyOfRange(10, rx.size); stage = 2 }
                if (stage == 2) {
                    if (rx.isNotEmpty()) { sim.send(rx); rx = ByteArray(0) }
                    val all = sim.said()
                    if (all.isNotEmpty()) queue(Wire.DATA, sim.recv(all.size, 0)) else queue(Wire.WINDOW)
                }
            }
        }
        override fun close() {}
    }

    @Test fun `a running unit that says no to update mode is a refusal of the install's own kind`() {
        for (unit in listOf(RamFixtures.Stomp(result = -3), RamFixtures.Stomp(protocol = byteArrayOf(2, 4, 4, 4)))) {
            val host = object : Installer.Host {
                override fun present(id: RamRun.UsbId) = id == RamRun.UNIT
                override fun unit(id: RamRun.UsbId): Link = unit
                override fun control(id: RamRun.UsbId): ControlPort = throw IllegalStateException("must not open")
                override fun updaterPresent() = false
                override fun updater(): Link = throw IllegalStateException("must not open")
                override fun now() = unit.clock
            }
            val e = refused(Kind.REFUSED, Step.ENTER) { Installer.install(host, plan()) }
            assertTrue(e.message, e.message!!.startsWith("the unit did not go to update mode: "))
            assertTrue(unit.closed)
        }
    }

    @Test fun `an updater app that does not speak is told by what it did not do`() {
        var clock = 0L
        val silent = object : Link {
            override val mtu = 512
            override fun write(data: ByteArray) {}
            override fun read(timeoutMs: Int): ByteArray { clock += timeoutMs; return ByteArray(0) }
            override fun close() {}
        }
        val e = refused(Kind.DROPPED, Step.PROTOCOL) { Installer.open(silent) { clock } }
        assertTrue(e.message!!.startsWith("the updater app did not open its stream: "))
    }

    /** The whole run with the user giving up at [step] (a stage's name, or a step of [Whole]); what it threw, if it did. */
    private fun givingUp(step: String, dryRun: Boolean = false): Triple<Whole, Throwable?, List<Installer.Stage>> {
        var gaveUp = false
        val at = { s: String -> if (s == step) gaveUp = true }
        val host = Whole(at)
        val stages = ArrayList<Installer.Stage>()
        val e = runCatching {
            Installer.install(host, plan(), Installer.Options(dryRun, cancelled = { gaveUp }), stage = { stages += it; at(it.name) },
                progress = { at("${it.step} ${it.image}") })
        }.exceptionOrNull()
        assertTrue("$step came", gaveUp || step == "never")
        return Triple(host, e, stages)
    }

    @Test fun `the whole run goes from the running unit to the unit back, through every stage`() {
        val (host, e, stages) = givingUp("never")
        assertEquals(null, e)
        assertEquals(Installer.Stage.entries.toList(), stages)
        assertEquals(listOf(0) + (2 until 15), host.sim.begun)
        assertFalse(host.sim.bootloaderCopied)
        assertEquals(1, host.stage)
    }

    @Test fun `giving up is obeyed in every stage and wait before the writing, with the caller's own word for it`() {
        // the host of these tests never says cancelled, as the bridge's does not: only the options do
        for ((step, reached) in listOf("Reboot" to 1, "unit" to 1, "wait 2" to 1, "Dfu" to 2, "control" to 2, "wait 3" to 2, "Updater" to 3, "updater" to 3, "Write" to 3)) {
            val (host, e, _) = givingUp(step)
            assertTrue("$step: $e", e is InstallException)
            assertEquals(step, Kind.CANCELLED, (e as InstallException).kind)
            assertFalse(step, e.wrote)
            assertEquals(step, emptyList<Int>(), host.sim.begun)
            assertEquals(step, 0, host.sim.writes)
            assertFalse(step, host.sim.restarted)
            assertEquals(step, reached, host.stage)
            if (step == "Reboot") assertFalse("the unit was not asked to restart", host.asked)
            if (step == "Dfu") assertFalse("update mode was given nothing", host.loaded)
        }
    }

    @Test fun `giving up while images are written, or while the unit comes back, is not obeyed`() {
        for (step in listOf("BEGIN 0", "CHUNK 0", "END 0", "BEGIN 9", "CHUNK 9", "EXIT null", "Back", "wait 1")) {
            val (host, e, _) = givingUp(step)
            assertEquals(step, null, e)
            assertEquals(step, listOf(0) + (2 until 15), host.sim.begun)
            assertTrue(step, host.sim.restarted)
            assertEquals(step, 1, host.stage)
        }
    }
}
