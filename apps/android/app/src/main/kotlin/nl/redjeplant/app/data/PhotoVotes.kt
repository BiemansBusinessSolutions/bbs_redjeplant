package nl.redjeplant.app.data

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.redjeplant.core.sync.HttpAnswer
import org.json.JSONObject
import java.security.SecureRandom

/**
 * Likes and dislikes of the photos of a plant. The server only gets a random number that this phone makes for one photo,
 * so votes for different photos cannot be put together. What was voted here stays on the phone, for the buttons.
 */
class PhotoVotes(
    private val kept: SharedPreferences,
    private val send: (method: String, path: String, token: String, body: ByteArray?, type: String?) -> HttpAnswer,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** 1, -1, or 0 for no vote. */
    fun mine(photo: String): Int = kept.getString(photo, null)?.substringAfter(' ')?.toIntOrNull() ?: 0

    /** False when the server did not take it; nothing has changed then. */
    suspend fun vote(photo: String, vote: Int): Boolean = withContext(io) {
        val voter = kept.getString(photo, null)?.substringBefore(' ')
            ?: ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        val body = JSONObject().put("voter", voter).put("vote", vote).toString().toByteArray()
        val done = runCatching { send("PUT", "/v1/gallery/votes/$photo", "", body, "application/json").status == 200 }.getOrDefault(false)
        if (done) kept.edit { putString(photo, "$voter $vote") }
        done
    }

    /** The score per photo of a plant. Empty when the server cannot be reached: the photos then keep their own order. */
    suspend fun scores(species: String): Map<String, Int> = withContext(io) {
        runCatching {
            val answer = send("GET", "/v1/gallery/scores/$species", "", null, null)
            check(answer.status == 200)
            val scores = JSONObject(answer.body.decodeToString()).getJSONObject("scores")
            scores.keys().asSequence().associateWith(scores::getInt)
        }.getOrDefault(emptyMap())
    }
}
