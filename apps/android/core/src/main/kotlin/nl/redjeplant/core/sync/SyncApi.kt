package nl.redjeplant.core.sync

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.IOException
import java.net.URLEncoder
import java.util.Base64

class HttpAnswer(val status: Int, val body: ByteArray)

/** Sends a request to a path of the site, such as `/v1/sync/garden`. */
fun interface SyncHttp {
    /** [token] is empty for a request that is not of a garden. */
    @Throws(IOException::class)
    fun send(method: String, path: String, token: String, body: ByteArray?, type: String?): HttpAnswer
}

/** An answer other than 200, with the code of the server, or [OFFLINE] when there was no usable answer. */
class SyncException(val code: String, cause: Throwable? = null) : Exception(code, cause) {
    companion object {
        const val OFFLINE = "offline"
        const val UNKNOWN_GARDEN = "unknown_garden"
        const val DEVICE_REMOVED = "device_removed"
        const val ANSWERED = "answered"
        const val SUBSCRIPTION_REQUIRED = "subscription_required"
        const val SUBSCRIPTION_RENEWS = "subscription_renews"
        const val START_OVER = "start_over"
        const val FULL = "full"
        const val TRY_TOMORROW = "try_tomorrow"
        const val BUSY = "busy"
    }
}

/** Whether a garden is paid for (shared/sync/SPEC.md §6). Moments are UTC, as the server writes them. */
data class Subscription(val state: State, val provider: String?, val until: String?, val renews: Boolean, val keptUntil: String?) {
    enum class State { ACTIVE, LAPSED, NONE }
}

data class GardenInfo(
    val epoch: String,
    val billingRef: String,
    val seq: Long,
    val subscription: Subscription,
    /** What the devices said about themselves, encrypted, by their id. */
    val devices: Map<String, ByteArray> = emptyMap(),
)

/** The requests of sync (shared/sync/SPEC.md §4), as one garden. Without a token only [pairing] works. Blocking: not for the main thread. */
class SyncApi(private val token: String, private val http: SyncHttp) {
    class Record(val name: String, val version: Int, val data: ByteArray)
    class Page(val next: Long, val more: Boolean, val records: List<Record>)
    class Change(val name: String, val base: Int, val data: ByteArray)
    class Result(val name: String, val ok: Boolean, val version: Int)

    private fun send(method: String, path: String, body: ByteArray? = null, type: String? = null): ByteArray {
        val answer = try {
            http.send(method, "/v1/sync/$path", token, body, type)
        } catch (e: IOException) {
            throw SyncException(SyncException.OFFLINE, e)
        }
        if (answer.status == 200) return answer.body
        val error = runCatching { Json.parseToJsonElement(answer.body.decodeToString()).jsonObject["error"]?.jsonPrimitive?.contentOrNull }.getOrNull()
        throw SyncException(error ?: "server_error")
    }

    private fun <T> json(method: String, path: String, body: JsonObject? = null, read: (JsonObject) -> T): T {
        val answer = send(method, path, body?.toString()?.toByteArray(), body?.let { "application/json" })
        return try {
            read(Json.parseToJsonElement(answer.decodeToString()).jsonObject)
        } catch (e: SerializationException) {
            // The sign-in page of a hotel's Wi-Fi, for example.
            throw SyncException(SyncException.OFFLINE, e)
        } catch (e: IllegalArgumentException) {
            throw SyncException("server_error", e)
        } catch (e: NoSuchElementException) {
            throw SyncException("server_error", e)
        }
    }

    private fun JsonObject.text(name: String): String? = this[name]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content

    private fun info(o: JsonObject): GardenInfo {
        val s = o.getValue("subscription").jsonObject
        val state = when (s.text("state")) {
            "active" -> Subscription.State.ACTIVE
            "lapsed" -> Subscription.State.LAPSED
            else -> Subscription.State.NONE
        }
        return GardenInfo(
            o.getValue("epoch").jsonPrimitive.content, o.getValue("billing_ref").jsonPrimitive.content, o.getValue("seq").jsonPrimitive.long,
            Subscription(state, s.text("provider"), s.text("until"), s["renews"]?.jsonPrimitive?.boolean == true, s.text("kept_until")),
            o["devices"]?.jsonArray.orEmpty().map { it.jsonObject }.associate { it.getValue("id").jsonPrimitive.content to bytes(it.getValue("data")) },
        )
    }

    private fun bytes(data: JsonElement): ByteArray = Base64.getDecoder().decode(data.jsonPrimitive.content)
    private fun data(bytes: ByteArray) = JsonObject(mapOf("data" to JsonPrimitive(Base64.getEncoder().encodeToString(bytes))))

    fun garden(): GardenInfo = json("GET", "garden", read = ::info)
    fun create(): GardenInfo = json("PUT", "garden", read = ::info)
    fun delete() { send("DELETE", "garden") }
    fun takeOver(from: String): GardenInfo = json("POST", "garden/take-over", JsonObject(mapOf("from" to JsonPrimitive(from))), ::info)

    fun describeDevice(about: ByteArray) = json("PUT", "device", data(about)) {}
    fun removeDevice(id: String) { send("DELETE", "devices/$id") }

    /** What waits for a new device under [id], or null. */
    fun pairing(id: String): ByteArray? = json("GET", "pair/$id") { o -> o.getValue("data").takeIf { it !is JsonNull }?.let(::bytes) }
    fun answerPairing(id: String, sealed: ByteArray) = json("PUT", "pair/$id", data(sealed)) {}

    fun pull(epoch: String, since: Long): Page = json("GET", "records?epoch=${URLEncoder.encode(epoch, "UTF-8")}&since=$since") { o ->
        Page(
            o.getValue("next").jsonPrimitive.long, o.getValue("more").jsonPrimitive.boolean,
            o.getValue("records").jsonArray.map { it.jsonObject }.map {
                Record(it.getValue("id").jsonPrimitive.content, it.getValue("version").jsonPrimitive.int, bytes(it.getValue("data")))
            },
        )
    }

    fun push(epoch: String, changes: List<Change>): List<Result> {
        val body = buildJsonObject {
            put("epoch", epoch)
            putJsonArray("records") {
                for (c in changes) addJsonObject { put("id", c.name); put("base", c.base); put("data", Base64.getEncoder().encodeToString(c.data)) }
            }
        }
        return json("POST", "records", body) { o ->
            o.getValue("results").jsonArray.map { it.jsonObject }.map {
                Result(it.getValue("id").jsonPrimitive.content, it.getValue("ok").jsonPrimitive.boolean, it.getValue("version").jsonPrimitive.int)
            }
        }
    }

    fun storePhoto(name: String, data: ByteArray) { send("PUT", "photos/$name", data, "application/octet-stream") }
    fun deletePhoto(name: String) { send("DELETE", "photos/$name") }
    fun photo(name: String): ByteArray = send("GET", "photos/$name")
}
