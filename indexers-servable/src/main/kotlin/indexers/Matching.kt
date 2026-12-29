package indexers

/** A title as it was found from its IMDb id. */
data class Title(
    val name: String,
    val year: Int?,
)

/**
 * Whether a release is of the title asked. A client that asks by IMDb id trusts the answer to be of that title, but
 * the sites are searched by name, so what they give is checked here: the name must begin with the title, and a film's
 * must say its year too, for remakes share a name.
 */
object Matching {
    private val YEAR = Regex("\\b(?:19|20)\\d\\d\\b")
    private val EPISODE = Regex("\\bs\\d{1,2}(?:\\s?e\\d{1,3})?\\b|\\bseason \\d{1,2}\\b")

    fun matches(
        release: String,
        title: Title,
        film: Boolean,
    ): Boolean {
        val name = words(release)
        val wanted = words(title.name)
        if (wanted.isEmpty() || (name != wanted && !name.startsWith("$wanted "))) return false
        val rest = name.removePrefix(wanted)
        val years = YEAR.findAll(rest).map { it.value.toInt() }.toList()
        val year = title.year
        return if (film) {
            EPISODE.find(rest) == null && year != null && years.any { it in year - 1..year + 1 }
        } else {
            EPISODE.find(rest) != null
        }
    }

    private fun words(text: String): String =
        java.text.Normalizer
            .normalize(text.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace("&", " and ")
            .replace(Regex("['’]"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
}
