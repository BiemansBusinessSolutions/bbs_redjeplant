package nl.redjeplant.core

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import nl.redjeplant.core.sync.HttpAnswer
import nl.redjeplant.core.sync.SyncHttp
import java.io.IOException
import java.util.UUID

/** The sync API in memory, with the rules of server/site/src (shared/sync/SPEC.md §4). Mirrors apps/web/test/helpers/sync-server.ts. */
class FakeSyncServer : SyncHttp {
    class Stored(val seq: Long, val version: Int, val data: String)
    class Garden(var ref: String) {
        var epoch: String = UUID.randomUUID().toString()
        var seq = 0L
        var state = "none"
        var renews = false
        var provider: String? = null
        var until: String? = null
        val records = mutableMapOf<String, Stored>()
        val photos = mutableMapOf<String, ByteArray>()
        /** What each device said about itself; null when it was removed. */
        val devices = linkedMapOf<String, String?>()
    }

    /** By the token of the garden, without a device. */
    val gardens = mutableMapOf<String, Garden>()
    /** Codes that wait for a new device. */
    val pairs = mutableMapOf<String, String>()
    val log = mutableListOf<String>()
    var offline = false
    /** Whether purchases can be checked; null: the server has no sync. */
    var selling: Boolean? = true
    /** Loses the answer to the next request of this kind, after handling it. */
    var dropAnswerTo: String? = null
    var before: ((String) -> Unit)? = null

    // Phones run their rounds on threads of their own.
    @Synchronized
    override fun send(method: String, path: String, token: String, body: ByteArray?, type: String?): HttpAnswer {
        if (offline) throw IOException("offline")
        val request = "$method ${path.removePrefix("/v1/sync/").substringBefore('?')}"
        log += request
        before?.invoke(request)
        val (status, answer) = handle(request, path.substringAfter('?', ""), token, body)
        if (dropAnswerTo == request) {
            dropAnswerTo = null
            throw IOException("connection lost")
        }
        return HttpAnswer(status, answer as? ByteArray ?: answer.toString().toByteArray())
    }

    private fun error(status: Int, code: String): Pair<Int, Any> = status to buildJsonObject { put("error", code) }

    private fun info(g: Garden) = buildJsonObject {
        put("epoch", g.epoch); put("billing_ref", g.ref); put("seq", g.seq)
        putJsonObject("subscription") { put("state", g.state); put("provider", g.provider); put("until", g.until); put("renews", g.renews); put("kept_until", JsonNull) }
        putJsonArray("devices") { for ((id, data) in g.devices) if (data != null) addJsonObject { put("id", id); put("data", data) } }
    }

    private fun handle(request: String, query: String, auth: String, raw: ByteArray?): Pair<Int, Any> {
        if (request == "GET /v1/billing/google") return selling?.let { 200 to buildJsonObject { put("available", it) } } ?: error(503, "not_configured")
        if (request.startsWith("GET pair/")) return 200 to buildJsonObject { put("data", pairs[request.removePrefix("GET pair/")]) }
        val token = auth.split('.').take(3).joinToString(".")
        val device = auth.split('.').getOrNull(3)
        if (request == "PUT garden") gardens.getOrPut(token) { Garden(UUID.randomUUID().toString()) }
        val g = gardens[token] ?: return error(401, "unknown_garden")
        if (device != null && device in g.devices && g.devices[device] == null) return error(401, "device_removed")
        fun body() = Json.parseToJsonElement(raw!!.decodeToString()).jsonObject
        fun data() = body().getValue("data").jsonPrimitive.content
        if (request.startsWith("PUT pair/")) {
            return if (pairs.putIfAbsent(request.removePrefix("PUT pair/"), data()) == null) 200 to "{}" else error(409, "answered")
        }
        if (request.startsWith("DELETE devices/")) {
            val id = request.removePrefix("DELETE devices/")
            if (id == device) g.devices.remove(id) else if (id in g.devices) g.devices[id] = null
            return 200 to "{}"
        }
        when (request) {
            "PUT device" -> {
                g.devices[device!!] = data()
                return 200 to "{}"
            }
            "PUT garden", "GET garden" -> return 200 to info(g)
            "DELETE garden" -> {
                if (g.renews) return error(409, "subscription_renews")
                gardens.remove(token)
                return 200 to "{}"
            }
            "POST garden/take-over" -> {
                val old = gardens[body().getValue("from").jsonPrimitive.content] ?: return error(401, "unknown_garden")
                if (old.state != "none") {
                    g.state = old.state; g.renews = old.renews; g.ref = old.ref
                    old.state = "none"; old.renews = false; old.ref = UUID.randomUUID().toString()
                }
                return 200 to info(g)
            }
            "GET records" -> {
                val asked = query.split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
                val since = asked.getValue("since").toLong()
                if (asked["epoch"] != g.epoch || since > g.seq) return error(409, "start_over")
                val all = g.records.entries.filter { it.value.seq > since }.sortedBy { it.value.seq }
                val page = all.take(7)
                val more = all.size > page.size
                return 200 to buildJsonObject {
                    put("epoch", g.epoch); put("next", if (more) page.last().value.seq else g.seq); put("more", more)
                    putJsonArray("records") { for ((name, r) in page) addJsonObject { put("id", name); put("version", r.version); put("data", r.data) } }
                }
            }
        }
        if (!request.startsWith("GET") && !request.startsWith("DELETE") && g.state != "active") return error(402, "subscription_required")
        if (request == "POST records") {
            if (body().getValue("epoch").jsonPrimitive.content != g.epoch) return error(409, "start_over")
            return 200 to buildJsonObject {
                put("epoch", g.epoch)
                putJsonArray("results") {
                    for (r in body().getValue("records").jsonArray.map { it.jsonObject }) addJsonObject {
                        val name = r.getValue("id").jsonPrimitive.content
                        val version = g.records[name]?.version ?: 0
                        val ok = version == r.getValue("base").jsonPrimitive.int
                        if (ok) g.records[name] = Stored(++g.seq, version + 1, r.getValue("data").jsonPrimitive.content)
                        put("id", name); put("ok", ok); put("version", if (ok) version + 1 else version)
                    }
                }
            }
        }
        val photo = request.substringAfter("photos/")
        return when (request.substringBefore(' ')) {
            "PUT" -> { g.photos[photo] = raw!!; 200 to "{}" }
            "DELETE" -> { g.photos.remove(photo); 200 to "{}" }
            else -> g.photos[photo]?.let { 200 to it } ?: error(404, "no_photo")
        }
    }
}
