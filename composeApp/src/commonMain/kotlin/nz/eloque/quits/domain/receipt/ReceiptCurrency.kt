package nz.eloque.quits.domain.receipt

import nz.eloque.quits.domain.Currencies
import nz.eloque.quits.domain.Currency

/**
 * The currency a receipt is printed in, by the platform's currency symbols and codes next to its amounts, or null
 * when unclear or when its total doesn't read in that currency. A code counts only on two or more lines, since a
 * word like "PEN" or "CUP" can also be an item.
 */
fun detectCurrency(lines: List<OcrLine>): Currency? {
    val symbolOf = Currencies.all.associateWith { Currencies.symbol(it) }
    val symbols =
        symbolOf
            .filter { (currency, symbol) ->
                symbol != currency.code && symbolOf.none { (other, s) -> other != currency && s.endsWith(symbol) }
            }.map { (currency, symbol) -> Regex("${before(symbol)}|${after(symbol)}") to currency }
    val codes = Currencies.all.map { Regex("${before(it.code)}|${after(it.code)}\\W*$") to it }

    fun hits(markers: List<Pair<Regex, Currency>>) =
        lines
            .flatMap { line -> markers.filter { (marker, _) -> marker.containsMatchIn(line.text) }.map { it.second } }
            .groupingBy { it }
            .eachCount()
    val counts = hits(symbols).toMutableMap()
    hits(codes).filterValues { it >= 2 }.forEach { (currency, n) -> counts[currency] = (counts[currency] ?: 0) + n }
    val most = counts.values.maxOrNull() ?: return null
    return counts.filterValues { it == most }.keys.singleOrNull()?.takeIf { parseReceipt(lines, it).total != null }
}

private fun before(mark: String) = "(?<!\\p{L})${Regex.escape(mark)}\\s?-?\\d"

private fun after(mark: String) = "\\d\\s?${Regex.escape(mark)}(?!\\p{L})"
