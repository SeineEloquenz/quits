package nz.eloque.quits.data.ocr

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nz.eloque.quits.domain.receipt.ImageBox
import nz.eloque.quits.domain.receipt.OcrDownload
import nz.eloque.quits.domain.receipt.OcrLine
import nz.eloque.quits.domain.receipt.RECEIPT_MAX_PIXELS
import nz.eloque.quits.domain.receipt.ReceiptOcr
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** PaddleOCR PP-OCRv5 on [runtime], ported from mobile_ocr (see `LICENSE-mobile_ocr`). */
class PaddleOcr(
    private val runtime: OcrRuntime,
) : ReceiptOcr,
    OcrDownload by runtime {
    override suspend fun read(image: ByteArray): List<OcrLine> =
        withContext(Dispatchers.Default) {
            val bitmap = image.decodeToImageBitmap()
            val argb = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
            var pixels = Pixels(bitmap.width, bitmap.height, argb)
            val scale = sqrt(RECEIPT_MAX_PIXELS.toDouble() / argb.size).toFloat()
            if (scale < 1) pixels = pixels.scaled((pixels.width * scale).toInt(), (pixels.height * scale).toInt())
            val dictionary = listOf("blank") + runtime.dictionary() + " "
            val lines =
                runtime.model("det.ort").use { det ->
                    runtime.model("rec.ort").use { rec ->
                        runtime.model("cls.ort").use { cls -> read(pixels, TextDetector(det), Recognizer(rec, dictionary), cls) }
                    }
                }
            val back = 1 / scale.coerceAtMost(1f)
            lines.map { it.copy(box = with(it.box) { ImageBox(left * back, top * back, right * back, bottom * back) }) }
        }

    private suspend fun read(
        image: Pixels,
        detector: TextDetector,
        recognizer: Recognizer,
        classifier: OcrModel,
    ): List<OcrLine> {
        val boxes = detector.detect(image)
        val crops = boxes.map { crop(image, it) }.toMutableList()
        val classified = BooleanArray(crops.size)

        suspend fun classify(indices: List<Int>) {
            indices.chunked(BATCH_SIZE).forEach { batch ->
                val flipped = upsideDown(classifier, batch.map { crops[it] })
                batch.forEachIndexed { i, index ->
                    classified[index] = true
                    if (flipped[i]) crops[index] = crops[index].rotated180()
                }
            }
        }

        classify(crops.indices.filter { crops[it].width.toFloat() / crops[it].height < ANGLE_ASPECT_RATIO })
        val results = recognizer.recognize(crops).toMutableList()
        val unsure = results.indices.filter { !classified[it] && results[it].second < LOW_CONFIDENCE }
        if (unsure.isNotEmpty()) {
            classify(unsure)
            recognizer.recognize(unsure.map { crops[it] }).forEachIndexed { i, retry ->
                if (retry.second > results[unsure[i]].second) results[unsure[i]] = retry
            }
        }
        return boxes.indices.filter { results[it].second >= MIN_RECOGNITION_SCORE }.map { i ->
            val box = boxes[i]
            OcrLine(results[i].first, ImageBox(box.minOf { it.x }, box.minOf { it.y }, box.maxOf { it.x }, box.maxOf { it.y }))
        }
    }

    private fun crop(
        image: Pixels,
        box: List<Point>,
    ): Pixels {
        val points = orderClockwise(box)
        val width = max(distance(points[0], points[1]), distance(points[2], points[3])).toInt().coerceAtLeast(1)
        val height = max(distance(points[0], points[3]), distance(points[1], points[2])).toInt().coerceAtLeast(1)
        val crop = image.warped(points, width, height)
        return if (height.toFloat() / width >= 1.5f) crop.rotatedClockwise() else crop
    }

    /** Whether each image shows text upside down, by PaddleOCR's text angle classifier. */
    private suspend fun upsideDown(
        model: OcrModel,
        images: List<Pixels>,
    ): List<Boolean> {
        val output = model.run(lineTensor(images, CLS_WIDTH))
        return images.indices.map { b ->
            val upright = output.data[b * 2]
            val flipped = output.data[b * 2 + 1]
            flipped > upright && flipped > CLS_THRESH
        }
    }

    private class Recognizer(
        private val model: OcrModel,
        private val dictionary: List<String>,
    ) {
        /** Text and confidence of each image. */
        suspend fun recognize(images: List<Pixels>): List<Pair<String, Float>> {
            val results = MutableList(images.size) { "" to 0f }
            val byWidth = images.indices.sortedBy { images[it].width.toFloat() / images[it].height }
            for (batch in byWidth.chunked(BATCH_SIZE)) {
                val batchImages = batch.map { images[it] }
                val maxRatio = max(REC_WIDTH.toFloat() / LINE_HEIGHT, batchImages.maxOf { it.width.toFloat() / it.height })
                val targetWidth = ceil(LINE_HEIGHT * maxRatio).toInt().coerceAtLeast(1)
                val output = model.run(lineTensor(batchImages, targetWidth))
                val steps = output.shape[1]
                val vocabulary = output.shape[2]
                batch.forEachIndexed { b, index -> results[index] = decode(output.data, b * steps * vocabulary, steps, vocabulary) }
            }
            return results
        }

        /** Greedy CTC decoding. */
        private fun decode(
            data: FloatArray,
            offset: Int,
            steps: Int,
            vocabulary: Int,
        ): Pair<String, Float> {
            val text = StringBuilder()
            val probabilities = mutableListOf<Float>()
            var previous = -1
            var runSum = 0f
            var runCount = 0

            fun flush() {
                if (previous > 0 && previous < dictionary.size) {
                    text.append(dictionary[previous])
                    probabilities += runSum / runCount
                }
            }
            for (t in 0 until steps) {
                val base = offset + t * vocabulary
                var best = 0
                for (c in 1 until vocabulary) if (data[base + c] > data[base + best]) best = c
                if (best == previous) {
                    runSum += data[base + best]
                    runCount++
                } else {
                    flush()
                    previous = best
                    runSum = data[base + best]
                    runCount = 1
                }
            }
            flush()
            return text.toString() to (if (probabilities.isEmpty()) 0f else probabilities.average().toFloat())
        }
    }

    private companion object {
        const val BATCH_SIZE = 6
        const val LINE_HEIGHT = 48
        const val REC_WIDTH = 320
        const val CLS_WIDTH = 192
        const val CLS_THRESH = 0.9f
        const val MIN_RECOGNITION_SCORE = 0.5f
        const val ANGLE_ASPECT_RATIO = 0.5f
        const val LOW_CONFIDENCE = 0.65f

        /** Scales each image to [LINE_HEIGHT] high and at most [padTo] wide, normalised to -1..1 in BGR and padded with zeros. */
        fun lineTensor(
            images: List<Pixels>,
            padTo: Int,
        ): OcrTensor {
            val plane = LINE_HEIGHT * padTo
            val data = FloatArray(images.size * 3 * plane)
            images.forEachIndexed { b, image ->
                val width = min(ceil(LINE_HEIGHT * image.width.toFloat() / image.height).toInt().coerceAtLeast(1), padTo)
                val scaled = image.scaled(width, LINE_HEIGHT)
                val base = b * 3 * plane
                for (y in 0 until LINE_HEIGHT) {
                    for (x in 0 until width) {
                        val pixel = scaled.argb[y * width + x]
                        val i = base + y * padTo + x
                        data[i] = (pixel and 0xFF) / 127.5f - 1f
                        data[i + plane] = ((pixel shr 8) and 0xFF) / 127.5f - 1f
                        data[i + 2 * plane] = ((pixel shr 16) and 0xFF) / 127.5f - 1f
                    }
                }
            }
            return OcrTensor(data, intArrayOf(images.size, 3, LINE_HEIGHT, padTo))
        }
    }
}
