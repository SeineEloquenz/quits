package nz.eloque.quits.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SplitTest {
    private val a = mid("a")
    private val b = mid("b")
    private val c = mid("c")

    @Test
    fun equal_split_sums_exactly_via_largest_remainder() {
        val shares = Split.Equal(listOf(a, b, c)).divide(usd(10000)) // 100.00 / 3
        assertEquals(usd(10000), shares.values.reduce { x, y -> x + y })
        assertEquals(usd(3334), shares[a]) // extra cent to the lowest id, deterministically
        assertEquals(usd(3333), shares[b])
        assertEquals(usd(3333), shares[c])
    }

    @Test
    fun shares_split_is_weighted() {
        val shares = Split.Shares(mapOf(a to 2L, b to 1L)).divide(usd(300))
        assertEquals(usd(200), shares[a])
        assertEquals(usd(100), shares[b])
    }

    @Test
    fun percentage_must_sum_to_100() {
        assertFailsWith<IllegalArgumentException> { Split.Percentage(mapOf(a to 60, b to 30)) }
        val shares = Split.Percentage(mapOf(a to 60, b to 40)).divide(usd(1000))
        assertEquals(usd(600), shares[a])
        assertEquals(usd(400), shares[b])
    }

    @Test
    fun exact_must_equal_total() {
        assertFailsWith<IllegalArgumentException> {
            Split.Exact(mapOf(a to usd(100), b to usd(100))).divide(usd(300))
        }
        val shares = Split.Exact(mapOf(a to usd(100), b to usd(200))).divide(usd(300))
        assertEquals(usd(100), shares[a])
        assertEquals(usd(200), shares[b])
    }

    @Test
    fun itemized_sums_per_member_across_items() {
        // Alice's item (30), Bob's item (20), and a shared item (50) split between all three.
        val split =
            Split.Itemized(
                listOf(
                    Split.Itemized.Item("Pasta", usd(3000), setOf(a)),
                    Split.Itemized.Item("Steak", usd(2000), setOf(b)),
                    Split.Itemized.Item("Wine", usd(5000), setOf(a, b, c)),
                ),
            )
        val shares = split.divide(usd(10000))
        assertEquals(usd(10000), shares.values.reduce { x, y -> x + y })
        // Wine 50.00 / 3 = 16.67 (extra cent to lowest id a), 16.67 to b, 16.66 to c.
        assertEquals(usd(3000 + 1667), shares[a])
        assertEquals(usd(2000 + 1667), shares[b])
        assertEquals(usd(1666), shares[c])
    }

    @Test
    fun itemized_must_equal_total() {
        assertFailsWith<IllegalArgumentException> {
            Split.Itemized(listOf(Split.Itemized.Item("x", usd(100), setOf(a)))).divide(usd(300))
        }
    }

    @Test
    fun itemized_item_needs_participants_and_nonzero_amount() {
        assertFailsWith<IllegalArgumentException> { Split.Itemized.Item("x", usd(100), emptySet()) }
        assertFailsWith<IllegalArgumentException> { Split.Itemized.Item("x", usd(0), setOf(a)) }
    }

    @Test
    fun itemized_supports_discount_lines() {
        // A 100.00 dinner shared by all three, minus a 30.00 coupon also shared by all three → net 70.00.
        val split =
            Split.Itemized(
                listOf(
                    Split.Itemized.Item("Dinner", usd(10000), setOf(a, b, c)),
                    Split.Itemized.Item("Coupon", usd(-3000), setOf(a, b, c)),
                ),
            )
        val shares = split.divide(usd(7000))
        assertEquals(usd(7000), shares.values.reduce { x, y -> x + y })
        // 100/3 = 3334/3333/3333 (extra cent to lowest id a); -30/3 = -1000 each → 2334/2333/2333.
        assertEquals(usd(2334), shares[a])
        assertEquals(usd(2333), shares[b])
        assertEquals(usd(2333), shares[c])
    }

    @Test
    fun seed_rotates_who_gets_the_leftover_cent() {
        val equal = Split.Equal(listOf(a, b, c))
        val luckyByEntry = (1..30).map { n -> equal.divide(usd(100), "e$n").filterValues { it == usd(34) }.keys.single() }

        assertEquals(setOf(a, b, c), luckyByEntry.toSet())
        assertEquals(equal.divide(usd(100), "e1"), equal.divide(usd(100), "e1"))
    }

    @Test
    fun seed_keeps_negative_totals_mirrored() {
        val equal = Split.Equal(listOf(a, b, c))
        (1..10).forEach { n ->
            assertEquals(equal.divide(usd(100), "e$n").mapValues { -it.value }, equal.divide(usd(-100), "e$n"))
        }
    }

    @Test
    fun itemized_rotates_the_leftover_cent_per_item() {
        val items = (1..30).map { Split.Itemized.Item("Item $it", usd(100), setOf(a, b, c)) }
        val shares = Split.Itemized(items).divide(usd(3000), "e")

        assertEquals(usd(3000), shares.values.reduce { x, y -> x + y })
        assertTrue(shares.values.all { it.minorUnits in 997L..1003L }, "shares $shares")
    }

    @Test
    fun itemized_proportional_lines_follow_item_shares() {
        val split =
            Split.Itemized(
                listOf(
                    Split.Itemized.Item("Pasta", usd(3000), setOf(a)),
                    Split.Itemized.Item("Steak", usd(1000), setOf(b)),
                    Split.Itemized.Item("Tax", usd(1001), setOf(a, b, c), proportional = true),
                    Split.Itemized.Item("Coupon", usd(-400), setOf(a, b), proportional = true),
                ),
            )
        val shares = split.divide(usd(4601))
        assertEquals(usd(3451), shares[a])
        assertEquals(usd(1150), shares[b])
        assertEquals(null, shares[c])
        assertEquals(usd(4601), shares.values.reduce { x, y -> x + y })
    }

    @Test
    fun itemized_proportional_lines_stay_exact_for_very_large_amounts() {
        val split =
            Split.Itemized(
                listOf(
                    Split.Itemized.Item("Hall", usd(9_000_000_000), setOf(a)),
                    Split.Itemized.Item("Band", usd(3_000_000_000), setOf(b)),
                    Split.Itemized.Item("Tax", usd(1_200_000_000), setOf(a, b), proportional = true),
                ),
            )
        assertEquals(mapOf(a to usd(9_900_000_000), b to usd(3_300_000_000)), split.divide(usd(13_200_000_000)))
    }

    @Test
    fun itemized_proportional_line_without_item_shares_is_equal() {
        val split =
            Split.Itemized(
                listOf(
                    Split.Itemized.Item("Pasta", usd(3000), setOf(a)),
                    Split.Itemized.Item("Service", usd(300), setOf(b, c), proportional = true),
                ),
            )
        val shares = split.divide(usd(3300))
        assertEquals(usd(3000), shares[a])
        assertEquals(usd(150), shares[b])
        assertEquals(usd(150), shares[c])
    }
}
