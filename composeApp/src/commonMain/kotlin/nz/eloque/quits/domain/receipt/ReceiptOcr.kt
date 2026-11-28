package nz.eloque.quits.domain.receipt

/** On-device text recognition for receipt photos. Only bound on platforms that support it. */
interface ReceiptOcr {
    /** Recognized lines of an upright, encoded image (JPEG or PNG). */
    suspend fun read(image: ByteArray): List<OcrLine>
}
