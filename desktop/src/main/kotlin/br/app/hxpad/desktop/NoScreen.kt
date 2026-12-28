package br.app.hxpad.desktop

import br.app.hxpad.AppUpdater
import br.app.hxpad.BuildConfig
import br.app.hxpad.RemoteControl
import br.app.hxpad.bridge.BridgeCommand
import br.app.hxpad.bridge.BridgeOptions
import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.StartProblem
import br.app.hxpad.bridge.UnitProblem
import br.app.hxpad.bridge.gui.BridgeKeeper
import br.app.hxpad.bridge.gui.ViewState
import br.app.hxpad.named
import br.app.hxpad.platform.Context
import br.app.hxpad.platform.Linux
import br.app.hxpad.platform.Resources
import java.io.File
import java.io.PrintStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * HXpad on a Linux with no screen: only the remote control, in the terminal, asked for with [OPTION]. The code, the port and what
 * keeps it up are the window's remote control's (BridgeKeeper), so a device paired with one is paired with the other.
 */
internal object NoScreen {
    const val OPTION = "--remote-control"
    private fun t(en: String, pt: String) = if (Resources.portuguese) pt else en

    /** the program as it is typed: the .deb puts a command in the path, the .tar.gz does not */
    fun command(launcher: String? = System.getProperty("jpackage.app-path")): String = launcher?.let { l ->
        if (File(l).parentFile?.parentFile?.let { File(it, AppUpdater.DEB).exists() } == true) "hxpad"
        else if (l.all { it.isLetterOrDigit() || it in "/._-" }) l else "'" + l.replace("'", "'\\''") + "'"
    } ?: "hxpad"

    fun noDisplay() = t("HXpad could not open its window: there is no display here.\nTo use only the remote control, in this terminal:  ${command()} $OPTION",
        "O HXpad não conseguiu abrir a janela: não há tela aqui.\nPara usar só o controle remoto, neste terminal:  ${command()} $OPTION")
    val onlyLinux get() = t("$OPTION is for Linux. On this computer, open HXpad and turn on Remote control in the ⋮ menu.",
        "$OPTION é para Linux. Neste computador, abra o HXpad e ligue o Controle remoto no menu ⋮.")
    val taken get() = t("HXpad is already open on this computer. Turn on Remote control in its ⋮ menu, or quit it and run this again.",
        "O HXpad já está aberto neste computador. Ligue o Controle remoto no menu ⋮ dele, ou feche-o e rode isto de novo.")
    /** told by a window that was asked for while this runs */
    val takenHere get() = t("HXpad is running in a terminal on this computer, with only the remote control. Stop it there with Ctrl-C, then open HXpad again.",
        "O HXpad está aberto num terminal deste computador, só com o controle remoto. Pare-o lá com Ctrl-C e abra o HXpad de novo.")

    val waiting get() = t("Waiting for the HX Stomp: plug it into this computer's USB port and turn it on. Remote control starts by itself. Ctrl-C stops.",
        "Aguardando o HX Stomp: ligue o cabo USB dele neste computador e ligue o aparelho. O controle remoto começa sozinho. Ctrl-C encerra.")

    private fun usage(c: String) = "usage: $c [--port N] [--bind ADDRESS] [--name NAME] [--new-code] [--hide-code] [--no-announce] [--no-install] [--no-update-check] [--fake | --no-usb]\n" +
        "       $c code       shows the pairing code kept by an earlier start"

    /** The options after [OPTION], as the Bridge's terminal reads them; those of its window and of Windows are not among them. */
    internal fun parse(args: List<String>, c: String = "${command()} $OPTION"): BridgeCommand.Parsed {
        val p = BridgeCommand.parse(args, usage(c), c)
        val o = p.options ?: return if ("--version" in args) BridgeCommand.Parsed(null, "HXpad ${BuildConfig.VERSION_NAME}", 0) else p
        if (p.terminal || p.checkLibusb || p.windows != null || o.inBar || o.after != null) return BridgeCommand.Parsed(null, usage(c), 2)
        return BridgeCommand.Parsed(o.named(), null, 0, p.code)
    }

    /** Runs until it is stopped, and gives the exit code. [until] waits for that and then closes: a test's own way to end it. */
    fun main(args: List<String>, os: Os = Os.current(), out: PrintStream = System.out, awayMs: Long = RemoteControl.AWAY_MS, there: (() -> Boolean?)? = null,
             until: (() -> Unit) -> Unit = { BridgeCommand.untilStopped(out, it) }): Int {
        if (os != Os.LINUX) return 2.also { out.println(onlyLinux) }
        val p = parse(args)
        val o = p.options ?: return p.exit.also { out.println(p.show) }
        if (p.code) return BridgeCommand.showCode(o, out)
        val unit = there ?: unitHere(o.source); val recovering = unitRecovering(o)
        // the window and this never ask the unit for themselves at once, nor for the port
        val single = Single(Context.home, answer = Single.TERMINAL)
        if (!single.alone()) return 1.also { out.println(taken) }
        val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "hx-remote").apply { isDaemon = true } }
        // nothing listens while there is no HX Stomp on this computer to give
        val keeper = BridgeKeeper(o, { given, to, listener -> BridgeCommand.start(given, to, listener = listener) }, told(out), title = "HXpad", terminal = out, held = { unit() == false && !recovering() }, awayMs = awayMs)
        worker.execute(keeper::serve)
        worker.scheduleWithFixedDelay(keeper::look, 5, 5, TimeUnit.SECONDS)
        if (o.updates) newer(out)
        until {
            worker.shutdown()       // a start under way is let end, so that it is closed too
            worker.awaitTermination(5, TimeUnit.SECONDS)
            keeper.stop()
            single.release()        // the unit is let go by now
        }
        return 0
    }

    /** What the bridge does not print by itself: that it goes on trying, and what a Linux user does about a refused unit. */
    internal fun told(out: PrintStream): ((ViewState) -> ViewState) -> Unit {
        var state = ViewState()
        return { change ->
            synchronized(out) {
                val was = state
                state = change(was)
                if (state.waiting && !was.waiting) out.println(waiting)
                if (state.start != null && was.start == null)
                    out.println(if (state.start is StartProblem.PortBusy) "It tries again by itself: quit HXpad Bridge, if it is what is open. Ctrl-C stops." else "It tries again by itself. Ctrl-C stops.")
                if (state.failure?.problem == UnitProblem.ACCESS && was.failure?.problem != UnitProblem.ACCESS)
                    out.println(Linux.refused(false, Linux.RULES.any { File(it).isFile }, Linux.ruleBeside(System.getProperty("jpackage.app-path"))))
            }
        }
    }

    private fun newer(out: PrintStream) {
        val updater = AppUpdater(Context())
        var told = 0L
        Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "hx-update").apply { isDaemon = true } }.scheduleWithFixedDelay({
            runCatching { updater.published(0)?.takeIf { it.versionCode > maxOf(told, updater.installedCode) }?.let { told = it.versionCode; out.println("HXpad ${it.versionName} is out: https://hxpad.app.br/download/") } }
        }, 10, 24 * 3600, TimeUnit.SECONDS)
    }
}
