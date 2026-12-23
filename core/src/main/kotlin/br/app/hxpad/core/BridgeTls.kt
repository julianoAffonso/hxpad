package br.app.hxpad.core

import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * TLS for the bridge with what the JDK and Android bring. The bridge's certificate is self-signed and new at each start; what
 * makes it trusted is the pairing code's proof over its fingerprint (Bridge.kt), not a chain, a name or a date.
 */
object BridgeTls {
    private val PROTOCOLS = listOf("TLSv1.3", "TLSv1.2")

    class Identity(val context: SSLContext, val certificate: X509Certificate) {
        val fingerprint: ByteArray = fingerprint(certificate)
    }

    fun fingerprint(certificate: java.security.cert.Certificate): ByteArray = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)

    /** Only the protocol versions this is meant to run on, of those the platform has. */
    fun restrict(enabled: Array<String>, supported: Array<String>): Array<String> =
        PROTOCOLS.filter { it in supported }.toTypedArray().ifEmpty { enabled }

    // --- the certificate: DER by hand, since the JDK has no public way to make one ---

    private fun der(tag: Int, vararg parts: ByteArray): ByteArray {
        val size = parts.sumOf { it.size }
        val head = when {
            size < 0x80 -> byteArrayOf(tag.toByte(), size.toByte())
            size < 0x100 -> byteArrayOf(tag.toByte(), 0x81.toByte(), size.toByte())
            else -> byteArrayOf(tag.toByte(), 0x82.toByte(), (size shr 8).toByte(), size.toByte())
        }
        return parts.fold(head) { all, p -> all + p }
    }

    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    private val ECDSA_SHA256 = der(0x30, bytes(0x06, 0x08, 0x2A, 0x86, 0x48, 0xCE, 0x3D, 0x04, 0x03, 0x02))       // 1.2.840.10045.4.3.2
    private val NAME = der(0x30, der(0x31, der(0x30, bytes(0x06, 0x03, 0x55, 0x04, 0x03), der(0x0C, "HXpad bridge".toByteArray()))))   // CN
    // fixed dates: nothing checks them, and a Raspberry Pi with no clock would get them wrong
    private val VALIDITY = der(0x30, der(0x17, "250101000000Z".toByteArray()), der(0x17, "491231235959Z".toByteArray()))

    /** A new P-256 key and its self-signed certificate, in a TLS context that serves with them. */
    fun server(random: SecureRandom = SecureRandom()): Identity {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()
        val tbs = der(0x30,
            der(0xA0, bytes(0x02, 0x01, 0x02)),                                 // version 3
            der(0x02, BigInteger(63, random).add(BigInteger.ONE).toByteArray()),   // serial
            ECDSA_SHA256, NAME, VALIDITY, NAME,
            pair.public.encoded)                                                // SubjectPublicKeyInfo, as the key encodes itself
        val signature = Signature.getInstance("SHA256withECDSA").run { initSign(pair.private, random); update(tbs); sign() }
        val encoded = der(0x30, tbs, ECDSA_SHA256, der(0x03, byteArrayOf(0), signature))
        val certificate = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(encoded)) as X509Certificate
        certificate.verify(pair.public)
        val password = CharArray(0)
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null); setKeyEntry("bridge", pair.private, password, arrayOf(certificate)) }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, password) }
        return Identity(SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, random) }, certificate)
    }

    /**
     * The app's side. The handshake takes whatever single certificate the bridge shows: who it belongs to is settled right
     * after, by the pairing code's proof over that certificate's fingerprint, before a byte of the session is sent.
     */
    fun client(): SSLContext = SSLContext.getInstance("TLS").apply { init(null, arrayOf(Unvouched), null) }

    private object Unvouched : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException("a bridge asks no certificate of the app")
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            if (chain == null || chain.size != 1) throw CertificateException("a bridge shows one certificate, its own")
        }
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    /** The fingerprint of the certificate the other end showed in this socket's handshake. */
    fun peer(socket: SSLSocket): ByteArray = fingerprint(socket.session.peerCertificates.first())
}
