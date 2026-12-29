/** A sound file that is no .wav: what Java opens by itself, and what the system opens for it. */
package br.app.hxpad.platform

import br.app.hxpad.core.Cut
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.UnsupportedAudioFileException

/** Kinds of file, by their ending, that this system opens for the app: macOS brings a converter; Windows and Linux bring none. */
val OPENED_BY_SYSTEM: Set<String> = if ("mac" in System.getProperty("os.name").lowercase() && File(CONVERTER).canExecute()) setOf("mp3", "m4a", "aac", "flac") else emptySet()
private const val CONVERTER = "/usr/bin/afconvert"
/** a song of minutes fits; an hour of music does not, and would fill the disk once opened */
private const val MOST_BYTES = 80L * 1024 * 1024
private const val CONVERT_SECONDS = 20L

/** [file], in a kind the system opens, into [cut]: made a .wav in a file of its own, which is gone afterwards. */
private fun converted(file: File, cut: Cut) {
    if (file.length() > MOST_BYTES) throw Cut.Unreadable("too large")
    val wav = File.createTempFile("hxpad-reference", ".wav")
    try {
        val run = ProcessBuilder(CONVERTER, "-f", "WAVE", "-d", "LEI16", file.absolutePath, wav.path)
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        try {
            if (!run.waitFor(CONVERT_SECONDS, TimeUnit.SECONDS) || run.exitValue() != 0) throw Cut.Unreadable(REFUSED)
        } finally { if (run.isAlive) run.destroyForcibly().waitFor(2, TimeUnit.SECONDS) }
        wav.inputStream().buffered().use { cut.wav(it) }
    } finally { wav.delete() }
}

private const val REFUSED = "HXpad reads WAV and AIFF, not this: ask the person to convert the file to WAV " +
    "(any audio editor does it; on a Mac, the Music app can)"

/** The sound of [uri] into [cut], as 16-bit samples, which is all a profile needs. */
fun Context.decodeSound(uri: Uri, cut: Cut) {
    if (uri.file.extension.lowercase() in OPENED_BY_SYSTEM) return converted(uri.file, cut)
    val input = contentResolver.openInputStream(uri) ?: throw IOException("nothing to read")
    BufferedInputStream(input).use { from ->
        val file = try { AudioSystem.getAudioInputStream(from) } catch (e: UnsupportedAudioFileException) { throw Cut.Unreadable(REFUSED) }
        val f = file.format
        if (f.sampleRate <= 0 || f.channels < 1) throw Cut.Unreadable(REFUSED)
        val pcm = AudioFormat(AudioFormat.Encoding.PCM_SIGNED, f.sampleRate, 16, f.channels, f.channels * 2, f.sampleRate, false)
        if (!AudioSystem.isConversionSupported(pcm, f)) throw Cut.Unreadable(REFUSED)
        AudioSystem.getAudioInputStream(pcm, file).use { sound ->
            cut.format(f.sampleRate.toInt(), f.channels)
            val bytes = ByteArray(4096 * pcm.frameSize)
            val samples = FloatArray(4096 * f.channels)
            var held = 0
            while (!cut.full) {
                val n = sound.read(bytes, held, bytes.size - held)
                if (n < 0) break
                held += n
                val whole = held / pcm.frameSize * pcm.frameSize
                for (i in 0 until whole / 2) samples[i] = ((bytes[2 * i].toInt() and 0xff) or (bytes[2 * i + 1].toInt() shl 8)) / 32768f
                cut.add(samples, whole / 2)
                bytes.copyInto(bytes, 0, whole, held)
                held -= whole
            }
        }
    }
}
