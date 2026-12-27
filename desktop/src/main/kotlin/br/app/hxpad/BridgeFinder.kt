package br.app.hxpad

import br.app.hxpad.bridge.BridgeCommand
import br.app.hxpad.bridge.Mdns
import br.app.hxpad.bridge.Os
import br.app.hxpad.core.BridgeWire
import br.app.hxpad.platform.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.concurrent.thread

/**
 * The bridges, and the computers with HXpad's remote control on, announced on this network (DNS-SD, "_hxpad._tcp"), found with the
 * system's own tool as the Bridge announces itself with it. Windows without Bonjour has none: there the program asks by itself
 * (bridge/…/Mdns.kt). With neither the list stays empty, and the address is typed.
 */
class BridgeFinder(@Suppress("UNUSED_PARAMETER") context: Context, private val os: Os = Os.current()) {
    data class Found(val name: String, val host: String, val port: Int, val id: String) { val address get() = if (port == BridgeWire.PORT) host else "$host:$port" }
    val found = MutableStateFlow<List<Found>>(emptyList())
    /** the pairing id of this very computer's remote control, which is not a place to go to */
    var own: () -> String = { "" }
    private var search: Search? = null

    @Synchronized fun start() { if (search == null) { found.value = emptyList(); search = Search() } }
    @Synchronized fun stop() { search?.end(); search = null }

    private inner class Search {
        @Volatile private var over = false
        @Volatile private var tool: Process? = null
        init { thread(name = "hx-finder", isDaemon = true) { runCatching { if (os == Os.LINUX) avahi() else if (os != Os.WINDOWS) zone() else if (runCatching { zone() }.isFailure) ask() } } }
        fun end() { over = true; synchronized(this) { tool?.let { runCatching { it.outputStream.close() }; it.destroy() } } }

        private fun run(vararg command: String, line: (String) -> Unit) {
            val p = synchronized(this) { if (over) return; BridgeCommand.tied(command.toList(), os, out = ProcessBuilder.Redirect.PIPE).also { tool = it } }
            p.inputStream.bufferedReader().forEachLine(line)
        }

        /** macOS's tool, and Bonjour's on Windows: it tells of each as it comes, until it is stopped. */
        private fun zone() {
            val zone = Zone()
            run("dns-sd", "-Z", BridgeWire.SERVICE, "local") { l -> zone.read(l)?.let { f -> tell { all -> all.filter { it.name != f.name } + f } } }
        }

        /** Asked again and again, on each network this computer is on. */
        private fun ask() {
            while (!over) {
                val now = BridgeCommand.lan().flatMap { from -> runCatching { Mdns.browse(from) }.getOrDefault(emptyList()) }.mapNotNull(::found)
                tell { now.distinctBy { it.name } }
                Thread.sleep(3000)
            }
        }

        /** Linux's: it looks once and ends, so it is asked again. */
        private fun avahi() { while (!over) { val now = ArrayList<Found>(); run("avahi-browse", "-rpt", BridgeWire.SERVICE) { l -> avahi(l)?.let { now += it } }; tell { now.distinctBy { it.name } }; Thread.sleep(3000) } }

        private fun tell(change: (List<Found>) -> List<Found>) { val mine = own(); if (!over) found.update { all -> change(all).filter { it.id.isEmpty() || it.id != mine } } }
    }

    /** What `dns-sd -Z` prints: a zone file, each service's port in one line and its words in the next. */
    internal class Zone {
        private val ports = HashMap<String, Int>()
        fun read(line: String): Found? {
            val m = LINE.matchEntire(line) ?: return null
            val name = plain(m.groupValues[1]); val rest = m.groupValues[3]
            if (m.groupValues[2] == "SRV") { rest.split(' ').getOrNull(2)?.toIntOrNull()?.let { ports[name] = it }; return null }
            return of(name, ports[name] ?: return null, rest, null)
        }
        private companion object { val LINE = Regex("""(\S+)\.${Regex.escape(BridgeWire.SERVICE)}\s+(SRV|TXT)\s+(.*)""") }
    }

    internal companion object {
        /** `=;eth0;IPv4;name;_hxpad._tcp;local;host;address;port;words` */
        fun avahi(line: String): Found? {
            val f = line.split(';', limit = 10)
            if (f.size < 10 || f[0] != "=") return null
            return of(plain(f[3]), f[8].toIntOrNull() ?: return null, f[9], f[7].takeIf { f[2] == "IPv4" })
        }

        fun found(s: Mdns.Seen): Found? = of(s.instance, s.port, s.words.entries.joinToString(" ") { "\"${it.key}=${it.value}\"" }, s.address?.hostAddress)

        // the bridge listens on IPv4 and says where in its announcement
        private fun of(name: String, port: Int, words: String, address: String?): Found? {
            val said = Regex("\"([^\"=]+)=([^\"]*)\"").findAll(words).associate { it.groupValues[1] to it.groupValues[2] }
            val host = said["a"]?.takeIf { Bridges.address(it) != null } ?: address ?: return null
            return if (port in 1..65535) Found(name, host, port, said["id"].orEmpty()) else null
        }

        /** both tools write a name's bytes that are not plain letters as \ and three digits, and a character of their own after a \ */
        fun plain(s: String): String {
            val out = java.io.ByteArrayOutputStream(); var i = 0
            while (i < s.length) {
                val digits = if (s[i] == '\\') s.substring(i + 1, minOf(i + 4, s.length)).takeIf { it.length == 3 && it.all(Char::isDigit) } else null
                when {
                    digits != null -> { out.write(digits.toInt()); i += 4 }
                    s[i] == '\\' && i + 1 < s.length -> { out.write(s[i + 1].toString().toByteArray()); i += 2 }
                    else -> { val n = Character.charCount(s.codePointAt(i)); out.write(s.substring(i, i + n).toByteArray()); i += n }
                }
            }
            return out.toString(Charsets.UTF_8)
        }
    }
}
