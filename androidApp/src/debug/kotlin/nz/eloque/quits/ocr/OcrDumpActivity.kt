package nz.eloque.quits.ocr

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import kotlinx.coroutines.runBlocking
import nz.eloque.quits.data.ocr.PaddleOcr
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/** Debug tool for the receipt benchmark. Writes the OCR lines of every image in `<files>/ocr-dump/in` to `<files>/ocr-dump/out`. */
class OcrDumpActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val status = TextView(this).apply { text = "Running OCR…" }
        setContentView(status)
        val root = File(filesDir, "ocr-dump")
        thread {
            val ocr = PaddleOcr(AndroidOcrRuntime(this))
            runBlocking { if (ocr.missingBytes() > 0) ocr.download {} }
            val out = File(root, "out").apply { mkdirs() }
            val images = File(root, "in").listFiles().orEmpty().sortedBy { it.name }
            images.forEachIndexed { i, image ->
                val target = File(out, image.nameWithoutExtension + ".json")
                if (target.exists()) return@forEachIndexed
                val lines = runCatching { runBlocking { ocr.read(image.readBytes()) } }.getOrElse { emptyList() }
                val json = JSONArray()
                lines.forEach {
                    json.put(JSONObject().put("t", it.text).put("b", JSONArray(with(it.box) { listOf(left, top, right, bottom) })))
                }
                target.writeText(json.toString())
                Log.i(TAG, "${i + 1}/${images.size} ${image.name}: ${lines.size} lines")
            }
            Log.i(TAG, "done")
            runOnUiThread { status.text = "done" }
        }
    }

    private companion object {
        const val TAG = "OcrDump"
    }
}
