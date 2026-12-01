package nz.eloque.quits.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GroupTest {
    private val a = mid("a")
    private val b = mid("b")
    private val c = mid("c")
    private val members = listOf(Member(a, "A"), Member(b, "B"), Member(c, "C"))

    private fun dinnerGroup(): Group {
        // A pays 30.00, split equally among A/B/C → each owes 10.00.
        val entry =
            Entry(
                EntryId("e1"),
                "Dinner",
                listOf(Payment(a, usd(3000))),
                Split.Equal(listOf(a, b, c)),
            )
        return Group(GroupId("g"), "Trip", USD, members, listOf(entry))
    }

    @Test
    fun balances_net_to_zero() {
        val balances = dinnerGroup().balances()
        assertEquals(usd(2000), balances.of(a))
        assertEquals(usd(-1000), balances.of(b))
        assertEquals(usd(-1000), balances.of(c))
        assertEquals(0L, balances.net.values.sumOf { it.minorUnits })
    }

    @Test
    fun income_mirrors_an_expense_in_balances() {
        // A receives a 90.00 refund shared equally A/B/C: A holds group money (-60 net),
        // B and C are each owed 30. Exactly the negation of the same-shaped entry.
        val income =
            Entry(
                EntryId("i1"),
                "Refund",
                listOf(Payment(a, usd(9000))),
                Split.Equal(listOf(a, b, c)),
                kind = EntryKind.INCOME,
            )
        val balances = Group(GroupId("g"), "Trip", USD, members, listOf(income)).balances()
        assertEquals(usd(-6000), balances.of(a))
        assertEquals(usd(3000), balances.of(b))
        assertEquals(usd(3000), balances.of(c))
        assertEquals(0L, balances.net.values.sumOf { it.minorUnits })
    }

    @Test
    fun settle_up_clears_every_debt() {
        val balances = dinnerGroup().balances()
        val transfers = balances.simplify()

        assertEquals(2, transfers.size)
        assertTrue(transfers.all { it.to == a })

        // Applying the transfers must zero everyone out.
        val net = balances.net.mapValues { it.value.minorUnits }.toMutableMap()
        for (t in transfers) {
            net[t.from] = net.getValue(t.from) + t.amount.minorUnits
            net[t.to] = net.getValue(t.to) - t.amount.minorUnits
        }
        assertTrue(net.values.all { it == 0L })
    }

    @Test
    fun balances_convert_foreign_expenses_to_base() {
        // A pays 100.00 EUR split equally A/B; base USD at 1.1 → B owes A 55.00 USD.
        val entry =
            Entry(
                EntryId("e"),
                "Hotel",
                listOf(Payment(a, Money(10000, EUR))),
                Split.Equal(listOf(a, b)),
                rateToBase = 1.1,
            )
        val group = Group(GroupId("g"), "g", USD, listOf(Member(a, "A"), Member(b, "B")), listOf(entry))
        val balances = group.balances()
        assertEquals(usd(5500), balances.of(a))
        assertEquals(usd(-5500), balances.of(b))
    }

    @Test
    fun leftover_cents_rotate_across_entries() {
        val entries =
            (1..30).map {
                Entry(
                    EntryId("e$it"),
                    "Coffee",
                    listOf(Payment(c, usd(100))),
                    Split.Equal(listOf(a, b, c)),
                    spentAt = 1_700_000_000_000L + it * 61_234L,
                )
            }
        val balances = Group(GroupId("g"), "g", USD, members, entries).balances()

        assertTrue(listOf(a, b).all { -balances.of(it).minorUnits in 997L..1003L }, "balances ${balances.net}")
    }

    @Test
    fun foreign_expense_balances_net_to_zero_despite_rounding() {
        // 100.00 EUR paid by A, split equally A/B/C; base USD at 1.1. Converting the three 33.3x
        // shares one by one wouldn't sum to the converted total, yet the group must net to zero.
        val entry =
            Entry(
                EntryId("e"),
                "Dinner",
                listOf(Payment(a, Money(10000, EUR))),
                Split.Equal(listOf(a, b, c)),
                rateToBase = 1.1,
            )
        val balances = Group(GroupId("g"), "g", USD, members, listOf(entry)).balances()
        assertEquals(0L, balances.net.values.sumOf { it.minorUnits })

        // Settling the suggested transfers clears everyone exactly.
        val net = balances.net.mapValues { it.value.minorUnits }.toMutableMap()
        for (t in balances.simplify()) {
            net[t.from] = net.getValue(t.from) + t.amount.minorUnits
            net[t.to] = net.getValue(t.to) - t.amount.minorUnits
        }
        assertTrue(net.values.all { it == 0L })
    }

    @Test
    fun references_reports_members_used_by_expenses_or_settlements() {
        val group =
            Group(
                GroupId("g"),
                "Trip",
                USD,
                members,
                listOf(
                    Entry(EntryId("e1"), "Dinner", listOf(Payment(a, usd(3000))), Split.Equal(listOf(a, b))),
                ),
                listOf(Settlement(SettlementId("s1"), b, c, usd(500))),
            )
        // a pays, b shares and settles, c receives the settlement → all referenced.
        assertTrue(group.references(a))
        assertTrue(group.references(b))
        assertTrue(group.references(c))
        // an unreferenced member is removable.
        val d = mid("d")
        val withSpare = Group(GroupId("g"), "Trip", USD, members + Member(d, "D"), group.entries, group.settlements)
        assertFalse(withSpare.references(d))
    }

    @Test
    fun rejects_expenses_referencing_unknown_members() {
        val entry =
            Entry(
                EntryId("e"),
                "x",
                listOf(Payment(mid("ghost"), usd(100))),
                Split.Equal(listOf(mid("ghost"))),
            )
        assertFailsWith<IllegalArgumentException> {
            Group(GroupId("g"), "g", USD, members, listOf(entry))
        }
    }
}
