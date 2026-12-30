package indexers

import io.github.servablekit.manager.Frame
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.parameters
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.html.FlowContent
import kotlinx.html.body
import kotlinx.html.div
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The owner's pages over the engine for this computer, its path in `INDEXERS_ENGINE`: the real list, one real site. */
class PagesTest {
    private object Bare : Frame {
        override val static = "/static"
        override val base = "/manage/indexers"

        override suspend fun respondPage(
            call: ApplicationCall,
            title: String,
            current: String,
            content: FlowContent.() -> Unit,
        ) = call.respondHtml { body { div { content() } } }

        override suspend fun respondFragment(
            call: ApplicationCall,
            content: FlowContent.() -> Unit,
        ) = call.respondHtml { body { div { content() } } }

        override fun changed() = Unit
    }

    /** A browser that is before every check until told otherwise. */
    private object Unpassed : SiteBrowser {
        var passed: (() -> Unit)? = null

        override fun show(
            url: String,
            passed: () -> Unit,
        ) {
            this.passed = passed
        }

        override fun page(
            url: String,
            timeoutMillis: Long,
        ): SiteBrowser.Page? = null
    }

    private suspend fun HttpClient.post(
        path: String,
        vararg fields: Pair<String, String>,
    ): HttpResponse = submitForm("${Bare.base}/$path", parameters { fields.forEach { append(it.first, it.second) } })

    private suspend fun HttpClient.page(path: String) = get("${Bare.base}/$path").bodyAsText()

    /** What [one]'s page sends with nothing changed on it but the sign-in. */
    private fun start(one: Listed) =
        one.options
            .mapNotNull {
                val default = it.default as? JsonPrimitive
                when (it.type) {
                    "text", "password" -> "set-${it.name}" to if ("cookie" in it.name) "a=b" else default?.content.orEmpty().ifEmpty { "a" }
                    "select" -> "set-${it.name}" to default?.content.orEmpty()
                    "checkbox" -> ("set-${it.name}" to "true").takeIf { default?.content == "true" }
                    else -> null
                }
            }.toTypedArray()

    @Test
    fun `an indexer is found in the list, added, changed and removed`() {
        val program = System.getenv("INDEXERS_ENGINE")?.let(::File) ?: return
        val folder = Files.createTempDirectory("indexers").toFile()
        val engine = Engine(program, folder, {}, Unpassed)
        val sites = Sites(engine, Extras(File(folder, "extras.json")), Unpassed)
        engine.start()
        try {
            testApplication {
                routing { route(Bare.base) { IndexersManager(sites, "key").mount(this, Bare) } }
                assertTrue("Get indexer list" in client.page("add"))
                assertTrue(Regex("5\\d\\d indexers").containsMatchIn(client.post("add/list").bodyAsText()))

                val found = client.page("add/part?q=linuxtracker")
                assertTrue("1 indexer<" in found && "add/linuxtracker" in found, found)
                val narrowed = client.page("add/part?q=&language=English&access=public")
                assertTrue("LinuxTracker" in narrowed && "Private<" !in narrowed)

                val site = engine.listed().first { it.id == "linuxtracker" }
                assertTrue("name=\"url\"" in client.page("add/linuxtracker"))
                // Nothing is there: said, and not added until asked for all the same.
                val refused = client.post("add/linuxtracker", "url" to "http://127.0.0.1:1/").bodyAsText()
                assertTrue("Add without testing" in refused, refused)
                assertEquals(1, engine.sites().size)
                val first = start(site)
                val added = client.post("add/linuxtracker", "url" to site.url, *first)
                println("LinuxTracker, tested for real: ${added.headers["HX-Redirect"] ?: Regex("class=\"error\">([^<]*)").find(added.bodyAsText())?.groupValues?.get(1)}")
                if (engine.sites().size == 1) client.post("add/linuxtracker", "url" to site.url, "anyway" to "true", *first)
                val kept = engine.sites().first { it.listed == "linuxtracker" }
                assertTrue("LinuxTracker" in client.page("sites"))

                assertTrue(">Save<" in client.page("sites/${kept.id}"))
                assertEquals("${Bare.base}/sites", client.post("sites/${kept.id}", "url" to site.url, *first).headers["HX-Redirect"])
                // A Test's end is on the site's row, and there still when the page fetches itself again.
                assertTrue("(tested " in client.post("sites/test", "site" to kept.id).bodyAsText())
                assertTrue("(tested " in client.page("sites/part"))
                client.post("sites/remove", "site" to kept.id)
                assertEquals(1, engine.sites().size)

                // A check: the site is in the list with it until it is passed.
                assertEquals("${Bare.base}/sites", client.post("add/linuxtracker/check", "url" to "http://127.0.0.1:1/", *first).headers["HX-Redirect"])
                assertTrue(">Pass check<" in client.page("sites"))
                Unpassed.passed!!()
                val until = System.nanoTime() + 5_000_000_000
                while (">Pass check<" in client.page("sites")) assertTrue(System.nanoTime() < until, "still unpassed")
                sites.remove(engine.sites().first { it.listed == "linuxtracker" }.id)

                // Every indexer's page can be drawn, and what it starts with is taken.
                val unwilling =
                    engine.listed().filter { one ->
                        assertTrue(">Add<" in client.page("add/${one.id}"), one.id)
                        val said = client.post("add/${one.id}", "url" to one.url, "anyway" to "true", *start(one))
                        val problem = Regex("class=\"error\">([^<]*)").find(said.bodyAsText())?.groupValues?.get(1)
                        if (problem != null) println("not added: ${one.id}: $problem") else engine.sites().last().let { engine.remove(it.id) }
                        problem != null
                    }
                println("not added with made-up sign-ins: ${unwilling.size} of ${engine.listed().size}")

                assertTrue("Enter a name." in client.post("add/address", "url" to "http://127.0.0.1:1/api").bodyAsText())
                client.post("add/address", "name" to "Mine", "kind" to "torznab", "url" to "http://127.0.0.1:1/api", "key" to "k", "anyway" to "true")
                assertTrue("Mine" in client.page("sites"))
            }
        } finally {
            engine.stop()
        }
    }
}
