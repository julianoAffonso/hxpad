package br.app.hxpad.bridge.windows

import java.io.File
import java.util.concurrent.TimeUnit

/** The user's own part of the registry, through `reg`, with files in UTF-16 so that a path keeps every letter. */
class Registry(private val run: (List<String>) -> Boolean = ::system) {
    /** [body]: the keys and values of a .reg file, without its first line. */
    fun put(body: String): Boolean = withFile { reg ->
        reg.writeBytes(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + ("$HEADER\r\n\r\n$body").toByteArray(Charsets.UTF_16LE))
        run(listOf("reg", "import", reg.path))
    }

    /** The key as `reg export` writes it, or null when it is not there. */
    fun get(key: String): String? {
        var text: String? = null
        withFile { reg -> run(listOf("reg", "export", key, reg.path, "/y")).also { if (it) text = reg.readText(Charsets.UTF_16) } }
        return text
    }

    fun delete(key: String): Boolean = get(key) == null || run(listOf("reg", "delete", key, "/f"))

    private fun withFile(work: (File) -> Boolean): Boolean = runCatching {
        val reg = File.createTempFile("hxpad", ".reg")
        try { work(reg) } finally { reg.delete() }
    }.getOrDefault(false)

    companion object {
        const val HEADER = "Windows Registry Editor Version 5.00"

        /** A string value's text, as a .reg file writes it. */
        fun quoted(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

        private fun system(command: List<String>): Boolean = runCatching {
            val p = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            if (!p.waitFor(10, TimeUnit.SECONDS)) { p.destroy(); false } else p.exitValue() == 0
        }.getOrDefault(false)
    }
}
