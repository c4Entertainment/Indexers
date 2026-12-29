package indexers

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.util.concurrent.TimeUnit

/** A search site its engine has. */
data class Site(
    val id: String,
    val name: String,
    val enabled: Boolean,
    /** Its definition in the list; null for one added by its address. */
    val listed: String?,
    val url: String,
    /** What its owner filled in, without what is secret. */
    val filled: JsonObject,
    /** Why it did not answer when last asked. */
    val problem: String?,
) {
    companion object {
        /** The [problem] of a site whose check its owner has to pass. */
        const val CHECK = "The site asks for a Cloudflare check."
    }
}

/** An indexer in the list that can be added. */
data class Listed(
    val id: String,
    val name: String,
    val description: String,
    val language: String,
    /** `public`, `semi-private` or `private`. */
    val access: String,
    val url: String,
    val options: List<Option>,
)

/** Something an indexer is set up with: a user name, a password, an order. */
data class Option(
    val name: String,
    val label: String,
    /** `text`, `password`, `checkbox`, `select`, `multi-select`, or `info…`, which is only read. */
    val type: String,
    val default: JsonElement,
    val secret: Boolean,
    val choices: List<Pair<String, String>>,
)

/**
 * **The search engine**: Rackett (GPL-2.0, github.com/Vladimir-0001/rackett), run as a program of its own on this
 * device's loopback, built with no definition but the Internet Archive's; the rest are [Definitions]. Its port is kept, for the download links it
 * gives hold it.
 */
