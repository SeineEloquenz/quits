package nz.eloque.quits.data.transfer

import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import nz.eloque.quits.application.transfer.DraftCategoryRef
import nz.eloque.quits.application.transfer.DraftResolver
import nz.eloque.quits.application.transfer.DraftTime
import nz.eloque.quits.application.transfer.GroupImportException
import nz.eloque.quits.application.transfer.ImportFile
import nz.eloque.quits.application.transfer.ImportIssue
import nz.eloque.quits.application.transfer.ImportOrigin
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
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SesterceCsvImporterTest {
    private val importer = SesterceCsvImporter()
    private val eur = Currency.of("EUR")
    private val usd = Currency.of("USD")

    private val noRates =
        object : FxRates {
            override suspend fun fetch(
                from: Currency,
                to: Currency,
            ): RateResult = error("no rates in tests")
        }

    /** The example from Sesterce's import documentation, plus a USD dinner and a transfer as tricount-exporter writes them. */
    private val export =
        """
        Date,Title,Paid by Pierre,Paid by Sophie,Paid by Brad,Paid for Pierre,Paid for Sophie,Paid for Brad,Currency,Category,Exchange rate
        20230722,Hotel aBis,358.0,0.0,0.0,0.0,169.0,189.0,EUR,Hosting,1
        2023-07-23,Dinner,0,30,0,10,10,10,USD,Food,1.25
        2023/07/24,Refund,0,0,-12,-6,-6,0,EUR,,
        2023-07-25,Pierre pays Sophie back,50,0,0,0,50,0,EUR,Money Transfer,1
        """.trimIndent()

    private suspend fun resolve(text: String): Resolution.Resolved {
        val draft = importer.read(ImportFile("trip.csv", text))
        return assertIs<Resolution.Resolved>(DraftResolver(noRates) { TimeZone.UTC }.resolve(draft, null, "trip"))
    }

    private fun Group.member(name: String): MemberId = members.single { it.name == name }.id

    @Test
    fun detects_paid_by_and_paid_for_headers() {
        assertEquals(80, importer.detect(ImportFile("x.csv", export)))
        assertEquals(80, importer.detect(ImportFile("x.csv", "date;description;paid by A;paid for A")))
        assertEquals(0, importer.detect(ImportFile("x.csv", "Date,Description,Category,Cost,Currency,A,B")))
        assertEquals(0, importer.detect(ImportFile("x.json", "{\"format\":\"quits-group\"}")))
    }

    @Test
    fun reads_members_entries_and_currency() {
        val draft = importer.read(ImportFile("trip.csv", export))

        assertEquals(listOf("Pierre", "Sophie", "Brad"), draft.members.map { it.name })
        assertEquals(eur, draft.baseCurrency)
        assertEquals(listOf("Hotel aBis", "Dinner", "Refund"), draft.entries.map { it.title })
        assertEquals(DraftTime.Date(LocalDate(2023, 7, 22)), draft.entries.first().time)
        assertEquals(listOf("Hosting"), draft.categories.map { it.name })
        assertEquals(listOf(2, 3, 4), draft.entries.map { it.line })
    }

    @Test
    fun the_group_currency_is_the_one_at_rate_one() {
        val text = "Date,Title,Paid by A,Paid for A,Currency,Exchange rate\n20230723,Dinner,30,30,USD,1.25\n20230724,Hotel,10,10,EUR,1"

        assertEquals(eur, importer.read(ImportFile("x.csv", text)).baseCurrency)
    }

    @Test
    fun maps_sesterce_category_keys() {
        val rows =
            listOf("grocery", "bed", "seafood-sushi", "plane", "misc", "chess-figures", "spa-lotus-1")
                .joinToString("\n") { "20261201,$it,1,1,EUR,$it" }
        val draft = importer.read(ImportFile("x.csv", "Date,Title,Paid by A,Paid for A,Currency,Category\n$rows"))

        assertEquals(
            listOf("groceries", "accommodation", "dining", "travel", null, "chess-figures", "spa-lotus-1"),
            draft.entries.map { (it.category as? DraftCategoryRef.Preset)?.id ?: (it.category as? DraftCategoryRef.Custom)?.ref },
        )
        assertEquals(listOf("Chess figures", "Spa lotus"), draft.categories.map { it.name })
    }

    @Test
    fun resolves_payers_shares_income_and_transfers() =
        runTest {
            val resolved = resolve(export)
            val group = resolved.group
            val pierre = group.member("Pierre")
            val sophie = group.member("Sophie")
            val brad = group.member("Brad")

            val hotel = group.entries.single { it.title == "Hotel aBis" }
            assertEquals(Money(35800, eur), hotel.paymentsBy(pierre))
            assertEquals(Money(16900, eur), hotel.shareOf(sophie))
            assertEquals(Money(18900, eur), hotel.shareOf(brad))
            assertEquals(1.0, hotel.rateToBase)

            val dinner = group.entries.single { it.title == "Dinner" }
            assertEquals(Money(3000, usd), dinner.total)
            assertEquals(0.8, dinner.rateToBase)

            val refund = group.entries.single { it.title == "Refund" }
            assertEquals(EntryKind.INCOME, refund.kind)
            assertEquals(Money(1200, eur), refund.paymentsBy(brad))
            assertEquals(Money(600, eur), refund.shareOf(pierre))

            val transfer = group.settlements.single()
            assertEquals(pierre to sophie, transfer.from to transfer.to)
            assertEquals(Money(5000, eur), transfer.amount)
            assertEquals("Pierre pays Sophie back", transfer.note)

            assertEquals(emptyList(), resolved.issues)
        }

    @Test
    fun accepts_semicolons_and_decimal_commas() =
        runTest {
            val text = "Date;Title;Paid by A;Paid by B;Paid for A;Paid for B;Currency\n2024-01-02;Taxi;12,50;0;6,25;6,25;EUR"

            val entry = resolve(text).group.entries.single()

            assertEquals(Money(1250, eur), entry.total)
        }

    @Test
    fun unreadable_rows_are_reported_by_line_and_the_rest_imports() =
        runTest {
            val text =
                """
                Date,Title,Paid by A,Paid by B,Paid for A,Paid for B,Currency
                2024-13-40,Bad date,10,0,5,5,EUR
                2024-01-02,Bad amount,ten,0,5,5,EUR

                2024-01-03,Fine,10,0,5,5,EUR
                2024-01-04,Unbalanced,10,0,5,4,EUR
                """.trimIndent()

            val resolved = resolve(text)

            assertEquals(listOf("Fine"), resolved.group.entries.map { it.title })
            assertEquals(
                listOf(2 to "Bad date", 3 to "Bad amount", 6 to "Unbalanced"),
                resolved.issues.map { (it as ImportIssue.Skipped).at.let { at -> at.index to at.title } },
            )
            resolved.issues.forEach {
                val skipped = assertIs<ImportIssue.Skipped>(it)
                assertEquals(ImportOrigin.Kind.LINE, skipped.at.kind)
                assertIs<SkipReason.Invalid>(skipped.reason)
            }
        }

    @Test
    fun without_a_currency_column_the_user_has_to_choose() {
        val draft = importer.read(ImportFile(null, "Date,Title,Paid by A,Paid for A\n2024-01-02,Lunch,5,5"))

        assertNull(draft.baseCurrency)
        assertNull(draft.entries.single().currency)
    }

    @Test
    fun rejects_files_without_the_needed_columns() {
        assertFailsWith<GroupImportException> { importer.read(ImportFile(null, "")) }
        assertFailsWith<GroupImportException> { importer.read(ImportFile(null, "Title,Paid by A,Paid for A")) }
        assertFailsWith<GroupImportException> { importer.read(ImportFile(null, "Date,Title,A,B")) }
    }

    /** The demo group of app.sesterce.io, exported with default options and then with comma decimals and semicolons. */
    private val realExports =
        listOf(
            "﻿" +
                """
                Date,Title,Paid by Alicia,Paid by Jen & Ben,Paid by Tom,Paid for Alicia,Paid for Jen & Ben,Paid for Tom,Currency,Category,Exchange Rate,Comment,Tags
                20261215,Subway,0.0,12.45,0.0,3.11,6.23,3.11,EUR,transport,1,,
                20261215,Tickets,0.0,135.0,0.0,33.75,67.50,33.75,EUR,misc,1,,
                20261214,Repayment,0.0,0.0,41.36,0.0,41.36,0.0,EUR,refund,1,,
                20261206,Refund chocolate,0.0,-11.42,0.0,-2.85,-5.71,-2.85,EUR,food,1,,
                20261203,Groceries,0.0,51.34,0.0,12.84,25.67,12.84,EUR,food,1,,
                20261111,Restaurant,120.0,0.0,0.0,60.0,0.0,60.0,EUR,leisure,1,,
                """.trimIndent(),
            """
            Date;Title;Paid by Alicia;Paid by Jen & Ben;Paid by Tom;Paid for Alicia;Paid for Jen & Ben;Paid for Tom;Currency;Category;Exchange Rate;Comment;Tags
            20261215;Subway;0,0;12,45;0,0;3,11;6,23;3,11;EUR;transport;1;;
            20261215;Tickets;0,0;135,0;0,0;33,75;67,50;33,75;EUR;misc;1;;
            20261214;Repayment;0,0;0,0;41,36;0,0;41,36;0,0;EUR;refund;1;;
            20261206;Refund chocolate;0,0;-11,42;0,0;-2,85;-5,71;-2,85;EUR;food;1;;
            20261203;Groceries;0,0;51,34;0,0;12,84;25,67;12,84;EUR;food;1;;
            20261111;Restaurant;120,0;0,0;0,0;60,0;0,0;60,0;EUR;leisure;1;;
            """.trimIndent(),
        )

    @Test
    fun real_exports_end_at_sesterces_balances() =
        runTest {
            realExports.forEach { text ->
                val resolved = resolve(text)
                val group = resolved.group
                val net = group.balances().net

                assertEquals(emptyList(), resolved.issues)
                assertEquals(5, group.entries.size)
                val repayment = group.settlements.single()
                assertEquals(group.member("Tom") to group.member("Jen & Ben"), repayment.from to repayment.to)
                assertEquals(Money(5232, eur), net[group.member("Jen & Ben")])
                mapOf("Alicia" to 1316L, "Tom" to -6548L).forEach { (name, cents) ->
                    assertTrue(abs(net.getValue(group.member(name)).minorUnits - cents) <= 1, name)
                }
                assertEquals(CategoryId("transport"), group.entries.first().categoryId)
                assertEquals(emptyList(), group.categories)
            }
        }
}
