package br.app.hxpad.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A Neural Amp Modeler capture as the User IR a customised firmware's NAM A2 Lite block plays (HXtra's tools/nam2ir.py, ported
 * rule for rule): the 3-channel A2 model of a .nam file, its 1,871 weights in the order the DSP's kernel loads them, then the
 * state its rings hold after silence, behind a header of eight words. Float arithmetic is float32 op for op, as the kernel adds.
 */
object Nam {
    const val SAMPLES = 2048
    private const val C = 3
    private const val WEIGHTS = 1871
    private const val HEAD_TAPS = 16
    private const val LIMIT = 15.8489f              // HX Edit refuses a sample beyond +-24 dB
    private const val LOUD_REF = -18.0
    private val KERNEL = List(14) { 6 } + listOf(15, 15) + List(7) { 6 }
    private val DILATION = listOf(1, 3, 7, 17, 41, 101, 239).let { it + it + listOf(1, 13) + it }

    open class Refused(why: String) : Exception(why)

    /** A capture, but of another size or architecture than the one the block plays. */
    class NotLite(why: String) : Refused(why)

    /** What a .nam file gives beside its weights. */
    data class Capture(val weights: List<Double>, val name: String, val inputLevelDbu: Double?, val loudness: Double?)

    @Suppress("UNCHECKED_CAST")
    private fun Any?.map() = this as? Map<String, Any?>
    private fun Any?.num() = (this as? Double)?.takeIf { it.isFinite() }

    /** The 3-channel A2 model of a .nam file: the file itself, or the one of that size among a slimmable file's. */
    fun read(text: String): Capture {
        val d = try { Json.parse(text).map() } catch (e: RuntimeException) { null } ?: throw Refused("not a .nam file")
        val subs = if (d["architecture"] == "SlimmableContainer")
            (d["config"].map()?.get("submodels") as? List<*>)?.mapNotNull { it.map()?.get("model").map() } ?: emptyList() else listOf(d)
        val m = subs.firstOrNull { it["architecture"] == "WaveNet" && layer(it)?.get("channels") == C.toDouble() }
            ?: throw NotLite("no 3-channel A2 Lite model in this capture (NAM A2 Lite plays the Lite size of architecture A2 only)")
        for (x in listOf(d, m)) x["sample_rate"].num()?.let { if (it != 48000.0) throw Refused("a ${it.toInt()} Hz capture: the unit runs at 48 kHz and does not resample") }
        mismatch(m["config"].map() ?: emptyMap())?.let { throw NotLite("not an A2 model ($it)") }
        val w = (m["weights"] as? List<*>)?.map { it.num() ?: throw Refused("a weight that is not a number") } ?: throw Refused("no weights")
        if (w.size != WEIGHTS) throw Refused("${w.size} weights; A2 Lite has $WEIGHTS")
        val meta = d["metadata"].map()
        return Capture(w, (meta?.get("name") as? String).orEmpty(), meta?.get("input_level_dbu").num(), meta?.get("loudness").num())
    }

    private fun layer(m: Map<String, Any?>) = (m["config"].map()?.get("layers") as? List<*>)?.firstOrNull().map()

    /** Null when a WaveNet config is the A2 shape the kernel computes, else what differs. */
    private fun mismatch(config: Map<String, Any?>): String? {
        val layers = config["layers"] as? List<*>
        if (layers == null || layers.size != 1) return "one layer array"
        if (config["head"] != null || config["condition_dsp"] != null) return "a post-stack head or a condition DSP"
        if (config["head_scale"].num() == null || (config["in_channels"] ?: 1.0) != 1.0) return "head_scale, in_channels 1"
        val la = layers[0].map() ?: return "one layer array"
        if (la["input_size"] != 1.0 || la["condition_size"] != 1.0) return "input_size and condition_size 1"
        if (la["channels"] != C.toDouble() || la["bottleneck"] != C.toDouble()) return "channels and bottleneck $C"
        if (la["kernel_sizes"] != KERNEL.map { it.toDouble() } || la["dilations"] != DILATION.map { it.toDouble() }) return "A2's kernel sizes and dilations"
        val act = la["activation"] as? List<*>
        if (act == null || act.size != KERNEL.size || act.any { a -> a.map().let { it == null || it["type"] != "LeakyReLU" ||
                Math.abs(((it["negative_slope"] ?: 0.0) as? Double ?: 1.0) - 0.01) > 1e-7 } }) return "LeakyReLU(0.01) in every layer"
        val gm = la["gating_mode"]
        if (gm != null && gm != List(KERNEL.size) { "none" } || la["gated"] == true) return "no gating"
        val sa = la["secondary_activation"]
        if (sa != null && sa != List(KERNEL.size) { null }) return "no secondary activation"
        if (la["head1x1"].map()?.get("active") == true) return "head1x1 off"
        val l1 = la["layer1x1"].map()
        if (l1 == null || l1["active"] != true || (l1["groups"] ?: 1.0) != 1.0) return "layer1x1 on, groups 1"
        val h = la["head"].map()
        if (h == null || h["out_channels"] != 1.0 || h["kernel_size"] != HEAD_TAPS.toDouble() || (h["head_dilation"] ?: 1.0) != 1.0 || h["bias"] != true)
            return "a $HEAD_TAPS-tap head with a bias"
        for (k in listOf("conv_pre_film", "conv_post_film", "input_mixin_pre_film", "input_mixin_post_film", "activation_pre_film",
            "activation_post_film", "layer1x1_post_film", "head1x1_post_film")) {
            val v = la[k]
            if (!(v == null || v == false || v.map()?.let { it["active"] != true } == true)) return "no FiLM ($k)"
        }
        if ((la["groups_input"] ?: 1.0) != 1.0 || (la["groups_input_mixin"] ?: 1.0) != 1.0) return "no grouped convolutions"
        if (la["slimmable"] != null) return "not slimmable"
        return null
    }

