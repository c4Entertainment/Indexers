package indexers

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap

/** An IMDb id's title and year, from Wikidata: open, and it needs no key. Kept in memory once found. */
class Titles(
    private val get: (String) -> String = { Web.get(it, accept = "application/sparql-results+json") },
) {
    private val found = ConcurrentHashMap<String, Title>()

    /** Null where Wikidata has no such id; throws where it did not answer. */
    fun find(imdb: String): Title? {
        require(imdb.matches(Regex("tt\\d{5,10}"))) { "Not an IMDb id" }
        found[imdb]?.let { return it }
        val query =
            "SELECT ?l (MIN(YEAR(?d)) AS ?y) WHERE { ?i wdt:P345 \"$imdb\"; rdfs:label ?l. FILTER(LANG(?l)=\"en\") " +
                "OPTIONAL{?i wdt:P577 ?d} OPTIONAL{?i wdt:P580 ?d} } GROUP BY ?l"
        val answer = Json.parseToJsonElement(get("https://query.wikidata.org/sparql?query=${Web.encode(query)}"))
        val row =
            answer.jsonObject["results"]!!
                .jsonObject["bindings"]!!
                .jsonArray
                .firstOrNull()
                ?.jsonObject ?: return null

        fun value(name: String) = row[name]?.jsonObject?.get("value")?.jsonPrimitive?.content
        return Title(value("l") ?: return null, value("y")?.toIntOrNull()).also { found[imdb] = it }
    }
}
