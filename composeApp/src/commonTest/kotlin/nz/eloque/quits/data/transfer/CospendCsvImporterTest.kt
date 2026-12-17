package nz.eloque.quits.data.transfer

import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import nz.eloque.quits.application.transfer.DraftResolver
import nz.eloque.quits.application.transfer.FakeRateLookup
import nz.eloque.quits.application.transfer.GroupImporter
import nz.eloque.quits.application.transfer.ImportFile
import nz.eloque.quits.application.transfer.ImportIssue
import nz.eloque.quits.application.transfer.ImportOrigin
import nz.eloque.quits.application.transfer.Resolution
import nz.eloque.quits.application.transfer.SkipReason
import nz.eloque.quits.application.transfer.member
import nz.eloque.quits.domain.CategoryId
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.Split
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class CospendCsvImporterTest {
    private val importer = CospendCsvImporter()
    private val eur = Currency.of("EUR")

    private val rates = FakeRateLookup()

    private val export =
        """
        id,name,weight,active,color
        1,Alice,1,1,#ff0000
        2,Bob,2,1,#00ff00
        3,"Carol, Jr",1,0,#0000ff

        what,amount,date,timestamp,payer_name,payer_weight,payer_active,owers,owerids,repeat,repeatfreq,repeatallactive,repeatuntil,categoryid,paymentmode,paymentmodeid,comment,deleted
        Groceries,30,2024-01-01,1704110400,Alice,1,1,"Alice,Bob,Carol, Jr","1,2,3",n,1,0,,5,c,1,From+the+market%21,0
        Pizza,20,2024-01-02,1704196800,Bob,2,1,"Alice,Carol, Jr","1,3",n,1,0,,0,n,0,,0
        Paid back,15,2024-01-03,1704283200,Bob,2,1,Alice,1,n,1,0,,-11,n,0,,0
        Trashed,99,2024-01-04,1704369600,Alice,1,1,Bob,2,n,1,0,,0,n,0,,1
        Broken,abc,2024-01-05,1704456000,Alice,1,1,Bob,2,n,1,0,,0,n,0,,0

        categoryname,categoryid,icon,color
        Garden,5,🌱,#ffaa00
        Unused,6,x,#000000

        paymentmodename,paymentmodeid,icon,color
        Card,1,💳,#123456

        currencyname,exchange_rate
        EUR,1
        USD,1.1
        """.trimIndent()

    private suspend fun resolve(
        text: String,
        baseCurrency: Currency? = null,
    ): Resolution.Resolved {
        val draft = importer.read(ImportFile("trip.csv", text))
        return assertIs<Resolution.Resolved>(DraftResolver(rates) { TimeZone.UTC }.resolve(draft, baseCurrency, "trip"))
    }

    @Test
    fun detects_a_bills_section() {
        assertEquals(GroupImporter.HEADER, importer.detect(ImportFile("x.csv", export)))
        assertEquals(0, importer.detect(ImportFile("x.csv", "Date,Description,Category,Cost,Currency,A\n2024-01-01,x,General,1,EUR,1")))
    }

    @Test
    fun reads_every_section() =
        runTest {
            val resolved = resolve(export)
            val group = resolved.group
            val alice = group.member("Alice")
            val bob = group.member("Bob")
            val carol = group.member("Carol, Jr")

            assertEquals(eur, group.baseCurrency)
            assertEquals(listOf("Groceries", "Pizza"), group.entries.map { it.title })

            val (groceries, pizza) = group.entries
            assertEquals(Money(3000, eur), groceries.paymentsBy(alice))
            assertEquals(Split.Shares(mapOf(alice to 1L, bob to 2L, carol to 1L)), groceries.split)
            assertEquals("From the market!", groceries.note)
            assertEquals(1704110400000, groceries.spentAt)
            val grocery = group.categories.single()
            assertEquals("Garden" to 0xFFFFAA00, grocery.name to grocery.color)
            assertEquals(grocery.id, groceries.categoryId)

            assertEquals(Split.Equal(listOf(alice, carol)), pizza.split)
            assertNull(pizza.categoryId)

            val settlement = group.settlements.single()
            assertEquals(bob to alice, settlement.from to settlement.to)
            assertEquals(Money(1500, eur), settlement.amount)

            val skipped = assertIs<ImportIssue.Skipped>(resolved.issues.single())
            assertEquals(ImportOrigin(ImportOrigin.Kind.LINE, 11, "Broken"), skipped.at)
            assertIs<SkipReason.Invalid>(skipped.reason)
        }

    @Test
    fun bills_alone_take_weights_from_the_payer_column() =
        runTest {
            val text = "what,amount,date,payer_name,payer_weight,owers\nTaxi,12.5,2024-02-01,Dan,3,\"Dan,Eve\""

            assertNull(importer.read(ImportFile(null, text)).baseCurrency)
            val group = resolve(text, baseCurrency = eur).group

            assertEquals(Split.Shares(mapOf(group.member("Dan") to 3L, group.member("Eve") to 1L)), group.entries.single().split)
            assertEquals(Money(1250, eur), group.entries.single().total)
        }

    @Test
    fun main_currency_names_resolve_the_same_everywhere() {
        fun currency(name: String) =
            importer
                .read(
                    ImportFile(
                        null,
                        "what,amount,date,payer_name,payer_weight,owers\nTaxi,1,2024-02-01,Dan,1,Dan\n\ncurrencyname,exchange_rate\n$name,1",
                    ),
                )
                .baseCurrency

        assertEquals(eur, currency("Euro"))
        assertEquals(eur, currency("€"))
        assertEquals(Currency.of("CHF"), currency("CHF"))
        assertNull(currency("$"))
    }

    @Test
    fun blank_weights_count_as_one() =
        runTest {
            val text = "what,amount,date,payer_name,payer_weight,owers\nTaxi,10,2024-02-01,Dan,,\"Dan,Eve\""

            val group = resolve(text, baseCurrency = eur).group

            assertEquals(Split.Equal(listOf(group.member("Dan"), group.member("Eve"))), group.entries.single().split)
        }

    @Test
    fun reads_a_moneybuster_export() =
        runTest {
            val text =
                """
                what,amount,date,timestamp,payer_name,payer_weight,payer_active,owers,repeat,categoryid,paymentmode
                "deleteMeIfYouWant",1.0,1970-01-01,666,"Dora",3.0,1,"Dora,",n,0,n
                "deleteMeIfYouWant",1.0,1970-01-01,666,"Bob",2.0,1,"Bob,",n,0,n
                "deleteMeIfYouWant",1.0,1970-01-01,666,"Alice",1.0,1,"Alice,",n,0,n
                "Fondue Bern",1.23456789E7,2026-12-16,1797459739,"Alice",1.0,1,"Bob,Alice,Dora,",n,-1,n
                "Flat",450.0,2026-12-17,1797546139,"Erin",1.0,1,"Erin,Bob,",n,-3,n
                """.trimIndent()

            val group = resolve(text, baseCurrency = eur).group
            val fondue = group.entries.first()

            assertEquals(listOf("Dora", "Bob", "Alice", "Erin"), group.members.map { it.name })
            assertEquals(Money(1234567890, eur), fondue.total)
            assertEquals(
                Split.Shares(mapOf(group.member("Bob") to 2L, group.member("Alice") to 1L, group.member("Dora") to 3L)),
                fondue.split,
            )
            assertEquals(CategoryId("groceries"), fondue.categoryId)
            assertEquals(group.categories.single { it.name == "Rent" }.id, group.entries.last().categoryId)
        }

    @Test
    fun reads_a_cospend_server_export() =
        runTest {
            val text =
                """
                id,name,weight,active,color
                7,Anna,1,1,#1e90ff
                8,"Ben, Jr",1.5,1,#ff4500

                what,amount,date,timestamp,payer_name,payer_weight,payer_active,owers,owerids,repeat,repeatfreq,repeatallactive,repeatuntil,categoryid,paymentmode,paymentmodeid,comment,deleted
                Lebensmittel,36,2026-12-01,1796121600,Anna,1,1,"Anna,Ben, Jr","7,8",n,1,0,,31,n,0,Wochenmarkt,0
                Miete,900,2026-12-02,1796208000,"Ben, Jr",1.5,1,"Anna,Ben, Jr","7,8",n,1,0,,33,n,42,,0
                Zurück,20,2026-12-03,1796294400,Anna,1,1,"Ben, Jr",8,n,1,0,,-11,n,0,,0

                categoryname,categoryid,icon,color
                Einkauf,31,🛒,#ffaa00
                Miete,33,🏠,#da8733

                paymentmodename,paymentmodeid,icon,color
                Karte,42,💳,#FF7F50

                currencyname,exchange_rate
                €,1
                USD,1.1
                """.trimIndent()

            val group = resolve(text).group
            val anna = group.member("Anna")
            val ben = group.member("Ben, Jr")
            val (groceries, rent) = group.entries

            assertEquals(eur, group.baseCurrency)
            assertEquals(Split.Shares(mapOf(anna to 2L, ben to 3L)), groceries.split)
            assertEquals(CategoryId("groceries"), groceries.categoryId)
            assertEquals(group.categories.single { it.name == "Miete" }.id, rent.categoryId)
            assertEquals(Money(90000, eur), rent.paymentsBy(ben))
            assertEquals(anna to ben, group.settlements.single().let { it.from to it.to })
        }
}
