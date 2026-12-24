package nl.redjeplant.app.sync

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps the plant code unreadable for who copies the files of the app. */
interface Secrets {
    fun lock(secret: ByteArray): String

    /** Null when this phone cannot read it (any more). */
    fun unlock(locked: String): ByteArray?
}

/** With a key that never leaves the Android Keystore. */
object KeystoreSecrets : Secrets {
    private const val STORE = "AndroidKeyStore"
    private const val ALIAS = "sync"
    private const val CIPHER = "AES/GCM/NoPadding"
    private const val NONCE = 12

    override fun lock(secret: ByteArray): String {
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key() ?: newKey()) }
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(secret))
    }

    override fun unlock(locked: String): ByteArray? = try {
        val data = Base64.getDecoder().decode(locked)
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, NONCE)) }
        cipher.doFinal(data, NONCE, data.size - NONCE)
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun key(): SecretKey? = KeyStore.getInstance(STORE).apply { load(null) }.getKey(ALIAS, null) as SecretKey?

    private fun newKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply { init(spec) }.generateKey()
    }
}
