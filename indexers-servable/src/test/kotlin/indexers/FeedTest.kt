package indexers

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FeedTest {
    private val film = Title("Night of the Living Dead", 1968)

    @Test
    fun `a film's releases are of its title and year`() {
        assertTrue(Matching.matches("Night Of The Living Dead ( Colorized, 1968)", film, film = true))
        assertFalse(Matching.matches("Night of the Living Dead", film, film = true))
        assertFalse(Matching.matches("Night of the Living Dead (1990)", film, film = true))
        assertFalse(Matching.matches("Zombie Night At The Drivein Night Of The Living Dead 1968", film, film = true))
        assertTrue(Matching.matches("1917.2019.1080p", Title("1917", 2019), film = true))
        assertFalse(Matching.matches("1917 1080p", Title("1917", 2019), film = true))
    }

    @Test
    fun `a series' releases name a season or episode`() {
        val series = Title("The Harbour", 1955)
        assertTrue(Matching.matches("The.Harbour.S02E04.720p", series, film = false))
        assertFalse(Matching.matches("The Harbour 1955 trailer", series, film = false))
    }

    @Test
    fun `an id is asked by name, and only its title is given`() {
        var asked = emptyMap<String, String>()
        val items = "<item><title>Night of the Living Dead (1968)</title></item><item><title>Other &amp; More 1968</title></item>"
        val feed = Feed({ asked = it; "<channel><title>x</title>$items</channel>" }, { if (it == "tt0063350") film else null })
        val answer = feed.answer(mapOf("t" to "movie", "imdbid" to "0063350", "apikey" to "secret"))
        assertEquals(mapOf("t" to "movie", "q" to "Night of the Living Dead 1968"), asked)
        assertEquals("<channel><title>x</title><item><title>Night of the Living Dead (1968)</title></item></channel>", answer)
        assertFalse("<item>" in feed.answer(mapOf("t" to "movie", "imdbid" to "9999999")))
    }

    @Test
    fun `a size is given where clients read it`() {
        val item = "<item><title>A</title><torznab:attr name=\"size\" value=\"42\"/></item>"
        val answer = Feed({ item }, { null }).answer(mapOf("t" to "search", "q" to "a"))
        assertTrue(answer.endsWith("<size>42</size></item>"))
    }

    @Test
    fun `a hash is given only with a magnet`() {
        val hash = "<torznab:attr name=\"infohash\" value=\"ab\"/>"
        val magnet = "<torznab:attr name=\"magneturl\" value=\"magnet:?x\"/>"

        fun given(item: String) = Feed({ item }, { null }).answer(mapOf("t" to "search", "q" to "a"))
        assertFalse(hash in given("<item><title>A</title>$hash</item>"))
        assertTrue(hash in given("<item><title>A</title>$hash$magnet</item>"))
    }

    @Test
    fun `the Archive's torrents are fetched from the Archive`() {
        val item = "<item><title>A</title><link>http://127.0.0.1:1/dl/x</link><comments>https://archive.org/details/a_b</comments></item>"
        val answer = Feed({ item }, { null }).answer(mapOf("t" to "search", "q" to "a"))
        assertTrue("<link>https://archive.org/download/a_b/a_b_archive.torrent</link>" in answer)
    }
}
