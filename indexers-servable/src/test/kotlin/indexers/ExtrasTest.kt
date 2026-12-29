package indexers

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExtrasTest {
    private val folder: File = Files.createTempDirectory("extras").toFile()
    private val hash = "11EA02584FA6351956F35671962AB46354D99060"
    private var wanted: Wanted? = null

    private inner class One(
        override val id: String,
        val finds: () -> List<Found>,
    ) : Extra {
        override val name = "The $id"
        override val description = ""
        override val url = "https://example.org"

        override fun search(wanted: Wanted) = finds().also { this@ExtrasTest.wanted = wanted }
    }

    @Test
    fun `only an extra added and on is searched, and one that fails loses nothing of the others`() {
        val good = One("good") { listOf(Found("A & B 1968", hash, size = 5, seeders = 3)) }
        val bad = One("bad") { error("answered 503") }
        val extras = Extras(File(folder, "extras.json"), listOf(good, bad))
        val asked = Wanted(null, "a", film = true, season = null, episode = null)
        assertEquals("", extras.search(asked))
        extras.turn("good", true)
        extras.turn("bad", true)
        val items = extras.search(asked)
        assertTrue("<title>A &amp; B 1968</title>" in items && "<size>5</size>" in items && "magnet:?xt=urn:btih:${hash.lowercase()}&amp;dn=A%20%26%20B" in items, items)
        assertEquals(listOf(null, "The site answered 503."), extras.sites().map { it.problem })
        extras.turn("good", false)
        assertEquals("", extras.search(asked))
        assertEquals(listOf(false, true), Extras(File(folder, "extras.json"), listOf(good, bad)).sites().map { it.enabled })
        extras.remove("good")
        assertEquals(listOf("bad"), extras.sites().map { it.id })
    }

    @Test
    fun `an episode asked by id is put to the extras with its number, and only its title is given`() {
        val series = One("one") { listOf(Found("Severance S01E02 1080p", hash), Found("Another S01E02", hash.reversed())) }
        val extras = Extras(File(folder, "extras.json"), listOf(series)).apply { turn("one", true) }
        val feed = Feed({ "<rss><channel><title>x</title></channel></rss>" }, { Title("Severance", 2022) }, extras::search)
        val answer = feed.answer(mapOf("t" to "tvsearch", "imdbid" to "tt11280740", "season" to "1", "ep" to "2"))
        assertEquals("tt11280740" to "Severance S01E02", wanted!!.imdb to wanted!!.words)
        assertTrue("Severance S01E02 1080p" in answer && answer.endsWith("</channel></rss>"), answer)
        assertFalse("Another" in answer)
    }

    /** With `INDEXERS_ENGINE`, and in a build that has them: each is asked for real. */
    @Test
    fun `the popular sites answer`() {
        if (System.getenv("INDEXERS_ENGINE") == null) return
        val extras = Extras(File(folder, "extras.json"))
        for (one in extras.listed) {
            extras.sites().forEach { extras.remove(it.id) }
            extras.turn(one.id, true)
            val film = extras.search(Wanted("tt0063350", "Night of the Living Dead 1968", film = true, season = null, episode = null))
            val episode = extras.search(Wanted("tt0052520", "The Twilight Zone S01E01", film = false, season = 1, episode = 1))
            println("${one.name}: ${film.split("<item>").size - 1} for the film, ${episode.split("<item>").size - 1} for the episode, sizes ${film.split("<size>").size - 1}, seeders ${film.split("\"seeders\"").size - 1} ${extras.sites().single().problem ?: ""}")
        }
    }
}
