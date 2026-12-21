package nl.redjeplant.core.ids

import java.security.MessageDigest
import java.security.SecureRandom

/** Identifiers per shared/ids/SPEC.md: UUIDv7 for user data, UUIDv5 for plant data. Canonical lowercase form. */
object Uuids {
    /** The project namespace for plant-DB entities (fixed forever). */
    const val PLANT_NAMESPACE = "897fbd33-025e-4924-985e-01cd29f47153"

    private val V7_PATTERN = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
    private val CANONICAL = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    private val random = SecureRandom()

    fun isUuidV7(value: String): Boolean = V7_PATTERN.matches(value)

    /** RFC 9562 §5.5: SHA-1 over namespace bytes + UTF-8 name, version 5, variant 10. */
    fun v5(namespace: String, name: String): String {
        val sha1 = MessageDigest.getInstance("SHA-1")
        sha1.update(parse(namespace))
        sha1.update(name.toByteArray(Charsets.UTF_8))
        val bytes = sha1.digest().copyOf(16)
        bytes[6] = ((bytes[6].toInt() and 0x0f) or 0x50).toByte()
        bytes[8] = ((bytes[8].toInt() and 0x3f) or 0x80).toByte()
        return format(bytes)
    }

    /** RFC 9562 §5.7: 48-bit Unix milliseconds, version 7, then random bits. */
    fun v7(unixMillis: Long = System.currentTimeMillis()): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        for (i in 0 until 6) bytes[i] = (unixMillis ushr (8 * (5 - i))).toByte()
        bytes[6] = ((bytes[6].toInt() and 0x0f) or 0x70).toByte()
        bytes[8] = ((bytes[8].toInt() and 0x3f) or 0x80).toByte()
        return format(bytes)
    }

    private fun parse(uuid: String): ByteArray {
        require(CANONICAL.matches(uuid)) { "not a canonical UUID: $uuid" }
        val hex = uuid.replace("-", "")
        return ByteArray(16) { i -> hex.substring(2 * i, 2 * i + 2).toInt(16).toByte() }
    }

    private fun format(bytes: ByteArray): String {
        val hex = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
    }
}
