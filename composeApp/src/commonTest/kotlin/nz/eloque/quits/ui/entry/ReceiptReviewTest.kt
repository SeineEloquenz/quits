package nz.eloque.quits.ui.entry

import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.MemberId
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
        receiptRow("Kaffee", "3,40", 0) + receiptRow("Sahne", "0", 1) + receiptRow("Kuchen", "4,10", 2) +
            receiptRow("Summe", "7,50", 3) + receiptRow("Karte", "7,50", 4)

    private val yen =
        receiptRow("Ramen", "1200", 0) + receiptRow("Gyoza", "400", 1) + receiptRow("Total", "1600", 2) + receiptRow("Card", "1600", 3)

    private fun review() = receiptReview(ByteArray(0), ocr, eur, eur)

    private fun form() = EntryFormState(members = listOf(MemberInput(a, "A"), MemberInput(b, "B")), currency = eur)

    @Test
    fun is_ready_once_every_item_has_someone_and_every_amount_reads() {
        val review = review()
        assertEquals(listOf("Kaffee", "Kuchen"), review.lines.map { it.label })
        assertEquals(400f, review.lines.first().box?.right)
        assertFalse(review.ready)
        val first = review.withPersonToggled(review.lines[0].id, a)
        assertEquals(1, first.unassigned.size)
        val both = first.withPersonToggled(review.lines[1].id, b)
        assertTrue(both.ready)
        val tip = both.withLineAdded(ReviewLine("tip", "Tip", "", fee = false, people = setOf(a)))
        assertEquals(listOf("tip"), tip.unreadable.map { it.id })
        assertFalse(tip.ready)
    }

    @Test
    fun a_free_item_needs_nobody() {
        val review = review().withEveryone(listOf(a), onlyUnassigned = false)
        val cream = review.skipped.first { it.label == "Sahne" }.id
        assertTrue(review.tapped(cream, null)!!.ready)
    }

    @Test
    fun everyone_fills_the_rest_or_everything() {
        val review = review().let { it.withPersonToggled(it.lines[0].id, a) }
        assertEquals(listOf(setOf(a, b), setOf(a, b)), review.withEveryone(listOf(a, b), onlyUnassigned = false).lines.map { it.people })
        assertEquals(listOf(setOf(a), setOf(a, b)), review.withEveryone(listOf(a, b), onlyUnassigned = true).lines.map { it.people })
    }

    @Test
    fun a_tap_assigns_the_picked_person_adds_a_skipped_line_for_nobody_or_opens_the_line() {
        val review = review()
        val coffee = review.lines[0].id
        val cream = review.skipped.first { it.label == "Sahne" }.id
        assertEquals(setOf(a), review.tapped(coffee, a)?.lines?.get(0)?.people)
        assertNull(review.tapped(coffee, null))
        val added = review.tapped(cream, b)!!
        assertEquals(listOf("Kaffee", "Sahne", "Kuchen"), added.lines.map { it.label })
        assertEquals(emptySet(), added.lines[1].people)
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
            .withLine(review.lines.first().id) { it.copy(label = "Cappuccino", amount = "3.60", people = setOf(b)) }
            .withLineAdded(ReviewLine("tip", "Tip", "1.00", fee = false, people = setOf(a)))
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
    fun a_currency_with_other_decimals_reads_again_and_keeps_lines_names_and_people() {
        val back = changed().inCurrency(jpy).inCurrency(eur)
        assertEquals(listOf("Cappuccino", "Sahne", "Tip"), back.lines.map { it.label })
        assertEquals(listOf(setOf(b), setOf(a), setOf(a)), back.lines.map { it.people })
        assertEquals("4.10", back.skipped.first { it.label == "Kuchen" }.amount)
    }

    @Test
    fun a_removed_line_takes_the_amount_read_in_the_new_currency() {
        val review = receiptReview(ByteArray(0), yen, eur, null)
        val gyoza = review.lines.first { it.label == "Gyoza" }.id
        val read = review.withoutLine(gyoza).inCurrency(jpy)
        assertEquals("400", read.skipped.first { it.label == "Gyoza" }.amount)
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
    fun reopening_keeps_boxes_the_printed_total_and_returns_dropped_lines_to_the_photo() {
        val review = review()
        val cream = review.skipped.first { it.label == "Sahne" }.id
        val applied =
            review.tapped(cream, null)!!.withoutLine(review.lines[1].id).withEveryone(listOf(a, b), onlyUnassigned = false)
        val form = form().withReview(applied)
        val reopened = applied.reopened(form.items).inCurrency(form.currency)
        assertEquals(listOf("Kaffee"), reopened.lines.map { it.label })
        assertTrue(reopened.lines.all { it.box != null && it.people == setOf(a, b) })
        assertTrue(reopened.skipped.any { it.id == cream })
        assertEquals("7.50", reopened.total)
        assertFalse(reopened.difference()!!.isZero)
    }

    @Test
    fun reopening_after_the_expense_changed_currency_reads_the_amounts_again() {
        val applied = receiptReview(ByteArray(0), yen, jpy, jpy).withEveryone(listOf(a), onlyUnassigned = false)
        val form = form().withReview(applied).withCurrency(eur)
        val reopened = applied.reopened(form.items).inCurrency(form.currency)
        assertTrue(reopened.ready)
        assertEquals(listOf(setOf(a), setOf(a)), reopened.lines.map { it.people })
    }

    @Test
    fun a_switch_to_other_decimals_keeps_the_fee_toggle() {
        val review = receiptReview(ByteArray(0), yen, jpy, jpy)
        val gyoza = review.lines.first { it.label == "Gyoza" }.id
        val euros = review.withLine(gyoza) { it.copy(fee = true) }.inCurrency(eur)
        assertTrue(euros.lines.first { it.label == "Gyoza" }.fee)
    }

    @Test
    fun a_receipt_with_only_free_items_applies_its_total() {
        val bag = review().copy(lines = listOf(ReviewLine("bag", "Bag", "0.00", fee = false)), total = "16.00")
        assertFalse(bag.itemized)
        assertTrue(bag.ready)
        assertEquals("16.00", form().withReview(bag).amount)
    }
}
