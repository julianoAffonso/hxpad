package br.app.hxpad.core

/** A unit's three USB devices in one, over which the whole run goes; [at] is told of each step it takes, by name. */
class SimulatedUnit(val sim: SimulatedUpdater = SimulatedUpdater(), val at: (String) -> Unit = {}) : Installer.Host {
    private val running = RamFixtures.Stomp()
    private val loader = RamFixtures.Dfu()
    private val updater = Updating(sim)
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
