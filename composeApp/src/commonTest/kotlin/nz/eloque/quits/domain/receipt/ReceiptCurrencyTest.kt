package nz.eloque.quits.domain.receipt

import nz.eloque.quits.domain.Currencies
import nz.eloque.quits.domain.Currency
import kotlin.test.Test
import kotlin.test.assertEquals

class ReceiptCurrencyTest {
    private fun detect(vararg texts: String) = detectCurrency(texts.map { OcrLine(it, 0f, 0f, 1f, 1f) })

    private fun symbol(code: String) = Currencies.symbol(Currency.of(code))

    @Test
    fun reads_the_platform_symbol_next_to_an_amount() {
        assertEquals(Currency.of("EUR"), detect("Summe 12,50 ${symbol("EUR")}"))
        assertEquals(Currency.of("GBP"), detect("Total ${symbol("GBP")}12.50"))
        assertEquals(Currency.of("JPY"), detect("Total ${symbol("JPY")}1200"))
    }

    @Test
    fun reads_a_code_printed_next_to_amounts_on_several_lines() {
        assertEquals(Currency.of("EUR"), detect("SUMME EUR 12,50", "KARTE EUR 12,50"))
        assertEquals(Currency.of("IDR"), detect("TOTAL 205.590 IDR", "DEBIT 205.590 IDR"))
        assertEquals(null, detect("BALL PEN 1.99", "Total 1.99"))
    }

    @Test
    fun ignores_symbols_away_from_amounts() {
        assertEquals(null, detect("TRY OUR NEW APP", "Total 12.50"))
        assertEquals(null, detect("Kaffee 3,40", "Summe 3,40"))
    }

    @Test
    fun leaves_a_tie_to_the_user() {
        assertEquals(null, detect("12,50 ${symbol("EUR")}", "${symbol("GBP")}10.00"))
        assertEquals(Currency.of("EUR"), detect("12,50 ${symbol("EUR")}", "Total 12,50 ${symbol("EUR")}", "${symbol("GBP")}10.00"))
    }
}
