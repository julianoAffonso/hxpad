package br.app.hxpad

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Closes a text so that what is kept of it opens only on this device; [open] throws what cannot be opened. */
internal interface Vault {
    fun seal(text: String): String
    fun open(sealed: String): String
}

/** AES-GCM with a key made in Android's key store, which the app can use and never read. */
internal object KeystoreVault : Vault {
    private const val STORE = "AndroidKeyStore"
    private const val ALIAS = "hxpad-relay"
    private const val IV = 12

    private fun key(): SecretKey = (KeyStore.getInstance(STORE).apply { load(null) }.getKey(ALIAS, null) as SecretKey?)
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
        val all = Base64.decode(sealed, Base64.NO_WRAP)
        return cipher().run {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, IV))
            String(doFinal(all, IV, all.size - IV))
        }
    }
}
