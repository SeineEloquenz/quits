package nz.eloque.quits.ui.entry

import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.receipt.ParsedReceipt
import nz.eloque.quits.util.newId

/** An editable receipt line. [fee] lines (tax, service, discounts) become proportional itemized lines. */
data class ReviewLine(
    val id: String,
    val label: String,
    val amount: String,
    val fee: Boolean,
)

/** A scanned receipt while the user checks it against the photo, before it reaches the editor. */
class ReceiptReview(
    val image: ByteArray,
    val lines: List<ReviewLine>,
    val total: String,
) {
    fun copy(
        lines: List<ReviewLine> = this.lines,
        total: String = this.total,
    ) = ReceiptReview(image, lines, total)
}

fun receiptReview(
    image: ByteArray,
    parsed: ParsedReceipt,
): ReceiptReview =
    ReceiptReview(
        image,
        parsed.items.map { ReviewLine(newId(), it.label, it.price.toDecimalString(), fee = false) } +
            parsed.fees.map { ReviewLine(newId(), it.label, it.price.toDecimalString(), fee = true) },
        parsed.total?.toDecimalString().orEmpty(),
    )

/** The total minus the lines, or null while an amount doesn't parse. */
fun ReceiptReview.difference(currency: Currency): Money? {
    val total = Money.parse(total, currency) ?: return null
    val amounts = lines.map { Money.parse(it.amount, currency) ?: return null }
    return amounts.fold(total) { left, amount -> left - amount }
}

fun ReceiptReview.withLine(
    id: String,
    transform: (ReviewLine) -> ReviewLine,
): ReceiptReview = copy(lines = lines.map { if (it.id == id) transform(it) else it })

fun ReceiptReview.withoutLine(id: String): ReceiptReview = copy(lines = lines.filterNot { it.id == id })
