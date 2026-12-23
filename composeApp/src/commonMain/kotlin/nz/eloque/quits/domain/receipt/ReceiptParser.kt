package nz.eloque.quits.domain.receipt

import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.pow10
import kotlin.math.abs

/** A rectangle in image pixels. */
data class ImageBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/** One recognized text line with its axis-aligned bounding [box]. */
data class OcrLine(
    val text: String,
    val box: ImageBox,
)

data class ReceiptItem(
    val label: String,
    val price: Money,
    val box: ImageBox,
)

/** A receipt's [items], the tax, service, discount and rounding [fees] on top of them, and its [total]. */
data class ParsedReceipt(
    val items: List<ReceiptItem>,
    val fees: List<ReceiptItem>,
    val total: Money?,
    val totalBox: ImageBox? = null,
    /** Lines ending in an amount that the reading left out, such as subtotals and payments. */
    val skipped: List<ReceiptItem> = emptyList(),
)

/** Score for a subtotal that the items add up to, against 2 per explained item or fee. */
private const val SUBTOTAL_BONUS = 6.0

/** Score for a total printed again further down. */
private const val CONFIRMATION_BONUS = 3.0

/** Penalty per unexplained row between the last item or subtotal and the total. */
private const val GAP_PENALTY = 0.1

/** How far an amount may sit from a price column, in median line heights. */
private const val ALIGNMENT = 2.0f

/** Most fee rows between a subtotal and the total. */
private const val MAX_FEES = 4

/** Largest share of the subtotal one fee may be when the total has to be computed. */
private const val UNREAD_FEE_SHARE = 0.2

/** Fewest aligned amounts that make a price column. */
private const val COLUMN_SIZE = 3

/** Reads a receipt by finding the column of amounts that adds up to its total, without keywords. */
fun parseReceipt(
    lines: List<OcrLine>,
    currency: Currency,
): ParsedReceipt {
    val rows = groupRows(lines)
    val style = Style.of(rows.flatMap { row -> row.tokens.map { it.text } }, currency)
    rows.forEach { row -> row.amounts = row.tokens.mapNotNull { token -> token.amount(currency, style) } }
    val layout = Layout(rows.filter { it.amounts.isNotEmpty() })
    if (layout.rows.isEmpty()) return ParsedReceipt(emptyList(), emptyList(), null)
    val columns = layout.rows.indices.flatMap { t -> listOf(layout.column(t)) + layout.priceColumns.map { layout.column(t, it) } }
    val fallback = fallbackReading(layout)
    val reading =
        columns.mapNotNull { bestReading(it) }.maxByOrNull { it.score() }
            ?: fallback
    val chosen = if (reading.trivial && (fallback.totalValue ?: 0) > (reading.totalValue ?: 0)) fallback else reading
    return chosen.unlessTrivial().withUnreadTotal(layout).toReceipt(rows)
}

private class Token(
    val text: String,
    val left: Float,
    val right: Float,
)

private class Row(
    val cells: List<OcrLine>,
) {
    val box = ImageBox(cells.minOf { it.box.left }, cells.minOf { it.box.top }, cells.maxOf { it.box.right }, cells.maxOf { it.box.bottom })
    val tokens: List<Token> = cells.flatMap { tokenize(it) }
    var amounts: List<PricedToken> = emptyList()
}

private class PricedToken(
    val token: Token,
    val money: Money,
)

private class PriceRow(
    val row: Row,
    val amount: PricedToken,
) {
    val value: Long get() = amount.money.minorUnits
}

