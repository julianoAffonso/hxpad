package br.app.hxpad

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.app.hxpad.platform.LocalResources
import br.app.hxpad.platform.rememberFilePicker
import br.app.hxpad.platform.stringResource

/** The window of the AI assistant's door (Assistant.kt): whether it is open, and who was let in. */
@Composable
internal fun AssistantDialog(assistant: Assistant, onClose: () -> Unit) {
    val st by assistant.state.collectAsState()
    AppDialog(onDismissRequest = onClose, title = { Text(stringResource(R.string.assistant)) },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
        dismissButton = { if (st.programs.isNotEmpty()) TextButton(onClick = assistant::forget) { Text(stringResource(R.string.assistant_forget)) } },
        text = {
            Column(Modifier.rolling(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.assistant_what))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.assistant_allow), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(checked = st.on, onCheckedChange = assistant::set)
                }
                if (st.failed) Text(stringResource(R.string.assistant_failed))
                else if (st.on) Text(stringResource(R.string.assistant_on))
                if (st.programs.isNotEmpty()) Text(stringResource(R.string.assistant_programs, st.programs.joinToString(", ")))
                Text(stringResource(R.string.assistant_how), style = MaterialTheme.typography.bodySmall)
            }
        })
}

/** What is asked of the person on behalf of an assistant, over whatever screen is there. */
@Composable
internal fun AssistantAsks(assistant: Assistant, model: HxViewModel) {
    val st by assistant.state.collectAsState()
    val ask = st.asks ?: return
    if (ask is Ask.SignIn) return AssistantSignIn(assistant, model, ask)
    // each question starts from its own choice, not from what was chosen in the one before
    key(ask) {
        var slot by remember { mutableStateOf(when (ask) { is Ask.Save -> ask.slot; is Ask.Import -> ask.slot; else -> 0 }) }
        var name by remember { mutableStateOf(when (ask) { is Ask.Save -> ask.name; is Ask.Import -> ask.name; else -> "" }) }
        // the window closed with nothing picked leaves the question where it was
        val picker = rememberFilePicker { uri -> if (ask is Ask.Pick && uri != null) { ask.file = uri; assistant.answer(ask, true) } }
        AppDialog(onDismissRequest = {}, dismissOnClickOutside = false,
            title = { Text(stringResource(when (ask) { is Ask.Pair -> R.string.assistant_pair_title; is Ask.Save -> R.string.assistant_save_title
                is Ask.Import -> R.string.assistant_import_title; is Ask.Settings -> R.string.hold_confirm_title; is Ask.Folder -> R.string.assistant_folder_title; is Ask.Pick -> R.string.assistant_pick_title; else -> R.string.assistant_replace_title })) },
            text = {
                Column(Modifier.rolling(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (ask) {
                        is Ask.Pair -> {
                            Text(stringResource(R.string.assistant_pair, ask.name))
                            Text(ask.code, Modifier.fillMaxWidth(), style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
                            Text(stringResource(R.string.assistant_pair_check))
                        }
                        is Ask.Save -> {
                            Text(stringResource(R.string.assistant_save, ask.by, "%03d".format(ask.number), ask.was))
                            NameCut(ask.asked, ask.name, AssistantStore.PRESET_NAME)
                            SlotChoice(ask.choices, slot, ir = false) { slot = it }
                            OutlinedTextField(name, { name = it.filter { c -> c.code in 32..126 }.take(AssistantStore.PRESET_NAME) }, singleLine = true,
                                label = { Text(stringResource(R.string.assistant_name)) })
                            val chosen = ask.choices.getOrNull(slot)
                            if (slot == ask.number && ask.ownHolds != null) {
                                Text(stringResource(R.string.assistant_replaces, "%03d %s".format(slot, chosen?.name.orEmpty()),
                                    ask.ownHolds.joinToString().ifEmpty { stringResource(R.string.assistant_no_blocks) }))
                                Commands(ask.ownCommands)
                                if (ask.ownAgain) Text(stringResource(R.string.assistant_asks_again))
                            } else if (chosen?.empty == true) Text(stringResource(R.string.assistant_slot_empty))
                            else Text(stringResource(R.string.assistant_asks_again))
                        }
                        is Ask.Import -> {
                            val local = ask.file.isNotEmpty()
                            Text(stringResource(if (ask.capture) { if (local) R.string.assistant_import_capture_file else R.string.assistant_import_capture }
                                else if (local) R.string.assistant_import_ir_file else R.string.assistant_import_ir, ask.by))
                            Text(ask.title + if (ask.model.isNotEmpty() && ask.model != ask.title) " · " + ask.model else "", style = MaterialTheme.typography.titleMedium)
                            if (local) Text(ask.file, style = MaterialTheme.typography.bodySmall)
                            else Text(stringResource(R.string.assistant_import_from, ask.maker, ask.gear.ifEmpty { "?" }, ask.license.ifEmpty { "?" }))
                            NameCut(ask.asked, ask.name, HxViewModel.IR_NAME_MAX)
                            SlotChoice(ask.choices, slot, ir = true) { slot = it }
                            OutlinedTextField(name, { name = it.filter { c -> c.code in 32..126 }.take(HxViewModel.IR_NAME_MAX) }, singleLine = true,
                                label = { Text(stringResource(R.string.assistant_name)) })
                            if (ask.choices.getOrNull(slot)?.empty != true) Text(stringResource(R.string.assistant_asks_again))
                        }
                        is Ask.Replace -> {
                            val where = if (ask.ir) stringResource(R.string.ir_slot, ask.slot + 1) else "%03d".format(ask.slot)
                            Text(stringResource(R.string.assistant_replace, ask.by, where, ask.there, ask.newName))
                            if (!ask.ir) Text(ask.holds.joinToString("\n").ifEmpty { stringResource(R.string.assistant_no_blocks) })
                            else Text(stringResource(R.string.assistant_replace_ir_used))
                            Commands(ask.commands)
                            Text(stringResource(R.string.assistant_replace_copy, ask.copy))
                        }
                        is Ask.Settings -> SettingsAsked(ask, model)
                        is Ask.Pick -> {
                            Text(stringResource(if (ask.capture) R.string.assistant_pick_capture else R.string.assistant_pick_ir, ask.by))
                            Text(stringResource(R.string.assistant_pick_note), style = MaterialTheme.typography.bodySmall)
                        }
                        is Ask.Folder -> {
                            Text(stringResource(R.string.assistant_folder, ask.by))
                            Text(ask.folder, fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.assistant_folder_note), style = MaterialTheme.typography.bodySmall)
                        }
                        is Ask.SignIn -> Unit
                    }
                }
            },
            dismissButton = { TextButton(onClick = { assistant.answer(ask, false) }) { Text(stringResource(if (ask is Ask.Replace) R.string.assistant_keep else R.string.assistant_deny)) } },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() || ask is Ask.Pair || ask is Ask.Replace || ask is Ask.Settings || ask is Ask.Folder || ask is Ask.Pick, onClick = {
                    if (ask is Ask.Pick) return@TextButton picker()
                    if (ask is Ask.Save) { ask.slot = slot; ask.name = name }
                    if (ask is Ask.Import) { ask.slot = slot; ask.name = name }
                    assistant.answer(ask, true)
                }) {
                    Text(when (ask) {
                        is Ask.Pair, is Ask.Folder -> stringResource(R.string.assistant_let_in)
                        is Ask.Pick -> stringResource(R.string.assistant_pick_go)
                        is Ask.Import -> stringResource(R.string.assistant_import_go)
                        is Ask.Settings -> stringResource(R.string.hold_apply)
                        is Ask.Replace -> stringResource(R.string.assistant_replace_go, (if (ask.ir) "%d".format(ask.slot + 1) else "%03d".format(ask.slot)) + " " + ask.there)
                        else -> stringResource(R.string.save)
                    })
                }
            })
    }
}

