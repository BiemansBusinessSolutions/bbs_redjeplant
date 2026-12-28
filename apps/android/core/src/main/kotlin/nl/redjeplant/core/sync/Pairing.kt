package nl.redjeplant.core.sync

import org.bouncycastle.crypto.digests.Blake2bDigest
import org.bouncycastle.math.ec.rfc7748.X25519
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Connecting with a QR code on the new device (shared/sync/SPEC.md §10): it shows a public key, and a device that syncs seals the
 * plant code for it. A port of apps/web/src/lib/sync/pair.ts.
 */
class Pairing(private val secret: ByteArray = newSecret()) {
    /** Goes in the QR code. */
    val publicKey: ByteArray = publicOf(secret)
    val link: String get() = LINK + Base64.getUrlEncoder().withoutPadding().encodeToString(publicKey)

    /** @throws GeneralSecurityException when it was not sealed for this device. */
    fun open(data: ByteArray): ByteArray {
        if (data.size != SIZE || data[0] != FORMAT) throw GeneralSecurityException("Unknown format")
        val once = data.copyOfRange(1, 33)
        return GardenKeys.xChaCha20Poly1305(false, key(secret, once, once, publicKey), data.copyOfRange(33, 57), LABEL + id(publicKey), data, 57)
    }

    companion object {
        const val LINK = PlantCode.LINK + "pair."
        private const val FORMAT: Byte = 1
        private const val SIZE = 1 + 32 + 24 + 14 + 16
        private const val KEY = 32
        private val LABEL = "rjp-pair-v1".toByteArray()

        private fun newSecret() = ByteArray(KEY).also(SecureRandom()::nextBytes)
        private fun publicOf(secret: ByteArray) = ByteArray(KEY).also { X25519.scalarMultBase(secret, 0, it, 0) }
        private fun blake2b(key: ByteArray?, length: Int, data: ByteArray) = GardenKeys.blake2b(Blake2bDigest(key, length, null, null), data)

        private fun key(secret: ByteArray, other: ByteArray, once: ByteArray, publicKey: ByteArray): ByteArray {
            val shared = ByteArray(KEY)
            // False for a shared secret of only zeros.
            if (!X25519.calculateAgreement(secret, 0, other, 0, shared, 0)) throw GeneralSecurityException("Not a key")
            return blake2b(shared, KEY, LABEL + once + publicKey)
        }

        /** The key in a link, or null when it is another one. */
        fun read(text: String): ByteArray? {
            val key = text.trim().takeIf { it.startsWith(LINK) }?.removePrefix(LINK) ?: return null
            return runCatching { Base64.getUrlDecoder().decode(key) }.getOrNull()?.takeIf { it.size == KEY }
        }

        /** What the server calls it. */
        fun id(publicKey: ByteArray): ByteArray = blake2b(null, 16, LABEL + publicKey)

        /** Two plants that both screens show. */
        fun names(publicKey: ByteArray, code: PlantCode): List<String> {
            val (a, b, c) = MessageDigest.getInstance("SHA-256").digest(publicKey).take(3).map { it.toInt() and 0xff }
            return listOf(code.plants[(a shl 2) or (b shr 6)], code.plants[((b and 63) shl 4) or (c shr 4)])
        }

        fun seal(publicKey: ByteArray, entropy: ByteArray, secret: ByteArray = newSecret(), nonce: ByteArray = GardenKeys.newNonce()): ByteArray {
            val once = publicOf(secret)
            val box = GardenKeys.xChaCha20Poly1305(true, key(secret, publicKey, once, publicKey), nonce, LABEL + id(publicKey), entropy, 0)
            return byteArrayOf(FORMAT) + once + nonce + box
        }
    }
}
