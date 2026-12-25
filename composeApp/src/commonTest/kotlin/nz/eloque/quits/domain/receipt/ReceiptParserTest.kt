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
        val phone = receiptRow("Phone", "1,250.000", 0) + receiptRow("Case", "250.500", 1) + receiptRow("Total", "1,500.500", 2)
        val parsed = parseReceipt(phone + receiptRow("Card", "1,500.500", 3), kwd)
        assertEquals(listOf(1_250_000L, 250_500L), parsed.items.map { it.price.minorUnits })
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
    fun keeps_quantities_above_one_in_labels() {
        val lines =
            receiptRow("1x Pierogi", "26,00", 0) + receiptRow("2[REG]Lemoniada", "9,80B", 1) +
                receiptRow("1[REG]BLACK SAKURA", "4,00", 2) +
                receiptRow("1x 1 Pfund Fritten", "6,50", 3) +
                receiptRow("Suma", "46,30", 4) + receiptRow("Karta", "46,30", 5)
        val parsed = parseReceipt(lines, eur)
        assertEquals(
            listOf("Pierogi" to 2_600L, "2× [REG]Lemoniada" to 980L, "[REG]BLACK SAKURA" to 400L, "1 Pfund Fritten" to 650L),
            parsed.items.map { it.label to it.price.minorUnits },
        )
        assertEquals(Money(4_630, eur), parsed.total)
    }

    @Test
    fun reads_a_quantity_printed_below_or_after_the_name() {
        val lines =
            listOf(OcrLine("Bier", ImageBox(0f, 0f, 100f, 20f))) + receiptRow("2 x 3,50", "7,00", 1) +
                receiptRow("Cola 3 x 2,00", "6,00", 2) + receiptRow("500 g Mehl", "1,00", 3) +
                receiptRow("7UP", "2,00", 4) + receiptRow("2394173 Kabel", "3,00", 5) + receiptRow("Summe", "19,00", 6) +
                receiptRow("Karte", "19,00", 7)
        assertEquals(listOf("2× Bier", "3× Cola", "500 g Mehl", "7UP", "2394173 Kabel"), parseReceipt(lines, eur).items.map { it.label })
    }

    @Test
    fun reports_the_lines_it_left_out() {
        val lines =
            receiptRow("Kaffee", "3,40", 0) + receiptRow("Tasse", "0", 1) + receiptRow("Summe", "3,40", 2) + receiptRow("Karte", "3,40", 3)
        val parsed = parseReceipt(lines, eur)
        assertEquals(listOf("Kaffee"), parsed.items.map { it.label })
        assertEquals(listOf("Karte" to 340L), parsed.skipped.map { it.label to it.price.minorUnits })
        assertEquals(90f, parsed.skipped.single().box.top)
    }

    @Test
    fun a_total_that_is_not_printed_has_no_place_on_the_receipt() {
        val lines =
            receiptRow("Kaffee", "3,40", 0) + receiptRow("Kuchen", "4,10", 1) + receiptRow("Zwischensumme", "7,50", 2) +
                receiptRow("Service", "0,75", 3)
        val parsed = parseReceipt(lines, eur)
        assertEquals(Money(825, eur), parsed.total)
        assertEquals(null, parsed.totalBox)
    }

    @Test
    fun cash_and_change_confirm_the_total_above_included_tax() {
        val lines =
            receiptRow("Kaffee", "3,40", 0) + receiptRow("Kuchen", "4,10", 1) + receiptRow("Summe", "7,50", 2) +
                receiptRow("inkl. MwSt 19%", "1,20", 3) + receiptRow("Bar", "10,00", 4) + receiptRow("Rückgeld", "2,50", 5)
        val parsed = parseReceipt(lines, eur)
        assertEquals(Money(750, eur), parsed.total)
        assertEquals(emptyList(), parsed.fees)
    }

    @Test
    fun a_repeated_tax_below_the_total_is_not_change() {
        val lines =
            receiptRow("Soup", "4,95", 0) + receiptRow("Bread", "3,50", 1) + receiptRow("Tea", "2,79", 2) +
                receiptRow("Subtotal", "11,24", 3) + OcrLine("0,79", ImageBox(150f, 120f, 200f, 140f)) + receiptRow("Tax", "12,03", 5) +
                receiptRow("State Tax", "0,79", 6)
        assertEquals(Money(1_203, eur), parseReceipt(lines, eur).total)
    }

    @Test
    fun ignores_a_blank_line() {
        val lines =
            receiptRow("Kaffee", "3,40", 0) + OcrLine(" ", ImageBox(0f, 30f, 40f, 50f)) + receiptRow("Kuchen", "4,10", 2) +
                receiptRow("Summe", "7,50", 3)
        assertEquals(listOf("Kaffee", "Kuchen"), parseReceipt(lines, eur).items.map { it.label })
    }

    @Test
    fun reads_nothing_without_a_positive_amount() {
        assertEquals(ParsedReceipt(emptyList(), emptyList(), null), parseReceipt(emptyList(), eur))
        val refund = parseReceipt(listOf(OcrLine("Rabatt -1,00", ImageBox(0f, 0f, 200f, 20f))), eur)
        assertEquals(null, refund.total)
        assertEquals(emptyList(), refund.items)
    }
}
