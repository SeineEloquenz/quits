package nz.eloque.quits.ui.entry

import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.MemberId
import nz.eloque.quits.domain.receipt.ImageBox
import nz.eloque.quits.domain.receipt.OcrLine
import nz.eloque.quits.domain.receipt.quantityOf
import nz.eloque.quits.domain.receipt.receiptRow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReceiptReviewTest {
    private val a = MemberId("a")
    private val b = MemberId("b")
    private val eur = Currency.of("EUR")
    private val jpy = Currency.of("JPY")

    private val ocr =
        receiptRow("Kaffee", "3,40", 0) + OcrLine("Sahne 0,50", ImageBox(0f, 30f, 150f, 50f)) + receiptRow("Kuchen", "4,10", 2) +
            receiptRow("Summe", "7,50", 3) + receiptRow("Karte", "7,50", 4)

    private val yen =
        receiptRow("Ramen", "1200", 0) + receiptRow("Gyoza", "400", 1) + receiptRow("Total", "1600", 2) + receiptRow("Card", "1600", 3)

    private fun review() = receiptReview(ByteArray(0), ocr, eur, eur)

    private fun form() = EntryFormState(members = listOf(MemberInput(a, "A"), MemberInput(b, "B")), currency = eur)

    @Test
    fun is_ready_once_every_item_has_someone_and_every_amount_reads() {
        val review = review()
        assertEquals(listOf("Kaffee", "Kuchen"), review.lines.map { it.label })
        assertEquals(400f, review.boxes[review.lines.first().id]?.right)
        assertFalse(review.ready)
        val first = review.withPersonToggled(review.lines[0].id, a)
        assertEquals(1, first.unassigned.size)
        val both = first.withPersonToggled(review.lines[1].id, b)
        assertTrue(both.ready)
        val tip = both.withLineAdded(ItemInput("tip", "Tip", "", setOf(a)))
        assertEquals(listOf("tip"), tip.unreadable.map { it.id })
        assertFalse(tip.ready)
    }

    @Test
    fun a_total_added_up_from_the_lines_is_unconfirmed_until_it_is_changed() {
        assertFalse(review().totalUnconfirmed)
        val rows =
            receiptRow("Kaffee", "3,40", 0) + receiptRow("Kuchen", "4,10", 1) + receiptRow("Summe", "7,50", 2) +
                receiptRow("inkl. MwSt", "1,20", 3)
        val computed = receiptReview(ByteArray(0), rows, eur, eur)
        assertEquals("8.70", computed.total)
        assertTrue(computed.totalUnconfirmed)
        assertFalse(computed.copy(total = "7.50").totalUnconfirmed)
    }

    @Test
    fun everyone_fills_the_rest_or_everything() {
        val review = review().let { it.withPersonToggled(it.lines[0].id, a) }
        assertEquals(
            listOf(setOf(a, b), setOf(a, b)),
            review.withEveryone(listOf(a, b), onlyUnassigned = false).lines.map {
                it.participants
            },
        )
        assertEquals(listOf(setOf(a), setOf(a, b)), review.withEveryone(listOf(a, b), onlyUnassigned = true).lines.map { it.participants })
    }

    @Test
    fun a_tap_assigns_the_picked_person_adds_a_skipped_line_for_nobody_or_opens_the_line() {
        val review = review()
        val coffee = review.lines[0].id
        val cream = review.skipped.first { it.label == "Sahne" }.id
        assertEquals(setOf(a), review.tapped(coffee, a)?.lines?.get(0)?.participants)
        assertNull(review.tapped(coffee, null))
        val added = review.tapped(cream, b)!!
        assertEquals(listOf("Kaffee", "Sahne", "Kuchen"), added.lines.map { it.label })
        assertEquals(emptySet(), added.lines[1].participants)
        val removed = added.withoutLine(cream)
        assertEquals(review.lines, removed.lines)
        assertTrue(removed.skipped.any { it.id == cream })
    }

    private fun changed(): ReceiptReview {
        val review = review()
        val cream = review.skipped.first { it.label == "Sahne" }.id
        val cake = review.lines.first { it.label == "Kuchen" }.id
        return review
            .tapped(cream, null)!!
            .withPersonToggled(cream, a)
            .withoutLine(cake)
            .withLine(review.lines.first().id) { it.copy(label = "Cappuccino", amount = "3.60", participants = setOf(b)) }
            .withLineAdded(ItemInput("tip", "Tip", "1.00", setOf(a)))
    }

    @Test
    fun a_currency_with_the_same_decimals_keeps_every_edit() {
        val changed = changed()
        val dollars = changed.inCurrency(Currency.of("USD"))
        assertEquals(Currency.of("USD"), dollars.currency)
        assertEquals(changed.lines, dollars.lines)
        assertEquals(changed.skipped, dollars.skipped)
    }

    @Test
    fun a_currency_with_other_decimals_reads_the_receipt_again() {
        val review = receiptReview(ByteArray(0), yen, eur, null).copy(quarterTurns = 1)
        val read = review.withoutLine(review.lines.first().id).inCurrency(jpy)
        assertFalse(review.keepsAmountsIn(jpy))
        assertEquals(listOf("1200", "400"), read.lines.map { it.amount })
        assertEquals(1, read.quarterTurns)
    }

    @Test
    fun applying_sets_the_currency_then_the_lines_or_only_the_total() {
        val review = review().withEveryone(listOf(a, b), onlyUnassigned = false).inCurrency(Currency.of("USD"))
        val applied = form().withReview(review)
        assertEquals(Currency.of("USD"), applied.currency)
        assertEquals(SplitKind.ITEMIZED, applied.splitKind)
        assertEquals("7.50", applied.amount)
        val totalOnly = form().withSplitKind(SplitKind.ITEMIZED).withReview(review.copy(lines = emptyList()))
        assertEquals(SplitKind.EQUAL, totalOnly.splitKind)
        assertEquals("7.50", totalOnly.amount)
    }

    @Test
    fun the_status_leads_to_what_is_left_to_do() {
        val review = review()
        val (coffee, cake) = review.lines.map { it.id }
        assertEquals(ReviewStatus.Unassigned(2, coffee), review.status)
        val assigned = review.withPersonToggled(coffee, a)
        assertEquals(ReviewStatus.Unassigned(1, cake), assigned.status)
        assertEquals(ReviewStatus.CheckAmounts(1, coffee), assigned.withLine(coffee) { it.copy(amount = "?") }.status)
        assertEquals(ReviewStatus.AllAssigned, assigned.withPersonToggled(cake, b).status)
        val totalOnly = review.copy(lines = emptyList())
        assertEquals(ReviewStatus.TotalOnly, totalOnly.status)
        assertEquals(ReviewStatus.CheckAmounts(1, RECEIPT_TOTAL), totalOnly.copy(total = "?").status)
        assertEquals(RECEIPT_TOTAL, totalOnly.copy(total = "").status.next)
    }

    @Test
    fun a_price_of_zero_has_to_be_checked() {
        val review = review().withEveryone(listOf(a), onlyUnassigned = false)
        val free = review.withLine(review.lines[0].id) { it.copy(amount = "0.00") }
        assertEquals(listOf(free.lines[0].id), free.unreadable.map { it.id })
        assertFalse(free.ready)
    }

    @Test
    fun splitting_a_line_gives_every_piece_its_own_line_and_keeps_the_sum() {
        val rows = receiptRow("3 Bier", "10,00", 0) + receiptRow("Summe", "10,00", 1) + receiptRow("Karte", "10,00", 2)
        val review = receiptReview(ByteArray(0), rows, eur, eur).withEveryone(listOf(a, b), onlyUnassigned = false)
        val beer = review.lines.single()
        assertEquals("3× Bier" to 3, beer.label to quantityOf(beer.label))
        val split = review.withLineSplit(beer.id)
        assertEquals(listOf("3.34", "3.33", "3.33"), split.lines.map { it.amount })
        assertEquals(setOf("Bier"), split.lines.map { it.label }.toSet())
        assertEquals(3, split.unassigned.size)
        assertEquals(3, split.lines.map { it.id }.toSet().size)
        assertEquals(setOf(review.boxes[beer.id]), split.lines.map { split.boxes[it.id] }.toSet())
        assertTrue(split.difference()!!.isZero)
        val refund = review.withLine(beer.id) { it.copy(amount = "-10.00") }.withLineSplit(beer.id)
        assertEquals(listOf("-3.34", "-3.33", "-3.33"), refund.lines.map { it.amount })
    }
}
