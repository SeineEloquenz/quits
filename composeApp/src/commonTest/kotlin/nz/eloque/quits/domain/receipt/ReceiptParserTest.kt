package nz.eloque.quits.domain.receipt

import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.pow10
import kotlin.test.Test
import kotlin.test.assertEquals

class ReceiptParserTest {
    private val idr = Currency.of("IDR")
    private val eur = Currency.of("EUR")
    private val jpy = Currency.of("JPY")

    @Test
    fun parses_amounts_by_currency() {
        assertEquals(Money(24_000, jpy), parseAmount("24.000", jpy))
        assertEquals(Money(24_000, jpy), parseAmount("24,000", jpy))
        assertEquals(Money(111_000, jpy), parseAmount("Rp.111,000", jpy))
        assertEquals(Money(-60_000, jpy), parseAmount("-60.000", jpy))
        assertEquals(null, parseAmount("12.50", jpy))
        assertEquals(Money(1_250, eur), parseAmount("12,50", eur))
        assertEquals(Money(123_450, eur), parseAmount("1.234,50", eur))
        assertEquals(Money(545_500, eur), parseAmount("5.455", eur))
        assertEquals(null, parseAmount("E0.000", eur))
    }

    private fun Money.whole() = minorUnits / pow10(currency.decimalDigits)

    @Test
    fun scores_cord_receipts() {
        val report =
            cordFixtures.map { fixture ->
                val parsed = parseReceipt(fixture.lines, idr)
                val found = parsed.items.map { it.price.whole() }
                val matched = fixture.itemPrices.toMutableList().apply { found.forEach { remove(it) } }
                Triple(fixture, parsed, fixture.itemPrices.size - matched.size)
            }
        report.forEach { (fixture, parsed, hits) ->
            val sum = (parsed.items + parsed.fees).sumOf { it.price.whole() }
            println(
                "${fixture.name}: items $hits/${fixture.itemPrices.size} (found ${parsed.items.size}) " +
                    "total ${if (parsed.total?.whole() == fixture.total) "ok" else "WRONG ${parsed.total?.whole()}"} " +
                    "sum ${if (sum == parsed.total?.whole()) "matches" else "off by ${(parsed.total?.whole() ?: 0) - sum}"} " +
                    parsed.items.joinToString(" | ") { "${it.label}=${it.price.whole()}" } +
                    " || " + parsed.fees.joinToString(" | ") { "${it.label}=${it.price.whole()}" },
            )
        }
        val r1 = report.first { it.first.name == "r1" }.second
        assertEquals(listOf("J.STB PROMO", "Y.B.BAT", "Y.BASO PROM"), r1.items.map { it.label })
        assertEquals(91_000L, r1.total?.whole())
        val r5 = report.first { it.first.name == "r5" }.second
        assertEquals(listOf(2_818L), r5.fees.map { it.price.whole() })
        assertEquals(31_000L, r5.total?.whole())
    }
}
