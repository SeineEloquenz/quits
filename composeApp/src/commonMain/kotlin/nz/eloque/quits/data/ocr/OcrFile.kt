package nz.eloque.quits.data.ocr

/** A file receipt scanning downloads, at [path] below the web app, with its SHA-256 and size. */
data class OcrFile(
    val path: String,
    val sha256: String,
    val bytes: Long,
)

/** Where the app downloads the OCR files from, the web app that serves them anyway. */
const val OCR_HOST = "app.quits.eloque.nz"
