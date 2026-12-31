package br.app.hxpad

import br.app.hxpad.core.LackingBlockException
import br.app.hxpad.core.SnapshotCommandException
import br.app.hxpad.core.NotAppliedException
import br.app.hxpad.core.NotTakenException
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.RefusedException
import br.app.hxpad.platform.Context

/** Why something asked of the unit did not happen, in the user's language. What has no words of its own keeps the technical ones. */
object Why {
    /** True when what failed is the way to the internet, not what was asked of it. */
    fun noInternet(e: Exception) = e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.NoRouteToHostException || e is java.net.SocketTimeoutException

    /** [brief]: to stand inside a sentence, where the whole advice would not fit. */
    fun of(context: Context, e: Exception, brief: Boolean = false): String = when (e) {
        is NotAppliedException -> context.getString(if (brief) R.string.why_not_applied else R.string.not_applied)
        is NotTakenException -> context.getString(R.string.not_taken)
        is SnapshotCommandException -> context.getString(R.string.why_snapshot_command)
        is LackingBlockException -> context.getString(R.string.why_lacking_block, e.blocks.joinToString())
        is br.app.hxpad.core.Nam.NotLite -> context.getString(R.string.why_not_lite)
        is RefusedException -> if (e.noDsp) context.getString(R.string.why_no_dsp) else context.getString(R.string.why_refused, "0x%02x".format(e.command), (e.error ?: e.status ?: 0).toString())
        is br.app.hxpad.core.BlockedException -> context.getString(blockedText(e.why))
        is ProtocolException -> when (e.limit) {
            ProtocolException.Limit.GONE -> context.getString(R.string.why_gone)
            ProtocolException.Limit.SILENT -> context.getString(R.string.why_silent)
            ProtocolException.Limit.SWITCH_FULL -> context.getString(R.string.why_switch_full, e.number)
            ProtocolException.Limit.CONTROLLERS_FULL -> context.getString(R.string.why_controllers_full, e.number)
            ProtocolException.Limit.COMMANDS_FULL -> context.getString(R.string.why_commands_full)
            ProtocolException.Limit.IR_NOT_SHOWN -> context.getString(R.string.why_ir_not_shown, e.number)
            ProtocolException.Limit.BANK_KEPT -> context.getString(R.string.why_bank_kept)
            ProtocolException.Limit.NOT_KEPT -> context.getString(R.string.why_not_kept)
            ProtocolException.Limit.NO_SECOND_BANK -> context.getString(R.string.why_no_second_bank)
            ProtocolException.Limit.HALF_WAY -> context.getString(R.string.why_half_way)
            ProtocolException.Limit.NO_COPY -> context.getString(R.string.why_no_copy)
            ProtocolException.Limit.NOT_ENDED -> context.getString(R.string.why_not_ended)
            ProtocolException.Limit.LEFT -> context.getString(R.string.why_left)
            ProtocolException.Limit.NONE -> context.getString(R.string.why_unexpected, e.message.orEmpty())
        }
        is FirmwareFile -> context.getString(R.string.why_firmware_file)
        is TooBig -> context.getString(R.string.why_too_big)
        else -> e.message ?: e.toString()
    }
}