class Engine(
    private val program: File,
    private val folder: File,
    private val log: (String) -> Unit,
    /** For the sites behind a check; null where the device has none for it. */
    private val browser: SiteBrowser? = null,
) {
    private var process: Process? = null
    private var door: BrowserDoor? = null

    @Volatile
    private var port = 0
    private val address get() = "http://127.0.0.1:$port"

    val running: Boolean get() = process?.isAlive == true

    @Synchronized
    fun start() {
        if (running) return
        check(program.canExecute()) { "The search engine is missing" }
        folder.mkdirs()
        port = freePort()
        door?.close()
        door = browser?.let { BrowserDoor(it, ::isOfSite) }
        process =
            ProcessBuilder(program.path, "--port", "$port", "--data-dir", File(folder, "engine").path)
                .directory(folder)
                .redirectErrorStream(true)
                .redirectOutput(File(folder, "engine.log"))
                .apply { door?.let { environment()["RACKETT_FLARESOLVERR_URL"] = it.address } }
                .start()
        val until = System.nanoTime() + START_NANOS
        while (runCatching { Web.get("$address/health", timeoutMillis = 1_000) }.isFailure) {
            check(running) { "The search engine ended as it started" }
            check(System.nanoTime() < until) { "The search engine did not answer" }
            Thread.sleep(100)
        }
        // The first start alone: a site its owner removes stays removed.
        val first = File(folder, "first-start")
        if (!first.exists()) {
            addArchive()
            first.createNewFile()
        }
        // Under what a client waits for all of them: one slow site must not lose the others' answers.
        change("PATCH", "/api/settings", buildJsonObject { put("request_timeout_seconds", SITE_SECONDS) })
        log("Search engine started")
    }

    @Synchronized
    fun stop() {
        process?.let {
            it.destroy()
            if (!it.waitFor(5, TimeUnit.SECONDS)) it.destroyForcibly()
        }
        process = null
        door?.close()
        door = null
    }

    private fun isOfSite(host: String) = sites().any { runCatching { URI(it.url).host }.getOrNull().equals(host, ignoreCase = true) }

    fun sites(): List<Site> =
        Json.parseToJsonElement(Web.get("$address/api/indexers")).jsonArray.map { it.jsonObject }.map {
            val definition = it["definition"] as? JsonObject
            Site(
                it.text("id"),
                it.text("name"),
                it["enabled"]!!.jsonPrimitive.boolean,
                definition?.said("builtin_id"),
                it.text("url"),
                definition?.get("settings") as? JsonObject ?: JsonObject(emptyMap()),
                it.said("last_error")?.let { said -> plainly(said, it.text("url")) },
            )
        }

    // ---- the list

    private val definitions get() = File(folder, "engine/definitions")

    /** When the list was fetched; null while there is none. */
    val listFetched: Long? get() = definitions.takeIf { it.isDirectory }?.lastModified()

    private var listed: List<Listed>? = null

    /** What the list begins with, in a build that says (`-Pindexers.popular`); none in any other. */
    private val begins: List<String> =
        Engine::class.java
            .getResource("/indexers/first.txt")
            ?.readText()
            ?.lines()
            ?.filter(String::isNotBlank)
            .orEmpty()

    /** How many of [listed] it begins with so. */
    val first: Int get() = begins.count { id -> listed().any { it.id == id } }

    /** The indexers in the list that this engine can search: what it begins with, then by name. */
    @Synchronized
    fun listed(): List<Listed> =
        listed ?: Json
            .parseToJsonElement(Web.get("$address/api/catalog", timeoutMillis = LIST_MILLIS))
            .jsonArray
            .map { it.jsonObject }
            .filter { it.said("kind") == "cardigann" && it["ready"]?.jsonPrimitive?.boolean == true }
            .map { one ->
                Listed(
                    one.text("id"),
                    one.said("name") ?: one.text("id"),
                    one.said("description").orEmpty(),
                    one.said("language").orEmpty(),
                    one.said("type").orEmpty(),
                    one.said("url").orEmpty(),
                    one["settings"]!!.jsonArray.map { it.jsonObject }.map { option ->
                        Option(
                            option.text("name"),
                            option.text("label"),
                            option.text("type"),
                            option["default"]!!,
                            option["secret"]!!.jsonPrimitive.boolean,
                            option["options"]!!.jsonArray.map { it.jsonObject }.map { it.text("value") to it.text("label") },
                        )
                    },
                )
            }.sortedWith(compareBy({ one -> begins.indexOf(one.id).let { if (it < 0) begins.size else it } }, { it.name.lowercase() }))
            .also { listed = it }

    /** Fetches the list. The engine reads it as it starts; where it does not start on it, the one before is put back. */
    fun fetchList() {
        val fetched = File(folder, "definitions-fetched")
        Definitions.fetch(fetched)
        synchronized(this) {
            val before = File(folder, "definitions-before").also { it.deleteRecursively() }
            stop()
            if (definitions.isDirectory) check(definitions.renameTo(before)) { "the list could not be replaced" }
            try {
                check(fetched.renameTo(definitions)) { "the list could not be kept" }
                start()
            } catch (failed: Exception) {
                stop()
                definitions.deleteRecursively()
                before.renameTo(definitions)
                start()
                throw failed
            } finally {
                listed = null
            }
            before.deleteRecursively()
        }
    }

    // ---- adding and changing

    /** Adds [from] the list with what was [filled] in; its id. */
    fun add(
        from: Listed,
        url: String,
        filled: JsonObject,
    ): String = change("POST", "/api/indexers", body(from.name, "cardigann", url) { put("definition", definition(from.id, filled)) }).text("id")

    /** Adds a feed by its address; its id. */
    fun addFeed(
        name: String,
        kind: String,
        url: String,
        key: String,
    ): String = change("POST", "/api/indexers", body(name, kind, url) { put("api_key", key) }).text("id")

    /** A secret left empty stays as it is. */
    fun set(
        site: Site,
        url: String,
        filled: JsonObject,
    ) {
        change(
            "PATCH",
            "/api/indexers/${Web.encode(site.id)}",
            buildJsonObject {
                put("url", url)
                put("definition", definition(site.listed!!, filled))
            },
        )
    }

    fun remove(site: String) {
        change("DELETE", "/api/indexers/${Web.encode(site)}", buildJsonObject {})
    }

    private fun body(
        name: String,
        kind: String,
        url: String,
        more: JsonObjectBuilder.() -> Unit,
    ) = buildJsonObject {
        put("name", name)
        put("kind", kind)
        put("url", url)
        put("enabled", true)
        more()
    }

    private fun definition(
        id: String,
        filled: JsonObject,
    ) = buildJsonObject {
        put("builtin_id", id)
        put("settings", filled)
    }

    fun turn(
        site: String,
        on: Boolean,
    ) {
        change("PATCH", "/api/indexers/${Web.encode(site)}", buildJsonObject { put("enabled", on) })
    }

    /** Null when the site answered, else what it said. */
    fun test(site: String): String? {
        val said = change("POST", "/api/indexers/${Web.encode(site)}/test", buildJsonObject {})
        return if (said["ok"]!!.jsonPrimitive.boolean) null else plainly(said.text("message"), sites().first { it.id == site }.url)
    }

    /** Every site on, asked [params]: the Torznab answer. */
    fun search(params: Map<String, String>): String {
        val key = Json.parseToJsonElement(Web.get("$address/api/settings")).jsonObject.text("api_key")
        val query = (params + ("apikey" to key)).entries.joinToString("&") { "${Web.encode(it.key)}=${Web.encode(it.value)}" }
        return Web.get("$address/api/v2.0/indexers/all/results/torznab/api?$query", timeoutMillis = SEARCH_MILLIS)
    }

    /** What a download link leads to: a magnet, a torrent file, or neither and the engine's status. */
    class Download(
        val status: Int,
        val magnet: String?,
        val torrent: ByteArray?,
    )

    /** What the engine's link of [token] leads to. The token is sealed by the engine: no other address can be asked for by it. */
    fun download(token: String): Download {
        val key = Json.parseToJsonElement(Web.get("$address/api/settings")).jsonObject.text("api_key")
        val connection = URI("$address/dl/${Web.encode(token)}?apikey=${Web.encode(key)}").toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5_000
            connection.readTimeout = DOWNLOAD_MILLIS
            val status = connection.responseCode
            return Download(
                status,
                connection.getHeaderField("Location")?.takeIf { status == 302 && it.startsWith("magnet:?") },
                if (status == 200) connection.inputStream.use { it.readBytes() } else null,
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun addArchive() {
        change("POST", "/api/indexers", body("Internet Archive", "cardigann", "https://archive.org/") { put("definition", definition("internetarchive", JsonObject(emptyMap()))) })
    }

    private fun change(
        method: String,
        path: String,
        body: JsonObject,
    ): JsonObject = Loopback.send(method, port, path, body)

    /** The port kept from before while it is free, else the first free one after [FIRST_PORT]. */
    private fun freePort(): Int {
        val kept = File(folder, "port")
        val before = kept.takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull()
        val chosen = (listOfNotNull(before) + (FIRST_PORT..FIRST_PORT + 50)).first(::free)
        kept.writeText("$chosen")
        return chosen
    }

    private fun free(port: Int) = runCatching { ServerSocket(port, 1, InetAddress.getByName("127.0.0.1")).close() }.isSuccess

    private fun JsonObject.text(name: String) = this[name]!!.jsonPrimitive.content

    private fun JsonObject.said(name: String) = this[name]?.jsonPrimitive?.contentOrNull

    /** What the engine says of a site that did not answer, for its owner. */
    private fun plainly(
        said: String,
        url: String,
    ) = when {
            "hallenge" in said && door?.hasCheck(url) == true -> Site.CHECK
            "challenge solving" in said || "ive challenge" in said || browser == null && "hallenge" in said -> "The site blocks automatic searches (Cloudflare)."
            "deadline" in said || "hallenge" in said -> "The site took too long."
            "transport failed" in said -> "The site could not be reached."
            "extraction failed" in said -> "The site's answer could not be read. It may have changed."
            else -> said.removePrefix("Bundled source ").replaceFirstChar(Char::uppercase)
        }

    private companion object {
        const val FIRST_PORT = 7990
        const val START_NANOS = 15_000_000_000L

        /** Under the 20 seconds the client waits. */
        const val SEARCH_MILLIS = 14_000
        const val SITE_SECONDS = 10
        const val LIST_MILLIS = 60_000
        const val DOWNLOAD_MILLIS = 30_000
    }
}
