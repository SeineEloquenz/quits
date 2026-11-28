package nz.eloque.quits.ocr

import android.content.Context
import android.graphics.ImageDecoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nz.eloque.quits.domain.receipt.OcrLine
import nz.eloque.quits.domain.receipt.ReceiptOcr
import java.io.File
import java.nio.ByteBuffer

data class ModelFiles(
    val detectionModel: File,
    val recognitionModel: File,
    val classificationModel: File,
    val dictionaryFile: File,
)

/** PaddleOCR on the bundled ONNX Runtime. Models are loaded per call, so nothing stays in memory between scans. */
class OnnxReceiptOcr(
    private val context: Context,
) : ReceiptOcr {
    override suspend fun read(image: ByteArray): List<OcrLine> =
        withContext(Dispatchers.Default) {
            val bitmap =
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(image))) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longSide = maxOf(info.size.width, info.size.height)
                    decoder.setTargetSampleSize(Integer.highestOneBit((longSide / MAX_SIDE).coerceAtLeast(1)))
                }
            val processor = OcrProcessor(context, models())
            try {
                val result = processor.processImage(bitmap)
                result.texts.indices.map { i ->
                    val box = result.boxes[i].boundingRect()
                    OcrLine(result.texts[i], box.left, box.top, box.right, box.bottom)
                }
            } finally {
                processor.close()
                bitmap.recycle()
            }
        }

    /** ONNX Runtime reads models from files, so the bundled assets are copied out once per installed version. */
    private fun models(): ModelFiles {
        val root = File(context.noBackupFilesDir, "ocr")
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        val dir = File(root, version)
        if (!dir.isDirectory) {
            root.deleteRecursively()
            val tmp = File(root, "$version.tmp").apply { mkdirs() }
            context.assets.list("ocr").orEmpty().forEach { name ->
                context.assets.open("ocr/$name").use { input -> File(tmp, name).outputStream().use { input.copyTo(it) } }
            }
            tmp.renameTo(dir)
        }
        return ModelFiles(File(dir, "det.ort"), File(dir, "rec.ort"), File(dir, "cls.ort"), File(dir, "ppocrv5_dict.txt"))
    }

    companion object {
        private const val MAX_SIDE = 2000

        /** Whether the bundled ONNX Runtime is built for the ABI this install uses, which is the primary one since every ABI ships SQLite. */
        val supported: Boolean
            get() = Build.SUPPORTED_ABIS.first() in setOf("arm64-v8a", "armeabi-v7a", "x86_64")
    }
}
