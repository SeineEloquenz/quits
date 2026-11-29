package nz.eloque.quits.domain.receipt

import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.Money
import kotlin.test.Test
import kotlin.test.assertEquals

class ReceiptParserTest {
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
        assertEquals(Money(1_250, eur), parseAmount("€12,50", eur))
        assertEquals(Money(-30, eur), parseAmount("0,30-", eur))
        assertEquals(Money(123_450, eur), parseAmount("1.234,50", eur))
        assertEquals(Money(545_500, eur), parseAmount("5.455", eur))
        assertEquals(null, parseAmount("E0.000", eur))
        assertEquals(null, parseAmount("1[REG]BLACK", jpy))
        val kwd = Currency.of("KWD")
        assertEquals(Money(1_250, kwd), parseAmount("1.250", kwd))
        assertEquals(Money(12_500, kwd), parseAmount("KWD 12.500", kwd))
    }

    @Test
    fun finds_items_and_total_from_arithmetic_alone() {
        fun line(
            text: String,
            row: Int,
            right: Float = 400f,
        ) = OcrLine(text, ImageBox(right - 10f * text.length, row * 30f, right, row * 30f + 20f))
        val lines =
            listOf(
                line("Kaffee", 0, 100f),
                line("3,40", 0),
                line("Kuchen", 1, 100f),
                line("4,10", 1),
                line("Summe", 2, 100f),
                line("7,50", 2),
                line("Karte", 3, 100f),
                line("7,50", 3),
                line("Netto 6,30", 4, 250f),
                line("MwSt 1,20", 5, 250f),
            )
        val parsed = parseReceipt(lines, eur)
        assertEquals(listOf("Kaffee" to 340L, "Kuchen" to 410L), parsed.items.map { it.label to it.price.minorUnits })
        assertEquals(Money(750, eur), parsed.total)
    }

    @Test
    fun splits_fused_quantity_lines_where_quantity_times_price_matches() {
        fun row(
            label: String,
            amount: String,
            row: Int,
        ) = listOf(
            OcrLine(label, ImageBox(0f, row * 30f, 150f, row * 30f + 20f)),
            OcrLine(
                amount,
                ImageBox(
                    250f,
                    row * 30f,
                    400f,
                    row * 30f + 20f,
                ),
            ),
        )
        val lines =
            row("Pierogi", "1x26,0026,00", 0) + row("2[REG]Lemoniada", "2x4,909,80B", 1) + row("1[REG]BLACK SAKURA", "4,00", 2) +
                row("Suma", "39,80", 3) + row("Karta", "39,80", 4)
        val parsed = parseReceipt(lines, eur)
        assertEquals(
            listOf("Pierogi" to 2_600L, "[REG]Lemoniada" to 980L, "[REG]BLACK SAKURA" to 400L),
            parsed.items.map { it.label to it.price.minorUnits },
        )
        assertEquals(Money(3_980, eur), parsed.total)
    }

    @Test
    fun reports_the_lines_it_left_out() {
        fun row(
            label: String,
            amount: String,
            row: Int,
        ) = listOf(
            OcrLine(label, ImageBox(0f, row * 30f, 150f, row * 30f + 20f)),
            OcrLine(
                amount,
                ImageBox(
                    250f,
                    row * 30f,
                    400f,
                    row * 30f + 20f,
                ),
            ),
        )
        val lines = row("Kaffee", "3,40", 0) + row("Sahne", "0", 1) + row("Summe", "3,40", 2) + row("Karte", "3,40", 3)
        val parsed = parseReceipt(lines, eur)
        assertEquals(listOf("Kaffee"), parsed.items.map { it.label })
        assertEquals(listOf("Sahne" to 0L, "Karte" to 340L), parsed.skipped.map { it.label to it.price.minorUnits })
        assertEquals(30f, parsed.skipped.first().box?.top)
    }

    @Test
    fun reads_nothing_without_a_positive_amount() {
        assertEquals(ParsedReceipt(emptyList(), emptyList(), null), parseReceipt(emptyList(), eur))
        val refund = parseReceipt(listOf(OcrLine("Rabatt -1,00", ImageBox(0f, 0f, 200f, 20f))), eur)
        assertEquals(null, refund.total)
        assertEquals(emptyList(), refund.items)
    }
}
