package br.app.hxpad.core

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The arithmetic of "Match volumes": what is heard of a preset, how much its final volume has to change to sound like another,
 * which value of the document that volume is, and the document with it. Nothing here talks to a unit.
 *
 * Only a final volume is ever changed: the mixer's two path levels where the two paths come out apart, else the output block's
 * level. Both are after everything that shapes the sound, so a change of x dB is x dB of loudness.
 */
object Equalize {
    /** what no change may take the loudest sample past, dBFS */
    const val CEILING = -1.0
    /** with no preset to follow: the loudest sample stays this far down, and nothing is louder than [SAFE_LOUDNESS] */
    const val SAFE_PEAK = -6.0
    const val SAFE_LOUDNESS = -18.0
    const val SOLO_DB = 3
    const val MOST_SOLO = 9
    /** how far from what was meant a second measurement may come out: the app takes that for equal, so a preset already this
     *  near its goal (with no solo to raise) is not written */
    const val TOLERANCE = 1.0
    /** a change smaller than this is none */
    const val NOTHING = 0.05

    /** One output (or both together) as measured: loudness in LUFS, NaN when nothing came out, and the highest sample in dBFS. */
    data class Side(val loudness: Double, val peak: Double) {
        val silent get() = loudness.isNaN()
    }

    data class Heard(val left: Side, val right: Side, val both: Side) {
        companion object {
            /** [louder]: how many dB the real playing is above the signal that was played (see [signals]). */
            fun of(audio: Audio, louder: Double = 0.0): Heard {
                fun side(a: Audio): Side {
                    val peak = a.channels.maxOf { c -> c.maxOfOrNull { abs(it) } ?: 0f }
                    val loud = if (peak <= 0f) Double.NaN else Profile.loudness(a)
                    return Side(loud + louder, if (peak <= 0f) -200.0 else 20 * log10(peak.toDouble()) + louder)
                }
                val both = side(audio)
                // what leaks into a side that the preset does not use is not a side of it
                fun one(c: FloatArray) = side(Audio(listOf(c))).let { if (!it.silent && !both.silent && it.loudness < both.loudness - LEAK) it.copy(loudness = Double.NaN) else it }
                return Heard(one(audio.channels.first()), one(audio.channels.last()), both)
            }
            private const val LEAK = 40.0
        }
    }

    /** What the outputs are to sound like. */
    data class Goal(val left: Double, val right: Double, val both: Double)

    /** The goal that a preset sets: a side it does not use asks of the others what its other side does. */
    fun goal(of: Heard) = Goal(if (of.left.silent) of.right.loudness else of.left.loudness, if (of.right.silent) of.left.loudness else of.right.loudness, of.both.loudness)

    /** With no preset to follow: the loudest that leaves every one of [lines] (what is heard, and how far above the rest it is to be) with room to spare. */
    fun safe(lines: List<Pair<Heard, Int>>): Goal {
        fun of(side: (Heard) -> Side): Double = lines.mapNotNull { (h, boost) -> side(h).takeIf { !it.silent }?.let { it.loudness + (SAFE_PEAK - it.peak) - boost } }
            .minOrNull()?.coerceAtMost(SAFE_LOUDNESS)?.let { Math.floor(it * 10) / 10 } ?: SAFE_LOUDNESS
        return Goal(of { it.left }, of { it.right }, of { it.both })
    }

    enum class Limit {
        /** a louder one would distort */
        CLIP,
        /** the knob is at its end */
        TOP, BOTTOM,
    }

    /** By how many dB a level is to change; [wanted]: what reaching the goal would take. */
    data class Change(val db: Double, val wanted: Double, val limit: Limit? = null)

