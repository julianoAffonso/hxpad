package br.app.hxpad.core

/** A small JSON reader: maps as Map<String, Any?>, arrays as List<Any?>, numbers as Double, and true, false, null. And its writer. */
object Json {
    /**
     * A value as JSON text, numbers as HX Edit writes its own: a whole one without a point, whatever it is a value of; any
     * other by the text that reads back as the same number.
     */
    fun write(v: Any?): String = StringBuilder().also { write(v, it) }.toString()

    private fun write(v: Any?, out: StringBuilder) {
        when (v) {
            null -> out.append("null")
            is Boolean -> out.append(v)
            is Double -> out.append(if (!v.isFinite()) "0" else if (v == Math.rint(v) && Math.abs(v) < 1e15) v.toLong().toString() else v.toString())
            is Float -> write(v.toDouble(), out)
            is Number -> out.append(v.toLong())
            is String -> { out.append('"'); for (c in v) when { c == '"' || c == '\\' -> out.append('\\').append(c); c < ' ' -> out.append("\\u%04x".format(c.code)); else -> out.append(c) }; out.append('"') }
            is Map<*, *> -> { out.append('{'); var first = true; for ((k, x) in v) { if (!first) out.append(','); first = false; write(k.toString(), out); out.append(':'); write(x, out) }; out.append('}') }
            is Iterable<*> -> { out.append('['); var first = true; for (x in v) { if (!first) out.append(','); first = false; write(x, out) }; out.append(']') }
            else -> write(v.toString(), out)
        }
    }

    fun parse(text: String): Any? = Reader(text).run {
        // a text cut short (a download that stopped) ends inside a value: said as that, with where, not as an index out of range
        try { val v = value(); skip(); if (at != s.length) fail("text after the value"); v }
        catch (e: IndexOutOfBoundsException) { fail("the text ends inside a value") }
        catch (e: NumberFormatException) { fail("not a number") }
        // a file made to be refused, or broken: a value in a value in a value, deeper than any real one goes
        catch (e: StackOverflowError) { fail("nested too deep") }
    }

    private class Reader(val s: String) {
        var at = 0
        fun fail(why: String): Nothing = throw IllegalArgumentException("JSON, character $at: $why")
        fun skip() { while (at < s.length && s[at].isWhitespace()) at++ }

        fun value(): Any? {
            skip()
            if (at >= s.length) fail("the text ends")
            return when (val c = s[at]) {
                '{' -> { at++; val m = LinkedHashMap<String, Any?>(); skip()
                    if (s[at] == '}') { at++; return m }
                    while (true) { skip(); val k = string(); skip(); if (s[at++] != ':') fail("no colon"); m[k] = value(); skip()
                        when (s[at++]) { ',' -> {}; '}' -> return m; else -> fail("no comma") } } }
                '[' -> { at++; val l = ArrayList<Any?>(); skip()
                    if (s[at] == ']') { at++; return l }
                    while (true) { l += value(); skip(); when (s[at++]) { ',' -> {}; ']' -> return l; else -> fail("no comma") } } }
                '"' -> string()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c.isDigit() || c == 'N' || c == 'I') number() else fail("unexpected '$c'")
            }
        }

        fun word(w: String, v: Any?): Any? { if (!s.startsWith(w, at)) fail("unexpected text"); at += w.length; return v }

        fun number(): Double {
            val from = at
            // Python's json writes NaN, Infinity and -Infinity; none is a number a model may hold, and the caller refuses them
            for (w in listOf("NaN", "Infinity", "-Infinity")) if (s.startsWith(w, at)) { at += w.length; return w.toDouble() }
            while (at < s.length && (s[at].isDigit() || s[at] in "+-.eE")) at++
            return s.substring(from, at).toDoubleOrNull() ?: fail("not a number")
        }

        fun string(): String {
            if (s[at++] != '"') fail("no string")
            val b = StringBuilder()
            while (true) {
                val c = s[at++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> when (val e = s[at++]) {
                        'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r'); 'b' -> b.append('\b'); 'f' -> b.append('\u000c')
                        'u' -> { b.append(s.substring(at, at + 4).toInt(16).toChar()); at += 4 }
                        else -> b.append(e)
                    }
                    else -> b.append(c)
                }
            }
        }
    }
}
