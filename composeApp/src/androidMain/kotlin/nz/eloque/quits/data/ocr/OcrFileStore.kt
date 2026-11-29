package nz.eloque.quits.data.ocr

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Keeps [files] in [dir], downloading missing ones from [base] and keeping only those that match their checksum. */
class OcrFileStore(
    private val dir: File,
    private val base: String = "https://$OCR_HOST/",
    private val files: List<OcrFile> = OCR_MODELS,
) {
    fun file(path: String) = File(dir, path)

    fun missingBytes(): Long = files.filterNot { file(it.path).length() == it.bytes }.sumOf { it.bytes }

    suspend fun download(progress: (Float) -> Unit) {
        val total = missingBytes().coerceAtLeast(1)
        var done = 0L
        for (entry in files.filterNot { file(it.path).length() == it.bytes }) {
            val target = file(entry.path)
            val part = File(target.path + ".part")
            target.parentFile?.mkdirs()
            val digest = MessageDigest.getInstance("SHA-256")
            val connection = URL(base + entry.path).openConnection()
            (connection as? HttpURLConnection)?.responseCode?.let { check(it == 200) { "${entry.path}: HTTP $it" } }
            connection.getInputStream().use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        done += read
                        progress(done.toFloat() / total)
                    }
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != entry.sha256) {
                part.delete()
                error("${entry.path} doesn't match its checksum")
            }
            check(part.renameTo(target)) { "Couldn't store ${entry.path}" }
        }
    }

    fun remove() {
        dir.deleteRecursively()
    }
}
