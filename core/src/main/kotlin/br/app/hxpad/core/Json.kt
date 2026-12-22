package br.app.hxpad.core

/** A small JSON reader: maps as Map<String, Any?>, arrays as List<Any?>, numbers as Double, and true, false, null. */
object Json {
    fun parse(text: String): Any? = Reader(text).run {
        // a text cut short (a download that stopped) ends inside a value: said as that, with where, not as an index out of range
        try { val v = value(); skip(); if (at != s.length) fail("text after the value"); v }
        catch (e: IndexOutOfBoundsException) { fail("the text ends inside a value") }
        catch (e: NumberFormatException) { fail("not a number") }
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
