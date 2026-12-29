package br.app.hxpad

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.app.hxpad.platform.stringResource

/** The window of the AI assistant's door (Assistant.kt): whether it is open, and who was let in. */
@Composable
internal fun AssistantDialog(assistant: Assistant, claude: ClaudeSetup? = null, separator: Separator? = null, recorder: Recorder? = null, onClose: () -> Unit) {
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
                else if (st.on && st.programs.isEmpty()) Text(stringResource(R.string.assistant_on))
                else if (st.on) Text(stringResource(R.string.assistant_programs, st.programs.joinToString(", ")))
                if (claude != null) Connect(assistant, claude, st.outdated)
                ToneBuilder(separator, recorder)
                Text(stringResource(R.string.assistant_how), style = MaterialTheme.typography.bodySmall)
            }
        })
}

/** The short ways in: Claude's app by its own installation screen, Claude Code by a command to paste. */
@Composable
private fun Connect(assistant: Assistant, claude: ClaudeSetup, outdated: Boolean) {
    // what was last done here, said under the buttons
    var did by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
    Text(stringResource(R.string.assistant_connect), style = MaterialTheme.typography.titleMedium)
    val came = remember(claude) { claude.came }
    // beside the button that puts it right
    if (outdated) Text(stringResource(if (came) R.string.assistant_old else R.string.assistant_old_plain), fontWeight = FontWeight.SemiBold)
    if (came) {
        Button(enabled = !busy, onClick = {
            busy = true; did = null
            assistant.set(true)
            scope.launch {
                val opened = withContext(Dispatchers.IO) { runCatching { claude.install() }.getOrDefault(false) }
                did = if (opened) R.string.assistant_next else R.string.assistant_no_claude
                busy = false
            }
        }) { Text(stringResource(R.string.assistant_install)) }
        Text(stringResource(R.string.assistant_install_note), style = MaterialTheme.typography.bodySmall)
        if (did == R.string.assistant_next) Text(stringResource(R.string.assistant_next), fontWeight = FontWeight.SemiBold)
        if (did == R.string.assistant_no_claude) {
            Text(stringResource(R.string.assistant_no_claude), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { runCatching { claude.download() } }) { Text(stringResource(R.string.assistant_get_claude)) }
        }
    }
    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(ClaudeSetup.COMMAND)); did = R.string.assistant_code_next }) { Text(stringResource(R.string.assistant_code_copy)) }
    Text(stringResource(R.string.assistant_code_note), style = MaterialTheme.typography.bodySmall)
    if (did == R.string.assistant_code_next) Text(stringResource(R.string.assistant_code_next), fontWeight = FontWeight.SemiBold)
}

/** Tone Builder: what makes the tones an assistant builds more exact, all of it the person's choice. */
@Composable
private fun ToneBuilder(separator: Separator?, recorder: Recorder?) {
    if (separator == null && recorder == null) return
    Text(stringResource(R.string.builder), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.builder_what))
    if (separator != null) {
        val st by separator.state.collectAsState()
        Text(stringResource(R.string.separate_title), fontWeight = FontWeight.SemiBold)
        when (st.phase) {
            Separator.Phase.OFF -> {
                Text(stringResource(R.string.separate_without))
                Text(stringResource(R.string.separate_terms), style = MaterialTheme.typography.bodySmall)
                if (st.said != 0) Text(stringResource(st.said), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = separator::enable) { Text(stringResource(R.string.separate_enable)) }
            }
            Separator.Phase.FETCHING -> {
                Text(stringResource(R.string.separate_fetching, st.done))
                LinearProgressIndicator(progress = { st.done / 100f }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = separator::cancel) { Text(stringResource(R.string.cancel)) }
            }
            Separator.Phase.READY -> {
                Text(stringResource(R.string.separate_ready))
                TextButton(onClick = separator::remove) { Text(stringResource(R.string.separate_remove)) }
            }
        }
    }
    if (recorder != null) Recordings(recorder)
}

/** The recordings of the person's playing kept here, and the one place where they are deleted. */
@Composable
private fun Recordings(recorder: Recorder) {
    val st by recorder.state.collectAsState()
    var changed by remember { mutableStateOf(0) }
    var asks by remember { mutableStateOf<Int?>(null) }
    var kept by remember { mutableStateOf(emptyList<Own>()) }
    LaunchedEffect(st.phase, changed) { kept = withContext(Dispatchers.IO) { recorder.kept.list() } }
    if (kept.isEmpty()) return
    Text(stringResource(R.string.own_kept), fontWeight = FontWeight.SemiBold)
    for (o in kept) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val day = remember(o.at) { java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT).format(java.util.Date(o.at)) }
        Text("#${o.id} · ${o.model} · ${o.part} · $day", Modifier.weight(1f))
        // the yes is not where the first click was: two in a row delete nothing
        if (asks == o.id) {
            TextButton(onClick = { recorder.kept.remove(o.id); asks = null; changed++ }) { Text(stringResource(R.string.own_delete_sure), color = MaterialTheme.colorScheme.error) }
            TextButton(onClick = { asks = null }) { Text(stringResource(R.string.cancel)) }
        } else TextButton(onClick = { asks = o.id }) { Text(stringResource(R.string.own_delete)) }
    }
}

/** What the app itself asks for an assistant, over whatever screen is there: to let it in, and to sign in to TONE3000. The rest is asked in the conversation. */
@Composable
internal fun AssistantAsks(assistant: Assistant, model: HxViewModel) {
    val st by assistant.state.collectAsState()
    when (val ask = st.asks) {
        is Ask.SignIn -> AssistantSignIn(assistant, model, ask)
        is Ask.Pair -> AppDialog(onDismissRequest = {}, dismissOnClickOutside = false,
            title = { Text(stringResource(R.string.assistant_pair_title)) },
            text = {
                Column(Modifier.rolling(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.assistant_pair, ask.name))
                    Text(ask.code, Modifier.fillMaxWidth(), style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
                    Text(stringResource(R.string.assistant_pair_check))
                    Text(stringResource(R.string.assistant_pair_asks))
                }
            },
            dismissButton = { TextButton(onClick = { assistant.answer(ask, false) }) { Text(stringResource(R.string.assistant_deny)) } },
            confirmButton = { TextButton(onClick = { assistant.answer(ask, true) }) { Text(stringResource(R.string.assistant_let_in)) } })
        else -> Unit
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
