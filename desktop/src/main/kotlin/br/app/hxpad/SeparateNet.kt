package br.app.hxpad

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import br.app.hxpad.core.Separate
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** The model of [Separate], run by ONNX Runtime from [graph], which reads its numbers from the model's own file beside it. */
internal class SeparateNet(graph: File) : Separate.Net, AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession = OrtSession.SessionOptions().use {
        // half the processor: the rest is the program's, and the person's
        it.setIntraOpNumThreads((Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 8))
        // gives the memory back between the stretches, for a little time
        it.setMemoryPatternOptimization(false); it.setCPUArenaAllocator(false)
        env.createSession(graph.path, it)
    }

    override fun run(spectrum: FloatArray, wave: FloatArray, source: Int): Pair<FloatArray, FloatArray> =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(spectrum), longArrayOf(1, 4, Separate.BINS.toLong(), Separate.FRAMES.toLong())).use { s ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(wave), longArrayOf(1, 2, Separate.LENGTH.toLong())).use { w ->
                OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(source.toLong())), longArrayOf(1)).use { n ->
                    session.run(mapOf("spectrum" to s, "wave" to w, "source" to n)).use { out -> read(out[0] as OnnxTensor) to read(out[1] as OnnxTensor) }
                }
            }
        }

    private fun read(t: OnnxTensor): FloatArray = t.floatBuffer.let { b -> FloatArray(b.remaining()).also { b.get(it) } }
    override fun close() = session.close()
}
