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
    /** Lines read on the photo but left out, which the user can add as items. */
    val skipped: List<ReviewLine>,
    /** Whether applying it replaces itemized lines the form already had. */
    val replacesItems: Boolean,
) {
    fun copy(
        currency: Currency = this.currency,
        lines: List<ReviewLine> = this.lines,
        total: String = this.total,
        skipped: List<ReviewLine> = this.skipped,
        replacesItems: Boolean = this.replacesItems,
    ) = ReceiptReview(image, ocr, currency, detected, lines, total, totalBox, skipped, replacesItems)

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
        parsed.skipped.map { ReviewLine(newId(), it.label, it.price.toDecimalString(), fee = false, box = it.box) },
        replacesItems,
    )
}

/** Reads the amounts again in [currency], keeping the lines the user added, removed, renamed or assigned. */
fun ReceiptReview.inCurrency(currency: Currency): ReceiptReview {
    val parsed = receiptReview(image, ocr, this.currency, detected, replacesItems).lines.map { it.box }.toSet()
    val mine = lines.filter { it.box != null }.associateBy { it.box }
    var read = receiptReview(image, ocr, currency, detected, replacesItems)
    read.lines.filter { it.box in parsed && it.box !in mine }.forEach { read = read.withoutLine(it.id) }
    read.skipped.filter { it.box in mine && it.box !in parsed }.forEach { read = read.withSkippedAdded(it.id, null) }
    read = read.copy(lines = read.lines.map { line -> mine[line.box]?.let { line.copy(label = it.label, people = it.people) } ?: line })
    return lines.filter { it.box == null }.fold(read) { review, line -> review.withLineAdded(line) }
}

/** The receipt as applied, reopened with the itemized lines as the form has them now. */
fun ReceiptReview.reopened(
    items: List<ItemInput>,
    currency: Currency,
    total: String,
): ReceiptReview {
    val boxes = lines.associate { it.id to it.box }
    val current =
        items.map { item ->
            ReviewLine(
                item.id,
                item.label,
                item.amount,
                item.proportional,
                if (item.proportional) emptySet() else item.participants,
                boxes[item.id],
            )
        }
    val dropped =
        lines.filter { line ->
            line.box != null && items.none { it.id == line.id }
        }.map { it.copy(people = emptySet(), fee = false) }
    return copy(currency = currency, lines = current, total = total, skipped = skipped + dropped, replacesItems = false)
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

/** Removes a line, keeping one read on the photo as a skipped line that can be added again. */
fun ReceiptReview.withoutLine(id: String): ReceiptReview {
    val line = lines.firstOrNull { it.id == id } ?: return this
    val back = if (line.box != null) skipped + line.copy(people = emptySet(), fee = false) else skipped
    return copy(lines = lines - line, skipped = back)
}

/** Adds [line] as the last item, before the fees. */
fun ReceiptReview.withLineAdded(line: ReviewLine): ReceiptReview {
    val (fees, items) = lines.partition { it.fee }
    return copy(lines = items + line + fees)
}

/** Adds the skipped line [id] as an item, in its place on the receipt, had by [person] if one is given. */
fun ReceiptReview.withSkippedAdded(
    id: String,
    person: MemberId?,
): ReceiptReview {
    val line = skipped.firstOrNull { it.id == id } ?: return this
    val (fees, items) = lines.partition { it.fee }
    val top = line.box?.top ?: Float.MAX_VALUE
    val at = items.indexOfFirst { (it.box?.top ?: Float.MAX_VALUE) > top }.takeIf { it >= 0 } ?: items.size
    val added = line.copy(people = setOfNotNull(person))
    return copy(lines = items.take(at) + added + items.drop(at) + fees, skipped = skipped - line)
}

fun ReceiptReview.withPersonToggled(
    id: String,
    member: MemberId,
): ReceiptReview = withLine(id) { if (member in it.people) it.copy(people = it.people - member) else it.copy(people = it.people + member) }

fun ReceiptReview.withEveryone(members: Collection<MemberId>): ReceiptReview =
    copy(lines = lines.map { if (it.fee) it else it.copy(people = members.toSet()) })
