package br.app.hxpad

/**
 * Reads the Control Change messages out of a MIDI stream, which may come cut anywhere and with the status byte left out.
 * Every value counts: some pedals have two buttons on one CC, one of them sending only 0. [other] tells of a note or a
 * program, which a pedal set up for something else sends and which moves nothing here.
 */
class CcReader(private val other: () -> Unit = {}, private val heard: (channel: Int, cc: Int, value: Int) -> Unit) {
    private var status = 0
    private var first = -1

    fun read(bytes: ByteArray, offset: Int = 0, count: Int = bytes.size) {
        for (i in offset until offset + count) {
            val b = bytes[i].toInt() and 0xff
            when {
                b >= 0xf8 -> {}                                    // clock and the like may fall inside any message
                b >= 0xf0 -> { status = 0; first = -1 }
                b >= 0x80 -> { status = b; first = -1; if (b and 0xf0 == 0x90 || b and 0xf0 == 0xc0) other() }
                status and 0xf0 != 0xb0 -> {}
                first < 0 -> first = b
                else -> { heard((status and 0x0f) + 1, first, b); first = -1 }
            }
        }
    }
}
