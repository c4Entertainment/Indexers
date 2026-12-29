package indexers

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DefinitionsTest {
    private val folder: File = File(Files.createTempDirectory("definitions").toFile(), "list")

    private fun archive(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { zip ->
            for ((name, text) in files) {
                val header = ByteArray(512)
                name.toByteArray().copyInto(header)
                "%011o".format(text.length).toByteArray().copyInto(header, 124)
                header[156] = '0'.code.toByte()
                zip.write(header)
                zip.write(text.toByteArray().copyOf((text.length + 511) / 512 * 512))
            }
            zip.write(ByteArray(1024))
        }
        return out.toByteArray()
    }

    @Test
    fun `the definitions alone are kept, each by its name`() {
        val at = "Jackett-master/src/Jackett.Common/Definitions"
        val given =
            archive(
                "Jackett-master/README.md" to "x".repeat(700),
                "$at/one.yml" to "id: one",
                "$at/../../../out.yml" to "id: out",
                "$at/two-api.yml" to "y".repeat(512),
                "$at/schema.json" to "{}",
            )
        assertEquals(2, Definitions.unpack(ByteArrayInputStream(given), folder))
        assertEquals(setOf("one.yml", "two-api.yml"), folder.list()!!.toSet())
        assertEquals("id: one", File(folder, "one.yml").readText())
        assertEquals(512, File(folder, "two-api.yml").readText().length)
    }

    @Test
    fun `a list with nothing in it is refused`() {
        assertFailsWith<IOException> { Definitions.unpack(ByteArrayInputStream(archive("a/README.md" to "x")), folder) }
    }

    /** With the engine for this computer, its path in `INDEXERS_ENGINE`: the real list is fetched. */
    @Test
    fun `the engine takes the list, and an indexer is added, changed and removed`() {
        val program = System.getenv("INDEXERS_ENGINE")?.let(::File) ?: return
        val engine = Engine(program, folder, {})
        engine.start()
        try {
            assertEquals(null, engine.listFetched)
            assertEquals(1, engine.listed().size)
            engine.fetchList()
            val all = engine.listed()
            println("listed: ${all.size}, types: ${all.groupingBy { it.access }.eachCount()}, languages: ${all.map(AddPages::languageOf).distinct().size}")
            println("option types: ${all.flatMap { it.options }.groupingBy { it.type }.eachCount()}")
            assert(all.size > 400)
            val one = all.first { it.access == "private" && it.options.any { o -> o.type == "password" } && it.options.any { o -> o.type == "text" } }
            val typed = one.options.filter { it.type in setOf("text", "password") }.associate { it.name to kotlinx.serialization.json.JsonPrimitive("abc") }
            val site = engine.add(one, one.url, kotlinx.serialization.json.JsonObject(typed))
            engine.set(engine.sites().first { it.id == site }, one.url, kotlinx.serialization.json.JsonObject(emptyMap()))
            // Kept over a list fetched again, which starts the engine anew.
            engine.fetchList()
            assertEquals(one.id, engine.sites().first { it.id == site }.listed)
            engine.remove(site)
            assertEquals(listOf("Internet Archive"), engine.sites().map { it.name })
            assertEquals("Unknown bundled definition", assertFailsWith<IOException> { engine.add(one.copy(id = "none"), one.url, kotlinx.serialization.json.JsonObject(emptyMap())) }.message)
        } finally {
            engine.stop()
        }
    }
}
