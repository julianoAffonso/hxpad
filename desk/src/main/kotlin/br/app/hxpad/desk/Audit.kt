package br.app.hxpad.desk

import br.app.hxpad.core.Preset
import br.app.hxpad.core.Session
import java.io.File

/**
 * `audit DIR`: every stored preset against its backup file (NNN.hxp, the slot's number) by what a player set, not byte by byte.
 * It only reads. A slot with no file has nothing to be compared with: it is counted apart, never as one that differs.
 */
internal object Audit {
    /** 0: every slot that has a file is as its file; 1: some differ; 2: the folder has no backup file, and nothing was compared. */
    fun run(s: Session, folder: File): Int {
        val names = s.presetNames()
        fun file(n: Int) = File(folder, "%03d.hxp".format(n))
        if (names.indices.none { file(it).isFile }) {
            println("no backup files in $folder: they must be named by the slot's number, 000.hxp to %03d.hxp; nothing was compared".format(names.size - 1))
            return 2
        }
        var same = 0; var exact = 0; var differ = 0; var missing = 0; var blank = 0
        for (n in names.indices) {
            val f = file(n)
            val raw = s.stored(n)
            if (!f.isFile) {
                val blocks = raw?.let { Preset.decode(it).blocks.size } ?: 0
                if (blocks == 0) blank++ else missing++
                println("%03d \"%s\": no backup file; %s".format(n, names[n], if (raw == null) "no document on the unit" else "$blocks blocks on the unit"))
                continue
            }
            if (raw == null) { differ++; println("%03d \"%s\": NO DOCUMENT on the unit".format(n, names[n])); continue }
            val kept = f.readBytes()
            if (raw.contentEquals(kept)) { exact++; same++; continue }
            val bad = differences(Preset.decode(raw), Preset.decode(kept))
            if (bad.isEmpty()) same++ else { differ++; println("%03d \"%s\": %s".format(n, names[n], bad.joinToString(", "))) }
        }
        println("$same of ${names.size} slots as their backup files in everything a player set ($exact of them byte for byte); $differ differ; " +
            "${missing + blank} without a backup file ($blank of them empty on the unit)")
        return if (differ == 0) 0 else 1
    }

    private fun differences(got: Preset, want: Preset): List<String> {
        val bad = ArrayList<String>()
        // a firmware that adds knobs to a model gives them their defaults on load: the file's values lead the unit's
        fun same(a: Preset.Block, b: Preset.Block) = a.row == b.row && a.column == b.column && a.model == b.model &&
            a.secondModel == b.secondModel && a.on == b.on && a.values.take(b.values.size) == b.values && a.second.take(b.second.size) == b.second
        if (got.blocks.size != want.blocks.size || got.blocks.zip(want.blocks).any { !same(it.first, it.second) }) bad += "blocks"
        // the order under a footswitch and the numbers of the controllers are the unit's bookkeeping, but for the first, which names the footswitch
        fun switches(p: Preset) = p.switches.map { it.copy(label = "", place = minOf(it.place, 1)) }.toSet()
        fun assigned(p: Preset) = p.controllers.map { c -> c.copy(index = 0) to (0 until p.snapshots.size).map { p.snapshotValue(it, c.index) }.takeIf { c.source !in 1..2 && !c.bypass } }.toSet()
        if (switches(got) != switches(want)) bad += "footswitches"
        if (assigned(got) != assigned(want)) bad += "controllers"
        if (got.commands != want.commands) bad += "commands"
        if (got.snapshots.map { it.name to it.colour } != want.snapshots.map { it.name to it.colour }) bad += "snapshot names"
        for (i in want.snapshots.indices) if (want.snapshots[i].valid) {
            if (!got.snapshots[i].valid) bad += "snapshot ${i + 1} not visited"
            if (got.heardStates(i) != want.heardStates(i)) bad += "snapshot ${i + 1} states"
        }
        if (got.inputSource != want.inputSource || got.tempo != want.tempo) bad += "input ${got.inputSource}/${want.inputSource} tempo ${got.tempo}/${want.tempo}"
        for (c in listOf(Preset.SPLIT, Preset.MERGE)) if (got.routing(c) != want.routing(c)) bad += "routing $c"
        return bad
    }
}
