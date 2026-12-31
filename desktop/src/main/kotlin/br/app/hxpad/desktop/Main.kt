package br.app.hxpad.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.DefaultWindowExceptionHandlerFactory
import androidx.compose.ui.window.LocalWindowExceptionHandlerFactory
import androidx.compose.ui.window.WindowExceptionHandler
import androidx.compose.ui.window.WindowExceptionHandlerFactory
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import br.app.hxpad.Shortcuts
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.lifecycle.ViewModelStore
import br.app.hxpad.App
import br.app.hxpad.AppDialog
import br.app.hxpad.Assistant
import br.app.hxpad.AssistantAsks
import br.app.hxpad.AssistantDialog
import br.app.hxpad.ClaudeSetup
import br.app.hxpad.AssistantTools
import br.app.hxpad.Away
import br.app.hxpad.Bridges
import br.app.hxpad.BuildConfig
import br.app.hxpad.HxViewModel
import br.app.hxpad.R
import br.app.hxpad.RemoteControl
import br.app.hxpad.RemoteDialog
import br.app.hxpad.UnitWork
import br.app.hxpad.Words
import br.app.hxpad.bridge.windows.FolderUpdate
import br.app.hxpad.bridge.windows.Prepare
import br.app.hxpad.platform.Context
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.Back
import br.app.hxpad.platform.Files
import br.app.hxpad.platform.LocalContext
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.onMain
import br.app.hxpad.platform.openPage
import br.app.hxpad.platform.stringResource
import kotlinx.coroutines.flow.collectLatest