    private class Layers(val blocks: List<DoubleArray>, val head: DoubleArray, val rechannel: DoubleArray, val scale: Double)

    /** Per layer, the words in the order the kernel reads them; the head; the rechannel weights; the scale. */
    private fun layers(w: List<Double>): Layers {
        var o = C
        val out = ArrayList<DoubleArray>()
        for (k in KERNEL) {
            val conv = o; o += C * C * k
            val bias = o; o += C
            val mixin = o; o += C
            val w1 = o; o += C * C
            val b1 = o; o += C
            val blk = ArrayList<Double>()
            for (i in 0 until C) { blk += w[bias + i]; blk += w[mixin + i] }
            for (t in 0 until k) for (j in 0 until C) for (i in 0 until C) blk += w[conv + (i * C + j) * k + t]
            for (i in 0 until C) { blk += w[b1 + i]; for (j in 0 until C) blk += w[w1 + i * C + j] }
            out += blk.toDoubleArray()
        }
        val head = ArrayList<Double>()
        head += w[o + C * HEAD_TAPS]
        for (t in 0 until HEAD_TAPS) for (j in 0 until C) head += w[o + j * HEAD_TAPS + t]
        return Layers(out, head.toDoubleArray(), DoubleArray(C) { w[it] }, w[o + C * HEAD_TAPS + 1])
    }

    /** What the rings hold after silence: the head's input (3) and each layer's input (23 x 3), in float32 as the kernel adds. */
    private fun silence(w: List<Double>): List<Float> {
        val l = layers(w.map { it.toFloat().toDouble() })
        val x = FloatArray(C) { (l.rechannel[it].toFloat() * 0f) }
        var hs = FloatArray(C)
        val xs = ArrayList<Float>()
        for ((n, k) in KERNEL.withIndex()) {
            val blk = l.blocks[n]
            xs += x.toList()
            val a = FloatArray(C)
            for (i in 0 until C) {
                var v = (blk[2 * i].toFloat() + blk[2 * i + 1].toFloat() * 0f) + 0f
                for (t in 0 until k) for (j in 0 until C) v += blk[2 * C + (t * C + j) * C + i].toFloat() * x[j]
                a[i] = maxOf(v, v * 0.01f)
            }
            hs = FloatArray(C) { hs[it] + a[it] }
            val o = 2 * C + k * C * C
            for (i in 0 until C) {
                var u = blk[o + 4 * i].toFloat()
                for (j in 0 until C) u += a[j] * blk[o + 4 * i + 1 + j].toFloat()
                x[i] = x[i] + u
            }
        }
        return hs.toList() + xs
    }

    /**
     * The 2,048 samples of a capture as a User IR, little-endian float32: 0.5, -0.5, 3.0, a scale 2^e, 1871/1024, the capture's
     * input level and its loudness (0 for none), 0, then the weights and the silence state, all divided by 2^e.
     */
    fun ir(c: Capture, level: Boolean = true, loudness: Boolean = true): ByteArray {
        val l = layers(c.weights)
        val stream = ArrayList<Double>()
        stream += l.rechannel.toList(); stream += l.head.toList(); stream += l.scale
        for (b in l.blocks) stream += b.toList()
        stream += silence(c.weights).map { it.toDouble() / 16 }
        val peak = stream.maxOf { Math.abs(it) }
        var e = 0
        while (peak / Math.pow(2.0, e.toDouble()) > 15.5) e++
        val scale = Math.pow(2.0, e.toDouble())
        val dbu = c.inputLevelDbu?.takeIf { level }
        val levelWord = if (dbu == null) 0f else Math.pow(10.0, -dbu / 20.0).toFloat().also {
            if (!(it > 0f && it < LIMIT)) throw Refused("input_level_dbu $dbu: out of range")
        }
        val loud = c.loudness?.takeIf { loudness }
        val loudWord = if (loud == null) 0f else Math.pow(10.0, (LOUD_REF - loud) / 20.0).toFloat().let { if (it > 0f && it < LIMIT) it else 0f }
        val out = ArrayList<Float>()
        out += listOf(0.5f, -0.5f, C.toFloat(), scale.toFloat(), (WEIGHTS / 1024.0).toFloat(), levelWord, loudWord, 0f)
        for (x in stream) out += (x / scale).toFloat()
        if (out.size >= SAMPLES) throw Refused("the model does not fit a User IR")
        if (out.any { !it.isFinite() || Math.abs(it) >= LIMIT }) throw Refused("a weight the unit would refuse")
        val b = ByteBuffer.allocate(4 * SAMPLES).order(ByteOrder.LITTLE_ENDIAN)
        for (x in out) b.putFloat(x)
        return b.array()
    }
}
