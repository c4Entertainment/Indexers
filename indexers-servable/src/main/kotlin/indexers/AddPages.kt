package indexers

import io.github.servablekit.manager.Frame
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.HTMLTag
import kotlinx.html.InputType
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.section
import kotlinx.html.select
import kotlinx.html.span
import kotlinx.html.strong
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Adding an indexer: the list, searched and narrowed; what one is set up with; or a feed's address. */
internal class AddPages(
    private val sites: Sites,
) {
    fun mount(
        route: Route,
        frame: Frame,
    ) {
        val base = frame.base
        route.get("add") {
            val shown = work { if (sites.listFetched == null) emptyList() else sites.listed() }
            frame.page(call, "Add indexer") { list(base, shown.getOrDefault(emptyList()), Asked(call.request.queryParameters), shown.problem()) }
        }
        route.get("add/part") {
            val shown = work { sites.listed() }.getOrDefault(emptyList())
            frame.respondFragment(call) { results(base, shown, Asked(call.request.queryParameters)) }
        }
        route.post("add/list") {
            val problem = work { sites.fetchList() }.problem()
            val shown = work { if (sites.listFetched == null) emptyList() else sites.listed() }
            frame.respondFragment(call) { list(base, shown.getOrDefault(emptyList()), Asked(Parameters.Empty), problem ?: shown.problem()) }
        }
        route.get("add/address") { frame.page(call, "Add by address") { address(base, Parameters.Empty, null) } }
        route.post("add/address") {
            val form = call.receiveParameters()
            val name = form["name"].orEmpty().trim()
            val url = form["url"].orEmpty().trim()
            val kind = form["kind"].takeIf { it in FEEDS } ?: "torznab"
            val given = if (name.isEmpty()) "Enter a name." else if (url.isEmpty()) "Enter the address." else null
            val problem = given ?: added(form) { sites.addFeed(name, kind, url, form["key"].orEmpty().trim()) }
            if (problem == null) done(call, frame) else frame.respondFragment(call) { address(base, form, problem, tested = given == null) }
        }
        route.get("add/{id}") {
            val one = work { sites.listed().first { it.id == call.parameters["id"] } }.getOrNull() ?: return@get call.respondRedirect("$base/add")
            frame.page(call, one.name) { setUp("$base/add/${one.id}", one, "Add", one.url, null, null, null) }
        }
        route.post("add/{id}") {
            val one = work { sites.listed().first { it.id == call.parameters["id"] } }.getOrNull() ?: return@post call.goTo("$base/add")
            val form = call.receiveParameters()
            val problem = added(form) { sites.add(one, form["url"].orEmpty().trim(), filled(one, form)) }
            if (problem == null) {
                done(call, frame)
            } else {
                frame.respondFragment(call) { setUp("$base/add/${one.id}", one, "Add", form["url"].orEmpty(), null, form, problem, tested = true) }
            }
        }
        route.post("add/{id}/check") {
            val one = work { sites.listed().first { it.id == call.parameters["id"] } }.getOrNull() ?: return@post call.goTo("$base/add")
            val form = call.receiveParameters()
            // Added as it is, for only its check can tell whether it answers: until that is passed, the list offers it.
            val problem = work { sites.check(sites.add(one, form["url"].orEmpty().trim(), filled(one, form)), frame::changed) }.problem()
            if (problem == null) done(call, frame) else frame.respondFragment(call) { setUp("$base/add/${one.id}", one, "Add", form["url"].orEmpty(), null, form, problem) }
        }
        route.get("sites/{site}") {
            val (site, one) = edited(call) ?: return@get call.respondRedirect("$base/sites")
            frame.page(call, one.name) { setUp("$base/sites/${site.id}", one, "Save", site.url, site.filled, null, null) }
        }
        route.post("sites/{site}") {
            val (site, one) = edited(call) ?: return@post call.goTo("$base/sites")
            val form = call.receiveParameters()
            val problem = work { sites.set(site, form["url"].orEmpty().trim(), filled(one, form)) }.problem()
            if (problem == null) {
                done(call, frame)
            } else {
                frame.respondFragment(call) { setUp("$base/sites/${site.id}", one, "Save", form["url"].orEmpty(), site.filled, form, problem) }
            }
        }
    }

    private suspend fun edited(call: ApplicationCall): Pair<Site, Listed>? =
        work {
            val site = sites.all().first { it.id == call.parameters["site"] }
            site to sites.listed().first { it.id == site.listed }
        }.getOrNull()

    /** Adds and tests: one that does not answer is taken out again, unless it was asked for all the same. */
    private suspend fun added(
        form: Parameters,
        add: () -> String,
    ): String? =
        work {
            val site = add()
            if (form["anyway"] == "true") return@work null
            val said = runCatching { sites.test(site) }.getOrElse { it.message ?: "No answer" }
            if (said != null) sites.remove(site)
            said
        }.let { it.getOrNull() ?: it.problem() }

    private suspend fun done(
        call: ApplicationCall,
        frame: Frame,
    ) {
        frame.changed()
        call.goTo("${frame.base}/sites")
    }

    /** Has htmx open [url], in place of an answer to draw. */
    private suspend fun ApplicationCall.goTo(url: String) {
        response.header("HX-Redirect", url)
        respond(HttpStatusCode.NoContent)
    }

    private suspend fun <T> work(doing: () -> T): Result<T> = withContext(Dispatchers.IO) { runCatching(doing) }

    private fun Result<*>.problem(): String? = exceptionOrNull()?.let { "Failed: ${it.message}" }

    private suspend fun Frame.page(
        call: ApplicationCall,
        title: String,
        content: FlowContent.() -> Unit,
    ) = respondPage(call, title, "indexers", content)

    /** What the list is narrowed to. */
    private class Asked(
        from: Parameters,
    ) {
        val words = from["q"].orEmpty().trim()
        val language = from["language"].orEmpty()
        val access = from["access"].orEmpty()

        fun takes(one: Listed) =
            (language.isEmpty() || languageOf(one) == language) &&
                (access.isEmpty() || one.access == access) &&
                words.lowercase().split(' ').all { it in "${one.name} ${one.id} ${one.description}".lowercase() }
    }

    // ---- the list

    private fun FlowContent.list(
        base: String,
        all: List<Listed>,
        asked: Asked,
        problem: String?,
    ) = div {
        id = PART
        div("heading") {
            h1 { +"Add indexer" }
            a("$base/add/address", classes = "button") { +"Add by address" }
        }
        problem?.let { p("error") { +it } }
        val fetched = sites.listFetched
        if (fetched == null) {
            section("card") {
                p { +"The list of indexers is downloaded from the Jackett project on GitHub." }
                fetch(base, "Get indexer list", "primary")
            }
            return@div
        }
        form {
            attributes["hx-get"] = "$base/add/part"
            attributes["hx-trigger"] = "input delay:200ms, submit"
            attributes["hx-target"] = "#$RESULTS"
            attributes["hx-select"] = "#$RESULTS"
            attributes["hx-swap"] = "outerHTML"
            attributes["hx-sync"] = "this:replace"
            field("Search") {
                input(InputType.search, name = "q") {
                    value = asked.words
                    attributes["autocomplete"] = "off"
                }
            }
            field("Language") {
                choices("language", listOf("" to "All languages") + all.map(::languageOf).distinct().sorted().map { it to it }, asked.language)
            }
            field("Access") {
                choices("access", listOf("" to "All") + ACCESS.toList(), asked.access)
            }
        }
        results(base, all, asked)
        div("actions") {
            span("muted") { +"List from ${DateFormat.getDateInstance().format(Date(fetched))}" }
            fetch(base, "Update list", "quiet")
        }
    }

    private fun FlowContent.fetch(
        base: String,
        words: String,
        look: String,
    ) = button(type = ButtonType.button, classes = look) {
        posts("$base/add/list")
        +words
    }

    private fun FlowContent.results(
        base: String,
        all: List<Listed>,
        asked: Asked,
    ) = div {
        id = RESULTS
        val found = all.filter(asked::takes)
        p("muted") { +(if (found.size == 1) "1 indexer" else "${found.size} indexers") }
        if (found.isNotEmpty()) {
            section("card list") {
                for (one in found) {
                    div("setting") {
                        div {
                            strong { +one.name }
                            p { +"${languageOf(one)} · ${ACCESS[one.access] ?: one.access}" }
                            if (one.description.isNotBlank()) p { +one.description }
                        }
                        a("$base/add/${one.id}", classes = "button") {
                            attributes["aria-label"] = "Add ${one.name}"
                            +"Add"
                        }
                    }
                }
            }
        }
    }

    // ---- one of them

    /** [kept] is what it is set up with now; [typed] is what was just filled in, where that was refused with [problem]. */
    private fun FlowContent.setUp(
        url: String,
        one: Listed,
        action: String,
        site: String,
        kept: JsonObject?,
        typed: Parameters?,
        problem: String?,
        tested: Boolean = false,
    ) = div {
        id = PART
        h1 { +one.name }
        p("muted") { +one.description }
        section("card") {
            form {
                posts(url)
                field("Address") {
                    input(InputType.text, name = "url") { value = site }
                }
                for (option in one.options) option(option, kept, typed)
                finish(action, problem, tested, check = "$url/check".takeIf { problem == Site.CHECK })
            }
        }
    }

    private fun FlowContent.option(
        option: Option,
        kept: JsonObject?,
        typed: Parameters?,
    ) {
        val name = FILLED + option.name
        val now = kept?.get(option.name) ?: option.default
        when (option.type) {
            "text", "password" ->
                field(option.label) {
                    // What is secret is never told back: left empty, it stays as it is.
                    val isPassword = option.type == "password"
                    input(if (isPassword) InputType.password else InputType.text, name = name) {
                        value = if (isPassword) "" else typed?.get(name) ?: if (option.secret && kept != null) "" else now.words()
                        if (option.secret && kept != null) attributes["placeholder"] = "Unchanged"
                        attributes["autocomplete"] = "off"
                        attributes["autocapitalize"] = "off"
                    }
                }
            "checkbox" ->
                label("check") {
                    input(InputType.checkBox, name = name) {
                        value = "true"
                        checked = if (typed != null) typed[name] == "true" else now.words() == "true"
                    }
                    +" ${option.label}"
                }
            "select" -> field(option.label) { choices(name, option.choices, typed?.get(name) ?: now.words()) }
            "multi-select" -> {
                val chosen = typed?.getAll(name) ?: if (typed != null) emptyList() else (now as? JsonArray).orEmpty().map { it.words() }
                field(option.label) {
                    select {
                        this.name = name
                        multiple = true
                        for ((value, words) in option.choices) {
                            option {
                                this.value = value
                                selected = value in chosen
                                +words
                            }
                        }
                    }
                }
            }
            else -> {
                strong { +option.label }
                p("muted") { +plain(option.default.words()) }
            }
        }
    }

    private fun filled(
        one: Listed,
        form: Parameters,
    ): JsonObject =
        JsonObject(
            one.options
                .mapNotNull { option ->
                    val name = FILLED + option.name
                    val value: JsonElement? =
                        when (option.type) {
                            "text", "password" -> JsonPrimitive(form[name].orEmpty())
                            "checkbox" -> JsonPrimitive(form[name] == "true")
                            "select" -> form[name]?.let(::JsonPrimitive)
                            "multi-select" -> JsonArray(form.getAll(name).orEmpty().map(::JsonPrimitive))
                            else -> null
                        }
                    value?.let { option.name to it }
                }.toMap(),
        )

    // ---- by address

    private fun FlowContent.address(
        base: String,
        typed: Parameters,
        problem: String?,
        tested: Boolean = false,
    ) = div {
        id = PART
        h1 { +"Add by address" }
        section("card") {
            form {
                posts("$base/add/address")
                field("Kind") { choices("kind", FEEDS.toList(), typed["kind"] ?: "torznab") }
                field("Name") { input(InputType.text, name = "name") { value = typed["name"].orEmpty() } }
                field("Address") {
                    input(InputType.text, name = "url") {
                        value = typed["url"].orEmpty()
                        attributes["autocapitalize"] = "off"
                    }
                }
                field("API key") {
                    input(InputType.password, name = "key") { attributes["autocomplete"] = "off" }
                }
                finish("Add", problem, tested)
            }
        }
    }

    // ---- parts

    private fun FlowContent.finish(
        action: String,
        problem: String?,
        tested: Boolean,
        check: String? = null,
    ) {
        problem?.let { p("error") { +it } }
        div("actions") {
            if (check != null) {
                button(type = ButtonType.button, classes = "primary") {
                    posts(check)
                    attributes["hx-include"] = "closest form"
                    +"Pass check"
                }
                return@div
            }
            button(type = ButtonType.submit, classes = "primary") { +action }
            if (problem != null && tested) {
                button(type = ButtonType.submit, classes = "quiet") {
                    name = "anyway"
                    value = "true"
                    +"Add without testing"
                }
            }
        }
    }

    private fun FlowContent.field(
        words: String,
        input: FlowContent.() -> Unit,
    ) = label("field") {
        span { +words }
        input()
    }

    private fun FlowContent.choices(
        name: String,
        of: List<Pair<String, String>>,
        chosen: String,
    ) = select {
        this.name = name
        for ((value, words) in of) {
            option {
                this.value = value
                selected = value == chosen
                +words
            }
        }
    }

    private fun HTMLTag.posts(url: String) {
        attributes["hx-post"] = url
        attributes["hx-target"] = "#$PART"
        attributes["hx-select"] = "#$PART"
        attributes["hx-swap"] = "outerHTML"
    }

    internal companion object {
        const val PART = "add-indexer"
        const val RESULTS = "add-results"

        /** Before an indexer's own names in a form, so that none is taken for the form's own. */
        const val FILLED = "set-"
        val ACCESS = mapOf("public" to "Public", "semi-private" to "Semi-private", "private" to "Private")
        val FEEDS = mapOf("torznab" to "Torznab", "rss" to "RSS")

        fun languageOf(one: Listed): String = Locale.forLanguageTag(one.language).getDisplayLanguage(Locale.ENGLISH).ifEmpty { "Other" }

        /** A definition's note, written as HTML, as words alone. */
        fun plain(html: String): String =
            html
                .replace(Regex("<(br|li|/p|/ol|/ul)[^>]*>", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("<[^>]*>"), "")
                .replace("&nbsp;", " ")
                .replace("&quot;", "\"")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&")
                .replace(Regex("\\s+"), " ")
                .trim()

        private fun JsonElement.words() = (this as? JsonPrimitive)?.contentOrNull.orEmpty()
    }
}
