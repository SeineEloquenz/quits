package nz.eloque.quits.domain.receipt

/** A receipt line with its [label] on the left and its [amount] on the right, as OCR returns it. */
internal fun receiptRow(
    label: String,
    amount: String,
    row: Int,
) = listOf(
    OcrLine(label, ImageBox(0f, row * 30f, 150f, row * 30f + 20f)),
    OcrLine(amount, ImageBox(250f, row * 30f, 400f, row * 30f + 20f)),
)
