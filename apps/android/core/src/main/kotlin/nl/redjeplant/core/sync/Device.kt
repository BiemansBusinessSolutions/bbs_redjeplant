package nl.redjeplant.core.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.security.SecureRandom
import java.time.LocalDate

/** A device of a garden (shared/sync/SPEC.md §9). [id] is in hex; [name] is empty when it could not be read. */
data class Device(val id: String, val name: String, val app: String?, val seen: LocalDate?) {
    fun json(): String = buildJsonObject { put("name", name); put("app", app); put("seen", seen?.toString()) }.toString()

    companion object {
        private const val MAX_NAME = 60

        fun newId(): String = ByteArray(16).also(SecureRandom()::nextBytes).toHex()

        /** What another device wrote about itself, checked. */
        fun read(id: String, json: String): Device {
            val o = Json.parseToJsonElement(json).jsonObject
            fun text(name: String) = (o[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            val name = text("name").orEmpty()
            return Device(
                id, name.substring(0, name.offsetByCodePoints(0, minOf(MAX_NAME, name.codePointCount(0, name.length)))),
                text("app")?.takeIf { it in setOf("web", "android", "ios") }, text("seen")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            )
        }

        /** All devices in [garden]: [own] first, then the one that was seen last. */
        fun all(garden: GardenInfo, keys: GardenKeys, own: Device): List<Device> {
            val others = (garden.devices - own.id).map { (id, data) ->
                runCatching { read(id, keys.openDevice(id, data)) }.getOrElse { Device(id, "", null, null) }
            }
            return listOf(own) + others.sortedByDescending { it.seen ?: LocalDate.MIN }
        }
    }
}
