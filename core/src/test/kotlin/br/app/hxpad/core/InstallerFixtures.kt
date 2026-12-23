package br.app.hxpad.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.Deflater

/** Made-up firmware files for the installer, in the real ones' form (an HX Stomp's fifteen images and an updater app). No real firmware is here. */
object InstallerFixtures {
    private fun be(vararg words: Long): ByteArray = ByteBuffer.allocate(4 * words.size).also { b -> words.forEach { b.putInt(it.toInt()) } }.array()

    /** What one image holds: its type, the payload as the unit stores it (little-endian words) and the version in its header. */
    class Image(val type: Int, val payload: ByteArray, val version: Long = 0x03800000)

    fun images(seed: Int = 0): List<Image> = (0 until Installer.IMAGES).map { i ->
        when (i) {
            0 -> Image(2, RamFixtures.application(seed))
            1 -> Image(1, RamFixtures.pattern(2048, 90 + seed), 0x02990963)
            9 -> Image(6, RamFixtures.pattern(4 * 4096 + 1200, 30 + seed))      // two chunks
            else -> Image(6, RamFixtures.pattern(1024 + 4 * i, 20 + i + seed))
        }
    }

    /** One image as the file holds it after the entry header: the header sector and the payload, in big-endian words. */
    fun body(img: Image, wrongCrc: Boolean = false): ByteArray {
        val crc = RamImage.crc32(img.payload) xor (if (wrongCrc) 1L else 0L)
        val sub = be(0x56112603, img.version, crc, img.payload.size.toLong()) + ByteArray(Installer.SECTOR - 16)
        return sub + Installer.swap(img.payload)
    }

    /** The updater app's DFU image: a header with its block count, the blocks, the product's name inside. */
    fun updater(name: String = "P33Updater", blocks: Int = 6): ByteArray {
        val b = ByteArray(16 + blocks * Installer.SECTOR) { (it * 7).toByte() }
        b[0] = 0x1A; b[1] = 0; b[2] = blocks.toByte(); b[3] = 0
        for (i in 4 until 16) b[i] = 0
        name.toByteArray().copyInto(b, 16 + 100)
        return b
    }

    /**
     * An .hxf. The breakers each make one thing wrong and leave the rest right: [wrongCrc] an image's header CRC, [tamper] a change
     * of the archive's bytes after its checksums were made (the container's size and MD5 then follow it, so only the images'
     * own checks catch it), [badMd5] the container's MD5.
     */
    fun hxf(
        images: List<Image> = images(), product: Int = RamImage.HX_STOMP, updater: ByteArray = updater(), wrongCrc: Int? = null,
        tamper: (ByteArray) -> ByteArray = { it }, badMd5: Boolean = false,
    ): ByteArray {
        val archive = ByteArrayOutputStream()
        archive.write("L6IA".toByteArray() + be(2, 1, 1, 0x40, images.size.toLong()))
        images.forEachIndexed { i, img ->
            val body = body(img, wrongCrc == i)
            val f = Installer.Fletcher().also { it.addBe(body) }
            archive.write(be(i.toLong(), 0x03800000, img.type.toLong(), 4, (body.size / 4).toLong(), f.a, f.b, 0, 0))
            archive.write(body)
        }
        val arch = tamper(archive.toByteArray())
        val payload = arch + updater
        val md5 = MessageDigest.getInstance("MD5").digest(payload).also { if (badMd5) it[0] = (it[0].toInt() xor 1).toByte() }
        val deflater = Deflater(1).apply { setInput(payload); finish() }
        val packed = ByteArrayOutputStream()
        val buf = ByteArray(1 shl 16)
        while (!deflater.finished()) packed.write(buf, 0, deflater.deflate(buf))
        val head = ByteArray(0x34).also {
            it[0x0A] = (product shr 8).toByte(); it[0x0B] = product.toByte()
            be(payload.size.toLong()).copyInto(it, 16); md5.copyInto(it, 20)
        }
        val chunks = ByteArrayOutputStream()
        fun chunk(id: String, data: ByteArray) { chunks.write(id.toByteArray() + be(data.size.toLong()) + data); if (data.size % 2 == 1) chunks.write(0) }
        chunk("HEAD", head)
        chunk("dinf", be(0, 65536, 0, arch.size.toLong()))
        chunk("dinf", be(5, 65536, arch.size.toLong(), updater.size.toLong()))
        chunk("data", packed.toByteArray())
        val body = "L6FF".toByteArray() + chunks.toByteArray()
        return "FORM".toByteArray() + be(body.size.toLong()) + body
    }
}