/** What holding a footswitch will do in every preset: who asks, what it is and becomes, and what else the change reaches. */
@Composable
private fun SettingsAsked(ask: Ask.Settings, model: HxViewModel) {
    val labels = model.labels
    Text(stringResource(R.string.assistant_settings, ask.by))
    val h = ask.hold
    Text(stringResource(R.string.assistant_hold, "FS${h.n}", labels(h.before), labels(h.after)), style = MaterialTheme.typography.titleMedium)
    if (h.perPreset) Text(stringResource(R.string.assistant_hold_per_preset, "FS${h.via}"))
    // one setting that is the hold itself was just said
    if (ask.changes.size > 1 || h.via != null) for (c in ask.changes)
        Text("•  " + stringResource(R.string.hold_change, labels(c.name), c.before?.let { labels(it) } ?: "…", labels(c.after)), fontWeight = FontWeight.SemiBold)
    for (m in h.shared) Text(stringResource(R.string.hold_shared, "FS$m", "FS${h.via}"), color = MaterialTheme.colorScheme.error)
    val res = LocalResources.current
    val stops = remember(ask) { if (h.stops.isEmpty()) "" else cellNames(res, h.stops, blockRefs(model.state.value, model.catalog)) }
    if (stops.isNotEmpty()) Text(stringResource(R.string.hold_stops, "FS${h.via}", stops), color = MaterialTheme.colorScheme.error)
    for (k in ask.functions) Text(stringResource(R.string.assistant_settings_others, "FS$k"), color = MaterialTheme.colorScheme.error)
    Text(stringResource(R.string.assistant_settings_undo), style = MaterialTheme.typography.bodySmall)
}

