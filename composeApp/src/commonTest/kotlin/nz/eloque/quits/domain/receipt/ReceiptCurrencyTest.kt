package nz.eloque.quits.domain.receipt

import nz.eloque.quits.domain.Currencies
import nz.eloque.quits.domain.Currency
import kotlin.test.Test
import kotlin.test.assertEquals

class ReceiptCurrencyTest {
    private fun detect(vararg texts: String) =
        detectCurrency(
            texts.mapIndexed { row, text ->
                OcrLine(
                    text,
                    0f,
                    row * 30f,
                    400f,
                    row * 30f + 20f,
                )
            },
        )

    private fun symbol(code: String) = Currencies.symbol(Currency.of(code))

    @Test
    fun reads_the_platform_symbol_next_to_an_amount() {
        assertEquals(Currency.of("EUR"), detect("Summe 12,50 ${symbol("EUR")}"))
        assertEquals(Currency.of("GBP"), detect("Total ${symbol("GBP")}12.50"))
    }

    @Test
    fun reads_a_code_printed_next_to_amounts_on_several_lines() {
        assertEquals(Currency.of("EUR"), detect("SUMME EUR 12,50", "KARTE EUR 12,50"))
        assertEquals(Currency.of("IDR"), detect("TOTAL 205.590 IDR", "DEBIT 205.590 IDR"))
    }

    @Test
    fun ignores_words_that_are_codes() {
        assertEquals(null, detect("TRY OUR NEW APP", "Total 12.50"))
        assertEquals(null, detect("BALL PEN 1.99", "Total 1.99"))
        assertEquals(null, detect("1 CUP COFFEE 3.50", "1 CUP TEA 2.50", "Total 6.00"))
    }

    @Test
    fun leaves_shared_symbols_to_the_user() {
        assertEquals(null, detect("Total $12.50"))
        assertEquals(null, detect("Total ¥12.50"))
    }

    @Test
    fun leaves_a_currency_the_total_does_not_read_in_to_the_user() {
        assertEquals(null, detect("Noodles 12.50 JPY", "Total 12.50 JPY"))
    }

    @Test
    fun leaves_a_tie_to_the_user() {
        assertEquals(null, detect("12,50 ${symbol("EUR")}", "${symbol("GBP")}10.00"))
        assertEquals(Currency.of("EUR"), detect("12,50 ${symbol("EUR")}", "Total 12,50 ${symbol("EUR")}", "${symbol("GBP")}10.00"))
    }
}
