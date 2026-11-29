package nz.eloque.quits.domain.receipt

import nz.eloque.quits.domain.Currencies
import nz.eloque.quits.domain.Currency

/** The currency a receipt is printed in, by the platform's currency symbols next to its amounts, or null when unclear. */
fun detectCurrency(lines: List<OcrLine>): Currency? {
    val counts =
        lines
            .flatMap { line -> markers.filter { (marker, _) -> marker.containsMatchIn(line.text) }.map { it.second } }
            .groupingBy { it }
            .eachCount()
    val most = counts.values.maxOrNull() ?: return null
    return counts.filterValues { it == most }.keys.singleOrNull()
}

private val markers: List<Pair<Regex, Currency>> by lazy {
    Currencies.all
        .groupBy { Currencies.symbol(it) }
        .filterValues { it.size == 1 }
        .map { (symbol, currencies) ->
            val s = Regex.escape(symbol)
            Regex("(?<!\\p{L})$s\\s?-?\\d|\\d\\s?$s(?!\\p{L})") to currencies.single()
        }
}
