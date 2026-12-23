package br.app.hxpad.bridge

import kotlin.system.exitProcess

/**
 * The Bridge's own program. It holds only the Bridge: nothing in this module runs a firmware or writes to the unit's flash
 * (those stay in the developer tool, `desk`).
 */
fun main(args: Array<String>) {
    val code = BridgeCommand.main(args.toList())
    if (code != 0) exitProcess(code)
}
