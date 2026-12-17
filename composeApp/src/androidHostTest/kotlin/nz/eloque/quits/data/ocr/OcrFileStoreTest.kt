package nz.eloque.quits.data.ocr

import kotlinx.coroutines.test.runTest
import java.io.File
import java.security.MessageDigest
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class OcrFileStoreTest {
    private val server = createTempDirectory().toFile()
    private val dir = File(createTempDirectory().toFile(), "ocr-files")

    private fun served(
        path: String,
        text: String,
    ): OcrFile {
        File(server, path).apply { parentFile.mkdirs() }.writeText(text)
        val sha256 = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
        return OcrFile(path, sha256, text.length.toLong())
    }

    @Test
    fun downloads_what_is_missing_and_keeps_it() =
        runTest {
            val files = listOf(served("ocr/a.ort", "model"), served("ocr/dict.txt", "words"))
            val store = OcrFileStore(dir, server.toURI().toString(), files)
            assertEquals(10L, store.missingBytes())
            var progress = 0f
            store.download { progress = it }
            assertEquals(1f, progress)
            assertEquals(0L, store.missingBytes())
            assertEquals("words", store.file("ocr/dict.txt").readText())
            store.remove()
            assertEquals(10L, store.missingBytes())
        }

    @Test
    fun rejects_a_file_that_does_not_match_its_checksum() =
        runTest {
            val file = served("ocr/a.ort", "model").copy(sha256 = "0".repeat(64))
            val store = OcrFileStore(dir, server.toURI().toString(), listOf(file))
            assertFailsWith<IllegalStateException> { store.download {} }
            assertFalse(store.file("ocr/a.ort").exists())
            assertEquals(5L, store.missingBytes())
        }
}
