package nz.eloque.quits.ui.entry

import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.MemberId
import nz.eloque.quits.domain.receipt.OcrLine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReceiptReviewTest {
    private val a = MemberId("a")
    private val b = MemberId("b")

    private fun row(
        label: String,
        amount: String,
        row: Int,
    ) = listOf(OcrLine(label, 0f, row * 30f, 150f, row * 30f + 20f), OcrLine(amount, 250f, row * 30f, 400f, row * 30f + 20f))

    private val ocr =
        row("Kaffee", "3,40", 0) + row("Sahne", "0", 1) + row("Kuchen", "4,10", 2) + row("Summe", "7,50", 3) + row("Karte", "7,50", 4)

    private fun review() = receiptReview(ByteArray(0), ocr, Currency.of("EUR"), Currency.of("EUR"), replacesItems = false)

    @Test
    fun is_ready_once_every_item_has_someone() {
        val review = review()
        assertEquals(listOf("Kaffee", "Kuchen"), review.lines.map { it.label })
        assertEquals(400f, review.lines.first().box?.right)
        assertFalse(review.ready)
        val first = review.withPersonToggled(review.lines[0].id, a)
        assertEquals(1, first.unassigned)
        assertTrue(first.withPersonToggled(review.lines[1].id, b).ready)
        assertTrue(review.withEveryone(listOf(a, b)).lines.all { it.people == setOf(a, b) })
    }

    @Test
    fun another_currency_reads_the_amounts_again_and_keeps_who_had_what() {
        val review = review().withEveryone(listOf(a))
        val dollars = review.inCurrency(Currency.of("USD"))
        assertEquals(Currency.of("USD"), dollars.currency)
        assertEquals(review.lines.map { it.people }, dollars.lines.map { it.people })
    }

    @Test
    fun a_skipped_line_can_be_added_in_place_and_removed_again() {
        val review = review()
        val cream = review.skipped.first { it.label == "Sahne" }
        val added = review.withSkippedAdded(cream.id, a)
        assertEquals(listOf("Kaffee", "Sahne", "Kuchen"), added.lines.map { it.label })
        assertEquals(setOf(a), added.lines[1].people)
        val removed = added.withoutLine(cream.id)
        assertEquals(review.lines, removed.lines)
        assertTrue(removed.skipped.any { it.id == cream.id && it.people.isEmpty() })
    }

    @Test
    fun another_currency_keeps_what_the_user_changed() {
        val review = review()
        val cream = review.skipped.first { it.label == "Sahne" }
        val cake = review.lines.first { it.label == "Kuchen" }
        val changed =
            review
                .withSkippedAdded(cream.id, a)
                .withoutLine(cake.id)
                .withLine(review.lines.first().id) { it.copy(label = "Cappuccino", people = setOf(b)) }
                .withLineAdded(ReviewLine("tip", "Tip", "1,00", fee = false, people = setOf(a)))
        val dollars = changed.inCurrency(Currency.of("USD"))
        assertEquals(listOf("Cappuccino", "Sahne", "Tip"), dollars.lines.map { it.label })
        assertEquals(listOf(setOf(b), setOf(a), setOf(a)), dollars.lines.map { it.people })
        assertTrue(dollars.skipped.any { it.label == "Kuchen" })
    }

    @Test
    fun reopening_keeps_boxes_and_returns_dropped_lines_to_the_photo() {
        val review = review()
        val cream = review.skipped.first { it.label == "Sahne" }
        val applied = review.withSkippedAdded(cream.id, a).withEveryone(listOf(a, b))
        val form =
            EntryFormState(members = listOf(MemberInput(a, "A"), MemberInput(b, "B")), currency = Currency.of("EUR"))
                .withReceiptLines(applied.lines)
        val reopened = applied.reopened(form.items, form.currency, form.amount)
        assertEquals(listOf("Kaffee", "Kuchen"), reopened.lines.map { it.label })
        assertTrue(reopened.lines.all { it.box != null && it.people == setOf(a, b) })
        assertTrue(reopened.skipped.any { it.id == cream.id })
        assertEquals("7.50", reopened.total)
    }
}
