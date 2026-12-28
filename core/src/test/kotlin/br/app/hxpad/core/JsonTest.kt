package br.app.hxpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonTest {
    @Test fun `objects, arrays, numbers, strings and the three words are read`() {
        @Suppress("UNCHECKED_CAST")
        val v = Json.parse("""{"a": [1, -2.5e1, true, false, null], "b": {"c": "x\ny \"q\" é"}, "d": []}""") as Map<String, Any?>
        assertEquals(listOf(1.0, -25.0, true, false, null), v["a"])
        assertEquals("x\ny \"q\" é", (v["b"] as Map<*, *>)["c"])
        assertEquals(emptyList<Any?>(), v["d"])
    }

    @Test fun `what is not JSON is refused, with where`() {
        for (bad in listOf("", "{", "[1,]", "{\"a\" 1}", "[1] x", "tru", "\"open"))
            assertTrue(bad, runCatching { Json.parse(bad) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun `a value nested without end is refused as any other that does not read`() =
        assertTrue(runCatching { Json.parse("[".repeat(1_000_000)) }.exceptionOrNull() is IllegalArgumentException)
}
