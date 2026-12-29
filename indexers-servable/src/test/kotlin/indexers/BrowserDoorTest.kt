package indexers

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BrowserDoorTest {
    private class Seen(
        private val html: String?,
    ) : SiteBrowser {
        val asked = mutableListOf<String>()

        override fun show(
            url: String,
            passed: () -> Unit,
        ) = passed()

        override fun page(
            url: String,
            timeoutMillis: Long,
        ): SiteBrowser.Page? {
            asked += url
            return html?.let { SiteBrowser.Page(url, it) }
        }
    }

    private fun ask(
        browser: SiteBrowser,
        url: String,
    ): String {
        val door = BrowserDoor(browser) { it == "example.org" }
        return try {
            Web.send("POST", door.address + "v1", """{"cmd":"request.get","url":"$url","maxTimeout":2000}""")
        } finally {
            door.close()
        }
    }

    @Test
    fun `a site's page is given as the browser has it`() {
        val said = ask(Seen("<html>\u00e9 \"x\"</html>"), "https://example.org/search?q=a")
        assertTrue("\"status\":\"ok\"" in said && "\"cookies\":[]" in said && "\u00e9" in said, said)
    }

    @Test
    fun `no page before the check is passed, and none of another site ever`() {
        assertEquals("""{"status":"error"}""", ask(Seen(null), "https://example.org/"))
        val browser = Seen("<html></html>")
        assertEquals("""{"status":"error"}""", ask(browser, "https://elsewhere.org/"))
        assertEquals("""{"status":"error"}""", ask(browser, "file://example.org/etc"))
        assertEquals(emptyList(), browser.asked)
    }
}
