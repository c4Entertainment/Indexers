package indexers

import io.github.servablekit.Device
import io.github.servablekit.HandOffEntry
import io.github.servablekit.Host
import io.github.servablekit.Servable
import io.github.servablekit.ServableLook
import io.github.servablekit.ServableStatus
import io.github.servablekit.ServableStorage
import io.github.servablekit.manager.ManagerPages
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.ApplicationRequest
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom

/** **Indexers** as a servable: the search sites its owner has on, as one Torznab feed for the programs in its [Reach]. */
class IndexersServable private constructor(
    private val engine: Engine,
    sites: Sites,
    private val feed: Feed,
    private val reach: Reach,
    val key: String,
    private val log: (String) -> Unit,
) : Servable {
    override val id: String = ID
    override val name: String = "Indexers"
    override val api: Int = 1

    private val state = MutableStateFlow(ServableStatus.STOPPED)
    override val status: StateFlow<ServableStatus> = state.asStateFlow()

    override val manager: ManagerPages = IndexersManager(sites, key, reach)

    override val look = ServableLook(letter = "I")

    override fun mount(route: Route) {
        route.get(PATH) {
            if (!call.allowed()) return@get
            val asked = call.request.queryParameters
            val answer =
                withContext(Dispatchers.IO) {
                    runCatching { feed.answer(asked.entries().associate { it.key to it.value.first() }) }
                }.onFailure { log("Search failed: ${it.message}") }.getOrNull()
            if (answer == null) return@get call.respond(HttpStatusCode.BadGateway)
            // On this device alone the engine's own links are reached as they are.
            val given = if (reach == Reach.DEVICE) answer else Reach.links(answer, call.request.headers[HttpHeaders.Host].orEmpty(), key)
            if (given == null) call.respond(HttpStatusCode.BadRequest) else call.respondText(given, ContentType.Application.Xml)
        }
        if (reach == Reach.NETWORK) {
            route.get("${Reach.DOWNLOAD}/{token}") {
                if (!call.allowed()) return@get
                val token = call.parameters["token"].orEmpty()
                val got =
                    withContext(Dispatchers.IO) { runCatching { engine.download(token) } }
                        .onFailure { log("Download failed: ${it.message}") }
                        .getOrNull() ?: return@get call.respond(HttpStatusCode.BadGateway)
                when {
                    got.magnet != null -> {
                        call.response.headers.append(HttpHeaders.Location, got.magnet)
                        call.respond(HttpStatusCode.Found)
                    }
                    got.torrent != null -> call.respondBytes(got.torrent, ContentType("application", "x-bittorrent"))
                    else -> call.respond(HttpStatusCode.fromValue(got.status))
                }
            }
        }
    }

    /** Whether the caller is in reach and has the key; answers where not. */
    private suspend fun ApplicationCall.allowed(): Boolean {
        if (reach == Reach.DEVICE && !request.fromThisDevice()) {
            respond(HttpStatusCode.NotFound)
            return false
        }
        if (!MessageDigest.isEqual(request.queryParameters["apikey"].orEmpty().toByteArray(), key.toByteArray())) {
            respondText(WRONG_KEY, ContentType.Application.Xml, HttpStatusCode.Unauthorized)
            return false
        }
        return true
    }

    override suspend fun start(host: Host) {
        withContext(Dispatchers.IO) { engine.start() }
        state.value = ServableStatus(ServableStatus.State.RUNNING)
    }

    override suspend fun stop() {
        withContext(Dispatchers.IO) { engine.stop() }
        state.value = ServableStatus.STOPPED
    }

    /** Where the programs on this device reach this feed, its port looked for from [preferred]; null while it is off. */
    fun reachedAt(preferred: Int): String? =
        if (state.value.state != ServableStatus.State.RUNNING) {
            null
        } else {
            (preferred until preferred + PORTS).map { "http://127.0.0.1:$it$PATH" }.firstOrNull { address ->
                runCatching {
                    val asked = URI("$address?t=caps&apikey=$key").toURL().openConnection() as HttpURLConnection
                    asked.connectTimeout = 1_000
                    asked.readTimeout = 5_000
                    asked.responseCode == 200
                }.getOrDefault(false)
            }
        }

    /** Programs come to the feed with its key: no device is paired. */
    override val allowsPairing = false

    override fun handOff(device: Device): List<HandOffEntry> = emptyList()

    companion object {
        const val ID = "indexers"
        const val PATH = "/torznab/api"

        /** How many ports a server may have moved on from its own. */
        private const val PORTS = 20
        private const val WRONG_KEY = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><error code=\"100\" description=\"Incorrect API key\"/>"

        /** On [storage], its searches made by [program], the engine as the host has it, and by [browser] where a site has a check. */
        fun open(
            storage: ServableStorage,
            program: File,
            log: (String) -> Unit,
            browser: SiteBrowser? = null,
            reach: Reach = Reach.DEVICE,
        ): IndexersServable {
            val engine = Engine(program, storage.folder, log, browser)
            val extras = Extras(File(storage.folder, "extras.json"))
            return IndexersServable(engine, Sites(engine, extras, browser), Feed(engine::search, Titles()::find, extras::search), reach, key(File(storage.folder, "key")), log)
        }

        private fun key(file: File): String {
            if (!file.isFile) {
                file.parentFile.mkdirs()
                val bytes = ByteArray(24).also(SecureRandom()::nextBytes)
                file.writeText(bytes.joinToString("") { "%02x".format(it) })
            }
            return file.readText().trim()
        }

        private fun ApplicationRequest.fromThisDevice() = runCatching { InetAddress.getByName(local.remoteAddress).isLoopbackAddress }.getOrDefault(false)
    }
}
