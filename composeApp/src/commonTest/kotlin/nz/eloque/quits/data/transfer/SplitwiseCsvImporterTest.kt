package nz.eloque.quits.data.transfer

import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import nz.eloque.quits.application.transfer.DraftResolver
import nz.eloque.quits.application.transfer.ImportFile
import nz.eloque.quits.application.transfer.ImportIssue
import nz.eloque.quits.application.transfer.ImportOrigin
import nz.eloque.quits.application.transfer.Resolution
import nz.eloque.quits.application.transfer.SkipReason
import nz.eloque.quits.data.fx.FxRates
import nz.eloque.quits.data.fx.RateResult
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.EntryKind
import nz.eloque.quits.domain.ExchangeRate
import nz.eloque.quits.domain.Group
import nz.eloque.quits.domain.MemberId
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.Split
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class SplitwiseCsvImporterTest {
    private val importer = SplitwiseCsvImporter()
    private val usd = Currency.of("USD")
    private val eur = Currency.of("EUR")

    private val rates =
        object : FxRates {
            override suspend fun fetch(
                from: Currency,
                to: Currency,
            ): RateResult = RateResult.Live(ExchangeRate(from, to, 2.0))
        }

    private fun export(total: String = "0.00,100.00,-75.00,-25.00") =
        """
        Date,Description,Category,Cost,Currency,Alice,Bob,Carol,Dave
        2024-01-01,Groceries,General,90.00,USD,60.00,-30.00,-30.00,0.00
        2024-01-02,Hotel,Accommodation,100.00,USD,-50.00,100.00,-25.00,-25.00
        2024-01-03,Taxi,Transportation,40.00,USD,10.00,10.00,-20.00,0.00
        2024-01-04,Bob paid Carol,Payment,10.00,USD,0.00,10.00,-10.00,0.00
        2024-01-05,Refund,General,-30.00,USD,-20.00,10.00,10.00,0.00
        2024-01-06,Own coffee,General,5.00,USD,0.00,0.00,0.00,0.00

        ,Total balance, , ,USD,$total
        """.trimIndent()

    private suspend fun resolve(
        text: String,
        baseCurrency: Currency? = null,
    ): Resolution.Resolved {
        val draft = importer.read(ImportFile("Flat.csv", text))
        return assertIs<Resolution.Resolved>(DraftResolver(rates) { TimeZone.UTC }.resolve(draft, baseCurrency, "Flat"))
    }

    private fun Group.member(name: String): MemberId = members.single { it.name == name }.id

    @Test
    fun detects_the_fixed_columns() {
        assertEquals(90, importer.detect(ImportFile("x.csv", export())))
        assertEquals(0, importer.detect(ImportFile("x.csv", "Date,Description,Category,Cost,Currency")))
        assertEquals(0, importer.detect(ImportFile("x.csv", "Date,Title,Paid by A,Paid for A")))
    }

    @Test
    fun rebuilds_each_kind_of_row() =
        runTest {
            val resolved = resolve(export())
            val group = resolved.group
            val alice = group.member("Alice")
            val bob = group.member("Bob")
            val carol = group.member("Carol")
            val dave = group.member("Dave")

            assertEquals(usd, group.baseCurrency)
            assertEquals(listOf("Groceries", "Hotel", "Taxi", "Refund"), group.entries.map { it.title })

            val groceries = group.entries.single { it.title == "Groceries" }
            assertEquals(Money(9000, usd), groceries.paymentsBy(alice))
            assertEquals(Split.Exact(mapOf(bob to Money(3000, usd), carol to Money(3000, usd), alice to Money(3000, usd))), groceries.split)
            assertNull(groceries.categoryId)

            val hotel = group.entries.single { it.title == "Hotel" }
            assertEquals(Money(10000, usd), hotel.paymentsBy(bob))
            assertEquals(Money(0, usd), hotel.shareOf(bob))
            assertEquals(group.categories.single { it.name == "Accommodation" }.id, hotel.categoryId)

            val taxi = group.entries.single { it.title == "Taxi" }
            assertEquals(Money(1000, usd), taxi.paymentsBy(alice))
            assertEquals(Money(2000, usd), taxi.shareOf(carol))

            val refund = group.entries.single { it.title == "Refund" }
            assertEquals(EntryKind.INCOME, refund.kind)
            assertEquals(Money(3000, usd), refund.paymentsBy(alice))
            assertEquals(Money(1000, usd), refund.shareOf(alice))
            assertEquals(Money(0, usd), refund.shareOf(dave))

            val payment = group.settlements.single()
            assertEquals(bob to carol, payment.from to payment.to)
            assertEquals(Money(1000, usd), payment.amount)

            assertEquals(
                listOf<ImportIssue>(
                    ImportIssue.PaymentsNetted(ImportOrigin(ImportOrigin.Kind.LINE, 4, "Taxi")),
                    ImportIssue.Skipped(ImportOrigin(ImportOrigin.Kind.LINE, 7, "Own coffee"), SkipReason.NoEffect),
                ),
                resolved.issues,
            )
        }

    @Test
    fun reports_balances_that_differ_from_the_total_row() =
        runTest {
            val resolved = resolve(export(total = "0.00,100.00,-75.00,-24.99"))

            assertEquals(
                ImportIssue.BalanceMismatch("Dave", Money(-2499, usd), Money(-2500, usd)),
                resolved.issues.filterIsInstance<ImportIssue.BalanceMismatch>().single(),
            )
        }

    @Test
    fun several_currencies_leave_the_group_currency_to_the_user() =
        runTest {
            val text =
                """
                Date,Description,Category,Cost,Currency,Alice,Bob
                2024-01-01,Ramen,Food,20.00,USD,10.00,-10.00
                2024-01-02,Museum,Fun,30.00,EUR,-15.00,15.00
                ,Total balance,,,USD,10.00,-10.00
                """.trimIndent()

            val draft = importer.read(ImportFile(null, text))
            assertNull(draft.baseCurrency)
            assertNull(draft.expectedBalances)

            val resolved = resolve(text, baseCurrency = eur)
            assertEquals(listOf(2.0, 1.0), resolved.group.entries.map { it.rateToBase })
            assertEquals(listOf<ImportIssue>(ImportIssue.RateFilled(ExchangeRate(usd, eur, 2.0))), resolved.issues)
        }

    @Test
    fun german_payments_are_settlements_too() =
        runTest {
            val text = "Date,Description,Category,Cost,Currency,A,B\n2024-01-01,Ausgleich,Zahlung,5,EUR,5,-5"

            assertEquals(1, resolve(text).group.settlements.size)
        }

    @Test
    fun unreadable_rows_are_reported_by_line() =
        runTest {
            val text =
                "Date,Description,Category,Cost,Currency,A,B\n" +
                    "2024-01-01,Lunch,General,lots,EUR,5,-5\n" +
                    "2024-01-02,Dinner,General,10,EUR,5,-5"

            val resolved = resolve(text)

            assertEquals(listOf("Dinner"), resolved.group.entries.map { it.title })
            val skipped = assertIs<ImportIssue.Skipped>(resolved.issues.single())
            assertEquals(2, skipped.at.index)
            assertIs<SkipReason.Invalid>(skipped.reason)
        }
}
