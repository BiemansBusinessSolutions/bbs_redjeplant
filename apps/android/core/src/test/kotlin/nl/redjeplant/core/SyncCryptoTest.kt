package nl.redjeplant.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.redjeplant.core.sync.Device
import nl.redjeplant.core.sync.GardenInfo
import nl.redjeplant.core.sync.GardenKeys
import nl.redjeplant.core.sync.Pairing
import nl.redjeplant.core.sync.PlantCode
import nl.redjeplant.core.sync.Subscription
import nl.redjeplant.core.sync.hexToBytes
import nl.redjeplant.core.sync.toHex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.GeneralSecurityException
import java.time.LocalDate
import java.util.Base64

/** The plant code and the encryption against vectors made with libsodium. Mirrors apps/web/test/sync-crypto.test.ts. */
class SyncCryptoTest {
    private val shared = Shared.json("conformance/sync/crypto.json").jsonObject
    private val vectors = shared.getValue("vectors").jsonArray.map { it.jsonObject }
    private val code = PlantCode(Shared.dir.resolve("sync/plants.txt").readText())

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content
    private fun String.base64() = Base64.getDecoder().decode(this)

    @Test
    fun `a code is written and read like the vectors`() {
        for (v in vectors) {
            val entropy = v.text("entropy").hexToBytes()
            assertEquals(v.text("code"), code.names(entropy).joinToString(" "))
            assertEquals(v.text("link"), code.link(entropy))
            assertArrayEquals(entropy, (code.read(v.text("code")) as PlantCode.Reading.Good).entropy)
        }
        repeat(50) { PlantCode.newEntropy().let { assertArrayEquals(it, (code.read(code.link(it)) as PlantCode.Reading.Good).entropy) } }
    }

    @Test
    fun `a code is read however it was written down, or says what is wrong`() {
        val reading = shared.getValue("reading").jsonObject
        for (text in reading.getValue("accepted").jsonArray.map { it.jsonPrimitive.content }) {
            assertEquals(text, vectors[0].text("entropy"), (code.read(text) as PlantCode.Reading.Good).entropy.toHex())
        }
        for (refused in reading.getValue("refused").jsonArray.map { it.jsonObject }) {
            val expected = when (refused.text("why")) {
                "count" -> refused["count"]?.let { PlantCode.Reading.Count(it.jsonPrimitive.int) }
                "unknown" -> PlantCode.Reading.Unknown(refused.text("word"))
                else -> PlantCode.Reading.Check
            }
            val found = code.read(refused.text("text"))
            if (expected == null) assertTrue(found is PlantCode.Reading.Count) else assertEquals(expected, found)
        }
        assertTrue("Monstera" in code.suggest("mon"))
        assertEquals(emptyList<String>(), code.suggest(" "))
        assertEquals("Monstera", code.find("mons"))
        assertNull(code.find("mon"))
    }

    @Test
    fun `the keys are those of libsodium`() {
        for (v in vectors) {
            assertEquals(v.text("root"), GardenKeys.deriveRoot(v.text("entropy").hexToBytes()).toHex())
            assertEquals("rjp1.${v.text("garden_id")}.${v.text("secret")}", GardenKeys(v.text("root").hexToBytes()).token)
        }
    }

    @Test
    fun `records and photos are encrypted like libsodium does`() {
        for (v in vectors) {
            val keys = GardenKeys(v.text("root").hexToBytes())
            for (r in v.getValue("records").jsonArray.map { it.jsonObject }) {
                val name = keys.recordName(r.text("id"))
                val version = r.getValue("version").jsonPrimitive.int
                assertEquals(r.text("name"), name.toHex())
                assertArrayEquals(r.text("data").base64(), keys.sealRecord(name, version, r.text("json"), r.text("nonce").hexToBytes()))
                assertEquals(r.text("json"), keys.openRecord(name, version, r.text("data").base64()))
            }
            val photo = v.getValue("photo").jsonObject
            val name = keys.photoName(photo.text("id"))
            assertEquals(photo.text("name"), name.toHex())
            assertArrayEquals(photo.text("data").base64(), keys.sealPhoto(name, photo.text("jpeg").base64(), photo.text("nonce").hexToBytes()))
            assertArrayEquals(photo.text("jpeg").base64(), keys.openPhoto(name, photo.text("data").base64()))
        }
    }

