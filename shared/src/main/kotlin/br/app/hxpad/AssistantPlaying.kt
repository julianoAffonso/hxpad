package br.app.hxpad

import br.app.hxpad.core.Firmware
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * What an assistant may do with the open preset beyond its blocks and their values: its tempo, its footswitches, what moves
 * its values and its Command Center. All of it goes by the calls the screens use, with the same limits as theirs.
 */
internal class AssistantPlaying(private val on: AssistantTools, private val model: HxViewModel) {
    val tools = listOf(
        Tool("set_tempo", "Set the tempo", "The tempo of the open preset in beats per minute, which synced delays and modulations follow. Not undone by undo: set the " +
            "former one again (it is returned as before). Kept in the preset by save_preset. Refused when the unit is set to one tempo for every preset.",
            Tool.Kind.EDIT, Takes().preset().number("bpm", "${TapTempo.LOW.toInt()} to ${TapTempo.HIGH.toInt()}")) { a ->
            val bpm = a.getDouble("bpm").toFloat()
            if (bpm !in TapTempo.LOW..TapTempo.HIGH) throw Refused("The tempo goes from ${TapTempo.LOW.toInt()} to ${TapTempo.HIGH.toInt()}.")
            var before: Float? = null
            on.edit(a, { s ->
                if (s.tempoGlobal) throw Refused("This unit uses one tempo for every preset (Global Settings, Tempo Select), so it is not changed as part of one preset.")
                before = s.tempo
                model.setTempo(bpm)
            }) { s -> s.tempo?.let { kotlin.math.abs(it - bpm) < 0.06f } == true }.put("bpm", on.number(bpm)).also { o -> before?.let { o.put("before", on.number(it)) } }
        },
        Tool("set_footswitch", "Give a block's on/off to a footswitch", "Which footswitch turns a block of the open preset on and off (footswitch 1 to 5, 0 takes it away), " +
            "momentary or not, and the footswitch's own name and colour on the unit; or, with held_footswitch, the footswitch that does it when held (a customised firmware; 0 takes it away). " +
            "One of footswitch or held_footswitch. A footswitch already doing something else keeps it too; the reply says what else it does.",
            Tool.Kind.EDIT, Takes().preset().text("block", 8, "A1 to A8 or B1 to B8").whole("footswitch", 0..5, "1 to 5; 0 for none", must = false)
                .whole("held_footswitch", 0..5, "1 to 5: holding it turns the block on and off; 0 for none", must = false)
                .yes("momentary", "On only while the foot is on it", must = false).text("label", LABEL, "The footswitch's own name, up to $LABEL characters; empty lets what it does name it", must = false)
                .one("color", Preset.COLOURS, "The footswitch's colour; Auto is the block's kind's", must = false)) { a -> footswitch(a) },
        Tool("set_controller", "Set what moves a value", "What moves one value of a block, or of the input, output, split or mixer, in the open preset: an expression pedal (exp1, exp2), " +
            "a footswitch (fs1 to fs5), a footswitch held (held_fs1 to held_fs5, a customised firmware), a MIDI CC (midi_cc with cc), or none, which takes away whatever moves it. " +
            "min and max are the two ends, typed as in set_values; without them the ones it has, or the whole run of the value. A MIDI CC and an on/off take none. " +
            "Snapshot values are set_snapshot_values. What moved the value before is replaced, and the reply says what it was.",
            Tool.Kind.EDIT, Takes().preset().text("block", 8, "A1 to A8, B1 to B8, input, output, split or mixer").text("knob", 40, "The value's name, or #n, as get_preset gives it")
                .one("source", SOURCE_NAMES, "What moves it").value("min", "The end at the pedal's heel, or footswitch dim", must = false).value("max", "The end at the toe, or footswitch lit", must = false)
                .whole("cc", 1..127, "The MIDI CC, with source midi_cc", must = false)
                .text("label", LABEL, "With fs1 to fs5: the footswitch's own name", must = false).one("color", Preset.COLOURS, "With fs1 to fs5: its colour", must = false)) { a -> controller(a) },
        Tool("set_commands", "Set the Command Center", "What the open preset sends from the Command Center: slots instant_1 to instant_6 (as the preset loads), fs1 to fs5 (at a press), " +
            "exp1 and exp2 (as the pedal moves). Give commands, each a slot with a command and its values (those not given stay, or start as the unit starts them), " +
            "or with copy_from another slot; command None clears the slot. Or every_slot: clear empties all, copy keeps all of them in the app, paste puts the kept ones in the open preset (also one copied in another preset). " +
            "The kinds and values of each slot are told in the refusal of a wrong one. Nothing is sent to MIDI until the preset or the foot does it.",
            Tool.Kind.EDIT, Takes().preset().each("commands", Commands.SLOTS, Takes().one("slot", SLOTS, "Which slot")
                .text("command", 20, "The kind, e.g. MIDI CC, CC Toggle, Bank/Prog, Note On, MMC, Hotkey, Preset, Snapshot, Looper, None", must = false)
                .one("copy_from", SLOTS, "Copy that slot's command", must = false)
                .each("values", 6, Takes().text("field", 20, "The value's name, e.g. CC #, MIDI Channel, Program").value("value", "A number, or one of its names"), "The command's values", must = false),
                "One entry for each slot to change", must = false)
                .one("every_slot", listOf("clear", "copy", "paste"), "All slots at once", must = false)) { a -> commands(a) },
    )

