package nz.eloque.quits.domain.receipt

import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.pow10

/** One recognized text line with its axis-aligned bounding box in image pixels. */
data class OcrLine(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

data class ReceiptItem(
    val label: String,
    val price: Money,
)

/** A receipt's [items], the tax, service, discount and rounding [fees] on top of them, and its [total]. */
data class ParsedReceipt(
    val items: List<ReceiptItem>,
    val fees: List<ReceiptItem>,
    val total: Money?,
)

private enum class RowKind { ITEM, SUBTOTAL, DISCOUNT, TAX, CHANGE, PAYMENT, ROUNDING, COUNT, TOTAL }

private class Row(
    val label: String,
    val amount: Money?,
) {
    val kind: RowKind = classify(label)
}

private val keywords =
    listOf(
        RowKind.SUBTOTAL to listOf("subtotal", "subttl", "zwischensumme"),
        RowKind.DISCOUNT to listOf("disc", "discount", "rabatt"),
        RowKind.TAX to listOf("tax", "pb", "pb1", "ppn", "vat", "mwst", "ust", "service"),
        RowKind.CHANGE to listOf("change", "kembali", "kembalian", "rückgeld", "wechselgeld"),
        RowKind.PAYMENT to listOf("cash", "tunai", "card", "edc", "debit", "credit", "payment", "bar", "karte", "gegeben"),
        RowKind.ROUNDING to listOf("rounding", "pembulatan", "rundung"),
        RowKind.COUNT to listOf("items", "item", "qty"),
        RowKind.TOTAL to listOf("total", "jumlah", "summe", "gesamt", "betrag"),
    )

private fun classify(label: String): RowKind {
    val lower = label.lowercase()
    val words = lower.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    val compact = words.joinToString("")
    return keywords
        .firstOrNull { (_, kws) -> kws.any { kw -> if (kw.length >= 5) kw in compact else kw in words } }
        ?.first ?: RowKind.ITEM
}

private val amountPattern = Regex("^-?(?:rp\\.?)?(\\d{1,3}(?:[.,]\\d{3})+|\\d+)(?:[.,](\\d{2}))?$")

/**
 * Parses a printed amount in [currency]. A separator followed by exactly two final digits is a decimal
 * point when the currency has minor units, any other separator groups thousands.
 */
internal fun parseAmount(
    text: String,
    currency: Currency,
): Money? {
    val match = amountPattern.matchEntire(text.lowercase().replace(" ", "")) ?: return null
    val whole = match.groupValues[1].filter { it.isDigit() }.toLongOrNull() ?: return null
    val cents = match.groupValues[2]
    val minor =
        when {
            cents.isEmpty() -> whole * pow10(currency.decimalDigits)
            currency.decimalDigits == 2 -> whole * 100 + cents.toLong()
            else -> return null
        }
    return Money(if (text.trimStart().startsWith("-")) -minor else minor, currency)
}

private fun groupRows(lines: List<OcrLine>): List<List<OcrLine>> {
    val rows = mutableListOf<MutableList<OcrLine>>()
    for (line in lines.sortedBy { it.top }) {
        val row =
            rows.lastOrNull()?.takeIf { row ->
                val anchor = row.first()
                val centerDistance = kotlin.math.abs((line.top + line.bottom) - (anchor.top + anchor.bottom)) / 2
                centerDistance < 0.5f * minOf(line.bottom - line.top, anchor.bottom - anchor.top)
            }
        if (row != null) row += line else rows += mutableListOf(line)
    }
    return rows.map { row -> row.sortedBy { it.left } }
}

private val leadingQuantity = Regex("^\\d+\\s*[xX]?\\s*(?=\\p{L})")

/** Extracts line items and the total from OCR lines of a receipt printed in [currency]. */
fun parseReceipt(
    lines: List<OcrLine>,
    currency: Currency,
): ParsedReceipt {
    val minLeft = lines.minOfOrNull { it.left } ?: 0f
    val maxRight = lines.maxOfOrNull { it.right } ?: 0f
    val priceColumn = minLeft + 0.5f * (maxRight - minLeft)
    val rows =
        groupRows(lines).map { cells ->
            val lastWordCell = cells.indexOfLast { cell -> cell.text.count { it.isLetter() } >= 2 }
            val amountIndex =
                cells.indexOfLast { it.right > priceColumn && parseAmount(it.text, currency) != null }
                    .takeIf { it > lastWordCell } ?: -1
            val amount = cells.getOrNull(amountIndex)?.let { parseAmount(it.text, currency) }
            val label = cells.filterIndexed { i, _ -> i != amountIndex }.joinToString(" ") { it.text }.trim()
            Row(label, amount)
        }

    val items = mutableListOf<ReceiptItem>()
    var pendingLabel: String? = null
    var subtotal: Money? = null
    for (row in rows) {
        if (row.kind != RowKind.ITEM) {
            if (row.kind == RowKind.SUBTOTAL && row.amount != null) subtotal = row.amount
            if (row.kind == RowKind.SUBTOTAL || row.kind == RowKind.TOTAL) break
            continue
        }
        val hasText = row.label.any { it.isLetter() }
        if (row.amount == null) {
            if (hasText) pendingLabel = row.label
            continue
        }
        if (row.amount.isZero) continue
        if (items.isNotEmpty() && row.amount == items.fold(Money.zero(currency)) { a, i -> a + i.price }) {
            subtotal = row.amount
            break
        }
        val label = (if (hasText) row.label else pendingLabel.orEmpty()).replace(leadingQuantity, "")
        items += ReceiptItem(label, row.amount)
        pendingLabel = null
    }

    val totalRow = rows.indexOfFirst { it.kind == RowKind.TOTAL && it.amount?.isPositive == true }
    val payment = rows.indexOfFirst { it.kind == RowKind.PAYMENT }.takeIf { it >= 0 } ?: rows.size
    val total =
        rows.getOrNull(totalRow)?.amount
            ?: rows.take(payment).lastOrNull { it.amount?.isPositive == true }?.amount
            ?: subtotal
    val fees =
        rows
            .take(if (totalRow >= 0) totalRow else payment)
            .filter { it.kind in FEE_KINDS && it.amount?.isZero == false }
            .map { ReceiptItem(it.label, if (it.kind == RowKind.DISCOUNT && it.amount!!.isPositive) -it.amount else it.amount!!) }
    return ParsedReceipt(items, fees, total)
}

private val FEE_KINDS = setOf(RowKind.TAX, RowKind.DISCOUNT, RowKind.ROUNDING)
