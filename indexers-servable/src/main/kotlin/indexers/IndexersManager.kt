package indexers

import io.github.servablekit.manager.Frame
import io.github.servablekit.manager.ManagerPages
import io.github.servablekit.manager.NavEntry
import io.github.servablekit.manager.live
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.code
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.p
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.strong
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

/** The owner's pages: each search site on, off, tested and removed, the feed's address and key; [AddPages] adds them. */
internal class IndexersManager(
    private val sites: Sites,
    private val key: String,
    private val reach: Reach = Reach.DEVICE,
) : ManagerPages {
    override val entries: List<NavEntry> = listOf(NavEntry("indexers", "Indexers", "sites", SEARCH))

    /** What each site's last Test gave, on its row until the next one. */
    private val tested = ConcurrentHashMap<String, Tested>()

    /** A Test's end: [problem] is null when the site answered. */
    private class Tested(
        val problem: String?,
        val at: LocalTime,
    )

    override fun mount(
        route: Route,
        frame: Frame,
    ) {
        AddPages(sites).mount(route, frame)
        // The prefix itself opens the page.
        route.get { call.respondRedirect("${frame.base}/sites") }
        route.get("sites") {
            val shown = shown(call.request.local.localPort)
            frame.respondPage(call, "Indexers", "indexers") { region(frame, shown) }
        }
        route.get("sites/part") {
            val shown = shown(call.request.local.localPort)
            frame.respondFragment(call) { region(frame, shown) }
        }
        route.post("sites/turn") {
            val form = call.receiveParameters()
            val said = act { sites.turn(form["site"].orEmpty(), form["on"] == "true") }
            frame.changed()
            val shown = shown(call.request.local.localPort, said)
            frame.respondFragment(call) { region(frame, shown) }
        }
        route.post("sites/remove") {
            val site = call.receiveParameters()["site"].orEmpty()
            val said = act { sites.remove(site) }
            tested.remove(site)
            frame.changed()
            val shown = shown(call.request.local.localPort, said)
            frame.respondFragment(call) { region(frame, shown) }
        }
        route.post("sites/check") {
            val site = call.receiveParameters()["site"].orEmpty()
            val said = act { sites.check(site, frame::changed) }
            val shown = shown(call.request.local.localPort, said)
            frame.respondFragment(call) { region(frame, shown) }
        }
        route.post("sites/test") {
            val site = call.receiveParameters()["site"].orEmpty()
            var refused: String? = null
            val failed = act { refused = sites.test(site) }
            tested[site] = Tested(failed ?: refused, LocalTime.now())
            val shown = shown(call.request.local.localPort)
            frame.respondFragment(call) { region(frame, shown) }
        }
    }

    private class Shown(
        val address: String,
        val sites: List<Site>,
        val said: String?,
    )

    private suspend fun shown(
        port: Int,
        said: String? = null,
    ) = Shown(
        "http://${Reach.address().takeIf { reach == Reach.NETWORK } ?: "127.0.0.1"}:$port${IndexersServable.PATH}",
        withContext(Dispatchers.IO) { runCatching(sites::all).getOrDefault(emptyList()) },
        said,
    )

    /** What went wrong, or null. */
    private suspend fun act(doing: () -> Unit): String? = withContext(Dispatchers.IO) { runCatching(doing).exceptionOrNull()?.let { "Failed: ${it.message}" } }

    private fun FlowContent.region(
        frame: Frame,
        shown: Shown,
    ) = div {
        id = PART
        live("${frame.base}/sites/part", "#$PART")
        div("heading") {
            h1 { +"Indexers" }
            a("${frame.base}/add", classes = "button primary") { +"Add indexer" }
        }
        shown.said?.let { p("muted") { +it } }
        // Over the list, however long that is.
        section("card") {
            strong { +"Torznab address" }
            p { code { +shown.address } }
            strong { +"API key" }
            p { code { +key } }
        }
        section("card list") {
            if (shown.sites.isEmpty()) p("muted") { +"No indexers" }
            for (site in shown.sites) row(frame, site)
        }
    }

    /** A site: its name with its switch at the row's end, and under them what can be done with it. */
    private fun FlowContent.row(
        frame: Frame,
        site: Site,
    ) = div("setting") {
        div {
            // It gives way before the switch is put on a row of its own.
            attributes["style"] = "flex:1 1 0"
            strong { +site.name }
            val last = tested[site.id]
            if (site.enabled) site.problem?.takeIf { it != last?.problem }?.let { p { +it } }
            last?.let {
                p("status ${if (it.problem == null) "ok" else "bad"}") { +"${it.problem ?: "Working"} (tested ${it.at.format(CLOCK)})" }
            }
        }
        form(classes = "inline") {
            hiddenInput(name = "site") { value = site.id }
            hiddenInput(name = "on") { value = (!site.enabled).toString() }
            button(type = ButtonType.button, classes = "switch ${if (site.enabled) "on" else "off"}") {
                attributes["role"] = "switch"
                attributes["aria-checked"] = site.enabled.toString()
                attributes["aria-label"] = site.name
                posts("${frame.base}/sites/turn")
                span("knob") {}
                span("label") { +(if (site.enabled) "On" else "Off") }
            }
        }
        form(classes = "inline") {
            attributes["style"] = "flex:1 1 100%;display:flex;flex-wrap:wrap;gap:8px"
            hiddenInput(name = "site") { value = site.id }
            if (site.enabled && site.problem == Site.CHECK) {
                button(type = ButtonType.button, classes = "primary") {
                    posts("${frame.base}/sites/check")
                    +"Pass check"
                }
            }
            button(type = ButtonType.button) {
                posts("${frame.base}/sites/test")
                +"Test"
            }
            if (site.listed != null) a("${frame.base}/sites/${Web.encode(site.id)}", classes = "button") { +"Edit" }
            button(type = ButtonType.button, classes = "quiet") {
                posts("${frame.base}/sites/remove")
                attributes["hx-confirm"] = "Remove ${site.name}?"
                +"Remove"
            }
        }
    }

    private fun kotlinx.html.BUTTON.posts(url: String) {
        attributes["hx-post"] = url
        attributes["hx-target"] = "#$PART"
        attributes["hx-select"] = "#$PART"
        attributes["hx-swap"] = "outerHTML"
        attributes["hx-include"] = "closest form"
    }

    private companion object {
        val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
        const val PART = "indexers"
        const val SEARCH = "M11 3a8 8 0 1 0 0 16 8 8 0 0 0 0-16zM21 21l-4.3-4.3"
    }
}
