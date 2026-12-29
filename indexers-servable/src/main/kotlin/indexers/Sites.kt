package indexers

import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/** **The owner's indexers**: the [engine]'s and the [extras], as one. */
internal class Sites(
    private val engine: Engine,
    private val extras: Extras,
    private val browser: SiteBrowser? = null,
) {
    /** Those whose check was opened and is not passed yet. */
    private val unpassed = ConcurrentHashMap.newKeySet<String>()

    fun all(): List<Site> = extras.sites() + engine.sites().map { if (it.id in unpassed) it.copy(problem = Site.CHECK) else it }

    val listFetched: Long? get() = engine.listFetched

    /** The list, with the extras after what it begins with. */
    fun listed(): List<Listed> = engine.listed().let { all -> all.take(engine.first) + extras.listed + all.drop(engine.first) }

    fun fetchList() = engine.fetchList()

    fun add(
        from: Listed,
        url: String,
        filled: JsonObject,
    ): String = if (extras.has(from.id)) from.id.also { extras.turn(it, true) } else engine.add(from, url, filled)

    fun addFeed(
        name: String,
        kind: String,
        url: String,
        key: String,
    ): String = engine.addFeed(name, kind, url, key)

    fun set(
        site: Site,
        url: String,
        filled: JsonObject,
    ) = engine.set(site, url, filled)

    fun turn(
        site: String,
        on: Boolean,
    ) = if (extras.has(site)) extras.turn(site, on) else engine.turn(site, on)

    fun remove(site: String) = if (extras.has(site)) extras.remove(site) else engine.remove(site)

    /** Opens the check of [site] on this device; once it is passed the site is tested, and [then] is told. */
    fun check(
        site: String,
        then: () -> Unit,
    ) {
        val url = engine.sites().first { it.id == site }.url
        unpassed += site
        checkNotNull(browser) { "No browser" }.show(url) {
            thread(name = "check-passed") {
                unpassed -= site
                runCatching { engine.test(site) }
                then()
            }
        }
    }

    fun test(site: String): String? = if (extras.has(site)) extras.test(site) else engine.test(site)
}