/** Splits [line] at spaces, joining pieces OCR split inside a number ("11 ,40"), and spreads its width over the pieces by length. */
private fun tokenize(line: OcrLine): List<Token> {
    val raw = line.text.split(' ').filter { it.isNotEmpty() }
    val merged = mutableListOf<String>()
    for (piece in raw) {
        val last = merged.lastOrNull()
        if (last != null && last.last().isDigit() && SPLIT_DECIMAL.matches(piece)) {
            merged[merged.lastIndex] = last + piece
        } else {
            merged += piece
        }
    }
    val total = line.text.length.coerceAtLeast(1)
    val width = line.box.right - line.box.left
    var cursor = 0
    return merged.map { text ->
        val start = line.text.indexOf(text.first(), cursor).coerceAtLeast(cursor)
        val end = (start + text.length).coerceAtMost(total)
        cursor = end
        Token(text, line.box.left + width * start / total, line.box.left + width * end / total)
    }
}

private val SPLIT_DECIMAL = Regex("^[.,]\\d{2}\\S*$")
private val DECIMAL_MARK = Regex("\\d([.,])\\d{2}(?!\\d)")

/** The [decimal] mark a receipt prints before its [fraction] digits, or null when it prints whole numbers. */
private class Style(
    val decimal: Char?,
    val fraction: Int,
) {
    private val grouping =
        if (decimal == ',') {
            "[.']"
        } else if (decimal == '.') {
            "[,']"
        } else {
            "[.,']"
        }
    val number =
        Regex(
            "^(-?)(\\d{1,3}(?:$grouping\\d{3})+|\\d+)" +
                when {
                    decimal == null -> "()()"
                    fraction == 3 -> "(?:\\$decimal(\\d{3}))?()"
                    else -> "(?:[.,](\\d{2})|\\$decimal(\\d{2})\\d)?"
                } + "(-?)$",
        )

    companion object {
        fun of(
            texts: List<String>,
            currency: Currency,
        ): Style {
            fun counts(pattern: Regex) =
                texts.flatMap { text -> pattern.findAll(text).map { it.groupValues[1][0] } }.groupingBy { it }.eachCount()
            // With three fraction digits, the mark before the last three digits is the decimal point, as in 1,250.500 dinar.
            if (currency.decimalDigits == 3) return Style(counts(FRACTION_MARK).maxByOrNull { it.value }?.key, 3)
            val thousands = counts(THOUSANDS_MARK)
            val decimals = counts(DECIMAL_MARK)
            return Style(
                listOf('.', ',')
                    .map { it to (decimals[it] ?: 0) - (thousands[it] ?: 0) }
                    .filter { it.second > 0 }
                    .maxByOrNull { it.second }
                    ?.first,
                2,
            )
        }
    }
}

private val THOUSANDS_MARK = Regex("\\d([.,])\\d{3}(?!\\d)")
private val FRACTION_MARK = Regex("\\d([.,])\\d{3}(?![\\d.,'])")

/** The amount a token denotes in [currency], ignoring currency symbols and tax class marks. */
private fun Token.amount(
    currency: Currency,
    style: Style,
): PricedToken? {
    val trimmed = text.trim()
    val core = trimmed.trimStart { !it.isDigit() && it != '-' }.trimEnd { !it.isDigit() && it != '-' }
    if (trimmed.count { it.isLetter() } - core.count { it.isLetter() } > MAX_AFFIX_LETTERS) return null
    val minor = minorUnits(core, currency, style) ?: return null
    return PricedToken(this, Money(minor, currency))
}

private fun minorUnits(
    core: String,
    currency: Currency,
    style: Style,
): Long? {
    val match = style.number.matchEntire(core) ?: return null
    val (lead, whole, exact, glued, trail) = match.destructured
    val cents = exact.ifEmpty { glued }
    if (style.decimal != null && cents.isEmpty() && whole.all { it.isDigit() }) return null
    val wholeUnits = whole.filter { it.isDigit() }.toLongOrNull() ?: return null
    val minor =
        when {
            cents.isNotEmpty() && cents.length == currency.decimalDigits -> wholeUnits * pow10(currency.decimalDigits) + cents.toLong()
            cents.isNotEmpty() -> return null
            else -> wholeUnits * pow10(currency.decimalDigits)
        }
    if (minor == 0L) return null
    return if (lead == "-" || trail == "-") -minor else minor
}