/** HXpad on a computer: the app's own screens over the computer's USB. */
@OptIn(ExperimentalComposeUiApi::class)
fun main(given: Array<String>) {
    val args = WindowsLinks.arguments(given)
    // Windows: the same program started again as the administrator, or a newer copy taking the old one's place (bridge/…/windows)
    if (args.firstOrNull() == Prepare.PREPARE_ELEVATED || args.firstOrNull() == Prepare.UNDO_ELEVATED) kotlin.system.exitProcess(Prepare.elevated(args[0]))
    if (args.firstOrNull() == FolderUpdate.SWAP) kotlin.system.exitProcess(FolderUpdate.helper(args.toList()))
    if (onWindows && (args.firstOrNull() == Prepare.PREPARE || args.firstOrNull() == Prepare.UNDO)) return prepareInAWindow(args[0] == Prepare.UNDO, Context.home)
    if (onWindows && args.firstOrNull() == "--unregister-links") { WindowsLinks.unregister(); return }
    // what an update asks of the copy it brought, before that one takes the place of this
    if ("--version" in args) return println(BuildConfig.VERSION_NAME)
    System.setProperty("apple.awt.enableTemplateImages", "true")      // a Mac paints the icon for its bar; read once, before the screen
    // the package's own libusb is with what came beside the program
    System.getProperty("compose.application.resources.dir")?.let { if (System.getProperty("hxpad.libdir") == null) System.setProperty("hxpad.libdir", it) }
    if ("--check-separator" in args) kotlin.system.exitProcess(br.app.hxpad.SeparateEngine.check(System.out))
    if ("--check-libusb" in args) kotlin.system.exitProcess(br.app.hxpad.bridge.LibUsbLocator.check(System.out))
    if (NoScreen.OPTION in args) {
        if (onWindows) javax.swing.JOptionPane.showMessageDialog(null, NoScreen.onlyLinux, "HXpad", javax.swing.JOptionPane.INFORMATION_MESSAGE)       // it has no console to say it in
        kotlin.system.exitProcess(NoScreen.main(args.filter { it != NoScreen.OPTION }))
    }
    val linux = br.app.hxpad.bridge.Os.current() == br.app.hxpad.bridge.Os.LINUX
    if (linux && java.awt.GraphicsEnvironment.isHeadless()) noWindow()
    // a Mac hands a second launch, and a link, to the program that runs; elsewhere a new one starts, and Single sees to it
    val single = if (br.app.hxpad.bridge.Os.current() == br.app.hxpad.bridge.Os.MAC) null
        else Single(Context.home, beforeSend = { if (onWindows) br.app.hxpad.bridge.windows.Windows.letForward() }).also {
            if (!it.claim(Single.message(args))) {
                if (it.toldBy == Single.TERMINAL) runCatching { javax.swing.JOptionPane.showMessageDialog(null, NoScreen.takenHere, "HXpad", javax.swing.JOptionPane.INFORMATION_MESSAGE) }.onFailure { println(NoScreen.takenHere) }
                return
            }
        }
    var asked: java.awt.desktop.QuitResponse? = null
    if (onWindows) System.getProperty("jpackage.app-path")?.let { exe ->
        kotlin.concurrent.thread(name = "windows-start", isDaemon = true) { WindowsLinks.register(exe) }
        FolderUpdate.folder(java.io.File(exe))?.let(FolderUpdate::cleanLater)
    }
    // Linux names a program's windows after the class at the bottom of the thread that first reaches the screen, and the menu entry
    // (install.sh, StartupWMClass) goes by that name: reached here, before the model's own threads can be the first
    if (linux) try { java.awt.Toolkit.getDefaultToolkit() } catch (e: Throwable) { noWindow() }       // a display is named, and does not answer
    val app = Application()
    ErrorWindow.start(app)
    val model = HxViewModel(app)
    val remote = remoteOf(app, model)
    val assistant = assistantOf(app, model)
    val claude = ClaudeInstall(app)
    val words = Words()
    val owned = ViewModelStore().apply { put("hx", model) }       // cleared as Android clears it: the session ends in order
    application(exitProcessOnExit = false) {
        var remoteOpen by remember { mutableStateOf(false) }
        var refused by remember { mutableStateOf(false) }
        // over work on the unit nothing here ends: a backup, a restore or a firmware is not cut short by a window that closes
        // where the window was left, on the screen it was on
        val windows = remember { app.kept("window") }
        val place = remember { Place.state(windows) }
        // with the remote control on, a closed window leaves the program in the bar (Stay.kt): put away, never without that icon
        var putAway by remember { mutableStateOf(false) }
        var icon by remember { mutableStateOf(false) }
        var telling by remember { mutableStateOf(false) }
        var shows by remember { mutableStateOf(0) }
        val on by remote.on.collectAsState()
        val hidden = hidden(putAway, on, icon)
        val show: () -> Unit = { putAway = false; place.isMinimized = false; shows++ }
        // a question of the assistant's is answered on the screen: the window comes to it
        remember { assistant.attention = { onMain { show() } } }
        val quit: () -> Unit = { refused = UnitWork.running.value > 0 || !remote.end(); if (!refused) { Place.keep(windows, place); single?.close(); exitApplication() } else show() }
        val close: () -> Unit = { when (closing(remote.on.value, icon, windows.getBoolean(TOLD, false))) { Closing.QUIT -> quit(); Closing.TELL -> telling = true; Closing.HIDE -> putAway = true } }
        androidx.compose.runtime.LaunchedEffect(on, icon) { if (!on || !icon) putAway = false }
        if (on) BarIcon(remote, words, there = { icon = it }, open = show, quit = quit)
        // the Dock's icon, or the program opened again
        remember { runCatching { java.awt.Desktop.getDesktop().addAppEventListener(java.awt.desktop.AppReopenedListener { onMain { show() } }) } }
        remember { model.updater.leave = { quit(); !refused } }
        // a Mac's Cmd-Q, and the end of its session: the system is answered no at once over work, and yes only when all is closed, so a
        // computer being turned off waits for that and is not held
        remember { runCatching { java.awt.Desktop.getDesktop().setQuitHandler { _, answer -> onMain { quit(); if (refused) answer.cancelQuit() else asked = answer } } } }
        androidx.compose.runtime.LaunchedEffect(place) {
            androidx.compose.runtime.snapshotFlow { listOf(place.position, place.size, place.placement, place.isMinimized) }.collectLatest { kotlinx.coroutines.delay(400); Place.keep(windows, place) }
        }
        // as Android's app in front and behind: a window put away asks the unit for no levels
        androidx.compose.runtime.LaunchedEffect(place.isMinimized || hidden) { if (place.isMinimized || hidden) model.leftFront() else model.cameToFront() }
        // an error of the window's own is taken here while the window is still there to be drawn; then Compose does what it does
        CompositionLocalProvider(LocalWindowExceptionHandlerFactory provides reporting) {
        Window(onCloseRequest = close, title = "HXpad", state = place, visible = !hidden, icon = remember { windowIcon() },
            onKeyEvent = { it.type == KeyEventType.KeyDown && (it.key == Key.Escape && Back.go() || shortcut(it)) }) {
            // the size a phone standing has: smaller than that nothing was drawn for
            remember { window.minimumSize = java.awt.Dimension(LEAST_WIDE, LEAST_TALL) }
            // back from TONE3000's page, or a bridge's own link: the window comes to the front with it
            remember { onLinks { taken(it, model); show() } }
            remember { single?.listen { link -> onMain { link?.let { taken(Uri.parse(it), model) }; show() } } }
            androidx.compose.runtime.LaunchedEffect(shows) { if (shows > 0) { runCatching { java.awt.Desktop.getDesktop().requestForeground(true) }; window.toFront() } }
            // a program left open for days hears of a new version when it is gone back to
            androidx.compose.runtime.DisposableEffect(Unit) {
                val back = object : java.awt.event.WindowAdapter() { override fun windowActivated(e: java.awt.event.WindowEvent?) { model.checkUpdate() } }
                window.addWindowListener(back); onDispose { window.removeWindowListener(back) }
            }
            Content(app, model, remote, words, remoteOpen, { remoteOpen = it }, if (refused) ({ refused = false }) else null,
                if (telling) ({ telling = false; windows.edit().putBoolean(TOLD, true).apply(); putAway = true }) else null, assistant, claude)
        }
        }
    }
    assistant.close()
    owned.clear()
    model.awaitEnd()
    asked?.performQuit()
    kotlin.system.exitProcess(0)
}

