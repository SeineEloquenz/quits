package nz.eloque.quits.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nz.eloque.quits.data.ocr.OCR_HOST
import nz.eloque.quits.data.ocr.OCR_MODELS
import nz.eloque.quits.data.ocr.OcrFileStore
import nz.eloque.quits.data.ocr.OcrModel
import nz.eloque.quits.data.ocr.OcrRuntime
import nz.eloque.quits.data.ocr.OcrTensor
import java.io.File
import java.nio.FloatBuffer

/** Runs the downloaded models on the ONNX Runtime built from source. */
class AndroidOcrRuntime(
    context: Context,
) : OcrRuntime {
    private val env = OrtEnvironment.getEnvironment()
    private val store = OcrFileStore(File(context.filesDir, "receipt-ocr"))

    override val source = OCR_HOST
    override val totalBytes = OCR_MODELS.sumOf { it.bytes }

    override suspend fun missingBytes() = withContext(Dispatchers.IO) { store.missingBytes() }

    override suspend fun download(progress: (Float) -> Unit) = withContext(Dispatchers.IO) { store.download(progress) }

    override suspend fun remove() = withContext(Dispatchers.IO) { store.remove() }

    override suspend fun model(name: String): OcrModel {
        val options = OrtSession.SessionOptions().apply { setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT) }
        val session = env.createSession(store.file("ocr/$name").readBytes(), options)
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

    override suspend fun dictionary(): List<String> = store.file("ocr/ppocrv5_dict.txt").readLines()

    companion object {
        /** Whether the bundled ONNX Runtime is built for this install's ABI. */
        val supported: Boolean
            get() = Build.SUPPORTED_ABIS.first() in setOf("arm64-v8a", "armeabi-v7a", "x86_64")
    }
}
