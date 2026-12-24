package br.app.hxpad.core

import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * What a bridge and the app say to each other: the unit's two bulk endpoints carried over one TCP connection, for a unit that
 * sits on a computer's USB port (a Mac, a Raspberry Pi) while the app is somewhere else on the same network.
 *
 * The connection is TLS (1.3, or 1.2 on an older Android) to a certificate the bridge makes for itself at each start. Nobody
 * vouches for that certificate; the pairing code does: each end proves it knows the code with an HMAC over both ends' nonces
 * and the fingerprint of the certificate it saw in the TLS handshake, so somebody in the middle, who must show a certificate of
 * their own, makes the two proofs disagree. The code itself never crosses the network.
 *
 * Inside TLS everything is a frame: one byte of type, two of length (big-endian), the payload.
 *
 *     app     HELLO      version, 32 random bytes, the device's name
 *     bridge  CHALLENGE  version, 32 random bytes, the bridge's proof
 *     app     PROOF      the app's proof
 *     bridge  READY      the IN endpoint's packet size (two bytes)      or REFUSED: a reason's number, a sentence
 *
 *     app     OUT        one OUT transfer, as it is
 *     bridge  IN         one IN transfer, as it came, the moment it came (the bridge reads the endpoint all the time, as the
 *                        app does with the cable; a read with a timeout is then a wait on what has arrived, and empty when
 *                        nothing did)
 *     either  PING       eight bytes, answered by PONG with the same eight; sent by an end that said nothing for a second
 *     either  CLOSE      the end is leaving, with a sentence
 *     bridge  GONE       the unit stopped answering on USB, with what the USB side said
 *
 * A frame of a type an end does not know is passed over, so a later version can add to this one.
 *
 * An app that says version [VERSION_INSTALL] in its HELLO wants no unit but a firmware installed (RemoteInstall.kt): after the
 * same handshake the READY has a packet size of 0 and the frames are others. A bridge that does not install refuses that
 * version, as one that does not know it does.
 */
object BridgeWire {
    const val VERSION = 1
    const val VERSION_INSTALL = 2
    const val PORT = 4246                   // the HX Stomp's USB product id, read as a decimal
    const val SERVICE = "_hxpad._tcp"       // what a bridge is announced as (DNS-SD)
    const val MAX = 0xFFFF
    /** The most a frame holds before the proof: a HELLO is under 200 bytes, and whoever sends it has shown nothing yet. */
    const val MAX_UNPROVED = 1024

    const val HELLO = 0x01
    const val CHALLENGE = 0x02
    const val PROOF = 0x03
    const val READY = 0x04
    const val REFUSED = 0x05
    const val OUT = 0x10
    const val IN = 0x11
    const val PING = 0x12
    const val PONG = 0x13
    const val CLOSE = 0x14
    const val GONE = 0x15

    // an install (RemoteInstall.kt)
    const val FILE = 0x20
    const val PART = 0x21
    const val START = 0x22
    const val STOP = 0x23
    const val STATE = 0x24

    // why a bridge refuses
    const val NO_VERSION = 1
    const val NO_CODE = 2
    const val NO_BUSY = 3
    const val NO_UNIT = 4

    const val PING_MS = 1000L               // an end that sent nothing for this long sends a PING
    const val SILENCE_MS = 6000             // an end that heard nothing for this long takes the other for gone
    const val NONCE = 32

    class Frame(val type: Int, val data: ByteArray)

    /** One frame in one write: one TLS record, and with TCP_NODELAY one segment on its way at once. */
    fun write(out: OutputStream, type: Int, data: ByteArray = ByteArray(0)) {
        require(data.size <= MAX) { "a frame holds at most $MAX bytes" }
        val b = ByteArray(3 + data.size)
        b[0] = type.toByte()
        b[1] = (data.size shr 8).toByte()
        b[2] = data.size.toByte()
        data.copyInto(b, 3)
        out.write(b)
        out.flush()
    }

    /** The next frame; an EOFException when the other end closed, an IOException for one longer than [max]. */
    fun read(input: DataInputStream, max: Int = MAX): Frame {
        val type = input.readUnsignedByte()
        val size = input.readUnsignedShort()
        if (size > max) throw IOException("a frame of $size bytes where $max is the most")
        val data = ByteArray(size)
        input.readFully(data)
        return Frame(type, data)
    }

    fun text(data: ByteArray, from: Int = 0): String = String(data, from, data.size - from, Charsets.UTF_8)
}

/**
 * The secret a bridge shows when it starts and its owner copies into the app once: 25 letters and digits, 125 random bits.
 * Too long to guess, on the network or from a recorded handshake; short enough to type.
 */
class PairingCode private constructor(private val symbols: String) {
    /** as it is shown: five groups of five */
    val text: String get() = symbols.chunked(5).joinToString("-")

    private fun mac(label: String, vararg parts: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(symbols.toByteArray(Charsets.US_ASCII), "HmacSHA256"))
        mac.update(label.toByteArray(Charsets.US_ASCII))
        mac.update(0)
        parts.forEach { mac.update(it) }        // each of a fixed size, so where one ends is never in doubt
        return mac.doFinal()
    }

    /** What an end sends to show it knows the code, tied to this connection by the nonces and the certificate's fingerprint. */
    fun proof(server: Boolean, clientNonce: ByteArray, serverNonce: ByteArray, fingerprint: ByteArray): ByteArray =
        mac(if (server) "hxpad bridge 1 server" else "hxpad bridge 1 client", clientNonce, serverNonce, fingerprint)

    /** A name for the bridge that holds this code, safe to announce: it tells a remembered bridge from a new one. */
    val id: String get() = mac("hxpad bridge 1 id").take(6).joinToString("") { "%02x".format(it) }

    override fun equals(other: Any?) = other is PairingCode && other.symbols == symbols
    override fun hashCode() = symbols.hashCode()
    override fun toString() = "PairingCode(${id})"      // never the code itself: this ends up in logs

    companion object {
        // Crockford's base 32: no I, L, O or U, so nothing typed from a screen is mistaken for something else
        private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        const val LENGTH = 25

        fun random(random: SecureRandom = SecureRandom()): PairingCode =
            PairingCode(String(CharArray(LENGTH) { ALPHABET[random.nextInt(32)] }))

        /** A code as someone typed it: any case, with or without the dashes, O for 0 and I or L for 1. null when it is not one. */
        fun parse(text: String): PairingCode? {
            val s = text.uppercase().filter { it != '-' && !it.isWhitespace() }.map { when (it) { 'O' -> '0'; 'I', 'L' -> '1'; else -> it } }.joinToString("")
            return if (s.length == LENGTH && s.all { it in ALPHABET }) PairingCode(s) else null
        }

        fun same(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)      // in constant time
    }
}

/**
 * The link through a bridge ended, or never began. An IOException: like a pulled cable, it is no error of the app's.
 */
class BridgeException(val reason: Reason, message: String) : IOException(message) {
    enum class Reason {
        /** nothing answered at that address */
        UNREACHABLE,
        /** something answered that is no bridge, or a bridge of a version this app cannot talk to */
        NOT_A_BRIDGE,
        /** the pairing code is not this bridge's */
        CODE,
        /** another device is using the bridge */
        BUSY,
        /** the bridge is there and has no unit on its USB */
        NO_UNIT,
        /** the bridge cannot install a firmware: it is an older one, or was told not to */
        NO_INSTALL,
        /** the unit left the bridge's USB during the session */
        UNIT_GONE,
        /** the connection to the bridge dropped */
        LOST,
    }
}
