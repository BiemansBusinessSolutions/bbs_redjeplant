package nl.redjeplant.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import nl.redjeplant.app.sync.KeystoreSecrets
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** The Android Keystore only exists on a device. */
@RunWith(AndroidJUnit4::class)
class KeystoreSecretsTest {
    @Test
    fun keepsASecret() {
        val secret = ByteArray(32) { it.toByte() }
        val locked = KeystoreSecrets.lock(secret)
        assertNotEquals(locked, KeystoreSecrets.lock(secret))
        assertArrayEquals(secret, KeystoreSecrets.unlock(locked))
        assertNull(KeystoreSecrets.unlock(locked.replaceRange(20, 24, if (locked.startsWith("AAAA", 20)) "BBBB" else "AAAA")))
        assertNull(KeystoreSecrets.unlock("no"))
    }
}
