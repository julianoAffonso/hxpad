package br.app.hxpad

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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
internal fun AssistantAsks(assistant: Assistant) {
    val st by assistant.state.collectAsState()
    val ask = st.asks ?: return
    AppDialog(onDismissRequest = {}, dismissOnClickOutside = false,
        title = { Text(stringResource(if (ask is Ask.Pair) R.string.assistant_pair_title else R.string.assistant_save_title)) },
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
                        if (ask.name != ask.was) Text(stringResource(R.string.assistant_save_name, ask.name))
                        Text(stringResource(R.string.assistant_save_check))
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = { assistant.answer(ask, false) }) { Text(stringResource(R.string.assistant_deny)) } },
        confirmButton = { TextButton(onClick = { assistant.answer(ask, true) }) { Text(stringResource(if (ask is Ask.Pair) R.string.assistant_let_in else R.string.save)) } })
}
