package br.app.hxpad.bridge

import br.app.hxpad.bridge.gui.BridgeApp
import br.app.hxpad.bridge.gui.Screen
import kotlin.system.exitProcess

/**
 * The Bridge's own program. It holds only the Bridge: nothing in this module runs a firmware or writes to the unit's flash
 * (those stay in the developer tool, `desk`).
 *
 * With a screen it is the program in the bar ([BridgeApp]); with none, or with `--terminal` or a command, it is the terminal
 * program ([BridgeCommand]), which `desk bridge` runs too.
 */
fun main(args: Array<String>) {
    val p = BridgeCommand.parse(args.toList())
    val options = p.options
    // Windows' second launcher, the one with a console (hxpad-bridge-cli.exe), is the terminal program
    val console = System.getProperty("jpackage.app-path")?.endsWith("-cli.exe", ignoreCase = true) == true
    if (options != null && !p.code && !p.checkLibusb && !p.terminal && !console && Screen.there()) {
        if (BridgeApp.run(options, args.toList())) return       // the program lives on in its window's threads
    }
    System.setProperty("java.awt.headless", "true")     // the terminal program shows nothing: no icon in a Mac's Dock
    val code = BridgeCommand.main(args.toList())
    if (code != 0) exitProcess(code)
}
