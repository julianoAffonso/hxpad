package br.app.hxpad

import android.content.Context
import org.json.JSONObject
import java.util.Locale

/**
 * The unit's own texts in full and in the reader's language. The unit writes its settings and their values in eight characters
 * ("SnpshtUp", "Authentc"), in English; here each has its full English text and its Brazilian Portuguese one. A text with no
 * entry shows as the unit has it: effect names always do, they are the effects' names.
 */
class Labels(private val map: Map<String, String>) {
    operator fun invoke(text: String): String = map[text] ?: text

    companion object {
        fun load(context: Context): Labels = runCatching {
            val root = JSONObject(context.assets.open("labels.json").bufferedReader().use { it.readText() })
            val pt = context.resources.configuration.locales[0].language == Locale("pt").language
            val o = root.getJSONObject(if (pt) "pt" else "en")
            Labels(o.keys().asSequence().associateWith { o.getString(it) })
        }.getOrElse { Labels(emptyMap()) }
    }
}
