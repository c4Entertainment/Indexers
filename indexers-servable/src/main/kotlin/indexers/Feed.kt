package indexers

import java.util.concurrent.CompletableFuture

/**
 * **The Torznab feed**: what a client asks, put to the engine. A client may ask by IMDb id, which most sites cannot
 * be searched by: the id is made its title ([Titles]), and only releases of that title are given ([Matching]).
 */
class Feed(
    private val search: (Map<String, String>) -> String,
    private val find: (String) -> Title?,
    /** What else has of it, as Torznab items: the [Extras]. */
    private val more: (Wanted) -> String = { "" },
) {
    fun answer(asked: Map<String, String>): String {
        val params = asked.filterKeys { it in PASSED }
        val id = asked["imdbid"]?.trim()?.removePrefix("tt").orEmpty()
        if (id.isEmpty()) return forClients(both(params, asked, null))
        val title = find("tt$id") ?: return EMPTY
        val film = asked["t"] == "movie"
        val name = if (film && title.year != null) "${title.name} ${title.year}" else title.name
        return only(forClients(both(params + ("q" to name), asked, "tt$id"))) { Matching.matches(it, title, film) }
    }

    /** The engine's answer with [more]'s in it; the engine's alone for what is not a search. */
    private fun both(
        params: Map<String, String>,
        asked: Map<String, String>,
        imdb: String?,
    ): String {
        val words = params["q"]?.trim().orEmpty()
        if (words.isEmpty() || asked["t"] !in SEARCHES) return search(params)
        val season = asked["season"]?.toIntOrNull()
        val episode = asked["ep"]?.toIntOrNull()
        val numbered = words + if (season == null) "" else " S%02d".format(season) + if (episode == null) "" else "E%02d".format(episode)
        val also = CompletableFuture.supplyAsync { more(Wanted(imdb, numbered, asked["t"] == "movie", season, episode)) }
        val answer = search(params)
        val items = runCatching { also.get() }.getOrDefault("")
        return if (items.isEmpty()) answer else answer.replaceFirst("</channel>", "$items</channel>")
    }

    /**
     * The feed as clients read it. The engine says a release's size as an attribute alone, and they read RSS's own
     * `size`. And given a hash with a torrent file's address, a client may make a magnet of the hash, which loses the
     * trackers and web seeds the file names: so the hash is given only with a magnet.
     */
    private fun forClients(feed: String): String =
        ITEM.replace(feed) { item ->
            val size = SIZE.find(item.value)?.groupValues?.get(1)
            val linked = archive(item.value)
            val kept = if (MAGNET in linked) linked else HASH.replace(linked, "")
            if (size == null || "<size>" in kept) kept else kept.removeSuffix("</item>") + "<size>$size</size></item>"
        }

    /**
     * The Internet Archive's own address in place of the engine's: the Archive answers with one of its other servers,
     * where the engine does not follow, for a site's sign-in must not leave it. The Archive has none.
     */
    private fun archive(item: String): String {
        val id = ARCHIVE.find(item)?.groupValues?.get(1) ?: return item
        val address = "https://archive.org/download/$id/${id}_archive.torrent"
        return item
            .replace(Regex("<link>.*?</link>"), Regex.escapeReplacement("<link>$address</link>"))
            .replace(Regex("<enclosure url=\"[^\"]*\""), Regex.escapeReplacement("<enclosure url=\"$address\""))
    }

    /** [feed] with the items whose title is [wanted]. The engine escapes every text, so a tag in it is always its own. */
    private fun only(
        feed: String,
        wanted: (String) -> Boolean,
    ): String = ITEM.replace(feed) { item -> if (wanted(plain(TITLE.find(item.value)?.groupValues?.get(1).orEmpty()))) item.value else "" }

    private fun plain(xml: String) =
        xml.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&")

    private companion object {
        val PASSED = setOf("t", "q", "season", "ep", "cat", "limit", "offset")
        val SEARCHES = setOf("search", "movie", "tvsearch")
        val ITEM = Regex("<item>.*?</item>", RegexOption.DOT_MATCHES_ALL)
        val TITLE = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
        val SIZE = Regex("<torznab:attr name=\"size\" value=\"(\\d+)\"")
        val HASH = Regex("<torznab:attr name=\"infohash\" value=\"[^\"]*\"\\s*/>")
        const val MAGNET = "name=\"magneturl\""
        val ARCHIVE = Regex("<comments>https://archive\\.org/details/([A-Za-z0-9._-]+)</comments>")
        const val EMPTY = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><rss version=\"2.0\"><channel><title>Indexers</title></channel></rss>"
    }
}
