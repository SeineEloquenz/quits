package nz.eloque.quits.domain.receipt

/** Largest receipt photo in pixels, capped by area so tall receipts keep readable text. */
const val RECEIPT_MAX_PIXELS = 4_000_000

/** The files on-device text recognition needs, fetched only once the user agrees. */
interface OcrDownload {
    /** The host the files come from, as shown to the user. */
    val source: String

    val totalBytes: Long

    /** Bytes still to fetch before text recognition works, 0 once everything is there. */
    suspend fun missingBytes(): Long

    /** Fetches the missing files, reporting the share done so far. */
    suspend fun download(progress: (Float) -> Unit)

    suspend fun remove()
}

/** On-device text recognition for receipt photos. Only bound on platforms that support it. */
interface ReceiptOcr : OcrDownload {
    /** Recognized lines of an upright, encoded image (JPEG or PNG). */
    suspend fun read(image: ByteArray): List<OcrLine>
}
