package nz.eloque.quits.ocrpoc

import android.app.Activity
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

data class ModelFiles(
    val detectionModel: File,
    val recognitionModel: File,
    val classificationModel: File,
    val dictionaryFile: File,
)

/**
 * Proof-of-concept harness. Runs OCR with the bundled models on every image in `<files>/ocr/receipts`
 * and writes one JSON file per image to `<files>/ocr/out`.
 */
class OcrPocActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val status = TextView(this).apply { text = "Running OCR…" }
        setContentView(status)
        val root = File(filesDir, "ocr")
        thread {
            val summary =
                runCatching { run(root) }.getOrElse {
                    Log.e(TAG, "failed", it)
                    "FAILED: $it"
                }
            Log.i(TAG, summary)
            runOnUiThread { status.text = summary }
        }
    }

    private fun run(root: File): String {
        val models = File(root, "models").apply { mkdirs() }
        assets.list("ocr").orEmpty().forEach { name ->
            assets.open("ocr/$name").use { input -> File(models, name).outputStream().use { input.copyTo(it) } }
        }
        val startLoad = System.nanoTime()
        val processor =
            OcrProcessor(
                this,
                ModelFiles(
                    File(models, "det.ort"),
                    File(models, "rec.ort"),
                    File(models, "cls.ort"),
                    File(models, "ppocrv5_dict.txt"),
                ),
            )
        val loadMs = (System.nanoTime() - startLoad) / 1_000_000
        val out = File(root, "out").apply { mkdirs() }
        val images = File(root, "receipts").listFiles { f -> f.extension == "jpg" }.orEmpty().sortedBy { it.name }
        val timings =
            images.map { image ->
                val bitmap = BitmapFactory.decodeFile(image.path)
                val start = System.nanoTime()
                val result = processor.processImage(bitmap)
                val ms = (System.nanoTime() - start) / 1_000_000
                val lines = JSONArray()
                result.texts.indices.forEach { i ->
                    val r = result.boxes[i].boundingRect()
                    lines.put(
                        JSONObject()
                            .put("text", result.texts[i])
                            .put("score", result.scores[i].toDouble())
                            .put("box", JSONArray(listOf(r.left, r.top, r.right, r.bottom).map { it.toDouble() })),
                    )
                }
                File(out, image.nameWithoutExtension + ".json").writeText(
                    JSONObject().put("ms", ms).put("width", bitmap.width).put("height", bitmap.height).put("lines", lines).toString(1),
                )
                "${image.name}: ${result.texts.size} lines in $ms ms"
            }
        processor.close()
        return "models loaded in $loadMs ms\n" + timings.joinToString("\n")
    }

    private companion object {
        const val TAG = "OcrPoc"
    }
}
