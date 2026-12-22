package nz.eloque.quits.ui.entry

import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.MemberId
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.receipt.ImageBox
import nz.eloque.quits.domain.receipt.OcrLine
import nz.eloque.quits.domain.receipt.ReceiptItem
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
@Suppress("ArrayInDataClass")
data class ReceiptReview(
    val image: ByteArray,
    val ocr: List<OcrLine>,
    val currency: Currency,
    /** The currency printed on the receipt, or null when it shows none. */
    val detected: Currency?,
    val lines: List<ReviewLine>,
    val total: String,
    val totalBox: ImageBox?,
    /** Lines read on the photo but left out, which the user can add as items. */
    val skipped: List<ReviewLine>,
    /** How often the photo was turned clockwise from [image] before reading it. */
    val quarterTurns: Int = 0,
) {
    val items: List<ReviewLine> get() = lines.filterNot { it.fee }

    /** Items with an amount that nobody has yet. Free items don't count, since applying drops them. */
    val unassigned: List<ReviewLine> get() = items.filter { it.people.isEmpty() && Money.parse(it.amount, currency)?.isZero != true }

    /** Lines whose amount doesn't read in [currency]. */
    val unreadable: List<ReviewLine> get() = lines.filter { Money.parse(it.amount, currency) == null }

    /** Whether any item costs something. Otherwise applying uses only the total, since free items are dropped. */
    val itemized: Boolean get() = items.any { Money.parse(it.amount, currency)?.isZero != true }

    val ready: Boolean
        get() = unreadable.isEmpty() && if (itemized) unassigned.isEmpty() else Money.parse(total, currency) != null
}

private fun ReceiptItem.toLine(fee: Boolean) = ReviewLine(newId(), label, price.toDecimalString(), fee, box = box)

fun receiptReview(
    image: ByteArray,
    ocr: List<OcrLine>,
    currency: Currency,
    detected: Currency?,
    quarterTurns: Int = 0,
): ReceiptReview {
    val parsed = parseReceipt(ocr, currency)
    return ReceiptReview(
        image,
        ocr,
        currency,
        detected,
        parsed.items.map { it.toLine(fee = false) } + parsed.fees.map { it.toLine(fee = true) },
        parsed.total?.toDecimalString().orEmpty(),
        parsed.totalBox,
        parsed.skipped.map { it.toLine(fee = false) },
        quarterTurns,
    )
}

/**
 * Switches to [currency]. Amounts keep their meaning when the number of decimals stays the same. Otherwise they are
 * read again, keeping each line's name and people and the lines the user removed or the new reading misses.
 */
fun ReceiptReview.inCurrency(currency: Currency): ReceiptReview {
    if (currency.decimalDigits == this.currency.decimalDigits) return copy(currency = currency)
    val read = receiptReview(image, ocr, currency, detected, quarterTurns)
    val mine = lines.filter { it.box != null }.associateBy { it.box }
    val removed = skipped.mapNotNull { it.box }.toSet()
    val found =
        read.lines
            .filter { it.box !in removed }
            .map { line -> mine[line.box]?.let { line.copy(id = it.id, label = it.label, people = it.people, fee = it.fee) } ?: line }
    val kept = lines.filter { line -> line.box == null || found.none { it.box == line.box } }
    val (fees, items) = (found + kept).partition { it.fee }
    val shown = (found + kept).mapNotNull { it.box }.toSet()
    val unused = read.lines.filter { it.box in removed }.map { it.copy(fee = false) }
    return read.copy(
        lines = items.sortedBy { it.box?.top ?: Float.MAX_VALUE } + fees,
        total = read.total.ifBlank { total },
        skipped = (unused + read.skipped + skipped).filter { it.box !in shown }.distinctBy { it.box },
    )
}

/** The receipt as applied, reopened with the itemized lines as the form has them now. */
fun ReceiptReview.reopened(items: List<ItemInput>): ReceiptReview {
    val current =
        items.map { ReviewLine(it.id, it.label, it.amount, it.proportional, if (it.proportional) emptySet() else it.participants, it.box) }
    val dropped = lines.filter { line -> items.none { it.id == line.id } }.map { it.id }
    return dropped.fold(this) { review, id -> review.withoutLine(id) }.copy(lines = current)
}

/** The total minus the lines, or null while an amount doesn't parse. */
fun ReceiptReview.difference(): Money? {
    val total = Money.parse(total, currency) ?: return null
    return lines.fold(total) { left, line -> left - (Money.parse(line.amount, currency) ?: return null) }
}

fun ReceiptReview.withLine(
    id: String,
    transform: (ReviewLine) -> ReviewLine,
): ReceiptReview = copy(lines = lines.map { if (it.id == id) transform(it) else it })

/** Removes a line, keeping one read on the photo as a skipped line that can be added again. */
fun ReceiptReview.withoutLine(id: String): ReceiptReview {
    val line = lines.firstOrNull { it.id == id } ?: return this
    val back = if (line.box != null) skipped + line.copy(people = emptySet(), fee = false) else skipped
    return copy(lines = lines - line, skipped = back)
}

/** Adds [line] as an item at its place on the receipt, or last when it has no place, before the fees. */
fun ReceiptReview.withLineAdded(line: ReviewLine): ReceiptReview {
    val (fees, items) = lines.partition { it.fee }
    val top = line.box?.top ?: Float.MAX_VALUE
    val at = items.indexOfFirst { (it.box?.top ?: Float.MAX_VALUE) > top }.takeIf { it >= 0 } ?: items.size
    return copy(lines = items.take(at) + line + items.drop(at) + fees, skipped = skipped.filterNot { it.id == line.id })
}

fun ReceiptReview.withPersonToggled(
    id: String,
    member: MemberId,
): ReceiptReview = withLine(id) { if (member in it.people) it.copy(people = it.people - member) else it.copy(people = it.people + member) }

/**
 * What tapping line [id] does with [person] picked, or null when the tap only opens it for editing. A skipped line is
 * added with nobody, so a stray tap on a subtotal or payment never lands on someone.
 */
fun ReceiptReview.tapped(
    id: String,
    person: MemberId?,
): ReceiptReview? =
    when {
        skipped.any { it.id == id } -> withLineAdded(skipped.first { it.id == id })
        person != null && items.any { it.id == id } -> withPersonToggled(id, person)
        else -> null
    }

/** Gives [members] every item, or only the items nobody has yet when [onlyUnassigned]. */
fun ReceiptReview.withEveryone(
    members: Collection<MemberId>,
    onlyUnassigned: Boolean,
): ReceiptReview {
    val everyone = members.toSet()
    return copy(lines = lines.map { if (it.fee || (onlyUnassigned && it.people.isNotEmpty())) it else it.copy(people = everyone) })
}
