package br.app.hxpad.bridge.gui

import br.app.hxpad.bridge.BridgeCommand
import br.app.hxpad.bridge.BridgeListener
import br.app.hxpad.bridge.BridgeOptions
import br.app.hxpad.bridge.Config
import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.StartProblem
import br.app.hxpad.bridge.UnitPresence
import br.app.hxpad.bridge.Updates
import br.app.hxpad.core.BridgeWire
import br.app.hxpad.core.PairingCode
import java.awt.CheckboxMenuItem
import java.awt.Desktop
import java.awt.EventQueue
import java.awt.GraphicsEnvironment
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.Taskbar
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.datatransfer.StringSelection
import java.awt.desktop.AppReopenedListener
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.image.BaseMultiResolutionImage
import java.io.File
import java.io.OutputStream
import java.io.PrintStream
import java.io.RandomAccessFile
import java.net.NetworkInterface
import java.nio.channels.FileLock
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JOptionPane
import javax.swing.JScrollPane
import javax.swing.KeyStroke
import javax.swing.ScrollPaneConstants
import javax.swing.border.EmptyBorder
import javax.swing.Timer
import kotlin.system.exitProcess

/** Whether there is a screen to show a window on. */
object Screen {
    fun there(os: Os = Os.current(), env: (String) -> String? = System::getenv, headless: () -> Boolean = GraphicsEnvironment::isHeadless): Boolean {
        // a Mac or a Windows computer reached over SSH has a screen, but not for whoever typed the command. On a Mac "open" hands
        // that variable on to the program it starts on the screen, which macOS then names in XPC_SERVICE_NAME
        val opened = os == Os.MAC && env("XPC_SERVICE_NAME")?.startsWith("application.") == true
        if (os != Os.LINUX && env("SSH_CONNECTION") != null && !opened) return false
        return !headless()
    }
}

/**
 * The Bridge in the bar: an icon that shows the state, its menu, and the window with the code. The bridge itself is
 * [BridgeCommand.start], the same as in the terminal; what is shown comes from what it tells.
 */
