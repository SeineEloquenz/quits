package nz.eloque.quits.domain.receipt

import nz.eloque.quits.domain.Currencies
import nz.eloque.quits.domain.Currency

/** The currency a receipt is printed in, by the platform's currency symbols and codes next to its amounts, or null when unclear. */
fun detectCurrency(lines: List<OcrLine>): Currency? {
    val markers = markers()
    val counts =
        lines
            .flatMap { line -> markers.filter { (marker, _) -> marker.containsMatchIn(line.text) }.map { it.second } }
            .groupingBy { it }
            .eachCount()
    val most = counts.values.maxOrNull() ?: return null
    return counts.filterValues { it == most }.keys.singleOrNull()
}

private fun markers(): List<Pair<Regex, Currency>> {
    val symbols =
        Currencies.all
            .groupBy { Currencies.symbol(it) }
            .filterValues { it.size == 1 }
            .map { (symbol, currencies) -> symbol to currencies.single() }
    return (symbols + Currencies.all.map { it.code to it }).distinct().map { (mark, currency) ->
        val s = Regex.escape(mark)
        Regex("(?<!\\p{L})$s\\s?-?\\d|\\d\\s?$s(?!\\p{L})") to currency
    }
}
