package indexers

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

/** Plain requests, on what both Android and a computer have. */
internal object Web {
    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    fun get(
        url: String,
        accept: String = "*/*",
        timeoutMillis: Int = 15_000,
    ): String = send("GET", url, null, accept, null, timeoutMillis)

    /** The answer's text; throws with its status, never its address, which may hold a key. */
    fun send(
        method: String,
        url: String,
        json: String?,
        accept: String = "application/json",
        origin: String? = null,
        timeoutMillis: Int = 15_000,
    ): String {
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 5_000
            connection.readTimeout = timeoutMillis
            connection.setRequestProperty("Accept", accept)
            connection.setRequestProperty("User-Agent", "Indexers/0.1")
            origin?.let { connection.setRequestProperty("Origin", it) }
            if (json != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(json.toByteArray()) }
            }
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("answered $status")
            return connection.inputStream.use { it.readBytes().decodeToString() }
        } finally {
            connection.disconnect()
        }
    }
}
