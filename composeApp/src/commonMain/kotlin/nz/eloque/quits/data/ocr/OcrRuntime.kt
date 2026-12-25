package nz.eloque.quits.data.ocr

/** Folder of the model files. Changed models need a new folder, or a browser could mix cached files of two versions. */
const val OCR_MODELS = "ocr/v6-tiny"

/** A float tensor in row-major order. */
class OcrTensor(
    val data: FloatArray,
    val shape: IntArray,
)

/** An ONNX model with one float input and one float output. */
interface OcrModel : AutoCloseable {
    suspend fun run(input: OcrTensor): OcrTensor
}

/** How a platform loads and runs the files in [OCR_MODELS]. */
interface OcrRuntime {
    /** Loads `det.ort` or `rec.ort`. */
    suspend fun model(name: String): OcrModel

    /** The lines of `dict.txt`. */
    suspend fun dictionary(): List<String>
}
