@file:Suppress("unused", "UNUSED_PARAMETER")

package android.content.res

import java.util.Locale
import java.util.Properties

class Configuration { val locales = listOf(Locale.getDefault()) }

/** The app's texts, in the computer's language: Portuguese, or English for every other. */
object Resources {
    val configuration get() = Configuration()
    private val texts by lazy {
        val language = if ((System.getProperty("hxpad.language") ?: Locale.getDefault().language) == "pt") "pt" else "en"
        Properties().apply { Resources::class.java.getResourceAsStream("/texts-$language.properties")!!.use(::load) }
    }
    fun getString(id: Int, vararg args: Any?): String = texts.getProperty("$id").let { if (args.isEmpty()) it else String.format(Locale.getDefault(), it, *args) }
}
