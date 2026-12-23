package nl.redjeplant.app.data

import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Requests to the site. Nothing about the user or the device goes along. */
object Site {
    const val URL = "https://redjeplant.nl"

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
