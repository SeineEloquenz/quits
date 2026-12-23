package nz.eloque.quits.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.os.Build
import nz.eloque.quits.data.ocr.OCR_MODELS
import nz.eloque.quits.data.ocr.OcrModel
import nz.eloque.quits.data.ocr.OcrRuntime
import nz.eloque.quits.data.ocr.OcrTensor
import java.nio.FloatBuffer

/** Runs the bundled models on the ONNX Runtime built from source. */
class AndroidOcrRuntime(
    private val context: Context,
) : OcrRuntime {
    // Loads the native library, so it has to wait for the first scan. Screens create this class without scanning.
    private val env by lazy { OrtEnvironment.getEnvironment() }

    override suspend fun model(name: String): OcrModel {
        val session =
            OrtSession.SessionOptions().use { options ->
                options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
                env.createSession(asset(name).use { it.readBytes() }, options)
            }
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

    override suspend fun dictionary(): List<String> = asset("dict.txt").bufferedReader().use { it.readLines() }

    private fun asset(name: String) = context.assets.open("$OCR_MODELS/$name")

    companion object {
        /** Whether the bundled ONNX Runtime is built for this install's ABI. */
        val supported: Boolean
            get() = Build.SUPPORTED_ABIS.first() in setOf("arm64-v8a", "armeabi-v7a")
    }
}
