package nl.redjeplant.core.legal

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The company's legal details as served by GET /v1/legal (server/site/src/Legal.php). The values are never in this
 * repo or in the app: they are fetched at runtime (charter §3.5). A port of apps/web/src/lib/legal/legal.ts.
 */
data class LegalDetails(val name: String, val address: List<String>, val kvk: String?, val vat: String?, val email: String?) {
    /** The address only when it looks like a plain e-mail address, to link to it. */
    val mailto: String? get() = email?.takeIf(EMAIL::matches)?.let { "mailto:$it" }

    companion object {
        private const val MAX = 400
        private val EMAIL = Regex("""[^\s@<>()"?&]+@[^\s@<>()"?&]+\.[a-zA-Z]{2,}""")

        /** The details from a response body, or null when it is not a valid, available one. */
        fun parse(body: String): LegalDetails? {
            val json = runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return null
            val available = json["available"] as? JsonPrimitive
            if (available == null || available.isString || available.content != "true") return null
            for (key in listOf("kvk", "vat", "email")) if (key in json && text(json[key]) == null) return null
            val address = when (val lines = json["address"]) {
                null -> emptyList()
                is JsonArray -> lines.map { text(it) ?: return null }
                else -> return null
            }
            if (address.size > 6) return null
            return LegalDetails(text(json["name"]) ?: return null, address, text(json["kvk"]), text(json["vat"]), text(json["email"]))
        }

        private fun text(v: JsonElement?): String? =
            (v as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() && it.content.length <= MAX }?.content
    }
}
