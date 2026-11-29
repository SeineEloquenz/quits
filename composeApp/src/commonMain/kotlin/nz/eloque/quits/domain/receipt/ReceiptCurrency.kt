package nz.eloque.quits.domain.receipt

import nz.eloque.quits.domain.Currencies
import nz.eloque.quits.domain.Currency

/**
 * The currency a receipt is printed in, by the platform's currency symbols and codes next to its amounts, or null
 * when unclear. A code counts only on two or more lines, since a word like "PEN" or "CUP" can also be an item.
 */
fun detectCurrency(lines: List<OcrLine>): Currency? {
    val all = Currencies.all
    val symbols =
        all
            .groupBy { Currencies.symbol(it) }
            .filter { (symbol, currencies) -> currencies.size == 1 && symbol != currencies.single().code }
            .map { (symbol, currencies) -> nextToAmount(symbol) to currencies.single() }
    val codes = all.map { nextToAmount(it.code) to it }

    fun hits(markers: List<Pair<Regex, Currency>>) =
        lines.flatMap { line ->
            markers.filter { (marker, _) -> marker.containsMatchIn(line.text) }.map { it.second }
        }.groupingBy { it }.eachCount()
    val counts = hits(symbols).toMutableMap()
    hits(codes).filterValues { it >= 2 }.forEach { (currency, n) -> counts[currency] = (counts[currency] ?: 0) + n }
    val most = counts.values.maxOrNull() ?: return null
    return counts.filterValues { it == most }.keys.singleOrNull()
}

private fun nextToAmount(mark: String): Regex {
    val s = Regex.escape(mark)
    return Regex("(?<!\\p{L})$s\\s?-?\\d|\\d\\s?$s(?!\\p{L})")
}
