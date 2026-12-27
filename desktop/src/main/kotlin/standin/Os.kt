@file:Suppress("unused")

package android.os

object Build {
    /** what a bridge, or the user, sees this computer named as */
    val MODEL: String by lazy { runCatching { java.net.InetAddress.getLocalHost().hostName.substringBefore('.') }.getOrDefault("HXpad") }
    object VERSION { const val SDK_INT = 0 }
}
class Looper { val isCurrentThread get() = javax.swing.SwingUtilities.isEventDispatchThread(); companion object { fun getMainLooper() = Looper() } }
class Handler(l: Looper) { fun post(work: () -> Unit) { javax.swing.SwingUtilities.invokeLater(work) } }
