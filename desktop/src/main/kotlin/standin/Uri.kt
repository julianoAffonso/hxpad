@file:Suppress("unused")

package android.net

import java.io.File

data class Uri(private val text: String) {
    private val uri get() = java.net.URI(text)
    val scheme: String? get() = uri.scheme
    val host: String? get() = uri.host
    val file: File get() = File(uri)
    val lastPathSegment: String? get() = uri.path?.substringAfterLast('/')
    fun getQueryParameter(k: String): String? = uri.rawQuery?.split('&')?.firstOrNull { it.substringBefore('=') == k }?.let { java.net.URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
    override fun toString() = text
    companion object {
        fun parse(text: String) = Uri(text)
        fun fromFile(f: File) = Uri(f.toURI().toString())
    }
}
