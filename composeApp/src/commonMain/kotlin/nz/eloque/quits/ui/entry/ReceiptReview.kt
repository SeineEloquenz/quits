package nz.eloque.quits.ui.entry

import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.MemberId
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.receipt.ImageBox
import nz.eloque.quits.domain.receipt.OcrLine
import nz.eloque.quits.domain.receipt.ReceiptItem
import nz.eloque.quits.domain.receipt.parseReceipt
import nz.eloque.quits.domain.receipt.quantityOf
import nz.eloque.quits.domain.receipt.withoutQuantity
import nz.eloque.quits.util.newId
import kotlin.math.abs
import kotlin.math.sign

/** A scanned receipt while the user checks it against the photo and says who had what. */
@Suppress("ArrayInDataClass")
data class ReceiptReview(
    val image: ByteArray,
    val ocr: List<OcrLine>,
    val currency: Currency,
    /** The currency printed on the receipt, or null when it shows none. */
    val detected: Currency?,
    /** Items, then proportional lines such as tax, service and discounts. */
    val lines: List<ItemInput>,
    val total: String,
    val totalBox: ImageBox?,
    /** Lines read on the photo but left out, which the user can add as items. */
    val skipped: List<ItemInput>,
    /** Where each line is on the photo, by its id. Lines added by hand have no place. */
    val boxes: Map<String, ImageBox>,
    /** How often the photo was turned clockwise from [image] before reading it. */
    val quarterTurns: Int = 0,
) {
    val items: List<ItemInput> get() = lines.filterNot { it.proportional }

    val unassigned: List<ItemInput> get() = items.filter { it.participants.isEmpty() }

    /** Lines without a usable amount in [currency]. */
    val unreadable: List<ItemInput> get() = lines.filter { Money.parse(it.amount, currency)?.isZero != false }

    /** Whether there are items to apply. Otherwise applying uses only the total. */
    val itemized: Boolean get() = items.isNotEmpty()

    /** Whether the total was only added up from the lines, because no printed one could be confirmed. */
    val totalUnconfirmed: Boolean get() = itemized && totalBox == null && difference()?.isZero == true

    val ready: Boolean
        get() = unreadable.isEmpty() && if (itemized) unassigned.isEmpty() else Money.parse(total, currency) != null

    val status: ReviewStatus
        get() {
            val totalMissing = !itemized && Money.parse(total, currency) == null
            val unusable = unreadable.map { it.id } + listOfNotNull(RECEIPT_TOTAL.takeIf { totalMissing })
            return when {
                lines.isEmpty() && total.isBlank() -> ReviewStatus.NothingFound
                unusable.isNotEmpty() -> ReviewStatus.CheckAmounts(unusable.size, unusable.first())
                !itemized -> ReviewStatus.TotalOnly
                unassigned.isNotEmpty() -> ReviewStatus.Unassigned(unassigned.size, unassigned.first().id)
                else -> ReviewStatus.AllAssigned
            }
        }
}

/** Stands for the total where lines go by their id. */
const val RECEIPT_TOTAL = "total"

/** What is left to do before a receipt can be applied, and the line or [RECEIPT_TOTAL] to look at [next]. */
sealed interface ReviewStatus {
    val next: String? get() = null

    data object NothingFound : ReviewStatus {
        override val next = RECEIPT_TOTAL
    }

    data class CheckAmounts(
        val count: Int,
        override val next: String,
    ) : ReviewStatus

    data object TotalOnly : ReviewStatus

    data class Unassigned(
        val count: Int,
        override val next: String,
    ) : ReviewStatus

    data object AllAssigned : ReviewStatus
}

fun receiptReview(
    image: ByteArray,
    ocr: List<OcrLine>,
    currency: Currency,
    detected: Currency?,
    quarterTurns: Int = 0,
): ReceiptReview {
    val parsed = parseReceipt(ocr, currency)
    val boxes = mutableMapOf<String, ImageBox>()

    fun line(
        item: ReceiptItem,
        proportional: Boolean = false,
    ) = ItemInput(newId(), item.label, item.price.toDecimalString(), proportional = proportional).also { boxes[it.id] = item.box }
    return ReceiptReview(
        image,
        ocr,
        currency,
        detected,
        parsed.items.map { line(it) } + parsed.fees.map { line(it, proportional = true) },
        parsed.total?.toDecimalString().orEmpty(),
        parsed.totalBox,
        parsed.skipped.map { line(it) },
        boxes,
        quarterTurns,
    )
}

/** Whether switching to [currency] keeps the amounts, rather than reading them again and dropping every change. */
fun ReceiptReview.keepsAmountsIn(currency: Currency): Boolean = currency.decimalDigits == this.currency.decimalDigits

fun ReceiptReview.inCurrency(currency: Currency): ReceiptReview =
    if (keepsAmountsIn(currency)) copy(currency = currency) else receiptReview(image, ocr, currency, detected, quarterTurns)

/** The total minus the lines, or null while an amount doesn't parse. */
fun ReceiptReview.difference(): Money? {
    val total = Money.parse(total, currency) ?: return null
    return lines.fold(total) { left, line -> left - (Money.parse(line.amount, currency) ?: return null) }
}

fun ReceiptReview.withLine(
    id: String,
    transform: (ItemInput) -> ItemInput,
): ReceiptReview = copy(lines = lines.map { if (it.id == id) transform(it) else it })

/** Removes a line, keeping one read on the photo as a skipped line that can be added again. */
fun ReceiptReview.withoutLine(id: String): ReceiptReview {
    val line = lines.firstOrNull { it.id == id } ?: return this
    val back = if (id in boxes) skipped + line.copy(participants = emptySet(), proportional = false) else skipped
    return copy(lines = lines - line, skipped = back)
}

/** Adds [line] as an item at its place on the receipt, or last when it has no place, before the fees. */
fun ReceiptReview.withLineAdded(line: ItemInput): ReceiptReview {
    val (fees, items) = lines.partition { it.proportional }
    val top = boxes[line.id]?.top ?: Float.MAX_VALUE
    val at = items.indexOfFirst { (boxes[it.id]?.top ?: Float.MAX_VALUE) > top }.takeIf { it >= 0 } ?: items.size
    return copy(lines = items.take(at) + line + items.drop(at) + fees, skipped = skipped.filterNot { it.id == line.id })
}

fun ReceiptReview.withPersonToggled(
    id: String,
    member: MemberId,
): ReceiptReview =
    withLine(id) {
        it.copy(participants = if (member in it.participants) it.participants - member else it.participants + member)
    }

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
    val ids = (if (onlyUnassigned) unassigned else items).map { it.id }.toSet()
    return copy(lines = lines.map { if (it.id in ids) it.copy(participants = members.toSet()) else it })
}

/** Replaces line [id] with one line per piece, which nobody has yet. */
fun ReceiptReview.withLineSplit(id: String): ReceiptReview {
    val line = lines.first { it.id == id }
    val total = Money.parse(line.amount, currency)?.minorUnits ?: return this
    val count = quantityOf(line.label)
    val pieces =
        List(count) { i ->
            val extra = if (i < abs(total % count)) total.sign else 0
            line.copy(
                id = if (i == 0) id else newId(),
                label = withoutQuantity(line.label),
                amount = Money(total / count + extra, currency).toDecimalString(),
                participants = emptySet(),
            )
        }
    val box = boxes[id]
    return copy(
        lines = lines.flatMap { if (it.id == id) pieces else listOf(it) },
        boxes = if (box == null) boxes else boxes + pieces.associate { it.id to box },
    )
}
