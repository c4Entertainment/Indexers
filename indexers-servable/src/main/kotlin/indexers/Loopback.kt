package indexers

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.InetAddress
import java.net.Socket

/** A change asked of a program on this device: a PATCH too, which HttpURLConnection cannot send. */
internal object Loopback {
    /** The answer; throws with the reason the program gives when it refuses. */
    fun send(
        method: String,
        port: Int,
        path: String,
        body: JsonObject,
    ): JsonObject =
        Socket(InetAddress.getByName("127.0.0.1"), port).use { socket ->
            socket.soTimeout = TIMEOUT
            val bytes = body.toString().toByteArray()
            val head =
                "$method $path HTTP/1.0\r\nHost: 127.0.0.1:$port\r\nOrigin: http://127.0.0.1:$port\r\n" +
                    "Content-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
            socket.getOutputStream().apply {
                write(head.toByteArray() + bytes)
                flush()
            }
            val answer = socket.getInputStream().readBytes().decodeToString()
            val status = answer.substringBefore("\r\n").split(' ').getOrNull(1)?.toIntOrNull()
            val said = runCatching { Json.parseToJsonElement(answer.substringAfter("\r\n\r\n")).jsonObject }.getOrNull()
            if (status !in 200..299) throw IOException(said?.get("error")?.jsonPrimitive?.content ?: "answered $status")
            said ?: throw IOException("answered nothing that can be read")
        }

    private const val TIMEOUT = 30_000
}
