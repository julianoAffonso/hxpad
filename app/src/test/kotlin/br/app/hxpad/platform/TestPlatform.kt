/** What the tests the two versions share (shared/src/test) ask of the system, on Android: Robolectric. The computer's is in desktop/src/test, under the same names. */
package br.app.hxpad.platform

import br.app.hxpad.HxViewModel
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.InputStream
import java.io.OutputStream

typealias SystemRunner = RobolectricTestRunner
typealias EachRunner = ParameterizedRobolectricTestRunner
typealias Each = ParameterizedRobolectricTestRunner.Parameters

fun testApp(): Application = RuntimeEnvironment.getApplication()

/** The user's document at [uri], read from what [open] gives, each time it is opened. */
fun Application.reads(uri: Uri, open: () -> InputStream) = shadowOf(contentResolver).registerInputStreamSupplier(uri) { open() }
/** The same, for a stream that is read once. */
fun Application.readsOnce(uri: Uri, from: InputStream) = shadowOf(contentResolver).registerInputStream(uri, from)
fun Application.writes(uri: Uri, to: OutputStream) = shadowOf(contentResolver).registerOutputStream(uri, to)

/** The documents the app asks the system to delete, from here on. */
fun deletions(): Deletions { Robolectric.buildContentProvider(Documents::class.java).create(Deletions.HOST); Documents.asked.clear(); return Deletions() }
class Deletions { val any get() = Documents.asked.any { "delete" in it }; fun forget() = Documents.asked.clear(); companion object { const val HOST = "docs.test" } }

/** A place for documents that notes what it is asked to delete. */
class Documents : android.content.ContentProvider() {
    override fun onCreate() = true
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(u: Uri) = null
    override fun insert(u: Uri, v: android.content.ContentValues?) = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: android.content.ContentValues?, s: String?, a: Array<String>?) = 0
    override fun call(method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle { asked += method; return android.os.Bundle() }
    companion object { val asked = java.util.concurrent.CopyOnWriteArrayList<String>() }
}

/** The cable pulled, as the system tells it. */
fun Application.unplug() {
    sendBroadcast(android.content.Intent(android.hardware.usb.UsbManager.ACTION_USB_DEVICE_DETACHED))
    shadowOf(android.os.Looper.getMainLooper()).idle()
}

/** No new version is asked for on the internet. */
fun HxViewModel.offline() { updater.versionUrl = "http://127.0.0.1:1/v.json" }
