package br.app.hxpad

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.openPage
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.app.hxpad.core.PairingCode
import br.app.hxpad.platform.READS_QR
import br.app.hxpad.platform.rememberNetworkAccess
import br.app.hxpad.platform.stringResource

/**
 * "Connect over the network": the unit on a computer's USB, through the bridge running there. The bridges already paired are
 * one tap away; one found on the network, or typed, asks for the pairing code its screen shows, once.
 */
@Composable
fun NetConnect(model: HxViewModel, onClose: () -> Unit) {
    val saved by model.bridges.saved.collectAsStateWithLifecycle()
    val found by model.bridgeFinder.found.collectAsStateWithLifecycle()
    // what was typed last comes back: a code refused for one wrong letter is mended, not typed again
    var address by remember { mutableStateOf(model.bridge?.address.orEmpty()) }
    var code by remember { mutableStateOf(model.bridge?.code.orEmpty()) }
    var name by remember { mutableStateOf(model.bridge?.name.orEmpty()) }

    // Android 17 asks the user before an app talks to anything on the local network
    var refused by remember { mutableStateOf(false) }
    val network = rememberNetworkAccess { granted -> refused = !granted; if (granted) model.bridgeFinder.start() }
    LaunchedEffect(Unit) { if (!network.allowed()) network.ask() }
    // looked for only while this window is seen: out of sight it would keep the radio awake for nobody
    LifecycleStartEffect(Unit) {
        if (network.allowed()) model.bridgeFinder.start()
        onStopOrDispose { model.bridgeFinder.stop() }
    }

    val target = Bridges.address(address)
    val parsed = PairingCode.parse(code)
    fun go(b: Bridges.Bridge) { onClose(); model.connectBridge(b) }
    fun typed() { if (target != null && parsed != null) go(Bridges.Bridge(name.ifEmpty { target.first }, target.first, target.second, parsed.text)) }
    val typing = remember { FocusRequester() }        // where the code goes
    var scanning by rememberSaveable { mutableStateOf(false) }
    // the bridge touched in the list is the one asked for: its code read, it connects. Any other is asked as a link is
    // (BridgeOffer): the address is seen before anything connects
    if (scanning) return QrScan(onFound = { printed ->
        val read = whereItIs(printed, found)
        if (name.isNotEmpty() && read.address == address) go(read.copy(name = name)) else { onClose(); model.bridgeOffer.value = read }
    }, onClose = { scanning = false })

    AppDialog(onDismissRequest = onClose,
        title = { Text(stringResource(R.string.net_connect)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.net_how), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val context = LocalContext.current
                Text(buildAnnotatedString {
                    append(stringResource(R.string.net_board) + " ")
                    withLink(LinkAnnotation.Clickable("esp32", TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))) { runCatching { context.openPage(BOARD_PAGE) } }) { append(stringResource(R.string.net_board_how)) }
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // always there: some tablets have a camera and do not declare it; with none, the next screen says so
                if (READS_QR) Button(onClick = { scanning = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.qr_scan)) }
                if (refused) Text(stringResource(R.string.net_no_permission), color = MaterialTheme.colorScheme.error)
                if (saved.isNotEmpty()) {
                    Text(stringResource(R.string.net_saved), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    saved.forEach { b ->
                        // a paired bridge that the network announces at another address now is reached there
                        val now = found.firstOrNull { it.id.isNotEmpty() && it.id == b.id }?.let { b.copy(host = it.host, port = it.port) } ?: b
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { go(now) }.padding(vertical = 8.dp)) {
                                Text(b.name.ifEmpty { b.host })
                                Text(now.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { model.forgetBridge(b); if (address == b.address || address == now.address) { address = ""; code = ""; name = "" } }) { Text(stringResource(R.string.net_forget)) }
                        }
                    }
                }
                val fresh = found.filter { f -> saved.none { it.id == f.id && f.id.isNotEmpty() } }
                Text(stringResource(if (fresh.isEmpty()) R.string.net_searching else R.string.net_found), style = MaterialTheme.typography.titleSmall,
                    color = if (fresh.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
                fresh.forEach { f ->
                    Column(Modifier.fillMaxWidth().clickable { address = f.address; name = f.name; if (READS_QR) scanning = true else typing.requestFocus() }.padding(vertical = 8.dp)) {
                        Text(f.name)
                        Text(f.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                OutlinedTextField(address, { address = it.trim(); name = "" }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.net_address)) },
                    placeholder = { Text("192.168.0.10") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
                OutlinedTextField(code, { code = it.uppercase().take(40) }, Modifier.fillMaxWidth().focusRequester(typing), singleLine = true, label = { Text(stringResource(R.string.net_code)) },
                    supportingText = { Text(stringResource(R.string.net_code_hint)) }, textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Go),
                    // the keyboard covers the button on a tablet lying down
                    keyboardActions = KeyboardActions(onGo = { typed() }))
            }
        },
        confirmButton = {
            TextButton(enabled = target != null && parsed != null, onClick = ::typed) { Text(stringResource(R.string.net_go)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } })
}

/** The paired device used last, where the network says it is now; looked for only while this is on screen, and asking for nothing. Null with none paired. */
@Composable
internal fun lastPaired(model: HxViewModel): Bridges.Bridge? {
    val saved by model.bridges.saved.collectAsStateWithLifecycle()
    val found by model.bridgeFinder.found.collectAsStateWithLifecycle()
    val network = rememberNetworkAccess {}
    val any = saved.isNotEmpty()
    LifecycleStartEffect(any) {
        if (any && network.allowed()) model.bridgeFinder.start()
        onStopOrDispose { if (any) model.bridgeFinder.stop() }
    }
    return saved.firstOrNull()?.let { whereItIs(it, found) }
}

/** How the ESP32 board is made: a project apart, which nobody needs to use HXpad. */
internal const val BOARD_PAGE = "https://hxpad.app.br/esp32/"

/** What the ESP32 board says of itself where a computer's bridge says its version. */
internal fun isBoard(says: String?) = says?.startsWith("ESP32") == true

/** A code printed on a board (bridge/esp32) says the address of its own network: found on this one, by the same code's id, it is reached where it is. */
internal fun whereItIs(read: Bridges.Bridge, found: List<BridgeFinder.Found>): Bridges.Bridge =
    found.firstOrNull { it.id.isNotEmpty() && it.id == read.id }?.let { read.copy(name = it.name, host = it.host, port = it.port) } ?: read

/** What going through an offered bridge would end; over [Work] it is not offered: that has to finish first. */
enum class OfferEnds { Nothing, Demo, Session, Work }

/** A link asked to pair with a bridge (the bridge's QR code, read by the camera): asked first, as whoever made the link chose the bridge. */
@Composable
fun BridgeOffer(offer: Bridges.Bridge, ends: OfferEnds = OfferEnds.Nothing, onAccept: () -> Unit, onClose: () -> Unit) {
    AppDialog(onDismissRequest = onClose,
        title = { Text(stringResource(R.string.net_connect)) },
        text = {
            val asked = stringResource(R.string.net_offer, offer.address)
            Text(when (ends) {
                OfferEnds.Nothing -> asked
                OfferEnds.Demo -> asked + "\n\n" + stringResource(R.string.net_offer_demo)
                OfferEnds.Session -> asked + "\n\n" + stringResource(R.string.net_offer_session)
                OfferEnds.Work -> stringResource(R.string.net_offer_work)
            })
        },
        confirmButton = { if (ends != OfferEnds.Work) TextButton(onClick = onAccept) { Text(stringResource(R.string.net_go)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } })
}