// Currency codes and tax letters. A longer word glued to a number, as in "1[REG]BLACK", makes it part of a label.
private const val MAX_AFFIX_LETTERS = 3

/** Groups lines whose vertical extents mostly overlap, ordered top to bottom and left to right. */
private fun groupRows(lines: List<OcrLine>): List<Row> {
    val rows = mutableListOf<MutableList<OcrLine>>()
    for (line in lines.sortedBy { (it.box.top + it.box.bottom) / 2 }) {
        val row = rows.lastOrNull()
        val anchor = row?.first()
        val overlap = anchor?.let { minOf(it.box.bottom, line.box.bottom) - maxOf(it.box.top, line.box.top) } ?: 0f
        val smaller = anchor?.let { minOf(it.box.bottom - it.box.top, line.box.bottom - line.box.top) } ?: 0f
        if (row != null && overlap > 0.5f * smaller) row += line else rows += mutableListOf(line)
    }
    return rows.map { cells -> Row(cells.sortedBy { it.box.left }) }
}

private val Row.rightmostValue: Long get() = amounts.maxBy { it.token.right }.money.minorUnits

/** The amount rows of a receipt. */
private class Layout(
    val rows: List<Row>,
) {
    private val tolerance = ALIGNMENT * (rows.map { it.box.bottom - it.box.top }.sorted().getOrNull(rows.size / 2) ?: 0f)

    /** Right edges that enough amounts align to, as price columns. */
    val priceColumns: List<Float> =
        rows
            .map { row -> row.amounts.maxOf { it.token.right } }
            .sorted()
            .fold(mutableListOf<MutableList<Float>>()) { clusters, edge ->
                if (clusters.lastOrNull()?.let { edge - it.last() <= tolerance } ==
                    true
                ) {
                    clusters.last() += edge
                } else {
                    clusters += mutableListOf(edge)
                }
                clusters
            }.filter { it.size >= COLUMN_SIZE }
            .map { it.average().toFloat() }

    /** The amounts above row [t] aligned with its rightmost amount or with [column], ending with that amount. */
    fun column(
        t: Int,
        column: Float? = null,
    ): Column {
        val anchor = rows[t]
        val total = anchor.amounts.maxBy { it.token.right }
        val x = column ?: total.token.right
        val aligned =
            rows.subList(0, t).mapNotNull { row ->
                row.amounts
                    .filter { abs(it.token.right - x) <= tolerance }
                    .minByOrNull { abs(it.token.right - x) }
                    ?.let { PriceRow(row, it) }
            }
        val paidAgain = rows.drop(t + 1).any { row -> row.amounts.any { it.money == total.money } }
        val printedBefore = rows.subList(0, t).filter { row -> row.amounts.any { it.money == total.money } }
        return Column(aligned + PriceRow(anchor, total), paidAgain, printedBefore)
    }

    /** Rightmost amounts of all rows, for when no column adds up. */
    fun rightmost(): List<PriceRow> = rows.map { row -> PriceRow(row, row.amounts.maxBy { it.token.right }) }
}

/** Price rows ending with a candidate total, and whether that total is printed again below. */
private class Column(
    val priced: List<PriceRow>,
    val paidAgain: Boolean,
    /** Rows above the total that print the same amount, which a reading must explain as items. */
    val printedBefore: List<Row>,
)

/** Indices into the price rows of the items, an optional subtotal, the fees and the total. */
private class Reading(
    val priced: List<PriceRow>,
    val items: IntRange,
    val subtotal: Int?,
    val fees: List<Int>,
    val total: Int?,
    val paidAgain: Boolean,
    /** A total computed from the subtotal and fees when the printed one is unreadable. */
    val computedTotal: Long? = null,
) {
    fun value(i: Int) = priced[i].value

    val totalValue: Long? get() = computedTotal ?: total?.let { value(it) }

    fun score(): Double {
        val t = total ?: return 0.0
        val gap = t - (subtotal ?: items.last)
        return (items.count() + fees.size) * 2.0 + (if (subtotal != null) SUBTOTAL_BONUS else 0.0) +
            (if (paidAgain) CONFIRMATION_BONUS else 0.0) - gap * GAP_PENALTY
    }

    val trivial: Boolean get() = items.count() == 1 && subtotal == null && fees.isEmpty()
}

