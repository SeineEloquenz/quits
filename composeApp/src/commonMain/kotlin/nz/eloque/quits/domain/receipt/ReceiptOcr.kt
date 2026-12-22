package nz.eloque.quits.domain.receipt

/** Largest receipt photo in pixels, capped by area so tall receipts keep readable text. */
const val RECEIPT_MAX_PIXELS = 4_000_000

/** On-device text recognition for receipt photos. Only bound on platforms that support it. */
interface ReceiptOcr {
    /** Recognized lines of an encoded image (JPEG or PNG) turned clockwise by [quarterTurns]. */
    suspend fun read(
        image: ByteArray,
        quarterTurns: Int = 0,
    ): List<OcrLine>
}
