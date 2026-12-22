package br.app.hxpad

import android.content.Context
import br.app.hxpad.core.Blocks
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the user keeps about models on this device, apart from any preset or unit: the models marked as favourites and the
 * values a model starts with when it is added. Both by the model's symbol (and a default by its knobs' names), so a
 * catalog made again from another firmware keeps them.
 */
class BlockPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("blocks", Context.MODE_PRIVATE)

    private val _favourites = MutableStateFlow(prefs.getStringSet(FAVOURITES, emptySet()).orEmpty().toSet())
    val favourites: StateFlow<Set<String>> = _favourites

    private val _defaults = MutableStateFlow(prefs.all.entries.mapNotNull { (k, v) ->
        if (k.startsWith(DEFAULT) && v is String) Blocks.decode(v).takeIf { it.isNotEmpty() }?.let { k.removePrefix(DEFAULT) to it } else null
    }.toMap())
    /** model symbol → knob name → the value it starts with (a Boolean or a number) */
    val defaults: StateFlow<Map<String, Map<String, Any>>> = _defaults

    fun setFavourite(symbol: String, on: Boolean) {
        if (symbol.isEmpty()) return
        val next = if (on) _favourites.value + symbol else _favourites.value - symbol
        _favourites.value = next
        prefs.edit().putStringSet(FAVOURITES, next).apply()
    }

    /** The default of a model, or none (null or nothing worth keeping): the model then starts as the unit gives it. */
    fun setDefault(symbol: String, values: Map<String, Any>?) {
        if (symbol.isEmpty()) return
        if (values.isNullOrEmpty()) {
            _defaults.value = _defaults.value - symbol
            prefs.edit().remove(DEFAULT + symbol).apply()
        } else {
            _defaults.value = _defaults.value + (symbol to values)
            prefs.edit().putString(DEFAULT + symbol, Blocks.encode(values)).apply()
        }
    }

    private companion object {
        const val FAVOURITES = "favourites"
        const val DEFAULT = "default."
    }
}