    private fun block(s: UiState, cell: Int) = on.taken(s, cell)

    /** The settings of the unit a held footswitch is worked out from, read from it now; empty on a firmware without them. */
    internal fun holds(): Holds {
        val wanted = (1..5).map(Holds::holdId) + (3..10).mapNotNull(Holds::functionId)
        val there = model.settingDefs.map { it.id }.filter { it in wanted }
        if (there.isNotEmpty()) on.store.onUnit(false) { s -> model.readSettings(s, there) }
        return Holds(model.settingDefs, on.st)
    }

    /** The held footswitch's way to a preset's block or value: by the footswitch it acts as, set up already. */
    private fun heldCc(h: Holds, n: Int): Int {
        if (!h.writable) throw Refused("This firmware has no held footswitches an app can give a job to (only a customised one with the long press does).")
        val p = h.perPreset(n, 6..10) ?: throw Refused("This unit cannot leave a hold of FS$n to each preset.")
        if (p.changes.isNotEmpty()) throw Refused("Nothing was done: holding FS$n does something for every preset now. First call set_footswitch_hold with footswitch $n and function \"per preset\" (the person is asked), then ask again.")
        return Holds.cc(p.via!!)
    }

    /** What footswitch [n] does in the open preset besides [but]. */
    private fun alsoOn(n: Int, but: Int): JSONObject? {
        val s = on.st
        val blocks = s.switches.filter { it.switch == n - 1 && it.kind == 1 && it.cell != but }.map { on.place(it.cell) }
        val values = s.controllers.filter { !it.bypass && it.source == n + 2 }.map { on.place(it.cell) }.distinct()
        val cmd = s.commands.getOrNull(n + 5)?.takeIf { it.type != 0 }
        if (blocks.isEmpty() && values.isEmpty() && cmd == null) return null
        return JSONObject().apply {
            if (blocks.isNotEmpty()) put("turns_on_and_off", JSONArray(blocks))
            if (values.isNotEmpty()) put("changes_values_of", JSONArray(values))
            cmd?.let { put("sends", Commands.name(it.type)) }
        }
    }

    private fun takenNote(h: Holds, n: Int) = h.taken(n)?.let { "FS$n has the unit-wide function $it, so what a preset gives it does nothing until that is changed on the unit." }

    private fun label(a: JSONObject): String? = if (!a.has("label")) null else AssistantStore.plain(a.getString("label"), LABEL)

    private fun look(a: JSONObject, s: UiState, switch: Int): Pair<String, Int>? {
        if (!a.has("label") && !a.has("color")) return null
        val now = s.switches.firstOrNull { it.switch == switch }
        return (label(a) ?: now?.custom.orEmpty().trim()) to if (a.has("color")) Preset.COLOURS.indexOf(a.getString("color")) else now?.colour ?: 0
    }