class BridgeApp private constructor(private val options: BridgeOptions, private val args: List<String>) {
    private val updates = Updates()
    private val os = Os.current()
    private val texts = Texts.system()
    private val configDir = Config.dir(options.config)
    private val autostart = Autostart(os, File(System.getProperty("user.home")), Autostart.command(args))
    /** everything that starts or stops the bridge, or asks the system something, in turn and away from the screen's thread */
    private val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "hx-bridge-app").apply { isDaemon = true } }

    // on the screen's thread only
    private val shown = Shown(ViewState(hidden = options.hideCode)) { draw() }
    private val state get() = shown.now
    private var startsWithComputer = false
    private var theme = Theme.LIGHT
    private var copied = false
    private var trayIcon: TrayIcon? = null
    private var menu = PopupMenu()
    private var shownMenu: List<Entry> = emptyList()
    private var shownMark: Mark? = null
    private var frame: JFrame? = null
    private lateinit var view: View

    // on the worker only (and the shutdown hook)
    @Volatile private var running: BridgeCommand.Running? = null
    private var newCode = options.newCode
    private var generation = 0
    /** the last start failed: the next tries say nothing on the output, which would fill a log with one line every few seconds */
    private var failing = false

    private fun ui(work: () -> Unit) = EventQueue.invokeLater(work)

    private fun update(change: (ViewState) -> ViewState) = ui { shown.change(change) }

    /** [quiet]: started at login ([BridgeOptions.inBar]), not by somebody who then looks for it: the icon is enough. */
    private fun open(quiet: Boolean) {
        theme = Theme.of(Theme.systemIsDark(os))
        startsWithComputer = autostart.enabled()
        tray()
        view = View(texts, os, trayIcon != null, actions)
        window()
        desktop()
        draw()
        if (!quiet) showWindow()
        if (trayIcon == null) barLater(quiet)
        println("HXpad Bridge: graphical program started (icon in the bar: ${if (trayIcon != null) "yes" else "no, a window instead"})")
        noteOpened()
        Timer(4000) { if (frame?.isVisible == true) worker.execute { val dark = Theme.systemIsDark(os); ui { if (dark != theme.dark) { theme = Theme.of(dark); draw() } } } }.start()
        worker.execute { serve() }
        if (options.updates) updates.daily { v -> println("HXpad Bridge: " + Updates.told(v)); update { it.copy(newer = v) } }
        worker.scheduleWithFixedDelay(::look, 5, 5, TimeUnit.SECONDS)
        worker.scheduleWithFixedDelay(::asked, 1, 1, TimeUnit.SECONDS)
    }

    // --- the bridge (on the worker) ---

    private fun serve() {
        val mine = ++generation
        val listener = object : BridgeListener {
            private fun tell(change: (ViewState) -> ViewState) = ui { if (mine == live) shown.change(change) }
            override fun device(who: String?) = tell { it.device(who) }
            override fun unit(failure: Exception?) = tell { it.opened(failure) }
            override fun presence(unit: UnitPresence) = tell { it.presence(unit) }
            override fun installing(on: Boolean) = tell { it.copy(installing = on) }
            override fun failed(problem: StartProblem) = tell { it.failed(problem) }
        }
        ui { live = mine }
        try {
            if (newCode) { Config.save(Config.codeFile(options.config), PairingCode.random()); newCode = false }      // once, however many tries
            val out = if (failing) PrintStream(OutputStream.nullOutputStream()) else System.out
            val started = BridgeCommand.start(options.copy(newCode = false, hideCode = true), out, listener = listener,
                // the app may ask for it too: it proved the code, and what goes in is only ever the published version
                updater = if (options.updates && updates.able) br.app.hxpad.core.BridgeUpdater({ putNewer(quietly = true) }) { worker.execute(::leave) } else null)
            if (failing && started != null) println("HXpad Bridge: serving on ${started.address} port ${started.port}")
            failing = started == null
            if (started == null) return
            running = started
            val serving = Serving(started.address, started.port, started.port == BridgeWire.PORT, started.code.text, started.link)
            update { it.copy(serving = serving, start = null) }
        } catch (e: Exception) {
            if (!failing) println("HXpad Bridge: could not start: $e")
            failing = true
            update { it.failed(StartProblem.Other(e.message ?: e.toString())) }
        }
    }

    /** the generation whose news the screen takes (on the screen's thread) */
    private var live = 0

    private fun stop() {
        val was = running ?: return
        running = null
        was.close()
    }

    private fun restart() {
        stop()
        update { ViewState(hidden = it.hidden, newer = it.newer) }
        serve()
    }

    /** Every few seconds: a bridge that could not start is tried again; one whose address the computer lost is started anew. */
    private fun look() {
        try {
            val now = running
            if (now == null) { serve(); return }
            if (options.bind != null) return
            if (now.addresses.any { NetworkInterface.getByInetAddress(it) != null }) return
            if (now.connected != null || now.installing) return
            println("HXpad Bridge: this computer no longer has ${now.address}; starting again")
            restart()
        } catch (e: Exception) {
            println("HXpad Bridge: $e")     // the next look tries again
        }
    }

    /** A second start of the program asks this one, by a file, to show its window. */
    private fun asked() {
        if (File(configDir, SHOW).delete()) ui { showWindow() }
    }

    // --- the screen ---

    private fun tray() {
        if (!SystemTray.isSupported()) return
        try {
            val size = SystemTray.getSystemTray().trayIconSize
            val (made, icon) = tryIcon({ PopupMenu().also(::fill) }, { TrayIcon(picture(Mark.READY, size.height), texts.title, it).also(::listen) }, SystemTray.getSystemTray()::add)
            menu = made
            trayIcon = icon
        } catch (e: Exception) {
            println("HXpad Bridge: no icon in the bar: ${e.message}")
        }
    }

    private fun listen(icon: TrayIcon) {
        icon.isImageAutoSize = true
        // a Mac opens the menu on a click; elsewhere a click opens the window and the menu is the other button's
        if (os != Os.MAC) {
            icon.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) { if (e.button == MouseEvent.BUTTON1) showWindow() }
            })
            icon.addActionListener { showWindow() }
        }
    }

    /** At login this program may be there before the bar is: it is looked for again for a minute, and only then is it a window. */
    private fun barLater(quiet: Boolean) {
        var left = 30
        lateinit var again: Timer
        again = Timer(2000) {
            tray()
            left--
            if (trayIcon != null) {
                again.stop()
                val shown = frame?.isVisible == true
                frame?.dispose()
                view = View(texts, os, true, actions)       // it says now that closing it leaves the bridge running
                window()
                shownMark = null; shownMenu = emptyList()
                draw()
                if (shown) showWindow()
                println("HXpad Bridge: the icon is in the bar now")
                noteOpened()
            } else if (left == 0) {
                again.stop()
                if (quiet && frame?.isVisible != true) showWindow()
            }
        }
        again.start()
    }

    /** Leaves in a file that the program opened, and whether the bar has its icon (read when a package is tried). */
    private fun noteOpened() { runCatching { File(configDir, OPENED).writeText(if (trayIcon != null) "bar" else "window") } }

    private fun picture(mark: Mark, size: Int): java.awt.Image {
        val template = os == Os.MAC
        return BaseMultiResolutionImage(Icons.tray(mark, size, template), Icons.tray(mark, size * 2, template))
    }

    private fun window() {
        val f = JFrame(texts.title)
        f.iconImages = listOf(16, 24, 32, 48, 64, 128, 256).map { Icons.logo(it) }
        val scroll = JScrollPane(view, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED)
        scroll.border = EmptyBorder(0, 0, 0, 0)
        f.contentPane = scroll
        f.defaultCloseOperation = if (trayIcon != null) JFrame.HIDE_ON_CLOSE else JFrame.DO_NOTHING_ON_CLOSE
        f.addWindowListener(object : WindowAdapter() {
            override fun windowClosing(e: WindowEvent) { if (trayIcon == null) quit(ask = true) }
        })
        val key = KeyStroke.getKeyStroke(KeyEvent.VK_W, if (os == Os.MAC) InputEvent.META_DOWN_MASK else InputEvent.CTRL_DOWN_MASK)
        f.rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(key, "close")
        f.rootPane.actionMap.put("close", object : javax.swing.AbstractAction() {
            override fun actionPerformed(e: java.awt.event.ActionEvent) { f.dispatchEvent(WindowEvent(f, WindowEvent.WINDOW_CLOSING)) }
        })
        f.pack()
        // a small screen, or a large text size: the window stays inside it and scrolls
        val room = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        f.setSize(minOf(f.width, room.width), minOf(f.height, room.height))
        f.setLocationRelativeTo(null)
        frame = f
    }

    private fun desktop() {
        runCatching { if (Taskbar.isTaskbarSupported()) Taskbar.getTaskbar().iconImage = Icons.logo(256, if (os == Os.MAC) 0.09 else 0.0) }
        // opening the program again on a Mac reaches the one that runs
        runCatching { if (Desktop.isDesktopSupported()) Desktop.getDesktop().addAppEventListener(AppReopenedListener { showWindow() }) }
        // a Mac's own ways to quit (Cmd-Q, the end of the session): without this Java ends the program at once, over an install
        // too. The system is answered before the window with the reason is shown, which waits for the person
        runCatching {
            Desktop.getDesktop().setQuitHandler { _, answer ->
                if (state.updating) { runCatching { answer.cancelQuit() }; ui { tell(texts.updatingHelp) } }     // as [quit]
                else leaving.ask { runCatching { answer.cancelQuit() }; ui { tell(texts.wait) } }
            }
        }
    }

    private fun showWindow() {
        val f = frame ?: return
        f.isVisible = true
        f.extendedState = f.extendedState and JFrame.ICONIFIED.inv()
        runCatching { Desktop.getDesktop().requestForeground(true) }
        f.toFront()
        f.requestFocus()
    }

    private fun draw() {
        view.show(state, theme, startsWithComputer, copied)
        val icon = trayIcon ?: return
        val mark = markOf(state)
        if (mark != shownMark) { shownMark = mark; icon.image = picture(mark, SystemTray.getSystemTray().trayIconSize.height) }
        icon.toolTip = "${texts.title}: ${statusOf(state, texts, os).line}"
        if (menuOf(state, texts, os, startsWithComputer) != shownMenu) fill(menu)
    }

    private fun fill(menu: PopupMenu) {
        shownMenu = menuOf(state, texts, os, startsWithComputer)
        menu.removeAll()
        for (e in shownMenu) {
            when {
                e.separator -> menu.addSeparator()
                e.checked != null -> menu.add(CheckboxMenuItem(e.text, e.checked).also { item -> item.addItemListener { actions.startWithComputer(item.state) } })
                else -> menu.add(MenuItem(e.text).also { item ->
                    item.isEnabled = e.action != null
                    item.addActionListener { choose(e.action) }
                })
            }
        }
    }

    private fun choose(action: Action?) {
        when (action) {
            Action.DISCONNECT -> actions.disconnect()
            Action.SHOW_CODE -> { actions.reveal(); showWindow() }
            Action.NEW_CODE -> actions.newCode()
            Action.UPDATE -> actions.update()
            Action.QUIT -> actions.quit()
            Action.START_WITH_COMPUTER, null -> {}
        }
    }

    private fun confirm(message: String, title: String, yes: String): Boolean {
        runCatching { Desktop.getDesktop().requestForeground(true) }
        val parent = frame?.takeIf { it.isVisible }
        return JOptionPane.showOptionDialog(parent, message, title, JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE,
            javax.swing.ImageIcon(Icons.logo(48)),
            arrayOf(yes, texts.cancel), texts.cancel) == 0
    }

    private fun tell(message: String) {
        runCatching { Desktop.getDesktop().requestForeground(true) }
        JOptionPane.showMessageDialog(frame?.takeIf { it.isVisible }, message, texts.title, JOptionPane.INFORMATION_MESSAGE)
    }

    private fun quit(ask: Boolean) {
        if (state.updating) return ui { tell(texts.updatingHelp) }      // it closes by itself, and what began goes to its end
        leaving.ask({ !ask || confirm(texts.quitQuestion, texts.title, texts.stop) }) { ui { tell(texts.wait) } }
    }

    private val leaving = Leaving({ state.installing || running?.installing == true }, { worker.execute(it) }, { running?.holdInstalls() ?: true }) {
        leave()
    }

    private val putting = java.util.concurrent.atomic.AtomicBoolean()

    /** The newer version put in this one's place and started, where it waits for this one to end: null, or why not. Never on the screen's thread. */
    private fun putNewer(quietly: Boolean): String? {
        if (!putting.compareAndSet(false, true)) return "it is being updated already"
        var done = false; var held = false
        try {
            if (updates.newer() == null) return "no newer version could be found on GitHub"
            // no firmware install may begin while the program's files are changed under it
            if (running?.holdInstalls() == false) return "a firmware is being installed in the unit"
            held = true
            update { it.copy(updating = true) }
            var last = ""
            done = updates.replace(args, quietly) { last = it; println("HXpad Bridge: $it") }
            return if (done) null else last.ifEmpty { "the installer did not run" }
        } catch (e: Exception) {
            return e.message ?: e.toString()
        } finally {
            if (held && !done) running?.allowInstalls()
            if (!done) { update { it.copy(updating = false) }; putting.set(false) }
        }
    }

    /** Off the screen, the bridge stopped, the program ended; on the worker. */
    private fun leave() {
        ui {
            trayIcon?.let { SystemTray.getSystemTray().remove(it) }
            frame?.isVisible = false
        }
        try { stop() } finally { exitProcess(0) }
    }

    private val actions = object : ViewActions {
        override fun copy(code: String) {
            val done = runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(code), null) }.isSuccess
            if (!done) return
            copied = true; draw()
            Timer(2000) { copied = false; draw() }.apply { isRepeats = false }.start()
        }

        override fun disconnect() = worker.execute { running?.disconnect() }

        override fun reveal() = shown.change { it.copy(hidden = false) }

        override fun startWithComputer(on: Boolean) = worker.execute {
            if (on && autostart.translocated()) { ui { shownMenu = emptyList(); draw(); tell(texts.moveFirst) }; return@execute }
            val done = autostart.set(on)
            val now = autostart.enabled()
            ui {
                startsWithComputer = now
                shownMenu = emptyList()     // the menu's own tick may have moved: it is made again
                draw()
                if (!done) tell(texts.startFailed)
            }
        }

        override fun newCode() {
            if (state.installing || state.serving == null || !confirm(texts.newCodeQuestion, texts.newCodeTitle, texts.newCodeYes)) return
            worker.execute {
                if (running?.holdInstalls() == false) return@execute
                stop()
                newCode = true
                restart()
            }
        }

        override fun update() {
            val version = state.newer ?: return
            if (!state.canUpdate) return
            if (!updates.able) {
                if (runCatching { Desktop.getDesktop().browse(java.net.URI(texts.updatePage)) }.isFailure) tell(texts.updateByHand)
                return
            }
            if (!confirm(texts.updateQuestion(version), texts.title, texts.update)) return
            if (state.installing) return tell(texts.wait)
            // on a thread of its own: a download may take its time, and the rest of the program goes on
            kotlin.concurrent.thread(name = "hx-bridge-newer", isDaemon = true) { if (putNewer(quietly = false) == null) worker.execute(::leave) else ui { tell(texts.updateFailed) } }
        }

        override fun quit() = this@BridgeApp.quit(ask = false)
    }

    companion object {
        private const val LOCK = "bridge-gui.lock"
        private const val SHOW = "bridge-gui.show"
        /** there once the graphical program has opened (the workflow looks for it) */
        private const val OPENED = "bridge-gui"
        private var lock: FileLock? = null

        /**
         * Starts the graphical program and returns at once; its threads keep the program alive. False when no window can be
         * made here after all, so that the terminal program runs instead.
         */
        fun run(options: BridgeOptions, args: List<String>): Boolean {
            // before anything of the screen is touched: a Mac reads these once
            System.setProperty("apple.awt.UIElement", "true")               // in the bar, not in the Dock (the package says it too)
            System.setProperty("apple.awt.enableTemplateImages", "true")    // the system paints the icon for its bar
            System.setProperty("apple.awt.application.appearance", "system")
            System.setProperty("apple.awt.application.name", "HXpad Bridge")
            try { Toolkit.getDefaultToolkit() } catch (e: Throwable) {
                println("HXpad Bridge: no screen to use (${e.message}); running in the terminal")
                return false
            }
            // the copy this one takes the place of has the lock and the port until it ends
            options.after?.let { pid -> ProcessHandle.of(pid).ifPresent { old -> runCatching { old.onExit().get(60, TimeUnit.SECONDS) } } }
            val app = BridgeApp(options, args.filterIndexed { i, a -> a != "--after" && args.getOrNull(i - 1) != "--after" })
            val dir = app.configDir.apply { mkdirs() }
            // one graphical program per configuration: starting it again brings up the window of the one that runs
            val tried = runCatching { RandomAccessFile(File(dir, LOCK), "rw").channel.tryLock() }
            lock = tried.getOrNull()
            if (tried.isSuccess && lock == null) {      // held by another; a disk that takes no locks is not that
                if (!options.inBar) File(dir, SHOW).writeText("")
                println("HXpad Bridge is already open.")
                exitProcess(0)
            }
            File(dir, SHOW).delete()
            Runtime.getRuntime().addShutdownHook(Thread { app.running?.close() })
            try { EventQueue.invokeAndWait { app.open(options.inBar) } } catch (e: java.lang.reflect.InvocationTargetException) {
                println("HXpad Bridge: the window could not be made (${e.cause}); running in the terminal")
                app.worker.shutdownNow()
                runCatching { lock?.release() }
                return false
            }
            return true
        }
    }
}
