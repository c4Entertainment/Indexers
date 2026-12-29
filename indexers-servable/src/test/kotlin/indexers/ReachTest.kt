package indexers

import io.github.servablekit.ServableStorage
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReachTest {
    private val feed = """<link>http://127.0.0.1:7990/dl/AbC-_9.x?apikey=engines</link><enclosure url="http://127.0.0.1:7990/dl/AbC-_9.x?apikey=engines" length="1"/><link>magnet:?xt=urn:btih:a</link>"""

    @Test
    fun `download links are given at the address asked, with the feed's key and not the engine's`() {
        val given = Reach.links(feed, "192.168.1.5:7985", "mine")
        val link = "http://192.168.1.5:7985/torznab/dl/AbC-_9.x?apikey=mine"
        assertEquals("""<link>$link</link><enclosure url="$link" length="1"/><link>magnet:?xt=urn:btih:a</link>""", given)
        assertEquals(true, Reach.links(feed, "[fd00::1]:7985", "mine")?.contains("http://[fd00::1]:7985/torznab/dl/"))
    }

    @Test
    fun `what is no address is not put into a feed`() {
        for (host in listOf("", "a\"b", "a/b", "a b", "x<y", "me@host")) assertNull(Reach.links(feed, host, "mine"), host)
    }

    @Test
    fun `nothing is given without the key`() =
        testApplication {
            val folder = Files.createTempDirectory("reach").toFile()
            val servable = IndexersServable.open(object : ServableStorage {
                override val folder = folder
                override val media: File get() = error("not asked")
            }, File("none"), {}, reach = Reach.NETWORK)
            routing { servable.mount(this) }
            for (path in listOf("/torznab/api?t=caps", "/torznab/api?t=caps&apikey=wrong", "/torznab/dl/x", "/torznab/dl/x?apikey=wrong")) {
                val answer = client.get(path) { header(HttpHeaders.Host, "192.168.1.5:7985") }
                assertEquals(401, answer.status.value, path)
                assertEquals(true, "Incorrect API key" in answer.bodyAsText())
            }
        }
}
