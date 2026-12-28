package br.app.hxpad.desktop

import br.app.hxpad.JavaSoundReamp
import br.app.hxpad.core.Audio
import br.app.hxpad.core.DrySignal
import br.app.hxpad.core.Profile
import br.app.hxpad.core.Reamp
import br.app.hxpad.core.Wav
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.sound.sampled.AudioSystem

/**
 * Not a test: what is run by hand with an HX Stomp plugged in, to see whether Java's sound reaches its USB 5/6.
 *
 *   ./gradlew :desktop:reampCheck              lists the sound devices and what the Stomp's offer; opens nothing
 *   ./gradlew :desktop:reampCheck -Pplay       plays 6 s at -30 dBFS on USB 5/6 and records USB 1/2 (turn the unit down first;
 *                                              set the input block to USB 5/6 by hand, and back after)
 *
 * On a Mac the terminal needs the microphone permission; with a Gradle daemon started elsewhere, add --no-daemon.
 */
fun main(args: Array<String>) {
    for (info in AudioSystem.getMixerInfo()) {
        println("mixer: ${info.name} | ${info.description}")
        if (!JavaSoundReamp.named(info.name, info.description, "HX Stomp")) continue
        val mixer = AudioSystem.getMixer(info)
        for ((kind, lines) in listOf("plays" to mixer.sourceLineInfo, "records" to mixer.targetLineInfo)) for (line in lines)
            if (line is javax.sound.sampled.DataLine.Info) line.formats.forEach { println("  $kind: $it") }
    }
    if ("play" !in args) return println("Nothing was opened. Add -Pplay to make a sound.")
    val dry = DrySignal.make().also { for (i in it.indices) it[i] *= 0.126f }
    val heard = try { JavaSoundReamp().reamp(dry, 1.0) { false } } catch (e: Reamp.Failed) { return println("failed: ${e.message}") }
    heard.channels.forEachIndexed { c, x -> println("USB ${c + 1}: peak %.1f dBFS".format(20 * kotlin.math.log10(x.maxOf { kotlin.math.abs(it) } + 1e-9))) }
    // where the recording answers the signal: the delay at which the two go together best
    val a = Profile.pieces(Audio(listOf(dry)), 48, 48).map { Math.pow(10.0, it / 20) }
    val b = Profile.pieces(heard, 48, 48).map { Math.pow(10.0, it / 20) }
    val lag = (0..900).maxBy { l -> a.indices.sumOf { if (it + l < b.size) a[it] * b[it + l] else 0.0 } }
    println("answers about $lag ms after it was played")
    val out = File("build/reamp-check.wav").absoluteFile
    val bytes = ByteBuffer.allocate(8 * heard.frames).order(ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until heard.frames) { bytes.putFloat(heard.channels[0][i]); bytes.putFloat(heard.channels[1][i]) }
    val head = ByteBuffer.wrap(Wav.file(bytes.array())).order(ByteOrder.LITTLE_ENDIAN)
    head.putShort(22, 2); head.putInt(28, 48000 * 8); head.putShort(32, 8)      // Wav.file writes one channel
    out.parentFile.mkdirs(); out.writeBytes(head.array())
    println("written: $out")
}
