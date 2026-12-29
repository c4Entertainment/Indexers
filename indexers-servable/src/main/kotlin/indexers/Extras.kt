package indexers

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** What a client looks for. */
class Wanted(
    /** `tt0063350`; null for a search by words alone. */
    val imdb: String?,
    /** The title, a film's year, an episode's number: `Severance S01E02`. */
    val words: String,
    val film: Boolean,
    val season: Int?,
    val episode: Int?,
)

/** A release an [Extra] found. */
class Found(
    val title: String,
    /** The torrent's hash, forty hexadecimal digits. */
    val hash: String,
    val magnet: String? = null,
    val size: Long? = null,
    val seeders: Int? = null,
    val peers: Int? = null,
    val published: Instant? = null,
)

/** A site searched by a program of its own, for which the list has no definition. */
interface Extra {
    val id: String
    val name: String
    val description: String

    /** Its address, for the owner to know it by. */
    val url: String

    fun search(wanted: Wanted): List<Found>
}

/** The extras a build has: none but in one asked for with `-Pindexers.popular`, which has `PopularSites`. */
interface ExtraSites {
    val all: List<Extra>
}

/** The [Extra]s the owner has added, kept in [file], and what they answer as Torznab items. */
internal class Extras(
    private val file: File,
    private val offered: List<Extra> = built(),
) {
    private val problems = ConcurrentHashMap<String, String>()
    private val pool = Executors.newCachedThreadPool { Thread(it, "extras").apply { isDaemon = true } }

    val listed: List<Listed> = offered.map { Listed(it.id, it.name, it.description, "en", "public", it.url, emptyList()) }

    fun has(id: String) = offered.any { it.id == id }

    fun sites(): List<Site> {
        val kept = kept()
        return offered.filter { it.id in kept }.map { Site(it.id, it.name, kept.getValue(it.id), null, it.url, JsonObject(emptyMap()), problems[it.id]) }
    }

    @Synchronized
    fun turn(
        id: String,
        on: Boolean,
    ) = keep(kept() + (id to on))

    @Synchronized
    fun remove(id: String) = keep(kept() - id)

    /** Null when it answered, else what is wrong. */
    fun test(id: String): String? {
        val one = offered.first { it.id == id }
        val said = runCatching { one.search(TRIED) }.exceptionOrNull()?.let(::plainly)
        if (said == null) problems.remove(id) else problems[id] = said
        return said
    }

    /** What every extra on has of [wanted]; one that does not answer in time is left out. */
    fun search(wanted: Wanted): String {
        val kept = kept()
        val asked = offered.filter { kept[it.id] == true }
        if (asked.isEmpty()) return ""
        val answers = pool.invokeAll(asked.map { Callable { it.search(wanted) } }, WAIT_SECONDS, TimeUnit.SECONDS)
        return asked
            .zip(answers)
            .flatMap { (one, answer) ->
                runCatching { answer.get() }
                    .onSuccess { problems.remove(one.id) }
                    .onFailure { problems[one.id] = plainly(it) }
                    .getOrDefault(emptyList())
            }.distinctBy { it.hash.lowercase() }
            .joinToString("") { item(it, wanted.film) }
    }

    private fun item(
        found: Found,
        film: Boolean,
    ): String {
        val magnet = xml(found.magnet ?: magnet(found))
        val published = found.published ?: Instant.now()
        return buildString {
            append("<item><title>${xml(found.title)}</title><guid isPermaLink=\"false\">${found.hash.lowercase()}</guid><link>$magnet</link>")
            append("<pubDate>${DateTimeFormatter.RFC_1123_DATE_TIME.format(published.atOffset(ZoneOffset.UTC))}</pubDate>")
            append("<category>${if (film) FILMS else SERIES}</category>")
            found.size?.let { append("<size>$it</size>") }
            append("<enclosure url=\"$magnet\" length=\"${found.size ?: 0}\" type=\"application/x-bittorrent\"/>")
            found.seeders?.let { append("<torznab:attr name=\"seeders\" value=\"$it\"/>") }
            found.peers?.let { append("<torznab:attr name=\"peers\" value=\"$it\"/>") }
            append("<torznab:attr name=\"infohash\" value=\"${found.hash.lowercase()}\"/><torznab:attr name=\"magneturl\" value=\"$magnet\"/></item>")
        }
    }

    private fun magnet(found: Found) =
        "magnet:?xt=urn:btih:${found.hash.lowercase()}&dn=${Web.encode(found.title).replace("+", "%20")}" + TRACKERS.joinToString("") { "&tr=${Web.encode(it)}" }

    private fun xml(text: String) =
        text
            .filter { it >= ' ' }
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")

    private fun plainly(failed: Throwable): String {
        val said = (failed.cause ?: failed).message.orEmpty()
        return if ("answered" in said) "The site $said." else "The site did not answer."
    }

    private fun kept(): Map<String, Boolean> =
        file.takeIf { it.isFile }?.let { Json.parseToJsonElement(it.readText()).jsonObject.mapValues { (_, on) -> on.jsonPrimitive.boolean } }.orEmpty()

    private fun keep(sites: Map<String, Boolean>) {
        file.parentFile.mkdirs()
        file.writeText(JsonObject(sites.mapValues { JsonPrimitive(it.value) }).toString())
    }

    private companion object {
        const val FILMS = 2000
        const val SERIES = 5000

        /** Under what the engine's own sites are given ([Engine]). */
        const val WAIT_SECONDS = 10L

        /** A film in the public domain, to see that a site answers. */
        val TRIED = Wanted("tt0063350", "Night of the Living Dead 1968", film = true, season = null, episode = null)

        /** Open trackers, for a site that gives a hash alone. */
        val TRACKERS =
            listOf(
                "udp://tracker.opentrackr.org:1337/announce",
                "udp://open.stealth.si:80/announce",
                "udp://tracker.torrent.eu.org:451/announce",
                "udp://exodus.desync.com:6969/announce",
            )

        fun built(): List<Extra> =
            runCatching { Class.forName("indexers.PopularSites").getDeclaredConstructor().newInstance() as ExtraSites }.getOrNull()?.all.orEmpty()
    }
}
