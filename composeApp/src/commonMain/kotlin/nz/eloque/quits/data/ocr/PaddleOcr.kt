package nz.eloque.quits.data.ocr

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nz.eloque.quits.domain.receipt.ImageBox
import nz.eloque.quits.domain.receipt.OcrLine
import nz.eloque.quits.domain.receipt.ReceiptOcr
import nz.eloque.quits.util.decodeTurned
import kotlin.math.ceil
import kotlin.math.max

/** PaddleOCR PP-OCRv6 on [runtime], ported from mobile_ocr (see `LICENSE-mobile_ocr`). */
class PaddleOcr(
    private val runtime: OcrRuntime,
) : ReceiptOcr {
    override suspend fun read(
        image: ByteArray,
        quarterTurns: Int,
    ): List<OcrLine> =
        withContext(Dispatchers.Default) {
            val bitmap = decodeTurned(image, quarterTurns)
            val argb = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
            val pixels = Pixels(bitmap.width, bitmap.height, argb)
            val dictionary = listOf("blank") + runtime.dictionary() + " "
            runtime.model("det.ort").use { det ->
                runtime.model("rec.ort").use { rec -> read(pixels, TextDetector(det), Recognizer(rec, dictionary)) }
            }
        }

    private suspend fun read(
        image: Pixels,
        detector: TextDetector,
        recognizer: Recognizer,
    ): List<OcrLine> {
        val boxes = detector.detect(image)
        return boxes.mapNotNull { box ->
            val (text, confidence) = recognizer.recognize(crop(image, box))
            if (confidence < MIN_RECOGNITION_SCORE) return@mapNotNull null
            OcrLine(text, ImageBox(box.minOf { it.x }, box.minOf { it.y }, box.maxOf { it.x }, box.maxOf { it.y }))
        }
    }

    private fun crop(
        image: Pixels,
        points: List<Point>,
    ): Pixels {
        val width = max(distance(points[0], points[1]), distance(points[2], points[3])).toInt().coerceAtLeast(1)
        val height = max(distance(points[0], points[3]), distance(points[1], points[2])).toInt().coerceAtLeast(1)
        val crop = image.warped(points, width, height)
        return if (height.toFloat() / width >= 1.5f) crop.rotatedClockwise() else crop
    }

    private class Recognizer(
        private val model: OcrModel,
        private val dictionary: List<String>,
    ) {
        /** Text and confidence of the line in [image], by greedy CTC decoding. */
        suspend fun recognize(image: Pixels): Pair<String, Float> {
            val output = model.run(lineTensor(image))
            val (_, steps, vocabulary) = output.shape
            val text = StringBuilder()
            val probabilities = mutableListOf<Float>()
            var previous = 0
            for (step in 0 until steps) {
                val base = step * vocabulary
                var best = 0
                for (c in 1 until vocabulary) if (output.data[base + c] > output.data[base + best]) best = c
                if (best != 0 && best != previous) {
                    text.append(dictionary[best])
                    probabilities += output.data[base + best]
                }
                previous = best
            }
            return text.toString() to (if (probabilities.isEmpty()) 0f else probabilities.average().toFloat())
        }
    }

    private companion object {
        const val LINE_HEIGHT = 48
        const val MIN_LINE_WIDTH = 320
        const val MIN_RECOGNITION_SCORE = 0.5f

        /** Scales [image] to [LINE_HEIGHT], normalised to -1..1 in BGR and padded with zeros to [MIN_LINE_WIDTH]. */
        fun lineTensor(image: Pixels): OcrTensor {
            val width = ceil(LINE_HEIGHT * image.width.toFloat() / image.height).toInt().coerceAtLeast(1)
            val padded = max(width, MIN_LINE_WIDTH)
            val scaled = image.scaled(width, LINE_HEIGHT)
            val plane = LINE_HEIGHT * padded
            val data = FloatArray(3 * plane)
            for (y in 0 until LINE_HEIGHT) {
                for (x in 0 until width) {
                    val pixel = scaled.argb[y * width + x]
                    val i = y * padded + x
                    data[i] = (pixel and 0xFF) / 127.5f - 1f
                    data[i + plane] = ((pixel shr 8) and 0xFF) / 127.5f - 1f
                    data[i + 2 * plane] = ((pixel shr 16) and 0xFF) / 127.5f - 1f
                }
            }
            return OcrTensor(data, intArrayOf(1, 3, LINE_HEIGHT, padded))
        }
    }
}
