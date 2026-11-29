package nz.eloque.quits.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.os.Build
import nz.eloque.quits.data.ocr.OcrModel
import nz.eloque.quits.data.ocr.OcrRuntime
import nz.eloque.quits.data.ocr.OcrTensor
import java.nio.FloatBuffer

/** Runs the models bundled in `assets/ocr` on the ONNX Runtime built from source. */
class AndroidOcrRuntime(
    private val context: Context,
) : OcrRuntime {
    private val env = OrtEnvironment.getEnvironment()

    override suspend fun model(name: String): OcrModel {
        val options = OrtSession.SessionOptions().apply { setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT) }
        val session = env.createSession(context.assets.open("ocr/$name").use { it.readBytes() }, options)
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

    override suspend fun dictionary(): List<String> = context.assets.open("ocr/ppocrv5_dict.txt").bufferedReader().use { it.readLines() }

    companion object {
        /** Whether the bundled ONNX Runtime is built for this install's ABI. */
        val supported: Boolean
            get() = Build.SUPPORTED_ABIS.first() in setOf("arm64-v8a", "armeabi-v7a", "x86_64")
    }
}
