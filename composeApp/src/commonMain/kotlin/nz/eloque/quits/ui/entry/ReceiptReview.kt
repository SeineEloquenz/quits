package nz.eloque.quits.ui.entry

import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.MemberId
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.receipt.ImageBox
import nz.eloque.quits.domain.receipt.OcrLine
import nz.eloque.quits.domain.receipt.parseReceipt
import nz.eloque.quits.util.newId

/** An editable receipt line. [fee] lines (tax, service, discounts) are shared in proportion to the items. */
data class ReviewLine(
    val id: String,
    val label: String,
    val amount: String,
    val fee: Boolean,
    val people: Set<MemberId> = emptySet(),
    val box: ImageBox? = null,
)

/** A scanned receipt while the user checks it against the photo and says who had what. */
class ReceiptReview(
    val image: ByteArray,
    val ocr: List<OcrLine>,
    val currency: Currency,
    /** The currency printed on the receipt, or null when it shows none. */
    val detected: Currency?,
    val lines: List<ReviewLine>,
    val total: String,
    val totalBox: ImageBox?,
    /** Whether applying it replaces itemized lines the form already had. */
    val replacesItems: Boolean,
) {
    fun copy(
        currency: Currency = this.currency,
        lines: List<ReviewLine> = this.lines,
        total: String = this.total,
        replacesItems: Boolean = this.replacesItems,
    ) = ReceiptReview(image, ocr, currency, detected, lines, total, totalBox, replacesItems)

    val items: List<ReviewLine> get() = lines.filterNot { it.fee }

    val unassigned: Int get() = items.count { it.people.isEmpty() }

    val ready: Boolean get() = if (items.isEmpty()) Money.parse(total, currency) != null else unassigned == 0
}

fun receiptReview(
    image: ByteArray,
    ocr: List<OcrLine>,
    currency: Currency,
    detected: Currency?,
    replacesItems: Boolean,
): ReceiptReview {
    val parsed = parseReceipt(ocr, currency)
    return ReceiptReview(
        image,
        ocr,
        currency,
        detected,
        parsed.items.map { ReviewLine(newId(), it.label, it.price.toDecimalString(), fee = false, box = it.box) } +
            parsed.fees.map { ReviewLine(newId(), it.label, it.price.toDecimalString(), fee = true, box = it.box) },
        parsed.total?.toDecimalString().orEmpty(),
        parsed.totalBox,
        replacesItems,
    )
}

/** Reads the receipt again in [currency], keeping who had each line when the same lines come out. */
fun ReceiptReview.inCurrency(currency: Currency): ReceiptReview {
    val read = receiptReview(image, ocr, currency, detected, replacesItems)
    if (read.lines.size != lines.size) return read
    return read.copy(lines = read.lines.zip(lines) { new, old -> new.copy(people = old.people) })
}

/** The total minus the lines, or null while an amount doesn't parse. */
fun ReceiptReview.difference(): Money? {
    val total = Money.parse(total, currency) ?: return null
    val amounts = lines.map { Money.parse(it.amount, currency) ?: return null }
    return amounts.fold(total) { left, amount -> left - amount }
}

fun ReceiptReview.withLine(
    id: String,
    transform: (ReviewLine) -> ReviewLine,
): ReceiptReview = copy(lines = lines.map { if (it.id == id) transform(it) else it })

fun ReceiptReview.withoutLine(id: String): ReceiptReview = copy(lines = lines.filterNot { it.id == id })

fun ReceiptReview.withPersonToggled(
    id: String,
    member: MemberId,
): ReceiptReview = withLine(id) { if (member in it.people) it.copy(people = it.people - member) else it.copy(people = it.people + member) }

fun ReceiptReview.withEveryone(members: Collection<MemberId>): ReceiptReview =
    copy(lines = lines.map { if (it.fee) it else it.copy(people = members.toSet()) })