    /** The change of a level at [level] (from [min] to [max]) that brings [side] to [goal] plus [boost], without distorting. */
    fun change(side: Side, goal: Double, boost: Int, level: Float, min: Float, max: Float): Change {
        if (side.silent || goal.isNaN()) return Change(0.0, 0.0)
        val wanted = goal + boost - side.loudness
        var db = Math.round(wanted * 10) / 10.0
        var limit: Limit? = null
        val room = Math.floor((CEILING - side.peak) * 10) / 10
        // a rise past the room there is stops at it; one that distorts already is brought down into it
        if (db > room) {
            val held = if (side.peak > 0) room else maxOf(room, minOf(db, 0.0))
            if (held < db) { db = held; limit = Limit.CLIP }
        }
        if (level + db > max) { db = (max - level).toDouble(); limit = Limit.TOP }
        if (level + db < min) { db = (min - level).toDouble(); limit = Limit.BOTTOM }
        if (abs(db) < NOTHING) db = 0.0
        return Change(db, wanted, limit)
    }

    // ---- which value of the document

    /** A value of the document: a cell of the grid and its index there. */
    data class Level(val cell: Int, val index: Int)

    val OUTPUT = Level(9, 1)
    private val PATH_A = Level(Preset.MERGE, 0)
    private val PATH_B = Level(Preset.MERGE, 2)

    /** Why the two outputs of a preset cannot be set one by one. */
    enum class Joined {
        /** nothing on a second path */
        ONE_PATH,
        /** the second path goes out by the Send, which is not measured */
        SEND,
        /** the mixer does not put one path all to one side and the other all to the other */
        MIXED,
        /** something after the mixer carries sound from one side to the other, or does not act in proportion to the level */
        AFTER,
    }

    /** The mixer levels that set the left and the right output of [p]; or why there are none. */
    class Apart(val left: Level?, val right: Level?, val why: Joined?) {
        val apart get() = left != null
    }

    /** Whether a block keeps L and R apart and does to each the same at any level: a stereo EQ, a stereo gain or volume. */
    fun keepsSides(category: String?, symbol: String?) = symbol != null &&
        (category == "eq" && symbol.endsWith("Stereo") && "AcousGtrSim" !in symbol || symbol == "HD2_VolPanGainStereo" || symbol == "HD2_VolPanVolStereo")

    /** Off in every snapshot of [p], with no footswitch, pedal or MIDI that turns it on. */
    private fun neverOn(p: Preset, b: Preset.Block) = !b.on && lines(p).none { it != p.snapshot && p.snapshotStates(it).getOrElse(b.cell) { false } } &&
        p.bypassSwitch(b.cell) < 0 && p.controllers.none { it.bypass && it.cell == b.cell && it.source != Preset.SNAPSHOT_SOURCE }

    /** [keeps]: whether a model keeps the sides apart ([keepsSides]). */
    fun apart(p: Preset, keeps: (Int) -> Boolean): Apart {
        fun no(why: Joined) = Apart(null, null, why)
        if (p.blocks.none { it.row == 1 }) return no(Joined.ONE_PATH)
        if (p.ownSend) return no(Joined.SEND)
        val mixer = p.routing(Preset.MERGE)?.values ?: return no(Joined.ONE_PATH)
        val a = (mixer.getOrNull(1) as? Mp.F32)?.value ?: return no(Joined.MIXED)
        val b = (mixer.getOrNull(3) as? Mp.F32)?.value ?: return no(Joined.MIXED)
        val straight = a <= ENDS && b >= 1 - ENDS
        if (!straight && !(a >= 1 - ENDS && b <= ENDS)) return no(Joined.MIXED)
        val join = p.routingPosition(Preset.MERGE)
        if (p.blocks.any { it.row == 0 && it.cell >= join && !keeps(it.model) && !neverOn(p, it) }) return no(Joined.AFTER)
        return if (straight) Apart(PATH_A, PATH_B, null) else Apart(PATH_B, PATH_A, null)
    }
    private const val ENDS = 0.05f

    /** What moves [level] other than the snapshots: the source of its controller (1, 2 a pedal, 3 to 7 a footswitch, 8 a MIDI CC), or null. */
    fun held(p: Preset, level: Level): Int? = p.controllers.firstOrNull { !it.bypass && it.cell == level.cell && it.param == level.index && it.part == 0 && it.source != Preset.SNAPSHOT_SOURCE }?.source

    private fun bySnapshots(p: Preset, level: Level) = p.controllers.firstOrNull { !it.bypass && it.cell == level.cell && it.param == level.index && it.part == 0 && it.source == Preset.SNAPSHOT_SOURCE }

