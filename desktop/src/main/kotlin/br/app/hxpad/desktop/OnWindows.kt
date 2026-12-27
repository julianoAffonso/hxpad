package br.app.hxpad.desktop

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import br.app.hxpad.AppDialog
import br.app.hxpad.R
import br.app.hxpad.bridge.windows.Prepare
import br.app.hxpad.bridge.windows.Registry
import br.app.hxpad.platform.Context
import br.app.hxpad.platform.Resources
import br.app.hxpad.platform.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.swing.JOptionPane

/** What HXpad does only on Windows. Not tried on a Windows PC. */
internal val onWindows get() = br.app.hxpad.bridge.Os.current() == br.app.hxpad.bridge.Os.WINDOWS

/**
 * hxpad:// links (TONE3000's sign-in, a bridge's QR code): a key of the user's own in the registry, written by the packaged
 * program each time it starts, so that a folder that was moved is followed; `--unregister-links` takes it away. The link is the
 * program's first argument (see [arguments]).
 */
internal object WindowsLinks {
    private const val KEY = "HKEY_CURRENT_USER\\Software\\Classes\\hxpad"
    private const val COMMAND = "$KEY\\shell\\open\\command"

    fun body(exe: String) = "[$KEY]\r\n@=\"URL:HXpad\"\r\n\"URL Protocol\"=\"\"\r\n\r\n[$COMMAND]\r\n@=${Registry.quoted("\"$exe\" \"%1\"")}\r\n"

    fun register(exe: String, registry: Registry = Registry()): Boolean =
        registry.get(COMMAND)?.contains(Registry.quoted("\"$exe\" \"%1\"")) == true || registry.put(body(exe))

    fun unregister(registry: Registry = Registry()) = registry.delete(KEY)

    /**
     * What a link brought is one argument and nothing more: a link written to break out of its quotes would add words of its
     * own after it, which are not listened to.
     */
    fun arguments(args: Array<String>): Array<String> = if (args.firstOrNull()?.startsWith("hxpad:") == true) arrayOf(args[0]) else args
}

/** `HXpad.exe --prepare-windows` and `--undo-windows`: the program has no console, so it asks in a window. */
internal fun prepareInAWindow(undo: Boolean, folder: File) {
    val words = Prepare.Words(Resources.portuguese)
    val question = if (undo) (if (Resources.portuguese) "Desfazer o preparo que o HXpad fez no Windows para o HX Stomp?" else "Take back what HXpad prepared in Windows for the HX Stomp?") else words.what
    if (JOptionPane.showConfirmDialog(null, "<html><body style='width: 320px'>${question.replace("\n", "<br>")}</body></html>", "HXpad", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return
    val done = Prepare.ask(undo, folder)
    val told = if (undo && done == Prepare.Outcome.DONE) (if (Resources.portuguese) "Desfeito." else "Taken back.") else words.told(done)
    JOptionPane.showMessageDialog(null, told, "HXpad", JOptionPane.INFORMATION_MESSAGE)
}

/** Offers Prepare Windows once, when the unit is there and its control interface has no driver. */
@Composable
internal fun WindowsOffer(look: () -> Prepare.State = { Prepare.look() }) {
    var ask by remember { mutableStateOf(false) }
    var told by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val words = remember { Prepare.Words(Resources.portuguese) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3000)
            if (withContext(Dispatchers.IO) { look() } == Prepare.State.NEEDED) { ask = true; break }
            delay(3000)
        }
    }
    if (ask) AppDialog(onDismissRequest = { ask = false }, title = { Text(words.title) }, text = { Text(words.what) },
        confirmButton = { TextButton(onClick = { ask = false; scope.launch { told = words.told(withContext(Dispatchers.IO) { Prepare.ask(false, Context.home) }) } }) { Text(words.yes) } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text(stringResource(R.string.close)) } })
    told?.let { AppDialog(onDismissRequest = { told = null }, title = { Text(words.title) }, text = { Text(it) },
        confirmButton = { TextButton(onClick = { told = null }) { Text(stringResource(R.string.close)) } }) }
}