    private fun footswitch(a: JSONObject): JSONObject {
        val cell = on.cellOf(a.getString("block"))
        val held = a.has("held_footswitch")
        if (held == a.has("footswitch")) throw Refused("Give one of footswitch or held_footswitch.")
        return if (held) heldFootswitch(a, cell) else pressedFootswitch(a, cell)
    }

    private fun pressedFootswitch(a: JSONObject, cell: Int): JSONObject {
        val n = on.whole(a, "footswitch")
        if (n == 0 && (a.has("momentary") || a.has("label") || a.has("color"))) throw Refused("With footswitch 0 there is nothing to name, colour or make momentary.")
        on.openAs(a, on.ready(edit = true))
        val h = holds()
        var before = 0
        var wanted: Pair<String, Int>? = null
        var momentary = false
        val out = on.edit(a, { s ->
            block(s, cell)
            val now = s.switches.firstOrNull { it.kind == 1 && it.cell == cell }
            before = (now?.switch ?: -1) + 1
            momentary = if (a.has("momentary")) a.getBoolean("momentary") else now?.momentary == true && n > 0
            wanted = if (n == 0) null else look(a, s, n - 1)
            val there = s.switches.firstOrNull { it.switch == n - 1 }
            if (before == n && (n == 0 || momentary == now?.momentary && (wanted == null || wanted == there?.custom?.trim().orEmpty() to (there?.colour ?: 0))))
                throw Refused("It is like that already: nothing was written.")
            model.setBypassSwitch(cell, n - 1, momentary && n > 0, wanted)
        }) { s ->
            val now = s.switches.firstOrNull { it.kind == 1 && it.cell == cell }
            val there = s.switches.firstOrNull { it.switch == n - 1 }
            if (n == 0) now == null else now?.switch == n - 1 && now.momentary == momentary &&
                (wanted == null || there != null && there.custom.trim() == wanted!!.first && there.colour == wanted!!.second)
        }
        out.put("block", on.place(cell)).put("footswitch", n)
        if (before > 0 && before != n) out.put("was_on_footswitch", before)
        if (n > 0) {
            out.put("momentary", momentary)
            alsoOn(n, cell)?.let { out.put("footswitch_also", it) }
            takenNote(h, n)?.let { out.put("note", it) }
        }
        return out
    }

    private fun heldFootswitch(a: JSONObject, cell: Int): JSONObject {
        if (a.has("momentary") || a.has("label") || a.has("color")) throw Refused("momentary, label and color go with footswitch, not with held_footswitch.")
        val n = on.whole(a, "held_footswitch")
        on.openAs(a, on.ready(edit = true))
        val h = holds()
        if (!h.writable) heldCc(h, 1)
        val cc = if (n == 0) 0 else heldCc(h, n)
        var before: Int? = null
        fun now(s: UiState) = s.controllers.firstOrNull { it.bypass && it.cell == cell && it.source == Preset.MIDI_CC }?.number
        val out = on.edit(a, { s ->
            block(s, cell)
            before = now(s)
            if (before == cc.takeIf { it > 0 }) throw Refused("It is like that already: nothing was written.")
            model.setBypassCc(cell, cc)
        }) { s -> now(s) == cc.takeIf { it > 0 } }
        out.put("block", on.place(cell)).put("held_footswitch", n)
        before?.let { b -> out.put("replaced", h.heldBy(b)?.let { "held FS$it" } ?: "MIDI CC $b") }
        return out
    }

    private fun sourceName(h: Holds, c: Preset.Controller) = when (c.source) {
        1, 2 -> "exp${c.source}"; in 3..7 -> "fs${c.source - 2}"; Preset.SNAPSHOT_SOURCE -> "snapshot"
        Preset.MIDI_CC -> h.heldBy(c.number)?.let { "held_fs$it" } ?: "midi_cc ${c.number}"
        else -> "#${c.source}"
    }