/** The highest-scoring reading of [column] whose items, subtotal and fees add up exactly to its total. */
private fun bestReading(column: Column): Reading? {
    val priced = column.priced
    val value = { i: Int -> priced[i].value }
    val t = priced.lastIndex
    val total = value(t)
    if (total <= 0) return null
    var best: Reading? = null

    fun consider(reading: Reading) {
        val itemRows = reading.items.map { priced[it].row }.toSet()
        if (column.printedBefore.any { it !in itemRows }) return
        if (best.let { it == null || reading.score() > it.score() }) best = reading
    }
    for (end in 0 until t) {
        itemsSummingTo(end, total, value)?.let { start ->
            consider(Reading(priced, start..end, null, emptyList(), t, column.paidAgain))
        }
    }
    for (s in 1 until t) {
        val fees = (s + 1 until t).toList()
        if (fees.size > MAX_FEES || value(s) <= 0 || value(s) + fees.sumOf(value) != total) continue
        // Tax, service and discounts are a fraction of the subtotal. Larger "fees" are other totals or cash.
        if (fees.any { abs(value(it)) > value(s) }) continue
        itemsSummingTo(s - 1, value(s), value)?.let { start ->
            consider(Reading(priced, start until s, s, fees, t, column.paidAgain))
        }
    }
    return best
}

/** The first index of the longest run ending at [end] that sums to [target], or null. */
private fun itemsSummingTo(
    end: Int,
    target: Long,
    value: (Int) -> Long,
): Int? {
    var sum = 0L
    var start: Int? = null
    for (i in end downTo 0) {
        sum += value(i)
        if (sum == target) start = i
    }
    return start
}

/** A best guess when no reading adds up, taking the most often printed amount as the total. */
private fun fallbackReading(layout: Layout): Reading {
    val total =
        layout
            .rightmost()
            .filter { it.value > 0 }
            .groupBy { it.value }
            .maxWithOrNull(compareBy<Map.Entry<Long, List<PriceRow>>> { it.value.size }.thenBy { it.key })
            ?.key ?: return Reading(layout.rightmost(), IntRange.EMPTY, null, emptyList(), null, paidAgain = false)
    val t = layout.rows.indexOfFirst { row -> row.amounts.maxBy { it.token.right }.money.minorUnits == total }
    val column = layout.column(t)
    val last = column.priced.lastIndex
    return Reading(column.priced, if (last > 0) 0 until last else 0..0, null, emptyList(), last, column.paidAgain)
}

private fun Reading.toReceipt(rows: List<Row>): ParsedReceipt {
    val currency = priced.first().amount.money.currency

    fun item(i: Int) = ReceiptItem(labelOf(i, rows), Money(value(i), currency), priced[i].row.box)
    val items = items.map(::item)
    val fees = fees.map(::item)
    val totalBox = total?.takeIf { computedTotal == null }?.let { priced[it].row.box }
    val used = (this.items + this.fees + listOfNotNull(total)).map { priced[it].row }.toSet()
    val skipped =
        rows
            .filter { it !in used }
            .mapNotNull { row ->
                val last = row.tokens.last()
                row.amounts.firstOrNull { it.token === last }?.let { ReceiptItem(Label.of(row).toString(), it.money, row.box) }
            }
    return ParsedReceipt(items, fees, totalValue?.let { Money(it, currency) }, totalBox, skipped)
}