/** The name asked for was not one the unit writes: which one is offered in its place. */
@Composable
private fun NameCut(asked: String, name: String, max: Int) { if (asked.isNotEmpty()) Text(stringResource(R.string.assistant_name_cut, max, asked, remember { name }), style = MaterialTheme.typography.bodySmall) }

/** The commands a stored preset sends, which its blocks do not tell. */
@Composable
private fun Commands(count: Int) { if (count > 0) Text(stringResource(R.string.assistant_commands, count)) }

/** Where it goes: every slot there is, the ones seen to be empty said so. */
@Composable
private fun SlotChoice(choices: List<Ask.Choice>, slot: Int, ir: Boolean, pick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    @Composable fun said(c: Ask.Choice): String {
        val number = if (ir) stringResource(R.string.ir_slot, c.slot + 1) else "%03d".format(c.slot)
        return number + (if (c.name.isEmpty()) "" else " · " + c.name) + (if (c.empty) " · " + stringResource(R.string.assistant_empty) else "")
    }
    Box {
        TextButton(onClick = { open = true }) { Text(choices.getOrNull(slot)?.let { said(it) } ?: "?") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // the empty ones first: they are what is suggested
            for (c in choices.sortedByDescending { it.empty }) DropdownMenuItem(text = { Text(said(c)) }, onClick = { open = false; pick(c.slot) })
        }
    }
}

/** An assistant asked for TONE3000 with nobody signed in: the sign-in is the person's, here, by the code TONE3000 gives. */
@Composable
private fun AssistantSignIn(assistant: Assistant, model: HxViewModel, ask: Ask.SignIn) {
    val st by model.state.collectAsState()
    var asked by remember { mutableStateOf(false) }
    // signed in: the question has nothing left to ask
    // started by the assistant for the person, or here: either way there is a code on its way
    LaunchedEffect(st.toneCode) { if (st.toneCode.isNotEmpty()) asked = true }
    LaunchedEffect(st.toneSigned, asked) { if (asked && model.tone3000.signedIn) assistant.answer(ask, true) }
    AppDialog(onDismissRequest = {}, dismissOnClickOutside = false,
        title = { Text(stringResource(R.string.assistant_signin_title)) },
        text = {
            Column(Modifier.rolling(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.assistant_signin, ask.by))
                if (st.toneCode.isNotEmpty()) {
                    Text(stringResource(R.string.tone_step_open))
                    ToneOpen(st.toneAddress)
                    Text(stringResource(R.string.tone_step_code))
                    ToneCode(st.toneCode)
                }
                if (st.message.isNotEmpty() && asked) Text(st.message)
            }
        },
        dismissButton = { TextButton(onClick = { if (asked) model.clearTone(); assistant.answer(ask, false) }) { Text(stringResource(R.string.assistant_not_now)) } },
        confirmButton = { TextButton(enabled = st.toneCode.isEmpty(), onClick = { asked = true; model.tonePair("ir") }) { Text(stringResource(R.string.tone_pair)) } })
}
