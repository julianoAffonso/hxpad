/** What the tests the two versions share (shared/src/test) ask of the system, on a computer. Android's is in app/src/test, under the same names. */
package br.app.hxpad.platform

import br.app.hxpad.HxViewModel
import br.app.hxpad.NoCable
import org.junit.runners.BlockJUnit4ClassRunner
import org.junit.runners.Parameterized
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CopyOnWriteArrayList

typealias SystemRunner = BlockJUnit4ClassRunner
typealias EachRunner = Parameterized
typealias Each = Parameterized.Parameters

/** the folder of this test process: several run side by side */
private val mine by lazy {
    val all = checkNotNull(System.getProperty("hxpad.home")) { "a test must not touch what the user's own program keeps" }
    System.setProperty("hxpad.home", File(all, "${ProcessHandle.current().pid()}").path)
}

/** A program just installed: nothing kept, no document known. */
fun testApp(): Application {
    mine
    Context.home.deleteRecursively(); Context.home.mkdirs()
    Context.stores.clear(); ContentResolver.read.clear(); ContentResolver.written.clear()
    return Application()
}

fun Application.reads(uri: Uri, open: () -> InputStream) { ContentResolver.read[uri] = open }
fun Application.readsOnce(uri: Uri, from: InputStream) { ContentResolver.read[uri] = { from } }
fun Application.writes(uri: Uri, to: OutputStream) { ContentResolver.written[uri] = to }

fun deletions() = Deletions().also { d -> ContentResolver.deleting = { d.asked += it } }
class Deletions { internal val asked = CopyOnWriteArrayList<Uri>(); val any get() = asked.isNotEmpty(); fun forget() = asked.clear(); companion object { const val HOST = "docs.test" } }

fun Application.unplug() = NoCable.pull()
fun HxViewModel.offline() { updater.versionUrl = "http://127.0.0.1:1/v.json" }