    private fun controller(a: JSONObject): JSONObject {
        val where = a.getString("block").trim()
        val end = mapOf("input" to HxViewModel.IN, "output" to HxViewModel.OUT, "split" to HxViewModel.SPLIT, "mixer" to HxViewModel.MERGE)[where.lowercase(Locale.ROOT)]
        val cell = if (end != null) HxViewModel.endCell(end) else on.cellOf(where)
        val source = a.getString("source")
        val cc = source == "midi_cc"
        val heldN = source.removePrefix("held_fs").toIntOrNull().takeIf { source.startsWith("held_") }
        val src = when { source == "none" -> 0; source.startsWith("exp") -> source.removePrefix("exp").toInt(); source.startsWith("fs") -> source.removePrefix("fs").toInt() + 2; else -> Preset.MIDI_CC }
        if (cc != a.has("cc")) throw Refused(if (cc) "Give the cc (1 to 127)." else "cc goes with source midi_cc only.")
        if ((a.has("label") || a.has("color")) && src !in 3..7) throw Refused("label and color go with a footswitch, fs1 to fs5.")
        if ((a.has("min") || a.has("max")) && (cc || src == 0)) throw Refused("min and max do not go with ${if (cc) "a MIDI CC" else "none"}.")
        on.openAs(a, on.ready(edit = true))
        val h = holds()
        val number = when { heldN != null -> heldCc(h, heldN); cc -> on.whole(a, "cc"); else -> 0 }
        var index = -1
        var knob: Catalog.Knob? = null
        var ends: Pair<Mp, Mp>? = null
        var wanted: Pair<String, Int>? = null
        var before: String? = null
        fun there(s: UiState) = s.controllers.firstOrNull { it.cell == cell && it.param == index && it.part == 0 && !it.bypass }
        val out = on.edit(a, { s ->
            if (end == null) block(s, cell)
            val (knobs, values) = valuesAt(s, model.catalog, cell) ?: throw Refused("There is nothing at ${on.place(cell)} in this preset.")
            // as the screen offers them: a block's shown values, and not a split's last one, its own off switch
            val shown = if (end == HxViewModel.SPLIT) values.size - 1 else if (end != null) values.size else block(s, cell).shown
            index = on.indexOf(knobs.take(minOf(shown, values.size)), a.getString("knob"), on.place(cell))
            val k = knobs[index].also { knob = it }
            val v = values[index]
            val now = there(s)
            before = now?.let { sourceName(h, it) }
            if (src == 0 && now == null) throw Refused("Nothing moves \"${k.name}\" at ${on.place(cell)}.")
            if (v is Mp.Bool && (a.has("min") || a.has("max"))) throw Refused("\"${k.name}\" is on or off: it takes no min or max.")
            if (cc && number in Preset.RESERVED_CC) throw Refused("The HX Stomp keeps CC ${Preset.RESERVED_CC.first} to ${Preset.RESERVED_CC.last} for itself and drops an assignment to one. Use another number.")
            if (cc && v !is Mp.F32) throw Refused("The unit takes a MIDI CC only for a value that runs, not for \"${k.name}\".")
            val whole = on.ends(k, v)
            ends = if (v is Mp.Bool) whole else (if (a.has("min")) on.typed(k, v, a.get("min")) else now?.min ?: whole.first) to
                (if (a.has("max")) on.typed(k, v, a.get("max")) else now?.max ?: whole.second)
            wanted = if (src in 3..7) look(a, s, src - 3) else null
            val (min, max) = ends!!
            when {
                heldN != null -> model.setHeldController(cell, index, number, if (v is Mp.Bool) null else min to max)
                cc -> model.setMidiController(cell, index, number)
                else -> model.setController(cell, index, src, min, max, wanted)
            }
        }) { s ->
            val c = there(s)
            val look = wanted?.let { w -> s.switches.firstOrNull { it.switch == src - 3 }?.let { it.custom.trim() == w.first && it.colour == w.second } == true } != false
            look && when {
                src == 0 -> c == null
                cc -> c != null && c.source == Preset.MIDI_CC && c.number == number
                heldN != null -> c != null && c.source == Preset.MIDI_CC && c.number == number && (ends!!.first is Mp.Bool || c.min == ends!!.first && c.max == ends!!.second)
                else -> c != null && c.source == src && (ends!!.first is Mp.Bool || c.min == ends!!.first && c.max == ends!!.second)
            }
        }
        out.put("block", on.place(cell)).put("knob", knob?.name.orEmpty()).put("source", source)
        if (cc) out.put("cc", number)
        before?.let { out.put(if (it == source) "was" else "replaced", it) }
        if (src in 3..7) { alsoOn(src - 2, -1)?.let { out.put("footswitch_also", it) }; takenNote(h, src - 2)?.let { out.put("note", it) } }
        return out
    }