private fun noWindow(): Nothing { System.err.println(NoScreen.noDisplay()); kotlin.system.exitProcess(1) }

@OptIn(ExperimentalComposeUiApi::class)
private val reporting = WindowExceptionHandlerFactory { window ->
    val usual = DefaultWindowExceptionHandlerFactory.exceptionHandler(window)
    WindowExceptionHandler { error -> runCatching { br.app.hxpad.ErrorReports.record(error, crash = true) }; usual.onException(error) }
}

private const val TOLD = "told-stays"

/** Links of the program's own kind (hxpad://), which a Mac hands to the one that runs. */
private fun onLinks(take: (Uri) -> Unit) { runCatching { java.awt.Desktop.getDesktop().setOpenURIHandler { e -> onMain { take(Uri.parse("${e.uri}")) } } } }

internal const val LEAST_WIDE = 400
internal const val LEAST_TALL = 600

/** Cmd on a Mac, Ctrl elsewhere, with S, Z, Shift+Z or Y: saving, undoing and doing again, as their buttons on the screen. */
internal fun shortcut(e: androidx.compose.ui.input.key.KeyEvent, mac: Boolean = System.getProperty("os.name").startsWith("Mac")): Boolean {
    if (e.isAltPressed || !(if (mac) e.isMetaPressed else e.isCtrlPressed)) return false
    val key = when (e.key) { Key.S -> 's'; Key.Z -> 'z'; Key.Y -> 'y'; else -> return false }
    return Shortcuts.pressed(key, e.isShiftPressed)
}

internal fun taken(link: Uri, model: HxViewModel) {
    br.app.hxpad.platform.warn("a link came: ${link.scheme}://${link.host}")
    if (link.scheme == "hxpad" && link.host == "tone3000") model.toneCallback(link)
    else Bridges.fromLink(link)?.let { model.bridgeOffer.value = it }
}

internal fun remoteOf(app: Application, model: HxViewModel) = RemoteControl(app.kept("remote"),
    busy = { model.occupied }, lend = model::lendAway, takeBack = model::takeBack, barred = { model.barsRemote })
    .also { r -> model.bridgeFinder.own = { r.id }; model.serves = { r.view.value.serving != null } }

/** The door an AI assistant on this computer comes in by (Assistant.kt). */
internal fun assistantOf(app: Application, model: HxViewModel, ports: List<Int> = Assistant.PORTS): Assistant {
    lateinit var made: Assistant
    made = Assistant(app.kept("assistant"), { by, id -> AssistantTools(model, { made }, by, who = id) }, ports)
    return made
}

@Composable
internal fun Content(app: Application, model: HxViewModel, remote: RemoteControl, words: Words, remoteOpen: Boolean, openRemote: (Boolean) -> Unit, /** it was asked to close over work on the unit */ onRefusedSeen: (() -> Unit)? = null,
    /** it is closing for the first time into the bar, which is said once */ onToldStays: (() -> Unit)? = null, assistant: Assistant? = null, claude: ClaudeSetup? = null) {
    var assistantOpen by remember { mutableStateOf(false) }
    remember(model) {
        model.askSave = { name -> model.exportTo(Files.save(name)) }
        model.askOpen = { model.importPreset(Files.open()) }
    }
    CompositionLocalProvider(LocalContext provides app) {
        MaterialTheme(colorScheme = darkColorScheme()) {
            Surface(Modifier.fillMaxSize()) {
                if (remote.away.collectAsState().value) Away(remote, words)
                else App(model, onBackup = { Files.save("hx-stomp-" + java.time.LocalDate.now() + ".zip")?.let(model::backup) },
                    onPickFile = { model.importPicked(Files.openMany()) }, onTone = { kind -> runCatching { app.openPage("${model.tone3000.selectUri(if (kind == "nam") "nam" else "ir")}") } }, onMeters = { model.meter.start() }, onRemote = { openRemote(true) }, serving = remote.view.collectAsState().value.serving != null,
                    onAssistant = assistant?.let { { assistantOpen = true } })
                if (remoteOpen) RemoteDialog(remote, words) { openRemote(false) }
                if (assistant != null) { if (assistantOpen) AssistantDialog(assistant, claude, model.separator, model.recorder) { assistantOpen = false }; AssistantAsks(assistant, model) }
                br.app.hxpad.MeasureDialog(model.measure)
                br.app.hxpad.OwnPlayingDialog(model.recorder)
                if (onWindows) WindowsOffer()
                if (onRefusedSeen != null) AppDialog(onDismissRequest = onRefusedSeen, title = {}, text = { Text(words.wait) },
                    confirmButton = { TextButton(onClick = onRefusedSeen) { Text(stringResource(R.string.ok)) } })
                if (onToldStays != null) AppDialog(onDismissRequest = onToldStays, title = {}, text = { Text(words.stays) },
                    confirmButton = { TextButton(onClick = onToldStays) { Text(stringResource(R.string.ok)) } })
            }
        }
    }
}
