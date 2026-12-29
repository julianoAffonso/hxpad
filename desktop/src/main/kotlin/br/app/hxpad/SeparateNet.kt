package br.app.hxpad

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import br.app.hxpad.core.Separate
import br.app.hxpad.platform.Context
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** The model of [Separate], run by ONNX Runtime from [graph], which reads its numbers from the model's own file beside it. */
internal class SeparateNet(graph: File, libraries: File) : Separator.Opened {
    private val env = SeparateEngine.start(libraries)
    private val limits = OrtSession.RunOptions()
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
                    session.run(mapOf("spectrum" to s, "wave" to w, "source" to n), limits).use { out -> read(out[0] as OnnxTensor) to read(out[1] as OnnxTensor) }
                }
            }
        }

    private fun read(t: OnnxTensor): FloatArray = t.floatBuffer.let { b -> FloatArray(b.remaining()).also { b.get(it) } }
    /** asked for from another thread while this may be closing: one at a time */
    @Synchronized override fun stop() { if (!closed) limits.setTerminate(true) }
    private var closed = false
    @Synchronized override fun close() { closed = true; session.close(); limits.close() }
}

/** ONNX Runtime's own libraries, put once in [folder][start]: left to itself it writes them anew to the temporary folder at every start, and Windows cannot delete them. */
internal object SeparateEngine {
    private val windows = System.getProperty("os.name").lowercase().startsWith("win")

    @Synchronized fun start(folder: File): OrtEnvironment {
        if (System.getProperty(PATH) == null) {
            val os = System.getProperty("os.name").lowercase().let { if ("mac" in it) "osx" else if (windows) "win" else "linux" }
            val arch = System.getProperty("os.arch").lowercase().let { if (it == "aarch64" || it == "arm64") "aarch64" else "x64" }
            val to = File(folder, "engine-${OrtEnvironment::class.java.`package`.implementationVersion ?: VERSION}-$arch")
            to.mkdirs()
            for (name in listOf("onnxruntime", "onnxruntime4j_jni").map(System::mapLibraryName) + if (windows) listOf(MORE) else emptyList()) {
                val bytes = OrtEnvironment::class.java.getResourceAsStream("/ai/onnxruntime/native/$os-$arch/$name")?.use { it.readBytes() } ?: if (name == MORE) continue else throw java.io.IOException("$name is not in the program")
                File(to, name).let { if (it.length() != bytes.size.toLong()) it.writeBytes(bytes) }
            }
            // a Windows with no Visual C++ package has only what Java brings of it; each is found by the next once it is loaded
            if (windows) for (name in listOf("vcruntime140.dll", "vcruntime140_1.dll", "msvcp140.dll", MORE))
                listOf(File(System.getProperty("java.home"), "bin/$name"), File(to, name)).firstOrNull { it.isFile }?.let { f -> runCatching { System.load(f.path) }.onFailure { br.app.hxpad.platform.warn("separator: $name: $it") } }
            System.setProperty(PATH, to.path)
        }
        return OrtEnvironment.getEnvironment()
    }

    /** `HXpad --check-separator`: whether what runs the model loads here. Downloads nothing. */
    fun check(out: java.io.PrintStream): Int = try {
        val at = java.nio.file.Files.createTempDirectory("hxpad-check").toFile()
        out.println("ONNX Runtime ${start(at).version}"); at.deleteRecursively(); 0
    } catch (e: Throwable) { out.println("The separation does not run here: $e"); 1 }

    private const val PATH = "onnxruntime.native.path"
    private const val VERSION = "1.23.2"
    private const val MORE = "msvcp140_1.dll"
}

/** Taking an instrument out of a song, offered on a computer alone. */
internal fun separatorOf(context: Context): Separator? = File(context.noBackupFilesDir, "separator").let { folder -> Separator(folder, object : Separator.Engine {
    override fun graph() = SeparateNet::class.java.getResourceAsStream("/separate.onnx") ?: throw java.io.IOException("the graph is not in the program")
    override fun open(graph: File) = SeparateNet(graph, folder)
    override fun check() { SeparateEngine.start(folder) }
    override fun memory() = runCatching { (java.lang.management.ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean).totalMemorySize }.getOrNull()
}) }