    @Test
    fun `a record in another place, of another version, or changed, is refused`() {
        val keys = GardenKeys(vectors[0].text("root").hexToBytes())
        val (r, other) = vectors[0].getValue("records").jsonArray.map { it.jsonObject }
        val version = r.getValue("version").jsonPrimitive.int
        val data = r.text("data").base64()
        val name = keys.recordName(r.text("id"))
        assertThrows(GeneralSecurityException::class.java) { keys.openRecord(keys.recordName(other.text("id")), version, data) }
        assertThrows(GeneralSecurityException::class.java) { keys.openRecord(name, version + 1, data) }
        for (at in listOf(0, 1, 30, data.size - 1)) {
            val changed = data.clone().also { it[at] = (it[at].toInt() xor 1).toByte() }
            assertThrows(GeneralSecurityException::class.java) { keys.openRecord(name, version, changed) }
        }
        assertThrows(GeneralSecurityException::class.java) { keys.openRecord(name, version, ByteArray(3)) }
    }

    @Test
    fun `what a device says about itself is encrypted like libsodium does`() {
        for (v in vectors) {
            val keys = GardenKeys(v.text("root").hexToBytes())
            val d = v.getValue("device").jsonObject
            val id = d.text("id")
            assertEquals(d.text("token"), keys.tokenOf(id))
            assertArrayEquals(d.text("data").base64(), keys.sealDevice(id, d.text("json"), d.text("nonce").hexToBytes()))
            assertEquals(d.text("json"), keys.openDevice(id, d.text("data").base64()))
            val device = Device.read(id, d.text("json"))
            assertEquals(Json.parseToJsonElement(d.text("json")), Json.parseToJsonElement(device.json()))
            assertThrows(GeneralSecurityException::class.java) { keys.openDevice(Device.newId(), d.text("data").base64()) }
        }
    }

    @Test
    fun `devices are listed with this one first, and strange ones keep their place`() {
        val keys = GardenKeys(vectors[0].text("root").hexToBytes())
        val own = Device("00".repeat(16), "Here", "android", LocalDate.parse("2026-02-01"))
        val (a, b, c) = listOf("11", "22", "33").map { it.repeat(16) }
        val garden = GardenInfo(
            "", "", 0, Subscription(Subscription.State.ACTIVE, null, null, false, null),
            mapOf(
                own.id to ByteArray(1), a to ByteArray(3), b to keys.sealDevice(b, """{"name":5,"app":"toaster","seen":"soon"}"""),
                c to keys.sealDevice(c, Device(c, "\uD83C\uDF3F".repeat(70), "ios", own.seen).json()),
            ),
        )
        assertEquals(
            listOf(own, Device(c, "\uD83C\uDF3F".repeat(60), "ios", own.seen), Device(a, "", null, null), Device(b, "", null, null)),
            Device.all(garden, keys, own),
        )
    }

    @Test
    fun `a new device gets the code through its QR code like the vectors`() {
        for (v in shared.getValue("pairing").jsonArray.map { it.jsonObject }) {
            val pairing = Pairing(v.text("private_key").hexToBytes())
            assertEquals(v.text("public_key"), pairing.publicKey.toHex())
            assertEquals(v.text("link"), pairing.link)
            assertArrayEquals(pairing.publicKey, Pairing.read(" ${v.text("link")}\n"))
            assertEquals(v.text("pair_id"), Pairing.id(pairing.publicKey).toHex())
            assertEquals(v.getValue("names").jsonArray.map { it.jsonPrimitive.content }, Pairing.names(pairing.publicKey, code))
            val data = v.text("data").base64()
            val entropy = v.text("entropy").hexToBytes()
            val sealed = Pairing.seal(pairing.publicKey, entropy, v.text("sender_private_key").hexToBytes(), v.text("nonce").hexToBytes())
            assertArrayEquals(data, sealed)
            assertArrayEquals(entropy, pairing.open(data))
            assertThrows(GeneralSecurityException::class.java) { Pairing().open(data) }
            for (at in listOf(0, 1, 40, data.size - 1)) {
                val changed = data.clone().also { it[at] = (it[at].toInt() xor 1).toByte() }
                assertThrows(GeneralSecurityException::class.java) { pairing.open(changed) }
            }
            assertThrows(GeneralSecurityException::class.java) { pairing.open(data + 0) }
        }
        assertThrows(GeneralSecurityException::class.java) { Pairing.seal(ByteArray(32), ByteArray(14)) }
        assertNull(Pairing.read(code.link(ByteArray(14))))
        assertNull(Pairing.read(Pairing.LINK + "AAAA"))
        assertNull(Pairing.read(Pairing.LINK + "?"))
    }
}
