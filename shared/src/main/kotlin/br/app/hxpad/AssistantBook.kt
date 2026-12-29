package br.app.hxpad

import org.json.JSONArray
import org.json.JSONObject

/**
 * One thing an assistant may ask of the app, told by the app itself: hxpad-mcp passes on to the assistant whatever is told
 * here, so what HXpad learns to do reaches it with the app's own update, with no new package.
 */
internal class Tool(val name: String, val title: String, /** what the assistant reads to know when and how to call it */ val about: String,
                    val kind: Kind, val takes: Takes = Takes(), val run: (JSONObject) -> JSONObject) {
    /** [READ] changes nothing; [EDIT] can be taken back; [LOSES] may replace or erase something */
    enum class Kind { READ, EDIT, LOSES }

    fun told(): JSONObject = JSONObject().put("name", name).put("title", title).put("description", about).put("inputSchema", takes.schema())
        .put("annotations", JSONObject().put("readOnlyHint", kind == Kind.READ).put("destructiveHint", kind == Kind.LOSES).put("openWorldHint", false))
}

/** What a tool takes, as JSON Schema; what is not marked [must] may be left out. Anything else is refused by the app too ([check]). */
internal class Takes {
    private val fields = LinkedHashMap<String, JSONObject>()
    private val needed = ArrayList<String>()

    private fun add(name: String, must: Boolean, about: String, o: JSONObject) = apply { fields[name] = o.put("description", about); if (must) needed += name }
    fun preset() = whole("preset", 0..999, "The number of the open preset, as get_preset gave it. Refused if another preset is open by now.")
    fun whole(name: String, range: IntRange, about: String, must: Boolean = true) = add(name, must, about, JSONObject().put("type", "integer").put("minimum", range.first).put("maximum", range.last))
    fun number(name: String, about: String, must: Boolean = true) = add(name, must, about, JSONObject().put("type", "number"))
    fun text(name: String, max: Int, about: String, must: Boolean = true) = add(name, must, about, JSONObject().put("type", "string").put("maxLength", max))
    fun yes(name: String, about: String, must: Boolean = true) = add(name, must, about, JSONObject().put("type", "boolean"))
    fun one(name: String, of: Collection<String>, about: String, must: Boolean = true) = add(name, must, about, JSONObject().put("type", "string").put("enum", JSONArray(of)))
    /** a knob's value: a number, on or off, or a choice's name */
    fun value(name: String, about: String, must: Boolean = true) = add(name, must, about, JSONObject().put("type", JSONArray(listOf("number", "boolean", "string"))))
    fun wholes(name: String, range: IntRange, most: Int, about: String, must: Boolean = true) = add(name, must, about,
        JSONObject().put("type", "array").put("minItems", 1).put("maxItems", most).put("items", JSONObject().put("type", "integer").put("minimum", range.first).put("maximum", range.last)))
    /** a list of things that each take fields of their own */
    fun each(name: String, most: Int, of: Takes, about: String, must: Boolean = true) = add(name, must, about, JSONObject().put("type", "array").put("minItems", 1).put("maxItems", most).put("items", of.schema()))

    fun schema(): JSONObject = JSONObject().put("type", "object").put("properties", JSONObject().also { p -> fields.forEach { (n, o) -> p.put(n, o) } })
        .put("required", JSONArray(needed)).put("additionalProperties", false)

    /** The schema is what the assistant is told; this is what holds, whoever asks. */
    fun check(a: JSONObject) = check(schema(), a, "")

    private fun check(schema: JSONObject, a: JSONObject, at: String) {
        val known = schema.getJSONObject("properties")
        for (key in a.keys()) if (!known.has(key)) throw Refused("There is no \"${AssistantStore.told(key, 40)}\"$at. It takes: ${known.keys().asSequence().joinToString(", ").ifEmpty { "nothing" }}.")
        val must = schema.getJSONArray("required")
        for (i in 0 until must.length()) if (!a.has(must.getString(i)) || a.isNull(must.getString(i))) throw Refused("\"${must.getString(i)}\" is missing$at.")
        for (key in a.keys()) fits(known.getJSONObject(key), a.get(key), "\"$key\"$at")
    }

    private fun fits(o: JSONObject, v: Any, name: String) {
        val type = o.get("type")
        val ok = when (type) {
            "integer" -> v is Number && v.toDouble().let { it == Math.floor(it) && it >= o.getInt("minimum") && it <= o.getInt("maximum") }
            "number" -> v is Number && v.toDouble().isFinite()
            "string" -> v is String && v.length <= o.optInt("maxLength", Int.MAX_VALUE) && (!o.has("enum") || (0 until o.getJSONArray("enum").length()).any { o.getJSONArray("enum").getString(it) == v })
            "boolean" -> v is Boolean
            "array" -> v is JSONArray && v.length() in o.getInt("minItems")..o.getInt("maxItems")
            else -> v is Number || v is Boolean || v is String
        }
        if (!ok) throw Refused("$name " + when (type) {
            "integer" -> "is a whole number from ${o.getInt("minimum")} to ${o.getInt("maximum")}."
            "number" -> "is a number."
            "string" -> if (o.has("enum")) "is one of: ${(0 until o.getJSONArray("enum").length()).joinToString(", ") { o.getJSONArray("enum").getString(it) }}." else "is a text of at most ${o.optInt("maxLength")} characters."
            "boolean" -> "is true or false."
            "array" -> "is a list of ${o.getInt("minItems")} to ${o.getInt("maxItems")}."
            else -> "is a number, true or false, or a text."
        })
        if (type == "array") for (i in 0 until (v as JSONArray).length()) o.getJSONObject("items").let { item ->
            if (item.getString("type") == "object") check(item, v.optJSONObject(i) ?: throw Refused("$name: number ${i + 1} is not a set of fields."), " in number ${i + 1} of $name") else fits(item, v.get(i), "$name, number ${i + 1}:") }
    }
}
