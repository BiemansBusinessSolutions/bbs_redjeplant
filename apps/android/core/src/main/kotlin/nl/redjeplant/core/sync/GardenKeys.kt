package nl.redjeplant.core.sync

import org.bouncycastle.crypto.InvalidCipherTextException
import org.bouncycastle.crypto.digests.Blake2bDigest
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.Argon2Parameters
import org.bouncycastle.crypto.params.KeyParameter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import java.security.SecureRandom

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }
fun String.hexToBytes(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

/**
 * The keys of a garden, and what is encrypted with them (shared/sync/SPEC.md §2 and §3). The same bytes as libsodium.
 * [root] comes from [deriveRoot].
 */
class GardenKeys(root: ByteArray) {
    /** For the garden as such, as in `take-over`. A device adds its own id: [tokenOf]. */
    val token = "rjp1.${subkey(root, 1, 16).toHex()}.${subkey(root, 2, 32).toHex()}"
    private val recordKey = subkey(root, 3, 32)
    private val nameKey = subkey(root, 4, 32)
    private val photoKey = subkey(root, 5, 32)

    /** For the Authorization header of a device. */
    fun tokenOf(device: String) = "$token.$device"

    /** What the server calls a record. */
    fun recordName(id: String): ByteArray = blake2b(Blake2bDigest(nameKey, 16, null, null), id.toByteArray())

    fun photoName(id: String): ByteArray = recordName("photo:$id")

    fun sealRecord(name: ByteArray, version: Int, json: String, nonce: ByteArray = newNonce()): ByteArray =
        seal(recordKey, recordData(name, version), padded(json), nonce)

    /** @throws GeneralSecurityException when it is not what this garden stored under this name and version. */
    fun openRecord(name: ByteArray, version: Int, data: ByteArray): String =
        open(recordKey, recordData(name, version), data).decodeToString(throwOnInvalidSequence = true).trimEnd()

    /** What a device tells the others about itself. */
    fun sealDevice(id: String, json: String, nonce: ByteArray = newNonce()): ByteArray = seal(recordKey, deviceData(id), padded(json), nonce)

    /** @throws GeneralSecurityException like [openRecord]. */
    fun openDevice(id: String, data: ByteArray): String =
        open(recordKey, deviceData(id), data).decodeToString(throwOnInvalidSequence = true).trimEnd()

    fun sealPhoto(name: ByteArray, jpeg: ByteArray, nonce: ByteArray = newNonce()): ByteArray = seal(photoKey, photoData(name), jpeg, nonce)

    /** @throws GeneralSecurityException like [openRecord]. */
    fun openPhoto(name: ByteArray, data: ByteArray): ByteArray = open(photoKey, photoData(name), data)

    companion object {
        private const val FORMAT: Byte = 1
        private const val NONCE = 24
        private const val TAG = 16
        private const val BLOCK = 256

        /** Everything a device needs, from the code. Takes a second or so and 64 MiB: Argon2id. */
        fun deriveRoot(entropy: ByteArray): ByteArray {
            val argon2 = Argon2BytesGenerator()
            argon2.init(
                Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withSalt("redjeplant-sync1".toByteArray())
                    .withIterations(3).withMemoryAsKB(64 * 1024).withParallelism(1).build(),
            )
            return ByteArray(32).also { argon2.generateBytes(entropy, it) }
        }

        /** libsodium's crypto_kdf_derive_from_key. */
        private fun subkey(root: ByteArray, id: Int, length: Int): ByteArray =
            blake2b(Blake2bDigest(root, length, byteArrayOf(id.toByte()).copyOf(16), "rjp_sync".toByteArray().copyOf(16)), ByteArray(0))

        internal fun blake2b(digest: Blake2bDigest, data: ByteArray): ByteArray {
            digest.update(data, 0, data.size)
            return ByteArray(digest.digestSize).also { digest.doFinal(it, 0) }
        }

        /** With spaces up to the next multiple of 256 bytes. */
        private fun padded(json: String): ByteArray {
            val text = json.toByteArray()
            return text.copyOf((text.size + BLOCK - 1) / BLOCK * BLOCK).also { it.fill(' '.code.toByte(), text.size) }
        }

        internal fun newNonce() = ByteArray(NONCE).also(SecureRandom()::nextBytes)
        private fun recordData(name: ByteArray, version: Int) = "rjp-rec-v1".toByteArray() + name + ByteBuffer.allocate(4).putInt(version).array()
        private fun deviceData(id: String) = "rjp-dev-v1".toByteArray() + id.hexToBytes()
        private fun photoData(name: ByteArray) = "rjp-pic-v1".toByteArray() + name

        private fun seal(key: ByteArray, data: ByteArray, plain: ByteArray, nonce: ByteArray): ByteArray =
            byteArrayOf(FORMAT) + nonce + xChaCha20Poly1305(true, key, nonce, data, plain, 0)

        private fun open(key: ByteArray, data: ByteArray, sealed: ByteArray): ByteArray {
            if (sealed.size < 1 + NONCE + TAG || sealed[0] != FORMAT) throw GeneralSecurityException("Unknown format")
            return xChaCha20Poly1305(false, key, sealed.copyOfRange(1, 1 + NONCE), data, sealed, 1 + NONCE)
        }

        /**
         * XChaCha20-Poly1305 (draft-irtf-cfrg-xchacha-03 §2.3): ChaCha20-Poly1305 under a key made with HChaCha20 from the
         * first 16 bytes of the nonce. Bouncy Castle has only the plain one.
         */
        internal fun xChaCha20Poly1305(encrypt: Boolean, key: ByteArray, nonce: ByteArray, data: ByteArray, input: ByteArray, from: Int): ByteArray {
            val cipher = ChaCha20Poly1305()
            cipher.init(encrypt, AEADParameters(KeyParameter(hChaCha20(key, nonce)), TAG * 8, ByteArray(4) + nonce.copyOfRange(16, NONCE), data))
            val out = ByteArray(cipher.getOutputSize(input.size - from))
            try {
                val done = cipher.processBytes(input, from, input.size - from, out, 0)
                cipher.doFinal(out, done)
            } catch (e: InvalidCipherTextException) {
                throw GeneralSecurityException("Not from this garden", e)
            }
            return out
        }

        private fun hChaCha20(key: ByteArray, nonce: ByteArray): ByteArray {
            val s = IntArray(16)
            ByteBuffer.wrap("expand 32-byte k".toByteArray() + key + nonce.copyOf(16)).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(s)
            fun quarter(a: Int, b: Int, c: Int, d: Int) {
                s[a] += s[b]; s[d] = (s[d] xor s[a]).rotateLeft(16)
                s[c] += s[d]; s[b] = (s[b] xor s[c]).rotateLeft(12)
                s[a] += s[b]; s[d] = (s[d] xor s[a]).rotateLeft(8)
                s[c] += s[d]; s[b] = (s[b] xor s[c]).rotateLeft(7)
            }
            repeat(10) {
                quarter(0, 4, 8, 12); quarter(1, 5, 9, 13); quarter(2, 6, 10, 14); quarter(3, 7, 11, 15)
                quarter(0, 5, 10, 15); quarter(1, 6, 11, 12); quarter(2, 7, 8, 13); quarter(3, 4, 9, 14)
            }
            val out = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
            for (i in listOf(0, 1, 2, 3, 12, 13, 14, 15)) out.putInt(s[i])
            return out.array()
        }
    }
}
