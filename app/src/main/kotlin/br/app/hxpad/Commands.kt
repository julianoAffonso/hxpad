package br.app.hxpad

import android.content.res.Resources
import androidx.compose.ui.graphics.Color
import br.app.hxpad.core.Preset

/** One value of a command: what the unit calls it, the range it takes and what it starts at; `max` < 0 where the firmware's table gives none. */
internal data class CommandField(val name: String, val min: Int = 0, val max: Int = -1, val start: Int = 0, val zero: String = "") {
    /** the most the app sends where the table gives no range: what fits the byte the unit keeps it in */
    val top get() = if (max >= 0) max else 255
    fun text(value: Int) = if (value == 0 && zero.isNotEmpty()) zero else value.toString()
}

/**
 * The Command Center's own words: the kinds of command the unit has, what each slot may hold, and how a command is told in a
 * few letters and in a sentence. Nothing here is sent anywhere; what a slot is given goes out by `HxViewModel.setCommand`.
 */
internal object Commands {
    private val CHANNEL = CommandField("MIDI Channel", 0, 16, 0, "Base")
    private fun bank(name: String) = CommandField(name, 0, 128, 0, "Off")
    private val WAIT = CommandField("Wait Time")

    /**
     * The unit's command types, by their number: the name its screen gives and its values in order, with the ranges and the
     * starting values of the stock firmware's own tables (labels at 0x28e3c76c, kinds at 0x28e3d10c, ranges at 0x28e3c6f0).
     */
    val TYPES: Map<Int, Pair<String, List<CommandField>>> = mapOf(
        0 to ("None" to emptyList()),
        1 to ("MIDI CC" to listOf(CHANNEL, CommandField("CC #", 0, 127), CommandField("Value", 0, 127))),
        2 to ("CC Toggle" to listOf(CHANNEL, CommandField("CC #", 0, 127), CommandField("Dim Value", 0, 127), CommandField("Lit Value", 0, 127, 127), CommandField("Type", 0, 1))),
        3 to ("MIDI CC" to listOf(CHANNEL, CommandField("CC #", 0, 127), CommandField("Min Value", 0, 127), CommandField("Max Value", 0, 127))),
        4 to ("Bank/Prog" to listOf(CHANNEL, bank("Bank CC00"), bank("Bank CC32"), bank("Program"))),
        5 to ("Note On" to listOf(CHANNEL, CommandField("Note", 0, 127, 48), CommandField("Velocity", 0, 127, 100), CommandField("Note Off", 0, 1, 1))),
        6 to ("MMC" to listOf(CommandField("Message", 0, 7))),
        12 to ("Hotkey" to listOf(CommandField("Modifier 1", 0, 4), CommandField("Modifier 2", 0, 4), CommandField("Modifier 3", 0, 4), CommandField("Key-stroke", 0, 99), CommandField("Type", 0, 1, 1))),
        13 to ("Hotkey" to listOf(CommandField("Modifier 1", 0, 4), CommandField("Modifier 2", 0, 4), CommandField("Modifier 3", 0, 4), CommandField("Key-stroke", 0, 99), WAIT)),
        14 to ("Preset" to listOf(CommandField("Preset"))),
        15 to ("Snapshot" to listOf(CommandField("Behavior"), CommandField("Press"), CommandField("Release"))),
        16 to ("Looper" to listOf(CommandField("Behavior"), CommandField("Press"), CommandField("Release"))),
        17 to ("Looper" to listOf(CommandField("Function"), WAIT)),
        18 to ("MIDI CC" to listOf(CHANNEL, CommandField("CC #", 0, 127), CommandField("Value", 0, 127), WAIT)),
        19 to ("Bank/Prog" to listOf(CHANNEL, bank("Bank CC00"), bank("Bank CC32"), bank("Program"), WAIT)),
        20 to ("MMC" to listOf(CommandField("Message", 0, 7), WAIT)),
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

    /** A command in a few letters, as a player would write it on tape: "CC 64 = 127 · ch 1", "PC 12", "Snapshot 1 · 0 · 0". */
    fun short(res: Resources, labels: Labels, c: Preset.Command): String {
        val v = values(c)
        return when (c.type) {
            0 -> ""
            1, 18 -> res.getString(R.string.cmd_s_cc, v[1], v[2], channel(res, v[0]))
            2 -> res.getString(R.string.cmd_s_toggle, v[1], v[2], v[3], channel(res, v[0]))
            3 -> res.getString(R.string.cmd_s_sweep, v[1], v[2], v[3], channel(res, v[0]))
            4, 19 -> (if (v[1] == 0 && v[2] == 0) res.getString(R.string.cmd_s_pc, fields(4)[3].text(v[3])) else res.getString(R.string.cmd_s_pc_bank, fields(4)[3].text(v[3]), fields(4)[1].text(v[1]), fields(4)[2].text(v[2]))) + " · " + channel(res, v[0])
            5 -> res.getString(R.string.cmd_s_note, v[1], v[2], channel(res, v[0]))
            // the kinds whose numbers the unit's tables do not name: the kind and its numbers, as the unit keeps them
            else -> labels(name(c.type)) + " " + v.take(fields(c.type).count { it.name != "Wait Time" }).joinToString(" · ")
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
        if (type == 0) return res.getString(R.string.cmd_p_none, at)
        fun ch(x: Int) = if (x == 0) res.getString(R.string.cmd_p_ch_base) else res.getString(R.string.cmd_p_ch, x)
        val what = when (type) {
            1, 18 -> res.getString(R.string.cmd_p_cc, v[1], v[2], ch(v[0]))
            2 -> res.getString(R.string.cmd_p_toggle, v[1], v[2], v[3], ch(v[0]))
            3 -> res.getString(R.string.cmd_p_sweep, v[1], v[2], v[3], ch(v[0]))
            4, 19 -> (if (v[3] == 0) res.getString(R.string.cmd_p_pc_off, ch(v[0])) else res.getString(R.string.cmd_p_pc, v[3], ch(v[0]))) +
                (if (v[1] == 0 && v[2] == 0) "" else res.getString(R.string.cmd_p_bank, fields[1].text(v[1]), fields[2].text(v[2])))
            5 -> res.getString(R.string.cmd_p_note, v[1], v[2], ch(v[0]))
            6, 20 -> res.getString(R.string.cmd_p_mmc, v[0])
            12, 13 -> res.getString(R.string.cmd_p_hotkey, v[3])
            else -> res.getString(R.string.cmd_p_unit, labels(name(type)), fields.indices.filter { fields[it].name != "Wait Time" }.joinToString(", ") { labels(fields[it].name) + " " + v[it] })
        }
        val wait = fields.indexOfFirst { it.name == "Wait Time" }.takeIf { it >= 0 }?.let { res.getString(R.string.cmd_p_wait, v[it]) }.orEmpty()
        val also = if (target(type) == Target.MIDI && usbMidi == true) " " + res.getString(R.string.cmd_p_usb_too) else ""
        return "$what, $at$wait.$also"
    }
}
