package br.app.hxpad

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.app.hxpad.platform.stringResource
import kotlinx.coroutines.delay

/** The "AI assistant" window of a phone or tablet: the Claude switch, how it goes, and how Claude is paired (PhoneClaude.kt). */
@Composable
internal fun ClaudeDialog(claude: PhoneClaude, onClose: () -> Unit) {
    val st by claude.relay.state.collectAsState()
    val refused by claude.refused.collectAsState()
    val context = LocalContext.current
    // the notification is how a question reaches the person while they are in Claude; refused, the rest works the same
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val turn = { on: Boolean ->
        claude.turn(on)
        if (on && Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    // a tablet lying down has no height for one column: what is done to pair goes beside the rest
    val window = windowClass()
    val beside = !window.compactWidth && window.width > window.height
    // in one column, while Claude is being paired only what pairs it is there: the rest is read before and after
    val pairingNow = !beside && st.on && st.connected && (!st.linked || st.code != null)
    AppDialog(onDismissRequest = onClose, widest = if (beside) 840.dp else 560.dp, title = { Text(stringResource(R.string.assistant)) },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
        dismissButton = if (st.linked) ({ TextButton(onClick = claude.relay::revoke) { Text(stringResource(R.string.claude_end)) } }) else null,
        text = {
            val state: @Composable () -> Unit = {
                if (!pairingNow) Text(stringResource(R.string.claude_what))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.claude), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(checked = st.on, onCheckedChange = turn)
                }
                if (refused) Text(stringResource(R.string.claude_refused), color = MaterialTheme.colorScheme.error)
                if (st.revoking) Waits(stringResource(R.string.claude_ending))
                if (st.on) HowItGoes(st)
            }
            val notes: @Composable () -> Unit = {
                Text(stringResource(R.string.claude_not_here), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.claude_keep_open), style = MaterialTheme.typography.bodySmall)
            }
            val gap = Arrangement.spacedBy(if (window.compactHeight) 8.dp else 12.dp)
            if (beside && st.on && st.connected) Row(Modifier.rolling(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = gap) { state(); notes() }
                Column(Modifier.weight(1f), verticalArrangement = gap) { Pairing(claude, st) }
            } else Column(Modifier.rolling(), verticalArrangement = gap) {
                state()
                if (st.on && st.connected) Pairing(claude, st)
                if (!pairingNow) notes()
            }
        })
}

/** A line with the sign that something is being waited for. */
@Composable
private fun Waits(text: String) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
    val what = stringResource(R.string.working)
    CircularProgressIndicator(Modifier.size(24.dp).semantics { contentDescription = what }, strokeWidth = 3.dp)
    Text(text)
}

@Composable
private fun HowItGoes(st: RelayState) {
    when {
        st.trouble == Trouble.NO_INTERNET -> Waits(stringResource(R.string.claude_no_internet))
        st.trouble == Trouble.FULL -> Waits(stringResource(R.string.claude_full))
        st.trouble == Trouble.UNREACHABLE -> Waits(stringResource(R.string.claude_unreachable))
        !st.connected -> Waits(stringResource(R.string.claude_connecting))
        st.pairing -> Waits(stringResource(R.string.claude_pairing))
        else -> Text(stringResource(if (st.linked) R.string.claude_paired else R.string.claude_ready), style = MaterialTheme.typography.titleMedium)
    }
    if (st.limitUntil > System.currentTimeMillis()) {
        val at = remember(st.limitUntil) { java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(st.limitUntil)) }
        Text(stringResource(R.string.claude_day_limit, st.limit, at), color = MaterialTheme.colorScheme.error)
    }
}

/** The address for Claude and the code for its sign-in page. */
@Composable
private fun Pairing(claude: PhoneClaude, st: RelayState) {
    @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(st.code) { while (st.code != null) { now = System.currentTimeMillis(); delay(1000) } }
    val code = st.code?.takeIf { st.codeUntil > now }
    if (code != null) {
        Text(code, Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineLarge, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center)
        val left = (st.codeUntil - now + 999) / 1000
        Text(stringResource(R.string.claude_code_left, "%d:%02d".format(left / 60, left % 60)), Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    }
    if (st.askingCode) Waits(stringResource(R.string.claude_asking_code))
    if (st.tooMany) Text(stringResource(R.string.claude_too_many), color = MaterialTheme.colorScheme.error)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (code == null) Button(onClick = claude.relay::newCode, enabled = !st.askingCode) { Text(stringResource(R.string.claude_get_code)) }
        else OutlinedButton(onClick = { clipboard.setText(AnnotatedString(code)) }) { Text(stringResource(R.string.claude_copy_code)) }
    }
    if (!st.linked || code != null) {
        Text(stringResource(R.string.claude_steps), style = MaterialTheme.typography.bodySmall)
        val address = Relay.ADDRESS + "/mcp"
        Text(address, fontWeight = FontWeight.SemiBold)
        OutlinedButton(onClick = { clipboard.setText(AnnotatedString(address)) }) { Text(stringResource(R.string.claude_copy_address)) }
    }
}

/** What waits for the person, over whatever screen is there: Claude asking to be let in, and a sign-in to TONE3000 it asked for. */
@Composable
internal fun ClaudeAsks(claude: PhoneClaude) {
    AssistantAsks(claude.assistant, claude.model)
    val st by claude.relay.state.collectAsState()
    val ask = st.asks ?: return
    AppDialog(onDismissRequest = {}, dismissOnClickOutside = false, title = { Text(stringResource(R.string.claude_ask_title)) },
        text = {
            Column(Modifier.rolling(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.claude_ask), fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.claude_ask_only))
                Text(ask.number, Modifier.fillMaxWidth(), style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
                Text(stringResource(R.string.claude_ask_same))
            }
        },
        dismissButton = { TextButton(onClick = { claude.relay.answer(ask, false) }) { Text(stringResource(R.string.assistant_deny)) } },
        confirmButton = { TextButton(onClick = { claude.relay.answer(ask, true) }) { Text(stringResource(R.string.assistant_let_in)) } })
}
