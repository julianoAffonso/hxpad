package br.app.hxpad

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import br.app.hxpad.platform.Configuration
import br.app.hxpad.platform.Context
import org.json.JSONObject

/**
 * The unit's own texts in full and in the reader's language. The unit writes its settings and their values in eight characters
 * ("SnpshtUp", "Authentc"), in English; here each has its full English text and its Brazilian Portuguese one. A text with no
 * entry shows as the unit has it: effect names always do, they are the effects' names.
 *
 * Every language's texts are kept, and which one answers follows the configuration it was last told ([use]): the view model
 * outlives the screen, so texts read once when it was made stayed in the old language after the reader changed the device's
 * (or the app's) while the app was alive. The language is state: what was composed with a text is composed again when it changes.
 */
class Labels(language: String = BASE, read: () -> Map<String, Map<String, String>>) {
    constructor(texts: Map<String, Map<String, String>>, language: String = BASE) : this(language, { texts })

    /** read when the first text is asked for, which the first screen does not do */
    private val texts by lazy(read)
    private var reader by mutableStateOf(language)
    /** The language answering now: one of the file's sections, the base when it has none for the reader's. */
    val language get() = section(reader)

    private fun section(language: String) = if (language in texts) language else BASE

    /** Answer in that configuration's first language from here on. */
    fun use(configuration: Configuration) { reader = configuration.locales[0].language }

    operator fun invoke(text: String): String = texts[language]?.get(text) ?: text

    /** Every way [text] is written on a screen: the unit's own, and that of each language. */
    fun spellings(text: String): Set<String> = setOf(text) + texts.values.mapNotNull { it[text] }

    companion object {
        /** The section every reader without one of their own is given: English. */
        const val BASE = "en"

        fun load(context: Context): Labels = Labels { runCatching {
            val root = JSONObject(context.assets.open("labels.json").bufferedReader().use { it.readText() })
            root.keys().asSequence().associateWith { section -> root.getJSONObject(section).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }
        }.getOrElse { emptyMap() } }.also { it.use(context.resources.configuration) }
    }
}
