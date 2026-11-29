package nz.eloque.quits.domain.receipt

import nz.eloque.quits.domain.Currency

/** The currency a receipt is printed in, by its symbols and codes, or null when it shows none or several equally often. */
fun detectCurrency(lines: List<OcrLine>): Currency? {
    val counts =
        lines
            .flatMap { line -> MARKERS.filter { (marker, _) -> marker.containsMatchIn(line.text) }.map { it.second } }
            .groupingBy { it }
            .eachCount()
    val most = counts.values.maxOrNull() ?: return null
    return counts.filterValues { it == most }.keys.singleOrNull()?.let { Currency.of(it) }
}

private val CODES =
    "AED AUD BRL CAD CHF CNY CZK DKK EUR GBP HKD HUF IDR ILS INR JPY KRW MXN MYR NOK NZD PHP PLN SEK SGD THB TRY TWD USD VND ZAR".split(' ')

private fun word(marker: String) = Regex("(?<![\\p{L}])$marker")

// A bare "$" or "kr" is left out because too many currencies print it.
private val MARKERS: List<Pair<Regex, String>> =
    CODES.map { Regex("(?<![\\p{L}])$it(?![\\p{L}])") to it } +
        listOf(
            Regex("€") to "EUR",
            Regex("£") to "GBP",
            Regex("₹") to "INR",
            Regex("₩") to "KRW",
            Regex("₫") to "VND",
            Regex("₱") to "PHP",
            Regex("฿") to "THB",
            Regex("₺") to "TRY",
            Regex("₪") to "ILS",
            Regex("円") to "JPY",
            Regex("zł") to "PLN",
            Regex("Kč") to "CZK",
            word("Rp\\.?\\s?\\d") to "IDR",
            word("RM\\s?\\d") to "MYR",
            word("Ft(?![\\p{L}])") to "HUF",
            word("Fr\\.\\s?\\d") to "CHF",
            word("US\\$") to "USD",
            word("R\\$") to "BRL",
            word("S\\$") to "SGD",
            word("HK\\$") to "HKD",
            word("A\\$") to "AUD",
            word("NZ\\$") to "NZD",
            word("C\\$") to "CAD",
        )