    // ---- the Command Center

    private fun slot(name: String) = SLOTS.indexOf(name)

    private fun kinds(slot: Int) = Commands.offered(slot).joinToString(", ") { Commands.name(it) }

    /** A field's value as the unit keeps it, from a number or from what the unit's screen writes. */
    private fun number(f: CommandField, given: Any): Int {
        fun bad(): Nothing = throw Refused("\"${f.name}\" takes " + (when {
            f.names.isNotEmpty() -> "one of: ${f.names.joinToString(", ")}"
            f.reads == CommandField.Reads.PRESET -> "Next, Previous or a preset's number (0 to ${f.top - 2})"
            f.reads == CommandField.Reads.NOTE -> "a note (C-1 to G9) or its number, 0 to 127"
            f.reads == CommandField.Reads.WAIT -> "0 to ${f.top * 50} ms, in steps of 50"
            f.reads == CommandField.Reads.ONE_LESS -> "Off or a number from 0 to ${f.top - 1}"
            else -> "a number from ${f.min} to ${f.top}" + if (f.zero.isEmpty()) "" else " (0 is ${f.zero})"
        }) + ".")
        val text = (given as? String)?.trim()
        val v: Int? = when {
            given is Boolean -> null
            f.names.isNotEmpty() -> f.names.indexOfFirst { it.equals(text, ignoreCase = true) }.takeIf { it >= 0 }
            text != null && f.zero.isNotEmpty() && text.equals(f.zero, ignoreCase = true) -> 0
            f.reads == CommandField.Reads.NOTE && text != null -> (f.min..f.top).firstOrNull { f.text(it).equals(text, ignoreCase = true) } ?: text.toIntOrNull()
            f.reads == CommandField.Reads.PRESET && text.equals("next", ignoreCase = true) -> 0
            f.reads == CommandField.Reads.PRESET && text.equals("previous", ignoreCase = true) -> 1
            else -> {
                val n = if (given is Number) given.toDouble().takeIf { it == Math.floor(it) }?.toInt() else text?.removeSuffix("ms")?.trim()?.toIntOrNull()
                if (n == null || n < 0) null else when (f.reads) {
                    CommandField.Reads.PRESET -> n + 2
                    CommandField.Reads.ONE_LESS -> n + 1
                    CommandField.Reads.WAIT -> if (n % 50 == 0) n / 50 else null
                    else -> n
                }
            }
        }
        return v?.takeIf { it in f.min..f.top } ?: bad()
    }

    private fun same(c: Preset.Command?, w: Preset.Command) = c != null && c.type == w.type && (w.type == 0 || Commands.values(c) == w.values)

    /** The command asked for one slot, over what it holds now. */
    private fun command(o: JSONObject, now: List<Preset.Command>): Preset.Command {
        val slot = slot(o.getString("slot"))
        val name = o.getString("slot")
        fun offered(type: Int, values: List<Int>) = Preset.Command(slot, type, values).also {
            if (type !in Commands.offered(slot)) throw Refused("The slot $name takes: ${kinds(slot)}.")
        }
        if (o.has("copy_from")) {
            if (o.has("command") || o.has("values")) throw Refused("copy_from goes alone with the slot.")
            val from = now[slot(o.getString("copy_from"))]
            if (from.type == 0) throw Refused("The slot ${o.getString("copy_from")} holds no command.")
            return offered(from.type, Commands.values(from))
        }
        if (!o.has("command")) throw Refused("Give $name a command or copy_from.")
        val asked = o.getString("command").trim()
        val type = Commands.offered(slot).firstOrNull { Commands.name(it).equals(asked, ignoreCase = true) } ?: throw Refused("The slot $name takes: ${kinds(slot)}.")
        val fields = Commands.fields(type)
        val values = if (now[slot].type == type) Commands.values(now[slot]).toMutableList() else fields.map { it.start }.toMutableList()
        val given = o.optJSONArray("values")
        for (i in 0 until (given?.length() ?: 0)) {
            val v = given!!.getJSONObject(i)
            val at = fields.indexOfFirst { it.name.equals(v.getString("field").trim(), ignoreCase = true) }
            if (at < 0) throw Refused("${Commands.name(type)} has " + (if (fields.isEmpty()) "no values." else "these values: ${fields.joinToString(", ") { it.name }}."))
            values[at] = number(fields[at], v.get("value"))
        }
        return Preset.Command(slot, type, values)
    }

