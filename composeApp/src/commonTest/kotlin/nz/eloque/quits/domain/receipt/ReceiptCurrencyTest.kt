package nz.eloque.quits.domain.receipt

import nz.eloque.quits.domain.Currency
import kotlin.test.Test
import kotlin.test.assertEquals

class ReceiptCurrencyTest {
    private fun detect(vararg texts: String) = detectCurrency(texts.map { OcrLine(it, 0f, 0f, 1f, 1f) })

    @Test
    fun reads_symbols_and_codes() {
        assertEquals(Currency.of("IDR"), detect("TOTAL Rp 205.590", "DEBIT 205.590"))
        assertEquals(Currency.of("EUR"), detect("Summe 12,50 €"))
        assertEquals(Currency.of("USD"), detect("Total US$ 12.50"))
        assertEquals(Currency.of("CHF"), detect("Total CHF 12.50"))
    }

    @Test
    fun leaves_unclear_receipts_to_the_user() {
        assertEquals(null, detect("Total $12.50"))
        assertEquals(null, detect("Kaffee 3,40", "Summe 3,40"))
        assertEquals(null, detect("12,50 €", "GBP 10.00"))
        assertEquals(null, detect("RPM 1200", "EUROPA"))
    }

    @Test
    fun takes_the_currency_printed_most() {
        assertEquals(Currency.of("EUR"), detect("12,50 €", "Total EUR 12,50", "USD 13.60"))
    }
}