    /** The snapshots of [p] that are lines of their own: those saved, when there are two or more; else the one it opens on. */
    fun lines(p: Preset): List<Int> {
        val saved = p.snapshots.indices.filter { p.snapshots[it].valid || it == p.snapshot }
        return if (saved.size > 1) saved else listOf(p.snapshot)
    }

    /** The value [level] has in that snapshot, as the preset is stored; null where the preset has no such value. */
    fun level(p: Preset, level: Level, snapshot: Int): Float? {
        val c = bySnapshots(p, level)
        val kept = if (c != null && snapshot != p.snapshot && p.snapshots.getOrNull(snapshot)?.valid == true) p.snapshotValue(snapshot, c.index)?.first else null
        return ((kept ?: p.pathValues(level.cell).getOrNull(level.index)) as? Mp.F32)?.value
    }

    /** Whether [values] (by snapshot) can be one value of the preset's, with nothing assigned. */
    fun oneValue(p: Preset, level: Level, values: Map<Int, Float>) = bySnapshots(p, level) == null && values.values.let { v -> v.all { abs(it - v.first()) < NOTHING } }

    /**
     * [p] with [level] at [values], by snapshot. Where they differ, or the snapshots move it already, it is given to the
     * snapshot control (from [min] to [max]); a snapshot that is no line of its own has what the one that opens has, or keeps
     * what it had. Throws [ProtocolException] where the preset has no room for one more assignment.
     */
    fun with(p: Preset, level: Level, values: Map<Int, Float>, min: Float, max: Float): Preset {
        val open = values[p.snapshot] ?: values.values.first()
        if (oneValue(p, level, values)) return p.withPathValue(level.cell, level.index, Mp.F32(open))
        val had = bySnapshots(p, level)
        var q = if (had != null) p else p.withController(level.cell, level.index, Preset.SNAPSHOT_SOURCE, Mp.F32(min), Mp.F32(max), p.pathValues(level.cell)[level.index], "Level")
        val number = bySnapshots(q, level)!!.index
        for (n in q.snapshots.indices) {
            val v = values[n] ?: if (had == null) open else continue
            if (q.snapshotValue(n, number) != null) q = q.withSnapshotValue(n, number, Mp.F32(v))
        }
        return q.withPathValue(level.cell, level.index, Mp.F32(open))
    }

    // ---- what is played

    /** What each instrument's presets are played, and how many dB under the real playing that is ([Heard.of]). */
    class Signals(val of: Map<Int, FloatArray>, val louder: Double)

    /**
     * [takes]: each instrument's recorded dry playing, null for one never read, which gets [made] as loud as the average of
     * those that were. The signals keep how loud each instrument is beside the others: where they would pass what is ever
     * played into the unit ([DrySignal.PEAK]) all come down together, and the last thousandth of the loudest samples is cut.
     */
    fun signals(takes: Map<Int, FloatArray?>, made: FloatArray): Signals {
        fun loud(x: FloatArray) = Profile.loudness(Audio(listOf(x)))
        val read = takes.values.filterNotNull().map(::loud).filter { !it.isNaN() }
        val other = if (read.isEmpty()) made else { val g = 10.0.pow((read.average() - loud(made)) / 20).toFloat(); FloatArray(made.size) { made[it] * g } }
        val all = takes.mapValues { it.value ?: other }
        val top = all.values.maxOfOrNull { x -> FloatArray(x.size) { abs(x[it]) }.also { it.sort() }.let { it[((it.size - 1) * 0.999).roundToInt()] } } ?: 0f
        val g = if (top > DrySignal.PEAK) DrySignal.PEAK / top else 1f
        val fade = Audio.RATE / 100
        return Signals(all.mapValues { (_, x) -> FloatArray(x.size) { i -> (x[i] * g).coerceIn(-DrySignal.PEAK, DrySignal.PEAK) * minOf(1f, i.toFloat() / fade, (x.size - 1 - i).toFloat() / fade) } }, -20 * log10(g.toDouble()))
    }
}
