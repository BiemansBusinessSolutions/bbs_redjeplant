package nl.redjeplant.app.billing

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.IOException

/** What the server answered to a request that is signed with the plant code. */
class GardenAnswer(val status: Int, val body: String)

/** The garden that a subscription is for. The sync part of the app knows the plant code; this part never sees it. */
interface PaidGarden {
    /** The random number that stands for this garden at a payment provider (shared/sync/SPEC.md §6). */
    @Throws(IOException::class)
    suspend fun billingRef(): String

    @Throws(IOException::class)
    suspend fun post(path: String, json: String): GardenAnswer
}

enum class Claim {
    /** This garden syncs with the purchase now. */
    DONE,
    /** Google has not received the money yet. */
    PENDING,
    /** The purchase pays for the garden of another plant code. */
    OTHER_GARDEN,
    /** This garden is paid for in another way already. Google gives the money back. */
    PAID_ELSEWHERE,
    /** Google does not know the purchase, so there is no use in asking again. */
    UNKNOWN,
    /** No answer now, from us or from Google. */
    LATER,
}

/**
 * Tells the server about a purchase, which checks it with Google. Google gives the money back after three days if that
 * does not happen, so a purchase that could not be told yet is kept, and told at a next start of the app.
 */
class PurchaseClaims(private val garden: PaidGarden, private val kept: SharedPreferences) {
    /** [move]: take the purchase away from the garden that it pays for now. Only when the user says so. */
    suspend fun claim(token: String, move: Boolean = false): Claim {
        kept.edit { putString(TOKEN, token) }
        val claim = try {
            claimOf(garden.post(PATH, buildJsonObject { put("token", token); put("move", move) }.toString()))
        } catch (_: IOException) {
            Claim.LATER
        }
        if (claim != Claim.LATER && claim != Claim.PENDING) kept.edit { remove(TOKEN) }
        return claim
    }

    /** For a start of the app. Without a purchase that waits, nothing goes over the network. */
    suspend fun retry(): Claim? = kept.getString(TOKEN, null)?.let { claim(it) }

    suspend fun billingRef(): String = garden.billingRef()

    private fun claimOf(answer: GardenAnswer): Claim {
        if (answer.status == 200) return Claim.DONE
        val error = try {
            (Json.parseToJsonElement(answer.body).jsonObject["error"] as? JsonPrimitive)?.contentOrNull
        } catch (_: IllegalArgumentException) {
            null // Not from us: a proxy or a Wi-Fi sign-in page.
        }
        return when (error) {
            "payment_pending" -> Claim.PENDING
            "other_garden" -> Claim.OTHER_GARDEN
            "has_subscription" -> Claim.PAID_ELSEWHERE
            "unknown_purchase", "bad_request" -> Claim.UNKNOWN
            else -> Claim.LATER
        }
    }

    private companion object {
        const val PATH = "/v1/billing/google"
        const val TOKEN = "unconfirmed"
    }
}