/** The label of price row [i], with the name from the nearest unpriced line above when the row is only numbers. */
private fun Reading.labelOf(
    i: Int,
    rows: List<Row>,
): String {
    val row = priced[i].row
    val own = Label.of(row)
    if (own.named) return own.toString()
    val pricedRows = priced.map { it.row }.toSet()
    val index = rows.indexOf(row)
    val above =
        (index - 1 downTo maxOf(0, index - 2))
            .map { rows[it] }
            .filter { it !in pricedRows }
            .map { Label.of(it) }
            .firstOrNull { it.named } ?: return own.toString()
    return Label(above.name, maxOf(own.quantity, above.quantity)).toString()
}

/** A line's name and how many pieces it stands for, written like "3× Beer". */
private class Label(
    val name: String,
    val quantity: Int,
) {
    val named = name.any { it.isLetter() }

    override fun toString() = if (quantity > 1 && named) "$quantity× $name" else name

    companion object {
        fun of(row: Row): Label {
            val text = row.tokens.filter { token -> row.amounts.none { it.token === token } }.joinToString(" ") { it.text }
            val match = LEADING_QUANTITY.find(text) ?: TRAILING_QUANTITY.find(text) ?: return Label(text.trim(), 1)
            val quantity = match.groupValues.drop(1).first { it.isNotEmpty() }.toIntOrNull() ?: Int.MAX_VALUE
            val name = text.removeRange(match.range).trim()
            return when {
                quantity <= MAX_QUANTITY -> Label(name, quantity)
                quantity <= MAX_WEIGHT -> Label(text.trim(), 1)
                else -> Label(name, 1)
            }
        }
    }
}

/** How many pieces a line [label] like "3× Beer" stands for. */
fun quantityOf(label: String): Int = QUANTITY_LABEL.find(label)?.groupValues?.get(1)?.toInt() ?: 1

fun withoutQuantity(label: String): String = label.replace(QUANTITY_LABEL, "")

private val QUANTITY_LABEL = Regex("^(\\d{1,2})× ")

private const val MAX_QUANTITY = 20

// As in "500 g". Longer numbers in front of a name are article numbers.
private const val MAX_WEIGHT = 999
private val LEADING_QUANTITY = Regex("^(\\d+)\\s*[xX×](?![\\p{L}])\\s*|^(\\d+)\\s+(?=\\p{L})|^(\\d+)\\s*(?=[\\[(])|^(1)(?=\\p{L})")
private val TRAILING_QUANTITY = Regex("\\s(\\d+)\\s*[xX×]$")

/** Parses a printed amount in [currency], or null if [text] isn't one. */
internal fun parseAmount(
    text: String,
    currency: Currency,
): Money? = Token(text, 0f, 0f).amount(currency, Style.of(listOf(text), currency))?.money

/** Replaces a single item equal to the total with the prices above it, left unbalanced for the user to check. */
private fun Reading.unlessTrivial(): Reading {
    val above = items.first
    if (!trivial || (0 until above).count { priced[it].value > 0 } < 2) return this
    return Reading(priced, 0 until above, null, emptyList(), total, paidAgain)
}

/** Treats items summing to an amount printed only once as a subtotal, with the small amounts below as fees. */
private fun Reading.withUnreadTotal(layout: Layout): Reading {
    val t = total ?: return this
    if (items.count() < 2 || subtotal != null || fees.isNotEmpty() || paidAgain || computedTotal != null) return this
    val value = value(t)
    val below =
        layout.rows
            .drop(layout.rows.indexOf(priced[t].row) + 1)
            .take(MAX_FEES)
            .takeWhile { row -> row.rightmostValue.let { it != 0L && abs(it) < value * UNREAD_FEE_SHARE } }
            .map { row -> PriceRow(row, row.amounts.maxBy { it.token.right }) }
    if (below.isEmpty()) return this
    return Reading(
        priced + below,
        items,
        subtotal = t,
        fees = (priced.size until priced.size + below.size).toList(),
        total = null,
        paidAgain = false,
        computedTotal = value + below.sumOf { it.value },
    )
}
