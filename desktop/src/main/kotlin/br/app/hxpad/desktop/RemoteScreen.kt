package br.app.hxpad.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.app.hxpad.AppDialog
import br.app.hxpad.R
import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.Qr
import br.app.hxpad.bridge.gui.Texts
import br.app.hxpad.bridge.gui.statusOf
import br.app.hxpad.platform.BackHandler
import br.app.hxpad.platform.Resources
import br.app.hxpad.platform.stringResource

/** What only the computer's version says, in English and in Portuguese side by side; the app's own texts are in res/values. */
internal class Words(portuguese: Boolean = Resources.portuguese) {
    private val pt = portuguese
    private fun t(en: String, br: String) = if (pt) br else en
    val status = Texts(portuguese, remote = true)
    val what = t("Edit this HX Stomp from a phone or tablet with HXpad, over your own network. This computer stays on, with the USB cable.",
        "Edite este HX Stomp por um celular ou tablet com o HXpad, na sua própria rede. O computador fica ligado, com o cabo USB.")
    val allow = t("Allow remote control", "Permitir controle remoto")
    fun away(who: String) = t("The HX Stomp is in use by $who", "O HX Stomp está em uso por $who")
    val back = t("It comes back here when the device leaves.", "Ele volta para cá quando o aparelho sair.")
    /** the way to have the unit back from a device: the screen's button and the bar's menu */
    val takeBack = t("Take back the HX Stomp", "Retomar o HX Stomp")
    val another = t("a phone or tablet", "um celular ou tablet")
    val wait = t("There is work going on in the HX Stomp. Close HXpad when it ends.", "Há um trabalho em andamento no HX Stomp. Feche o HXpad quando ele terminar.")
    // the icon by the clock, while the remote control is on
    val stays = t("HXpad stays by the clock so that remote control goes on; quit it from its icon there.",
        "O HXpad continua perto do relógio para o controle remoto seguir; para sair, use o ícone dele.")
    val openHxpad = t("Open HXpad", "Abrir o HXpad")
    val remote = t("Remote control", "Controle remoto")
}

/** The remote control's window: whether it is on, how it goes, and what a device needs to reach it. */
@Composable
internal fun RemoteDialog(remote: RemoteControl, words: Words, onClose: () -> Unit) {
    val on by remote.on.collectAsState()
    val view by remote.view.collectAsState()
    var renew by remember { mutableStateOf(false) }
    if (renew) return AppDialog(onDismissRequest = { renew = false }, title = { Text(words.status.newCodeTitle) }, text = { Text(words.status.newCodeQuestion) },
        dismissButton = { TextButton(onClick = { renew = false }) { Text(stringResource(R.string.cancel)) } },
        confirmButton = { TextButton(onClick = { renew = false; remote.newCode() }) { Text(words.status.newCodeYes) } })
    AppDialog(onDismissRequest = onClose, title = { Text(stringResource(R.string.remote_control)) },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
        dismissButton = { if (on && view.serving != null && !view.installing) TextButton(onClick = { renew = true }) { Text(words.status.newCode) } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(words.what)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(words.allow, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(checked = on, onCheckedChange = remote::set, enabled = !view.installing)
                }
                if (!on) return@Column
                val status = statusOf(view, words.status, Os.current())
                Text(status.line, style = MaterialTheme.typography.titleMedium)
                if (status.help.isNotEmpty()) Text(status.help)
                view.serving?.let { s ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        QrPicture(s.link)
                        SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(words.status.code, style = MaterialTheme.typography.labelMedium); Text(s.code, fontFamily = FontFamily.Monospace)
                            Text(words.status.address, style = MaterialTheme.typography.labelMedium); Text(s.shown, fontFamily = FontFamily.Monospace)
                        } }
                    }
                    Text(words.status.keep, style = MaterialTheme.typography.bodySmall)
                }
            }
        })
}

@Composable
private fun QrPicture(text: String) {
    val dark = remember(text) { Qr.encode(text) } ?: return
    Canvas(Modifier.size(168.dp).background(Color.White)) {
        val cell = size.width / (dark.size + 8)         // four white cells around it, as the standard asks
        dark.forEachIndexed { y, row -> row.forEachIndexed { x, d -> if (d) drawRect(Color.Black, Offset((x + 4) * cell, (y + 4) * cell), Size(cell + 0.5f, cell + 0.5f)) } }
    }
}

/** In the editor's place while a device has the unit: who has it, and the way to have it back. */
@Composable
internal fun Away(remote: RemoteControl, words: Words) {
    val view by remote.view.collectAsState()
    BackHandler {}
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (view.installing) words.status.installing else words.away(view.device ?: words.another), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(if (view.installing) words.status.installingHelp else words.back, Modifier.widthIn(max = 520.dp), textAlign = TextAlign.Center)
        if (!view.installing) Button(onClick = remote::useHere) { Text(words.takeBack) }
    }
}
