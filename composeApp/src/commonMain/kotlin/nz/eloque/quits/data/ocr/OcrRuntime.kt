package nz.eloque.quits.data.ocr

/** A float tensor in row-major order. */
class OcrTensor(
    val data: FloatArray,
    val shape: IntArray,
)

/** An ONNX model with one float input and one float output. */
interface OcrModel : AutoCloseable {
    suspend fun run(input: OcrTensor): OcrTensor
}

/** How a platform loads the bundled PaddleOCR files. */
interface OcrRuntime {
    /** Loads `det.ort`, `rec.ort` or `cls.ort`. */
    suspend fun model(name: String): OcrModel

    /** The lines of `ppocrv5_dict.txt`. */
    suspend fun dictionary(): List<String>
}
