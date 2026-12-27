package br.app.hxpad

import androidx.compose.ui.graphics.Color
import br.app.hxpad.core.Preset
import br.app.hxpad.platform.Resources
import br.app.hxpad.platform.kept

/**
 * One value of a command: what the unit calls it, the range it takes and what it starts at; `max` < 0 where the firmware's table
 * gives none. [names]: the value's own names, by the value (a choice: the MMC message, a key, a looper function). [reads]: how
 * a value that is not a plain number and not a choice is read.
 */
internal data class CommandField(val name: String, val min: Int = 0, val max: Int = -1, val start: Int = 0, val zero: String = "", val names: List<String> = emptyList(), val reads: Reads = Reads.NUMBER,
                                  /** the names are words, to be said in the reader's language; not so a key's cap ("Pause", "Home"), which is what is printed on the key */
                                  val words: Boolean = true) {
    /** How the unit's own screen reads a stored number that is not shown as it is kept. */
    enum class Reads {
        NUMBER,
        /** 0 is [zero] and any other value is one less: a bank or a program kept as 1..128 is MIDI's 0..127 */
        ONE_LESS,
        /** a MIDI note by its name, as the unit names it: 0 is C-1, 48 is C3, 60 is C4, 127 is G9 */
        NOTE,
        /** 0 the next preset, 1 the one before, and from 2 on the preset numbered two less */
        PRESET,
        /** steps of 50 ms: 0 to 20 are 0 ms to 1000 ms */
        WAIT,
    }

    /** the most the app sends where the table gives no range: what fits the byte the unit keeps it in */
    val top get() = if (max >= 0) max else 255

    /** The value as the unit's screen (and HX Edit) says it; [say] puts a name that is a word in the reader's language. */
    fun text(value: Int, say: (String) -> String = { it }): String = when {
        names.isNotEmpty() -> names.getOrNull(value)?.let { if (words || value == 0) say(it) else it } ?: value.toString()
        reads == Reads.PRESET -> when (value) { 0 -> say("Next"); 1 -> say("Previous"); else -> "%03d".format(value - 2) }
        value == 0 && zero.isNotEmpty() -> zero
        reads == Reads.ONE_LESS -> (value - 1).toString()
        reads == Reads.NOTE -> NOTES[value.mod(12)] + (value.floorDiv(12) - 1)
        reads == Reads.WAIT -> "${value * 50} ms"
        else -> value.toString()
    }

    private companion object { val NOTES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B") }
}

/**
 * The Command Center's own words: the kinds of command the unit has, what each slot may hold, and how a command is told in a
 * few letters and in a sentence. Nothing here is sent anywhere; what a slot is given goes out by `HxViewModel.setCommand`.
 */
internal object Commands {
    private val CHANNEL = CommandField("MIDI Channel", 0, 16, 0, "Base")
    private fun bank(name: String) = CommandField(name, 0, 128, 0, "Off", reads = CommandField.Reads.ONE_LESS)
    private val WAIT = CommandField("Wait Time", 0, 20, reads = CommandField.Reads.WAIT)

    /*
     * The names of the values that are choices. Each list is the firmware's own, in its order, the stored value being the place
     * in the list from 0: the unit's routine that writes a command's value on its screen takes them from these tables of the
     * stock image (the MMC messages one text a value; modifiers at 0x28e3d2cc, keys at 0x28e3d350, looper functions at
     * 0x28e3d1d4, behaviours at 0x28e3d1b4, snapshot functions at 0x28e3a5b0), and HX Edit's own lists (HelixControls.json:
     * mmc_f15_280, key_modifier_mac/_win, latching, note_off, fsBehavior, snapshotFunction_P33, looperFunction) have the same
     * values in the same order. Where the unit cuts a word to its screen ("Ply/Stop", "Prs/Hld", "Rght Arrow") the word is
     * HX Edit's, whole. They are names, not what goes down the cable: which MMC bytes "Forward" sends was not read.
     */
    private val MMC = listOf("Stop", "Play", "Forward", "Rewind", "Pause", "Record", "Punch In", "Punch Out")
    /** the last is the unit's "Mac/PC": HX Edit calls it Command on a Mac and Windows on a PC */
    private val MODIFIERS = listOf("None", "Shift", "Alt", "Ctrl", "Cmd/Win")
    private val KEYS = listOf("None") + ('A'..'Z').map { it.toString() } + listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "Enter", "Esc", "Backspace", "Tab", "Space",
        "-", "=", "[", "]", "\\", "Non-US #", ";", "'", "`", ",", ".", "/", "Caps Lock") + (1..12).map { "F$it" } + listOf("Print", "Scroll Lock", "Pause", "Insert", "Home", "Page Up",
        "Delete", "End", "Page Down", "Right Arrow", "Left Arrow", "Down Arrow", "Up Arrow", "Num Lock", "Kpd /", "Kpd *", "Kpd -", "Kpd +", "Kpd Enter") + (1..9).map { "Kpd $it" } +
        listOf("Kpd 0", "Kpd .", "Non-US \\", "App", "Power")
    private val LATCH = listOf("Latching", "Momentary")
    private val BEHAVIOUR = listOf("Press/Release", "Press/Hold")
    private val SNAPSHOT = listOf("None", "Next", "Previous", "Snapshot 1", "Snapshot 2", "Snapshot 3")
    private val LOOPER = listOf("None", "Play", "Stop", "Play/Stop", "Record", "Overdub", "Record/Overdub", "Play Once", "Reverse", "Forward", "Forward/Reverse", "Half Speed", "Full Speed",
        "Half/Full Speed", "Undo")
    private fun modifier(n: Int) = CommandField("Modifier $n", 0, 4, names = MODIFIERS)
    private val KEY = CommandField("Key-stroke", 0, 99, names = KEYS, words = false)

    /**
     * The unit's command types, by their number: the name its screen gives and its values in order, with the ranges and the
     * starting values of the stock firmware's own tables (labels at 0x28e3c76c, kinds at 0x28e3d10c, ranges at 0x28e3c6f0).
     * Every value has its range from that table now: the Preset, Snapshot, Looper and Wait Time values had none here and went
     * up to 255.
     */
    val TYPES: Map<Int, Pair<String, List<CommandField>>> = mapOf(
        0 to ("None" to emptyList()),
        1 to ("MIDI CC" to listOf(CHANNEL, CommandField("CC #", 0, 127), CommandField("Value", 0, 127))),
        2 to ("CC Toggle" to listOf(CHANNEL, CommandField("CC #", 0, 127), CommandField("Dim Value", 0, 127), CommandField("Lit Value", 0, 127, 127), CommandField("Type", 0, 1, names = LATCH))),
        3 to ("MIDI CC" to listOf(CHANNEL, CommandField("CC #", 0, 127), CommandField("Min Value", 0, 127), CommandField("Max Value", 0, 127))),
        4 to ("Bank/Prog" to listOf(CHANNEL, bank("Bank CC00"), bank("Bank CC32"), bank("Program"))),
        5 to ("Note On" to listOf(CHANNEL, CommandField("Note", 0, 127, 48, reads = CommandField.Reads.NOTE), CommandField("Velocity", 0, 127, 100), CommandField("Note Off", 0, 1, 1, names = LATCH))),
        6 to ("MMC" to listOf(CommandField("Message", 0, 7, names = MMC))),
        12 to ("Hotkey" to listOf(modifier(1), modifier(2), modifier(3), KEY, CommandField("Type", 0, 1, 1, names = LATCH))),
        13 to ("Hotkey" to listOf(modifier(1), modifier(2), modifier(3), KEY, WAIT)),
        14 to ("Preset" to listOf(CommandField("Preset", 0, 127, reads = CommandField.Reads.PRESET))),
        15 to ("Snapshot" to listOf(CommandField("Behavior", 0, 1, names = BEHAVIOUR), CommandField("Press", 0, 5, 1, names = SNAPSHOT), CommandField("Release", 0, 5, names = SNAPSHOT))),
        16 to ("Looper" to listOf(CommandField("Behavior", 0, 1, names = BEHAVIOUR), CommandField("Press", 0, 14, 1, names = LOOPER), CommandField("Release", 0, 14, names = LOOPER))),
        17 to ("Looper" to listOf(CommandField("Function", 1, 14, 1, names = LOOPER), WAIT)),
        18 to ("MIDI CC" to listOf(CHANNEL, CommandField("CC #", 0, 127), CommandField("Value", 0, 127), WAIT)),
        19 to ("Bank/Prog" to listOf(CHANNEL, bank("Bank CC00"), bank("Bank CC32"), bank("Program"), WAIT)),
        20 to ("MMC" to listOf(CommandField("Message", 0, 7, names = MMC), WAIT)),
    )

    const val SLOTS = 13
    /** What each kind of slot may hold, in the order of the unit's Command knob. */
    fun offered(slot: Int) = when (slot) { in 0..5 -> listOf(0, 18, 19, 20, 13, 17); in 6..10 -> listOf(0, 1, 2, 4, 5, 6, 12, 14, 15, 16); else -> listOf(0, 3) }
    fun slotName(slot: Int) = when (slot) { in 0..5 -> "Instant ${slot + 1}"; in 6..10 -> "FS${slot - 5}"; else -> "EXP ${slot - 10}" }
    fun name(type: Int) = TYPES[type]?.first ?: "#$type"
    fun fields(type: Int) = TYPES[type]?.second ?: emptyList()

    /** Where a command goes: out of the MIDI jack, to a computer over USB, or nowhere but the unit itself. */
    enum class Target { NONE, MIDI, USB, UNIT }
    fun target(type: Int) = when (type) { 1, 2, 3, 4, 5, 6, 18, 19, 20 -> Target.MIDI; 12, 13 -> Target.USB; 14, 15, 16, 17 -> Target.UNIT; else -> Target.NONE }

    /** A kind's colour, of the ones the HX Stomp lights its footswitches in, and the name of its drawing (Glyphs.kt). */
    fun colour(type: Int) = when (type) {
        1, 3, 18 -> Color(0xFF2979FF); 2 -> Color(0xFF26C6DA); 4, 19 -> Color(0xFFAB47BC); 5 -> Color(0xFF2EBD59); 6, 20 -> Color(0xFFFF8F00)
        12, 13 -> Color(0xFFFDD835); 14 -> Color(0xFFE53935); 15 -> Color(0xFFFF6D3A); 16, 17 -> Color(0xFF7E57C2); else -> Color(0xFF90A4AE)
    }
    fun glyph(type: Int) = when (type) { 1, 3, 18 -> "cmd cc"; 2 -> "cmd toggle"; 4, 19 -> "cmd program"; 5 -> "cmd note"; 6, 20 -> "cmd mmc"; 12, 13 -> "cmd hotkey"; 14 -> "cmd preset"; 15 -> "cmd snapshot"; 16, 17 -> "looper"; else -> "cmd none" }

    /** The values a command has for its type's fields, each within its range: what the unit left out is its lowest. */
    fun values(c: Preset.Command) = fields(c.type).mapIndexed { i, f -> c.values.getOrElse(i) { f.min }.coerceIn(f.min, f.top) }

    private fun channel(res: Resources, v: Int) = res.getString(R.string.cmd_ch, if (v == 0) "Base" else v.toString())

    /** The keys of a Hotkey as they are pressed together: "Ctrl+Shift+A"; a modifier or a key that is None is left out. */
    private fun keys(type: Int, v: List<Int>, say: (String) -> String) = fields(type).take(4).mapIndexedNotNull { i, f -> if (v[i] == 0) null else f.text(v[i], say) }.joinToString("+").ifEmpty { say("None") }

    /** A command in a few letters, as a player would write it on tape: "CC 64 = 127 · ch 1", "PC 11", "MMC Play", "Snapshot Next". */
    fun short(res: Resources, labels: Labels, c: Preset.Command): String {
        val v = values(c)
        val f = fields(c.type)
        val say: (String) -> String = { labels(it) }
        return when (c.type) {
            0 -> ""
            1, 18 -> res.getString(R.string.cmd_s_cc, v[1], v[2], channel(res, v[0]))
            2 -> res.getString(R.string.cmd_s_toggle, v[1], v[2], v[3], channel(res, v[0]))
            3 -> res.getString(R.string.cmd_s_sweep, v[1], v[2], v[3], channel(res, v[0]))
            4, 19 -> (if (v[1] == 0 && v[2] == 0) res.getString(R.string.cmd_s_pc, fields(4)[3].text(v[3])) else res.getString(R.string.cmd_s_pc_bank, fields(4)[3].text(v[3]), fields(4)[1].text(v[1]), fields(4)[2].text(v[2]))) + " · " + channel(res, v[0])
            5 -> res.getString(R.string.cmd_s_note, f[1].text(v[1]), v[2], channel(res, v[0]))
            6, 20 -> "MMC " + f[0].text(v[0], say)
            12, 13 -> keys(c.type, v, say)
            14, 17 -> labels(name(c.type)) + " " + f[0].text(v[0], say)
            // what a press does, and what the release (or the hold) does when it does something
            15, 16 -> labels(name(c.type)) + " " + f[1].text(v[1], say) + (if (v[2] == 0) "" else " · " + f[2].text(v[2], say))
            else -> labels(name(c.type)) + " " + f.indices.filter { f[it].name != "Wait Time" }.joinToString(" · ") { f[it].text(v[it], say) }
        }
    }

    /** What fires a slot's command, as the end of a sentence: "when the preset loads", "when FS2 is pressed", "as EXP 1 moves". */
    fun whenText(res: Resources, slot: Int, heldBy: Int = 0) = when {
        slot in 0..5 -> res.getString(R.string.cmd_when_load)
        slot in 6..10 && heldBy > 0 -> res.getString(R.string.cmd_when_hold, "FS$heldBy")
        slot in 6..10 -> res.getString(R.string.cmd_when_press, slotName(slot))
        else -> res.getString(R.string.cmd_when_exp, slotName(slot))
    }

    /** A command in a sentence: what is sent, where to, and when. [heldBy]: the footswitch whose hold fires this slot, if one does. */
    fun sentence(res: Resources, labels: Labels, slot: Int, type: Int, values: List<Int>, usbMidi: Boolean?, heldBy: Int = 0): String {
        val fields = fields(type)
        val v = fields.mapIndexed { i, f -> values.getOrElse(i) { f.min } }
        val at = whenText(res, slot, heldBy)
        val say: (String) -> String = { labels(it) }
        if (type == 0) return res.getString(R.string.cmd_p_none, at)
        fun ch(x: Int) = if (x == 0) res.getString(R.string.cmd_p_ch_base) else res.getString(R.string.cmd_p_ch, x)
        val what = when (type) {
            1, 18 -> res.getString(R.string.cmd_p_cc, v[1], v[2], ch(v[0]))
            2 -> res.getString(R.string.cmd_p_toggle, v[1], v[2], v[3], ch(v[0]))
            3 -> res.getString(R.string.cmd_p_sweep, v[1], v[2], v[3], ch(v[0]))
            4, 19 -> (if (v[3] == 0) res.getString(R.string.cmd_p_pc_off, ch(v[0])) else res.getString(R.string.cmd_p_pc, v[3] - 1, ch(v[0]))) +
                (if (v[1] == 0 && v[2] == 0) "" else res.getString(R.string.cmd_p_bank, fields[1].text(v[1]), fields[2].text(v[2])))
            5 -> res.getString(R.string.cmd_p_note, fields[1].text(v[1]) + " (" + v[1] + ")", v[2], ch(v[0]))
            6, 20 -> res.getString(R.string.cmd_p_mmc, fields[0].text(v[0], say))
            12, 13 -> res.getString(R.string.cmd_p_hotkey, keys(type, v, say))
            else -> res.getString(R.string.cmd_p_unit, labels(name(type)), fields.indices.filter { fields[it].name != "Wait Time" }.joinToString(", ") { labels(fields[it].name) + " " + fields[it].text(v[it], say) })
        }
        val wait = fields.indexOfFirst { it.name == "Wait Time" }.takeIf { it >= 0 }?.let { res.getString(R.string.cmd_p_wait, fields[it].text(v[it])) }.orEmpty()
        val also = if (target(type) == Target.MIDI && usbMidi == true) " " + res.getString(R.string.cmd_p_usb_too) else ""
        return "$what, $at$wait.$also"
    }
}
