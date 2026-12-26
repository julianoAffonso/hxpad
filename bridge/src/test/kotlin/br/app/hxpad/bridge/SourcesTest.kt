package br.app.hxpad.bridge

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.DataInputStream
import java.io.File
import java.util.zip.ZipFile

/**
 * bridge/sources.txt names every file of core the program uses, and no other: by it a new version of the Bridge is told to
 * people only when the Bridge changed (tools/bridge_version.py). The simulated unit of `--fake` is a trial's, and does not count.
 */
class SourcesTest {
    /** The classes a class names, and the source file it came from. */
    private fun read(from: DataInputStream): Pair<Set<String>, String?> {
        from.skipBytes(8)
        val texts = HashMap<Int, String>(); val names = ArrayList<Int>()
        var i = 1
        val n = from.readUnsignedShort()
        while (i < n) {
            when (val tag = from.readUnsignedByte()) {
                1 -> texts[i] = from.readUTF()
                3, 4, 9, 10, 11, 12, 17, 18 -> from.skipBytes(4)
                5, 6 -> { from.skipBytes(8); i++ }
                7 -> names += from.readUnsignedShort()
                8, 16, 19, 20 -> from.skipBytes(2)
                15 -> from.skipBytes(3)
                else -> error("constant $tag")
            }
            i++
        }
        return names.mapNotNull { texts[it] }.toSet() to texts.values.firstOrNull { it.endsWith(".kt") && '/' !in it }
    }

    private fun classes(of: Class<*>): Map<String, Pair<Set<String>, String?>> {
        val place = File(of.protectionDomain.codeSource.location.toURI())
        return if (place.isDirectory) place.walkTopDown().filter { it.extension == "class" }.associate { it.relativeTo(place).invariantSeparatorsPath.removeSuffix(".class") to it.inputStream().buffered().use { s -> read(DataInputStream(s)) } }
        else ZipFile(place).use { z -> z.entries().asSequence().filter { it.name.endsWith(".class") }.associate { it.name.removeSuffix(".class") to z.getInputStream(it).buffered().use { s -> read(DataInputStream(s)) } } }
    }

    @Test fun theListIsWhatTheProgramUses() {
        val core = classes(br.app.hxpad.core.BridgeWire::class.java)
        val seen = HashSet<String>()
        val left = ArrayDeque(classes(BridgeCommand::class.java).values.flatMap { it.first })
        while (left.isNotEmpty()) left.removeLast().let { c -> core[c]?.takeIf { seen.add(c) }?.let { left += it.first } }
        val used = seen.mapNotNull { core[it]!!.second }.toSortedSet()
        val listed = File("sources.txt").readLines().filter { it.startsWith("core/") }.map { it.substringAfterLast('/') }.toSortedSet()
        assertEquals("bridge/sources.txt is to name these files of core", used.joinToString("\n"), listed.joinToString("\n"))
    }
}
