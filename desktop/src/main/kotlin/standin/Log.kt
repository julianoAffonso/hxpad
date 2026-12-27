@file:Suppress("unused")

package android.util

object Log { fun w(tag: String, text: String, e: Throwable? = null): Int { System.err.println("$tag: $text" + (e?.let { " ($it)" } ?: "")); return 0 } }
object Base64 {
    const val URL_SAFE = 8; const val NO_PADDING = 1; const val NO_WRAP = 2
    fun encodeToString(b: ByteArray, flags: Int): String = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b)
}
