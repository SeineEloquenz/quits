package nz.eloque.quits.data.transfer

import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import nz.eloque.quits.application.transfer.DraftResolver
import nz.eloque.quits.application.transfer.ImportFile
import nz.eloque.quits.application.transfer.ImportIssue
import nz.eloque.quits.application.transfer.Resolution
import nz.eloque.quits.application.transfer.SkipReason
import nz.eloque.quits.data.fx.FxRates
import nz.eloque.quits.data.fx.RateResult
import nz.eloque.quits.domain.CategoryId
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.EntryKind
import nz.eloque.quits.domain.Group
import nz.eloque.quits.domain.MemberId
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.Split
import nz.eloque.quits.domain.pow10
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpliitJsonImporterTest {
    private val importer = SpliitJsonImporter()
    private val eur = Currency.of("EUR")

    private val rates =
        object : FxRates {
            override suspend fun fetch(
                from: Currency,
                to: Currency,
            ): RateResult = error("no rates in tests")
        }

    private fun expense(
        title: String,
        amount: Long,
        paidBy: String,
        paidFor: String,
        splitMode: String = "EVENLY",
        category: String = """{"grouping":"Uncategorized","name":"General"}""",
        reimbursement: Boolean = false,
    ) = """
        {"id":"x-$title","createdAt":"2024-05-01T10:00:00.000Z","expenseDate":"2024-05-02T00:00:00.000Z","title":"$title",
         "category":$category,"amount":$amount,"originalAmount":null,"originalCurrency":null,"conversionRate":null,
         "paidById":"$paidBy","paidFor":[$paidFor],"isReimbursement":$reimbursement,"splitMode":"$splitMode",
         "recurrenceRule":"NONE","notes":null}
    """

    private fun paidFor(vararg shares: Pair<String, Long>) =
        shares.joinToString(",") {
            """{"participantId":"${it.first}","shares":${it.second}}"""
        }

    private fun export(
        vararg expenses: String,
        currencyCode: String? = "EUR",
    ) = """
        {"id":"g1","name":"Lisbon","information":null,"currency":"€","currencyCode":${currencyCode?.let { "\"$it\"" }},
         "expenses":[${expenses.joinToString(",")}],
         "participants":[{"id":"pa","name":"Alice"},{"id":"pb","name":"Bob"},{"id":"pc","name":"Carol"}],
         "activities":[]}
    """

    private suspend fun resolve(
        text: String,
        baseCurrency: Currency? = null,
    ): Resolution.Resolved {
        val draft = importer.read(ImportFile("Spliit Export - 2024-05-03.json", text))
        return assertIs<Resolution.Resolved>(DraftResolver(rates) { TimeZone.UTC }.resolve(draft, baseCurrency, "Spliit Export"))
    }

    private fun Group.member(name: String): MemberId = members.single { it.name == name }.id

    @Test
    fun detects_spliit_exports_only() {
        assertEquals(95, importer.detect(ImportFile("x.json", export(expense("Tea", 100, "pa", paidFor("pa" to 1))))))
        assertEquals(0, importer.detect(ImportFile("x.json", """{"format":"quits-group","version":1}""")))
        assertEquals(0, importer.detect(ImportFile("x.json", """{"paidById":"broken""")))
    }

    @Test
    fun maps_each_split_mode() =
        runTest {
            val resolved =
                resolve(
                    export(
                        expense(
                            "Market",
                            3000,
                            "pa",
                            paidFor("pa" to 1, "pb" to 1, "pc" to 1),
                            category = """{"grouping":"Food and Drink","name":"Groceries"}""",
                        ),
                        expense("Boat", 1000, "pb", paidFor("pa" to 200, "pb" to 100), "BY_SHARES"),
                        expense("Museum", 1000, "pc", paidFor("pa" to 2550, "pb" to 7450), "BY_PERCENTAGE"),
                        expense("Dinner", 1000, "pa", paidFor("pa" to 300, "pc" to 700), "BY_AMOUNT"),
                        expense("Odd", 1000, "pa", paidFor("pa" to 1, "pc" to 3), "BY_AMOUNT"),
                    ),
                )
            val group = resolved.group
            val alice = group.member("Alice")
            val bob = group.member("Bob")
            val carol = group.member("Carol")

            assertEquals("Lisbon", group.name)
            assertEquals(eur, group.baseCurrency)
            assertEquals(emptyList(), resolved.issues)
            assertEquals(LocalDateTime(2024, 5, 2, 12, 0).toInstant(TimeZone.UTC).toEpochMilliseconds(), group.entries.first().spentAt)

            val (market, boat, museum, dinner, odd) = group.entries
            assertEquals(Split.Equal(listOf(alice, bob, carol)), market.split)
            assertEquals(Money(3000, eur), market.paymentsBy(alice))
            assertEquals(CategoryId("groceries"), market.categoryId)
            assertEquals(Split.Shares(mapOf(alice to 2L, bob to 1L)), boat.split)
            assertEquals(Split.Shares(mapOf(alice to 51L, bob to 149L)), museum.split)
            assertEquals(Split.Exact(mapOf(alice to Money(300, eur), carol to Money(700, eur))), dinner.split)
            assertEquals(Split.Shares(mapOf(alice to 1L, carol to 3L)), odd.split)
        }

    @Test
    fun reimbursements_become_settlements_and_negative_amounts_income() =
        runTest {
            val resolved =
                resolve(
                    export(
                        expense("Paid back", 500, "pb", paidFor("pa" to 1), reimbursement = true),
                        expense("Deposit returned", -600, "pa", paidFor("pa" to 1, "pb" to 1)),
                    ),
                )
            val group = resolved.group
            val settlement = group.settlements.single()
            assertEquals(group.member("Bob") to group.member("Alice"), settlement.from to settlement.to)
            assertEquals(Money(500, eur), settlement.amount)

            val income = group.entries.single()
            assertEquals(EntryKind.INCOME, income.kind)
            assertEquals(Money(600, eur), income.total)
            assertNull(income.categoryId)
        }

    @Test
    fun other_categories_are_kept_by_name() =
        runTest {
            val group =
                resolve(
                    export(expense("June", 90000, "pa", paidFor("pa" to 1, "pb" to 1), category = """{"grouping":"Home","name":"Rent"}""")),
                ).group

            assertEquals(group.categories.single { it.name == "Rent" }.id, group.entries.single().categoryId)
        }

    @Test
    fun minor_units_follow_spliit_digits() =
        runTest {
            val huf = Currency.of("HUF")
            val group = resolve(export(expense("Lángos", 1500, "pa", paidFor("pa" to 1)), currencyCode = "HUF")).group

            val forints = Money(1500 * pow10(huf.decimalDigits), huf)
            assertEquals(forints, group.entries.single().total)
        }

    @Test
    fun custom_currencies_leave_the_group_currency_to_the_user() =
        runTest {
            val text = export(expense("Snacks", 250, "pa", paidFor("pa" to 1, "pb" to 1)), currencyCode = null)

            assertNull(importer.read(ImportFile(null, text)).baseCurrency)
            assertEquals(Money(250, eur), resolve(text, baseCurrency = eur).group.entries.single().total)
        }

    @Test
    fun unknown_split_modes_are_skipped() =
        runTest {
            val resolved = resolve(export(expense("Strange", 100, "pa", paidFor("pa" to 1), "BY_MOOD")))

            val skipped = assertIs<ImportIssue.Skipped>(resolved.issues.single())
            assertEquals(1, skipped.at.index)
            assertIs<SkipReason.Invalid>(skipped.reason)
        }

    @Test
    fun a_real_export_ends_at_spliits_balances() =
        runTest {
            val resolved = resolve(SPLIIT_EXPORT)
            val group = resolved.group
            val net = group.balances().net

            assertEquals(emptyList(), resolved.issues)
            assertEquals(7, group.entries.size)
            assertEquals(1, group.settlements.size)
            val spliit = mapOf("Alice" to 60455L, "Bob" to -30374L, "Carol Jr." to -30081L)
            spliit.forEach { (name, cents) ->
                val off = net.getValue(group.member(name)).minorUnits - cents
                assertTrue(off in -1L..1L, "$name is $off cents off")
            }
            assertEquals(0L, net.values.sumOf { it.minorUnits })

            val ramen = group.entries.single { it.title == "Ramen" }
            assertEquals(Money(2000, Currency.of("JPY")), ramen.total)
            assertEquals(0.0062, ramen.rateToBase, 1e-12)
        }
}
