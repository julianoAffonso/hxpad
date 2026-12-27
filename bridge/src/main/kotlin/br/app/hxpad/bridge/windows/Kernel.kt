package br.app.hxpad.bridge.windows

import br.app.hxpad.bridge.Os
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference

/** The few calls to Windows' kernel32. Nothing here does anything on another system. */
internal interface Kernel32 : Library {
    fun SetThreadExecutionState(flags: Int): Int
    fun GetStdHandle(which: Int): Pointer?
    fun GetConsoleMode(console: Pointer, mode: IntByReference): Int
    fun SetConsoleMode(console: Pointer, mode: Int): Int
}

internal interface User32 : Library {
    fun AllowSetForegroundWindow(process: Int): Int
}

object Windows {
    private const val ES_CONTINUOUS = 0x80000000.toInt()
    private const val ES_SYSTEM_REQUIRED = 0x00000001
    private const val STD_OUTPUT = -11
    private const val VIRTUAL_TERMINAL = 0x0004
    private const val ASFW_ANY = -1

    private val kernel: Kernel32? by lazy { if (Os.current() != Os.WINDOWS) null else runCatching { Native.load("kernel32", Kernel32::class.java) }.getOrNull() }

    /** Keeps the computer from going to sleep by itself while [work] runs on this thread: Windows ties it to the thread. */
    fun <T> awake(work: () -> T): T {
        kernel?.SetThreadExecutionState(ES_CONTINUOUS or ES_SYSTEM_REQUIRED)
        try { return work() } finally { kernel?.SetThreadExecutionState(ES_CONTINUOUS) }
    }

    /** Lets another program bring its window to the front: Windows gives that right only to the one in front, a second launch here. */
    fun letForward() {
        if (Os.current() == Os.WINDOWS) runCatching { Native.load("user32", User32::class.java).AllowSetForegroundWindow(ASFW_ANY) }
    }

    /** An older console draws the QR code's colour marks as text until it is told to read them. */
    fun colours() {
        val k = kernel ?: return
        val out = k.GetStdHandle(STD_OUTPUT) ?: return
        val mode = IntByReference()
        if (k.GetConsoleMode(out, mode) != 0) k.SetConsoleMode(out, mode.value or VIRTUAL_TERMINAL)
    }
}
