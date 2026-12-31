package br.app.hxpad

import br.app.hxpad.core.FakeUnit
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset

/**
 * "Try without a unit": the unit the tests are run on (core's FakeUnit), given to the app in an HX Stomp's place. It answers
 * as that file's author understands a unit to answer, on this device alone: no USB, no network, no file. It is Line 6's
 * firmware it plays, with every model of the catalog, every Global Setting at the value the catalog starts it at, and the
 * repository's sample preset in the first slot; the other slots are empty.
 *
 * It makes no sound, and it is simpler than a unit where FakeUnit says it is.
 */
object Demo {
    /** the DSP an empty preset takes on a unit, hundredths of a per cent */
    private const val BASE = 1800
    /** the IR block that takes one of the two places for IRs; the other two take both (a unit, 28/12/2026) */
    private const val IR_1024 = 149

    /** A few copies as if things had been replaced, so that the screen of them can be seen and tried. */
    internal fun copies(kept: Kept) {
        kept.folder().deleteRecursively()
        val sample = FakeUnit.sample()
        val day = 86_400_000L
        val ir = ByteArray(8192) { i -> if (i % 4 == 3) 0x3c else 0 }
        listOf(Triple(Kept.PRESET, 12, "Clean Verb"), Triple(Kept.EDITS, 3, "Solo Lead"), Triple(Kept.IR, 5, "Cab 4x12")).forEachIndexed { n, (kind, at, name) ->
            val file = if (kind == Kept.IR) kept.write(kind, at, name, "wav", br.app.hxpad.core.Wav.file(ir)) else kept.write(kind, at, name, "hxp", sample.encode())
            file.setLastModified(System.currentTimeMillis() - (n + 1) * day)
        }
    }

    fun unit(catalog: Catalog, settings: List<Settings.Def>): FakeUnit {
        val unit = FakeUnit()
        val sample = FakeUnit.sample()
        for ((id, m) in catalog.blocks) {
            val values = m.knobs.map { k ->
                when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
            // as many as a unit sends, or the app cannot put names on them (core's Firmware.values): a cab of the new kind keeps
            // no IrData, one of the old kind keeps its microphone after its knobs, and a looper keeps its first four
            unit.models[id] = when {
                m.category == "cab_ir_interp" && m.knobs.lastOrNull()?.id == "IrData" -> values.dropLast(1)
                m.category == "cab" -> values + Mp.Int(0)
                m.category == "looper" -> values.take(br.app.hxpad.core.Firmware.values(m.category, m.knobs.map { it.id }, 0))
                else -> values
            }
        }
        for ((id, m) in catalog.blocks) br.app.hxpad.core.jacks(m.symbol).takeIf { it.isNotEmpty() }?.let { unit.jacks[id] = it }
        // the sample's own models with as many values as the sample holds
        for (b in sample.blocks) {
            if (b.model !in unit.models) unit.models[b.model] = b.values
            if (b.secondModel >= 0 && b.secondModel !in unit.models) unit.models[b.secondModel] = b.second
        }
        for (d in settings) if (d.id !in unit.globals) unit.globals[d.id] = when (d.type) {
            "bool" -> Mp.Bool((d.default ?: 0f) != 0f)
            "float" -> Mp.F32(d.default ?: d.min ?: 0f)
            else -> Mp.Int((d.default ?: d.options.firstOrNull()?.first?.toFloat() ?: d.min ?: 0f).toLong())
        }
        unit.irTakes = { m -> when (catalog[m]?.category) { "cab_ir_interp" -> 1; "ir" -> if (m == IR_1024) 1 else 2; else -> 0 } }
        unit.cost = { p -> BASE + p.blocks.sumOf { b -> (catalog[b.model]?.cost ?: 0) + (if (b.secondModel >= 0) catalog[b.secondModel]?.cost ?: 0 else 0) } }
        // a new position of a unit holds an empty preset, not nothing
        val blank = FakeUnit.empty()
        for (i in unit.stored.indices) unit.store(i, br.app.hxpad.core.HxbRestore.NEW, blank)
        unit.store(0, NAME, sample)
        unit.buffer = sample
        unit.bufferName = NAME
        return unit
    }

    /**
     * A few presets more for "Try without a unit", of different volumes and one with snapshots, so that "Match volumes" has
     * something to show. They are in no test's unit.
     */
    fun more(unit: FakeUnit) {
        var sample = FakeUnit.sample()
        // the footswitch of the sample's that moves a path's level would leave each of these as it is
        sample = sample.withController(Preset.MERGE, 2, 0, Mp.F32(0f), Mp.F32(0f), Mp.F32(0f), "").withNewSnapshots()
        fun at(a: Float, b: Float) = sample.withPathValue(Preset.MERGE, 0, Mp.F32(a)).withPathValue(Preset.MERGE, 2, Mp.F32(b))
        unit.store(1, "Fingerpicking", at(-6f, -2f))
        unit.store(2, "Twelve strings", at(3f, 1f))
        var three = at(-2f, -1f)
        listOf("Acoustic", "Electric", "Solo").forEachIndexed { n, name -> three = three.withSnapshotVisited(n).withSnapshotName(n, name) }
        unit.store(3, "Acoustic+Electric", three)
        // one whose reverb, after the mixer, keeps L and R from being set one by one, and one that is as loud as the first already
        unit.store(4, "Wide pad", at(-3f, -3f).withRoutingPosition(Preset.MERGE, 8))
        unit.store(5, "Strumming", sample)
    }

    /** one instrument in, a crossover, its highs on the Main L and its lows on the Main R */
    const val NAME = "Acoustic + Bass"
}
