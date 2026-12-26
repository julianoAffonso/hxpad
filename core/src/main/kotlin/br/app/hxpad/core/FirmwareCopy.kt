package br.app.hxpad.core

import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * A copy of the user's firmware file for as long as an install works from it. The user's own may change, or be gone (a card, a
 * cloud folder), between the check and the last image, and the unit is half written by then: what is checked and what is written
 * are the same file, which nobody else has. It goes through a small buffer, never whole into memory.
 */
object FirmwareCopy {
    /** The copy could not be made: [noRoom] when it could not be written, else the user's file could not be read. The unit was not touched. */
    class Failed(val noRoom: Boolean, cause: Exception) : IOException(cause.message ?: cause.toString(), cause)

    private val OURS = Regex("firmware\\d+\\.hxf")          // File.createTempFile's names
    private val inUse = HashSet<File>()

    /** Copies the file [open] gives into [dir], checks the copy ([Installer.plan]) and does [work] with it. The copy is deleted however that ends. */
    fun <R> use(dir: File, open: () -> InputStream, name: String, cancelled: () -> Boolean = { false }, work: (Installer.Plan) -> R): R {
        sweep(dir)
        val copy = synchronized(inUse) { writing { dir.mkdirs(); File.createTempFile("firmware", ".hxf", dir) }.also { inUse += it } }
        try {
            fill(copy, open, name, cancelled)
            return work(Installer.plan({ copy.inputStream() }, name))
        } finally { synchronized(inUse) { copy.delete(); inUse -= copy } }
    }

    /** Takes away the copies of an app that was ended before it could, and not one in use. */
    fun sweep(dir: File) = synchronized(inUse) { dir.listFiles { f -> OURS.matches(f.name) && f !in inUse }?.forEach { it.delete() } ?: Unit }

    private fun fill(copy: File, open: () -> InputStream, name: String, cancelled: () -> Boolean) {
        fun refuse(kind: Installer.Kind, why: String): Nothing = throw Installer.InstallException(kind, Installer.Step.FILE, why)
        val buf = ByteArray(1 shl 16)
        reading(open).use { from ->
            writing { copy.outputStream() }.use { to ->
                var size = 0L
                while (true) {
                    if (cancelled()) refuse(Installer.Kind.CANCELLED, "cancelled")
                    // a full buffer but at the end, so that the first one has the file's head
                    var n = 0
                    while (n < buf.size) { val k = reading { from.read(buf, n, buf.size - n) }; if (k < 0) break; n += k }
                    if (size == 0L && !isFirmware(buf, n)) refuse(Installer.Kind.BAD_FILE, "$name is not a firmware file")
                    size += n
                    if (size > InstallJobs.MAX_FILE) refuse(Installer.Kind.BAD_FILE, "$name is too large for a firmware file")
                    writing { to.write(buf, 0, n) }
                    if (n < buf.size) break
                }
                writing { to.fd.sync() }        // no room is found out here, not later
            }
        }
    }

    private fun isFirmware(b: ByteArray, n: Int) = n >= 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "FORM" && String(b, 8, 4, Charsets.ISO_8859_1) == "L6FF"

    // whoever gives the file may fail in its own ways (Android's document providers: a SecurityException, an IllegalStateException)
    private inline fun <T> reading(what: () -> T): T = try { what() } catch (e: Exception) { throw Failed(false, e) }
    private inline fun <T> writing(what: () -> T): T = try { what() } catch (e: IOException) { throw Failed(true, e) }
}
