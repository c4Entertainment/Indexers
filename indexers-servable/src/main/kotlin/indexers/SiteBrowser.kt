package indexers

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * The device's own browser, for a site behind Cloudflare's check. The owner passes the check in it, once ([show]); it
 * then opens the site's pages as it would for them ([page]). It never answers a check itself.
 */
interface SiteBrowser {
    /** Opens [url] for the owner; [passed] once the site shows its own page. */
    fun show(
        url: String,
        passed: () -> Unit,
    )

    /** The page at [url]; null where the check stands before it. Throws where it did not come in [timeoutMillis]. */
    fun page(
        url: String,
        timeoutMillis: Long,
    ): Page?

    class Page(
        /** Where it ended. */
        val url: String,
        val html: String,
    )

    companion object {
        private val MARKS = listOf("<title>Just a moment...</title>", "window._cf_chl_opt", "/cdn-cgi/challenge-platform/h/")

        /** Whether [html] is Cloudflare's check rather than the site's page. */
        fun isCheck(html: String): Boolean = MARKS.any { it in html }
    }
}

/**
 * [browser] as the engine asks for it: FlareSolverr's `request.get`, on this device's loopback, for the pages of the
 * hosts [allowed] alone.
 */
internal class BrowserDoor(
    private val browser: SiteBrowser,
    private val allowed: (String) -> Boolean,
) {
    /** The hosts whose check stood before the page last asked for. */
    private val checked = ConcurrentHashMap.newKeySet<String>()

    /** Whether the check of the site at [url] is there to be passed. */
    fun hasCheck(url: String): Boolean = runCatching { URI(url).host }.getOrNull() in checked

    private val door = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    val address = "http://127.0.0.1:${door.localPort}/"

    init {
        thread(name = "browser-door", isDaemon = true) {
            while (!door.isClosed) {
                val one = runCatching { door.accept() }.getOrNull() ?: continue
                thread(name = "browser-page", isDaemon = true) { one.use { runCatching { answer(it) } } }
            }
        }
    }

    fun close() = door.close()

    private fun answer(socket: Socket) {
        socket.soTimeout = 10_000
        val input = socket.getInputStream().buffered()
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            val next = input.read()
            if (next < 0 || head.length > 16_384) return
            head.append(next.toChar())
        }
        val length = LENGTH.find(head)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..65_536 } ?: return
        val body = ByteArray(length)
        var at = 0
        while (at < length) at += input.read(body, at, length - at).also { if (it < 0) return }
        val said = runCatching { page(Json.parseToJsonElement(body.decodeToString()).jsonObject) }.getOrNull() ?: FAILED
        val bytes = said.toString().toByteArray()
        socket.getOutputStream().apply {
            write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray() + bytes)
            flush()
        }
    }

    private fun page(asked: JsonObject): JsonObject? {
        val url = URI(asked["url"]!!.jsonPrimitive.content)
        if (asked["cmd"]?.jsonPrimitive?.content != "request.get" || url.scheme !in setOf("http", "https") || !allowed(url.host)) return null
        checked -= url.host
        val page = browser.page(url.toString(), asked["maxTimeout"]!!.jsonPrimitive.long - MARGIN) ?: return null.also { checked += url.host }
        return buildJsonObject {
            put("status", "ok")
            putJsonObject("solution") {
                put("url", page.url)
                put("status", 200)
                put("response", page.html)
                // None to send again: Cloudflare takes them from the browser alone, so it is asked for every page.
                putJsonArray("cookies") {}
            }
        }
    }

    private companion object {
        /** For the page to be handed over in, before the engine stops waiting. */
        const val MARGIN = 500
        val LENGTH = Regex("(?i)\r\ncontent-length: *(\\d+)")
        val FAILED = buildJsonObject { put("status", "error") }
    }
}