    private fun commands(a: JSONObject): JSONObject {
        if (a.has("commands") == a.has("every_slot")) throw Refused("Give one of commands or every_slot.")
        val every = a.optString("every_slot")
        if (every == "copy") {
            on.openAs(a, on.ready(edit = true)); on.settle()
            model.copyCommands()
            return on.done(on.st).put("copied", "every slot of the Command Center, to be pasted in this or another preset")
        }
        var wanted = emptyList<Preset.Command>()
        var before = emptyList<Preset.Command>()
        val out = on.edit(a, { s ->
            before = s.commands
            if (before.size < Commands.SLOTS) throw Refused("This preset has no Command Center.")
            when (every) {
                "clear" -> {
                    wanted = before.filter { it.type != 0 }.map { Preset.Command(it.slot, 0, emptyList()) }
                    if (wanted.isEmpty()) throw Refused("The Command Center is empty already.")
                    model.clearCommands()
                }
                "paste" -> {
                    val kept = s.commandClip.takeIf { it.size > 1 } ?: throw Refused("Nothing was copied: use every_slot copy first.")
                    wanted = kept.filter { !same(before.getOrNull(it.slot), it.copy(values = if (it.type == 0) emptyList() else Commands.values(it))) }
                        .map { it.copy(values = Commands.values(it)) }
                    if (wanted.isEmpty()) throw Refused("The Command Center is like that already.")
                    model.pasteCommands()
                }
                else -> {
                    val list = a.getJSONArray("commands")
                    wanted = (0 until list.length()).map { command(list.getJSONObject(it), before) }
                    if (wanted.map { it.slot }.distinct().size != wanted.size) throw Refused("A slot is given twice.")
                    wanted = wanted.filter { !same(before[it.slot], it) }
                    if (wanted.isEmpty()) throw Refused("It is like that already: nothing was written.")
                    // all were looked at before the first is sent
                    for (c in wanted) model.setCommand(c.slot, c.type, c.values)
                }
            }
        }) { s -> wanted.all { same(s.commands.getOrNull(it.slot), it) } }
        fun told(c: Preset.Command) = JSONObject().put("slot", SLOTS[c.slot]).put("command", Commands.name(c.type)).also { o -> if (c.type != 0) o.put("values", values(c)) }
        out.put("set", JSONArray(wanted.map(::told)))
        val replaced = wanted.mapNotNull { w -> before.getOrNull(w.slot)?.takeIf { it.type != 0 } }
        if (replaced.isNotEmpty()) out.put("replaced", JSONArray(replaced.map(::told)))
        if (wanted.any { it.slot in 6..10 && it.type != 0 }) {
            val h = holds()
            wanted.filter { it.slot in 6..10 && it.type != 0 }.mapNotNull { takenNote(h, it.slot - 5) }.takeIf { it.isNotEmpty() }?.let { out.put("note", it.joinToString(" ")) }
        }
        return out
    }

    companion object {
        private const val LABEL = 16
        val SLOTS = (1..6).map { "instant_$it" } + (1..5).map { "fs$it" } + listOf("exp1", "exp2")
        private val SOURCE_NAMES = listOf("none", "exp1", "exp2") + (1..5).map { "fs$it" } + (1..5).map { "held_fs$it" } + "midi_cc"

        /** A command's values by the names of its fields, each as the unit's screen writes it. */
        fun values(c: Preset.Command): JSONObject = JSONObject().also { o -> Commands.values(c).forEachIndexed { i, v -> Commands.fields(c.type)[i].let { o.put(it.name, it.text(v)) } } }
    }
}
