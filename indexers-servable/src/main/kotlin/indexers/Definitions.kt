package indexers

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.zip.GZIPInputStream

/**
 * **The list of indexers**: Jackett's definitions, one file for each site, fetched from its public project when the
 * owner asks and kept in the engine's folder. None are in the app but the Internet Archive's.
 */
internal object Definitions {
    /** Fetches the list into [folder], which is replaced only once all of it is there. The number of files. */
    fun fetch(folder: File): Int {
        val connection = URI(ADDRESS).toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "Indexers/0.1")
            if (connection.responseCode != 200) throw IOException("the list answered ${connection.responseCode}")
            return unpack(connection.inputStream, folder)
        } finally {
            connection.disconnect()
        }
    }

    /** The definitions in a `.tar.gz` of the project, written to [folder], empty before. */
    fun unpack(
        archive: InputStream,
        folder: File,
    ): Int {
        folder.deleteRecursively()
        folder.mkdirs()
        var files = 0
        GZIPInputStream(archive.buffered()).buffered().use { tar ->
            val header = ByteArray(BLOCK)
            while (true) {
                if (!tar.fill(header) || header.all { it == 0.toByte() }) break
                val size = header.text(124, 12).trim().toLongOrNull(8) ?: throw IOException("the list cannot be read")
                val id = NAME.find(header.text(0, 100))?.groupValues?.get(1)
                if (id != null && header[156] == '0'.code.toByte()) {
                    if (size > LARGEST || ++files > MOST) throw IOException("the list is not as expected")
                    val text = ByteArray(size.toInt())
                    if (!tar.fill(text)) throw IOException("the list ended early")
                    File(folder, "$id.yml").writeBytes(text)
                    tar.pass(-size and (BLOCK - 1L))
                } else {
                    tar.pass(size + (-size and (BLOCK - 1L)))
                }
            }
        }
        if (files == 0) throw IOException("the list holds no indexers")
        return files
    }

    private fun InputStream.fill(into: ByteArray): Boolean {
        var at = 0
        while (at < into.size) {
            val read = read(into, at, into.size - at)
            if (read < 0) return false
            at += read
        }
        return true
    }

    private fun InputStream.pass(count: Long) {
        var left = count
        while (left > 0) {
            val passed = skip(left)
            if (passed > 0) left -= passed else if (read() < 0) throw IOException("the list ended early") else left--
        }
    }

    private fun ByteArray.text(
        from: Int,
        length: Int,
    ) = decodeToString(from, from + length).substringBefore('\u0000')

    private const val ADDRESS = "https://codeload.github.com/Jackett/Jackett/tar.gz/refs/heads/master"

    /** A definition's own name alone: nothing in it can lead out of the folder. */
    private val NAME = Regex("^[^/]+/src/Jackett\\.Common/Definitions/([A-Za-z0-9][A-Za-z0-9_-]*)\\.yml$")
    private const val BLOCK = 512
    private const val LARGEST = 1_000_000L
    private const val MOST = 5_000
}
