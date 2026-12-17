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
import nz.eloque.quits.domain.ExchangeRate
import nz.eloque.quits.domain.Group
import nz.eloque.quits.domain.MemberId
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.Split
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class IHateMoneyImporterTest {
    private val importer = IHateMoneyImporter()
    private val eur = Currency.of("EUR")
    private val chf = Currency.of("CHF")

    private val rates =
        object : FxRates {
            override suspend fun fetch(
                from: Currency,
                to: Currency,
            ): RateResult = RateResult.Live(ExchangeRate(from, to, 2.0))
        }

    private val json =
        """
        [
          {"what": "Fondue", "bill_type": "Expense", "amount": 60.0, "currency": "EUR", "date": "2024-03-01",
           "payer_name": "Alice", "payer_weight": 2.0, "owers": ["Alice", "Bob", "Carol"]},
          {"what": "Train", "bill_type": "Expense", "amount": 20.0, "currency": "EUR", "date": "2024-03-02",
           "payer_name": "Bob", "payer_weight": 1.0, "owers": ["Bob", "Carol"]},
          {"what": "Paid back", "bill_type": "Reimbursement", "amount": 15.5, "currency": "EUR", "date": "2024-03-03",
           "payer_name": "Carol", "payer_weight": 1.0, "owers": ["Alice"]},
          {"what": "Broken", "bill_type": "Expense", "amount": 5.0, "currency": "EUR", "date": "someday",
           "payer_name": "Bob", "payer_weight": 1.0, "owers": ["Alice"]}
        ]
        """.trimIndent()

    private val csv =
        """
        what,bill_type,amount,currency,date,payer_name,payer_weight,owers
        Fondue,Expense,60.0,EUR,2024-03-01,Alice,2.0,"Alice, Bob, Carol"
        '=Cable car,Expense,30.0,CHF,2024-03-02,Bob,1.0,"Alice, Bob"
        """.trimIndent()

    private suspend fun resolve(
        text: String,
        baseCurrency: Currency? = null,
    ): Resolution.Resolved {
        val draft = importer.read(ImportFile("trip-bills.json", text))
        return assertIs<Resolution.Resolved>(DraftResolver(rates) { TimeZone.UTC }.resolve(draft, baseCurrency, "trip-bills"))
    }

    private fun Group.member(name: String): MemberId = members.single { it.name == name }.id

    @Test
    fun detects_json_and_csv_exports() {
        assertEquals(95, importer.detect(ImportFile("x.json", json)))
        assertEquals(88, importer.detect(ImportFile("x.csv", csv)))
        assertEquals(0, importer.detect(ImportFile("x.csv", "what,amount,date,payer_name,payer_weight,owers")))
        assertEquals(0, CospendCsvImporter().detect(ImportFile("x.csv", csv)))
        assertEquals(0, importer.detect(ImportFile("x.json", """{"format":"quits-group"}""")))
    }

    @Test
    fun reads_json_bills() =
        runTest {
            val resolved = resolve(json)
            val group = resolved.group
            val alice = group.member("Alice")
            val bob = group.member("Bob")
            val carol = group.member("Carol")

            assertEquals(eur, group.baseCurrency)
            val (fondue, train) = group.entries
            assertEquals(Money(6000, eur), fondue.paymentsBy(alice))
            assertEquals(Split.Shares(mapOf(alice to 2L, bob to 1L, carol to 1L)), fondue.split)
            assertEquals(Split.Equal(listOf(bob, carol)), train.split)

            val settlement = group.settlements.single()
            assertEquals(carol to alice, settlement.from to settlement.to)
            assertEquals(Money(1550, eur), settlement.amount)

            val skipped = assertIs<ImportIssue.Skipped>(resolved.issues.single())
            assertEquals(ImportOrigin(ImportOrigin.Kind.ENTRY, 4, "Broken"), skipped.at)
            assertIs<SkipReason.Invalid>(skipped.reason)
        }

    @Test
    fun reads_csv_bills_in_several_currencies() =
        runTest {
            assertNull(importer.read(ImportFile(null, csv)).baseCurrency)

            val group = resolve(csv, baseCurrency = eur).group
            val cableCar = group.entries.single { it.title == "=Cable car" }
            assertEquals(Money(3000, chf), cableCar.total)
            assertEquals(2.0, cableCar.rateToBase)
            assertEquals(Split.Shares(mapOf(group.member("Alice") to 2L, group.member("Bob") to 1L)), cableCar.split)
        }

    @Test
    fun bills_without_a_currency_use_the_group_currency() =
        runTest {
            val text = json.replace("\"EUR\"", "\"XXX\"")

            assertNull(importer.read(ImportFile(null, text)).baseCurrency)
            assertEquals(listOf(1.0, 1.0), resolve(text, baseCurrency = chf).group.entries.map { it.rateToBase })
        }
}
