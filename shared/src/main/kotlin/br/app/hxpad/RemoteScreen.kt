package br.app.hxpad

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.Qr
import br.app.hxpad.bridge.gui.Texts
import br.app.hxpad.bridge.gui.statusOf
import br.app.hxpad.platform.BackHandler
import br.app.hxpad.platform.stringResource

/**
 * What the remote control says on a computer and, with [phone], on a phone or tablet, in English and in Portuguese side by side as in
 * the Bridge's own [Texts], which it goes on using; the app's other texts are in res/values.
 */
internal class Words(portuguese: Boolean, val phone: Boolean = false) {
    private val pt = portuguese
    private fun t(en: String, br: String) = if (pt) br else en
    val status = Texts(portuguese, remote = true, phone = phone)
    val what = if (phone) t("Edit the HX Stomp on this device's USB from another phone, tablet or computer with HXpad, over your own network.",
        "Edite o HX Stomp ligado no USB deste celular ou tablet por outro dispositivo com o HXpad, na sua própria rede.")
        else t("Edit this HX Stomp from a phone or tablet with HXpad, over your own network. This computer stays on, with the USB cable.",
        "Edite este HX Stomp por um celular ou tablet com o HXpad, na sua própria rede. O computador fica ligado, com o cabo USB.")
    /** why the switch cannot be turned on */
    fun why(b: Blocked) = when (b) {
        Blocked.NO_UNIT -> if (phone) t("Plug the HX Stomp into this device's USB port and turn it on. Then this can be turned on.", "Conecte o cabo USB do HX Stomp neste celular ou tablet e ligue o aparelho. Aí dá para ligar aqui.")
            else t("Plug the HX Stomp into this computer's USB port and turn it on. Then this can be turned on.", "Conecte o cabo USB do HX Stomp neste computador e ligue o aparelho. Aí dá para ligar aqui.")
        Blocked.ELSEWHERE -> t("The HX Stomp you are editing is on another device. Remote control is for one on this device's own USB port.",
            "O HX Stomp que você está editando está em outro dispositivo. O controle remoto é para um ligado no USB daqui.")
        Blocked.DEMO -> t("You are trying HXpad without a unit. Leave that first, and plug in the HX Stomp.", "Você está experimentando o HXpad sem aparelho. Saia disso antes e ligue o HX Stomp.")
    }
    val allow = t("Allow remote control", "Permitir controle remoto")
    fun away(who: String) = t("The HX Stomp is in use by $who", "O HX Stomp está em uso por $who")
    val back = t("It comes back here when the device leaves.", if (phone) "Ele volta para cá quando o outro dispositivo sair." else "Ele volta para cá quando o aparelho sair.")
    /** the way to have the unit back from a device: the screen's button and the bar's menu */
    val takeBack = t("Take back the HX Stomp", "Retomar o HX Stomp")
    val another = if (phone) t("another device", "outro dispositivo") else t("a phone or tablet", "um celular ou tablet")
    val wait = t("There is work going on in the HX Stomp. Close HXpad when it ends.", "Há um trabalho em andamento no HX Stomp. Feche o HXpad quando ele terminar.")
    // the icon by the clock, while the remote control is on
    val stays = t("HXpad stays by the clock, with remote control on. To quit, use its icon there.",
        "O HXpad continua ao lado do relógio, com o controle remoto ligado. Para sair, use o ícone dele.")
    val openHxpad = t("Open HXpad", "Abrir o HXpad")
    val remote = t("Remote control", "Controle remoto")
}

/** The remote control's window: whether it is on, how it goes, and what a device needs to reach it. */
@Composable
internal fun RemoteDialog(remote: RemoteControl, words: Words, /** turning it on or off, where the system is asked for something first */ onTurn: (Boolean) -> Unit = remote::set,
                          /** what the system it runs on has to say of it */ more: @Composable (on: Boolean) -> Unit = {}, onClose: () -> Unit) {
    val on by remote.on.collectAsState()
    val view by remote.view.collectAsState()
    val blocked by remote.blocked.collectAsState()
    var renew by remember { mutableStateOf(false) }
    // a phone is held up where others see its screen: there the code, and the QR code that holds it, wait to be asked for
    var shown by remember { mutableStateOf(!words.phone) }
    if (renew) return AppDialog(onDismissRequest = { renew = false }, title = { Text(words.status.newCodeTitle) }, text = { Text(words.status.newCodeQuestion) },
        dismissButton = { TextButton(onClick = { renew = false }) { Text(stringResource(R.string.cancel)) } },
        confirmButton = { TextButton(onClick = { renew = false; remote.newCode() }) { Text(words.status.newCodeYes) } })
    AppDialog(onDismissRequest = onClose, title = { Text(stringResource(R.string.remote_control)) },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
        dismissButton = { if (on && view.serving != null && !view.installing) TextButton(onClick = { renew = true }) { Text(words.status.newCode) } },
        text = {
            Column(Modifier.rolling(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(words.what)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(words.allow, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(checked = on, onCheckedChange = onTurn, enabled = !view.installing && (on || blocked == null))
                }
                if (!on) blocked?.let { Text(words.why(it)) }
                if (!on) { more(false); return@Column }
                val status = statusOf(view, words.status, Os.current())
                Text(status.line, style = MaterialTheme.typography.titleMedium)
                val help = blocked?.takeIf { view.waiting && it != Blocked.NO_UNIT }?.let(words::why) ?: status.help
                if (help.isNotEmpty()) Text(help)
                view.serving?.let { s ->
                    if (words.phone && view.device != null && !view.installing) OutlinedButton(onClick = remote::useHere) { Text(words.status.disconnect) }
                    // side by side where there is room, one under the other on a phone held upright
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        if (shown) QrPicture(s.link)
                        SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(words.status.code, style = MaterialTheme.typography.labelMedium)
                            if (shown) Text(s.code, fontFamily = FontFamily.Monospace) else TextButton(onClick = { shown = true }) { Text(words.status.showCode) }
                            Text(words.status.address, style = MaterialTheme.typography.labelMedium); Text(s.shown, fontFamily = FontFamily.Monospace)
                        } }
                    }
                    Text(words.status.keep, style = MaterialTheme.typography.bodySmall)
                }
                more(true)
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
