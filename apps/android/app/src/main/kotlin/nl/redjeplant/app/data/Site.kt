package nl.redjeplant.app.data

import nl.redjeplant.core.sync.HttpAnswer
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Requests to the site. Nothing about the device goes along, and about the user only what sync encrypted. */
object Site {
    const val URL = "https://redjeplant.nl"

    /** A request of sync, as the garden that [token] stands for (shared/sync/SPEC.md §4). */
    fun send(method: String, path: String, token: String, body: ByteArray?, type: String?): HttpAnswer {
        val connection = URL(URL + path).openConnection() as HttpsURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "redjeplant-android")
            if (token.isNotEmpty()) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.setRequestProperty("Content-Type", type)
                connection.outputStream.use { it.write(body) }
            }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            return HttpAnswer(status, stream?.use { it.readBytes() } ?: ByteArray(0))
        } finally {
            connection.disconnect()
        }
    }

    /** Runs [block] on the answer to a GET request; its input stream is the body when the status is 200. */
    fun <T> get(url: String, accept: String, block: (HttpsURLConnection) -> T): T {
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", accept)
            // The default names the phone's model and Android version.
            connection.setRequestProperty("User-Agent", "redjeplant-android")
            return block(connection)
        } finally {
            connection.disconnect()
        }
    }
}
