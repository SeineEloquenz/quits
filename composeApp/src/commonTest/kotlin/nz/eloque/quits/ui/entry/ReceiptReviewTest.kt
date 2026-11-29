package nz.eloque.quits.ui.entry

import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.MemberId
import nz.eloque.quits.domain.receipt.ImageBox
import nz.eloque.quits.domain.receipt.OcrLine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReceiptReviewTest {
    private val a = MemberId("a")
    private val b = MemberId("b")
    private val eur = Currency.of("EUR")

    private fun row(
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

    private val ocr =
        row("Kaffee", "3,40", 0) + row("Sahne", "0", 1) + row("Kuchen", "4,10", 2) + row("Summe", "7,50", 3) + row("Karte", "7,50", 4)

    private fun review() = receiptReview(ByteArray(0), ocr, eur, eur)

    @Test
    fun is_ready_once_every_item_has_someone_and_every_amount_reads() {
        val review = review()
        assertEquals(listOf("Kaffee", "Kuchen"), review.lines.map { it.label })
        assertEquals(400f, review.lines.first().box?.right)
        assertFalse(review.ready)
        val first = review.withPersonToggled(review.lines[0].id, a)
        assertEquals(1, first.unassigned)
        val both = first.withPersonToggled(review.lines[1].id, b)
        assertTrue(both.ready)
        assertFalse(both.withLineAdded(ReviewLine("tip", "Tip", "", fee = false, people = setOf(a))).ready)
    }

    @Test
    fun everyone_fills_the_rest_or_everything() {
        val review = review().let { it.withPersonToggled(it.lines[0].id, a) }
        assertEquals(listOf(setOf(a, b), setOf(a, b)), review.withEveryone(listOf(a, b), onlyUnassigned = false).lines.map { it.people })
        assertEquals(listOf(setOf(a), setOf(a, b)), review.withEveryone(listOf(a, b), onlyUnassigned = true).lines.map { it.people })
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

    private fun changed(): ReceiptReview {
        val review = review()
        val cream = review.skipped.first { it.label == "Sahne" }
        val cake = review.lines.first { it.label == "Kuchen" }
        return review
            .withSkippedAdded(cream.id, a)
            .withoutLine(cake.id)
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
        val back = changed().inCurrency(Currency.of("JPY")).inCurrency(eur)
        assertEquals(listOf("Cappuccino", "Sahne", "Tip"), back.lines.map { it.label })
        assertEquals(listOf(setOf(b), setOf(a), setOf(a)), back.lines.map { it.people })
        assertTrue(back.skipped.any { it.label == "Kuchen" })
    }

    @Test
    fun reopening_keeps_boxes_the_printed_total_and_returns_dropped_lines_to_the_photo() {
        val review = review()
        val cream = review.skipped.first { it.label == "Sahne" }
        val applied =
            review.withSkippedAdded(
                cream.id,
                a,
            ).withoutLine(review.lines[1].id).withEveryone(listOf(a, b), onlyUnassigned = false)
        val form =
            EntryFormState(
                members = listOf(MemberInput(a, "A"), MemberInput(b, "B")),
                currency = eur,
            ).withReceiptLines(applied.lines)
        val reopened = applied.reopened(form.items, form.currency)
        assertEquals(listOf("Kaffee"), reopened.lines.map { it.label })
        assertTrue(reopened.lines.all { it.box != null && it.people == setOf(a, b) })
        assertTrue(reopened.skipped.any { it.id == cream.id })
        assertEquals("7.50", reopened.total)
        assertFalse(reopened.difference()!!.isZero)
    }

    @Test
    fun a_tap_adds_a_skipped_line_assigns_the_picked_person_or_opens_the_line() {
        val review = review()
        val coffee = review.lines[0].id
        val cream = review.skipped.first { it.label == "Sahne" }.id
        assertEquals(setOf(a), review.tapped(coffee, a)?.lines?.get(0)?.people)
        assertEquals(null, review.tapped(coffee, null))
        assertEquals(setOf(b), review.tapped(cream, b)?.lines?.first { it.id == cream }?.people)
        assertTrue(review.tapped(cream, null)!!.lines.any { it.id == cream })
    }
}
