package nz.eloque.quits.domain.receipt

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import nz.eloque.quits.data.ocr.OCR_MODELS
import nz.eloque.quits.data.ocr.OcrModel
import nz.eloque.quits.data.ocr.OcrRuntime
import nz.eloque.quits.data.ocr.OcrTensor
import nz.eloque.quits.data.ocr.PaddleOcr
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.FloatBuffer
import kotlin.test.Test

/** Writes the OCR output of the photos in `RECEIPT_PHOTOS` for the benchmark. Run by `nix run .#update-receipt-ocr`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ReceiptOcrRecorder {
    @Test
    fun record() {
        val photos = System.getenv("RECEIPT_PHOTOS")
        assumeTrue(photos != null)
        val ocr = PaddleOcr(DesktopOcrRuntime(File("../models/$OCR_MODELS")))
        File(photos!!).listFiles().orEmpty().forEach { photo ->
            val lines = runBlocking { ocr.read(photo.readBytes()) }
            val json =
                buildJsonArray {
                    lines.forEach { line ->
                        addJsonObject {
                            put("t", line.text)
                            putJsonArray("b") { with(line.box) { listOf(left, top, right, bottom) }.forEach { add(it) } }
                        }
                    }
                }
            File("src/androidHostTest/resources/receipts/ocr/${photo.nameWithoutExtension}.json").writeText(json.toString())
        }
    }
}

/** Runs the models in [dir] on the ONNX Runtime published for desktops. */
private class DesktopOcrRuntime(
    private val dir: File,
) : OcrRuntime {
    private val env = OrtEnvironment.getEnvironment()

    override suspend fun model(name: String): OcrModel {
        val session = env.createSession(File(dir, name).readBytes())
        return object : OcrModel {
            override suspend fun run(input: OcrTensor): OcrTensor =
                OnnxTensor.createTensor(env, FloatBuffer.wrap(input.data), input.shape.map { it.toLong() }.toLongArray()).use { tensor ->
                    session.run(mapOf(session.inputNames.first() to tensor)).use { result ->
                        val output = result[0] as OnnxTensor
                        val buffer = output.floatBuffer
                        OcrTensor(FloatArray(buffer.remaining()).also { buffer.get(it) }, output.info.shape.map { it.toInt() }.toIntArray())
                    }
                }

            override fun close() = session.close()
        }
    }

    override suspend fun dictionary() = File(dir, "dict.txt").readLines()
}
