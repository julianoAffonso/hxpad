package br.app.hxpad

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Closes a text so that what is kept of it opens only on this device; [open] throws what cannot be opened, now or ever ([lostForGood]). */
internal interface Vault {
    fun seal(text: String): String
    fun open(sealed: String): String
}

/** The key a text was closed with is not there any more, or what is kept is no closed text. */
internal class KeyGoneException(why: String) : GeneralSecurityException(why)

/** Whether what [Vault.open] threw says that the text will never open; a key store that only failed now may answer the next time. */
internal fun lostForGood(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(8)
    .any { it is KeyGoneException || it is AEADBadTagException || it is KeyPermanentlyInvalidatedException }

/** AES-GCM with a key made in Android's key store, which the app can use and never read. */
internal object KeystoreVault : Vault {
    private const val STORE = "AndroidKeyStore"
    private const val ALIAS = "hxpad-relay"
    private const val IV = 12

    private fun kept(): SecretKey? = KeyStore.getInstance(STORE).apply { load(null) }.getKey(ALIAS, null) as SecretKey?

    private fun key(): SecretKey = kept()
        ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }

    private fun cipher() = Cipher.getInstance("AES/GCM/NoPadding")

    override fun seal(text: String): String = cipher().run {
        init(Cipher.ENCRYPT_MODE, key())
        Base64.encodeToString(iv + doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    override fun open(sealed: String): String {
        val all = runCatching { Base64.decode(sealed, Base64.NO_WRAP) }.getOrNull()?.takeIf { it.size > IV } ?: throw KeyGoneException("not a closed text")
        // none is made here: a new one opens nothing, and its failure would not say that the old one is gone
        val key = kept() ?: throw KeyGoneException("no key")
        return cipher().run {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, all, 0, IV))
            String(doFinal(all, IV, all.size - IV))
        }
    }
}
