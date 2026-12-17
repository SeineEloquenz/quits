package nz.eloque.quits.application.transfer

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import nz.eloque.quits.data.db.inMemoryDatabase
import nz.eloque.quits.data.fx.FxRates
import nz.eloque.quits.data.fx.RateResult
import nz.eloque.quits.data.repository.GroupRepository
import nz.eloque.quits.data.transfer.GroupJson
import nz.eloque.quits.data.transfer.QuitsJsonImporter
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.Entry
import nz.eloque.quits.domain.EntryId
import nz.eloque.quits.domain.Group
import nz.eloque.quits.domain.GroupId
import nz.eloque.quits.domain.Member
import nz.eloque.quits.domain.MemberId
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.Payment
import nz.eloque.quits.domain.Split
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImportGroupTest {
    private val db = inMemoryDatabase()
    private val repo = GroupRepository(db, deviceId = "dev-1", now = { 1000L })

    @AfterTest fun tearDown() = db.close()

    private val eur = Currency.of("EUR")

    private val noRates =
        object : FxRates {
            override suspend fun fetch(
                from: Currency,
                to: Currency,
            ): RateResult = error("no rates in tests")
        }

    /** Claims files containing [marker] with [score] and reads them as a group without a currency. */
    private class FakeImporter(
        override val id: String,
        private val marker: String,
        private val score: Int,
        private val failure: String? = null,
    ) : GroupImporter {
        override val displayName = id

        override fun detect(file: ImportFile) = if (marker in file.text) score else 0

        override fun read(file: ImportFile): ImportDraft {
            failure?.let { throw GroupImportException(it) }
            val ann = MemberRef("ann")
            return ImportDraft(
                groupName = null,
                baseCurrency = null,
                members = listOf(DraftMember(ann, "Ann")),
                entries =
                    listOf(
                        DraftEntry("Lunch", listOf(ann to Decimal.of(12)), DraftSplit.Equal(listOf(ann)), DraftTime.Instant(0L, 0)),
                    ),
            )
        }
    }

    private fun importer(vararg extra: GroupImporter) = ImportGroup(listOf(QuitsJsonImporter()) + extra, DraftResolver(noRates), repo)

    private fun quitsFile(): ImportFile {
        val ann = MemberId("ann")
        val group =
            Group(
                GroupId("g"),
                "Trip",
                eur,
                listOf(Member(ann, "Ann")),
                listOf(Entry(EntryId("e"), "Lunch", listOf(Payment(ann, Money(1200, eur))), Split.Equal(listOf(ann)))),
            )
        return ImportFile("Trip.quits.json", GroupJson.encode(group))
    }

    @Test
    fun imports_a_quits_file_into_the_database() =
        runTest {
            val ready = assertIs<ImportPreview.Ready>(importer().preview(quitsFile(), "Imported"))

            val id = importer().save(ready.group)

            val stored = repo.groupFlow(id).first()!!
            assertEquals("Trip", stored.name)
            assertEquals(listOf("Lunch"), stored.entries.map { it.title })
            assertEquals("Quits", ready.format.displayName)
            assertEquals(emptyList(), ready.alternatives)
        }

    @Test
    fun unknown_files_are_unrecognized() =
        runTest {
            assertEquals(ImportPreview.Unrecognized, importer().preview(ImportFile("notes.txt", "hello"), "Imported"))
        }

    @Test
    fun picks_the_most_confident_format_and_offers_the_others() =
        runTest {
            val weak = FakeImporter("weak", "Date", 10)
            val strong = FakeImporter("strong", "Date", 50)
            val file = ImportFile("export.2024.csv", "Date,Cost")

            val preview = assertIs<ImportPreview.NeedsBaseCurrency>(importer(weak, strong).preview(file, "Imported"))
            assertEquals("strong", preview.format.id)
            assertEquals(listOf("weak"), preview.alternatives.map { it.id })

            val chosen = assertIs<ImportPreview.Ready>(importer(weak, strong).preview(file, "Imported", format = weak, baseCurrency = eur))
            assertEquals("weak", chosen.format.id)
            assertEquals(listOf("strong"), chosen.alternatives.map { it.id })
            assertEquals("export.2024", chosen.group.name)
        }

    @Test
    fun read_failures_name_the_format() =
        runTest {
            val broken = FakeImporter("broken", "Date", 10, failure = "bad header")

            val failed = assertIs<ImportPreview.Failed>(importer(broken).preview(ImportFile(null, "Date"), "Imported"))

            assertEquals("broken", failed.format.id)
            assertEquals("bad header", failed.reason)
        }

    @Test
    fun a_crashing_importer_does_not_break_the_others() =
        runTest {
            val crashing =
                object : GroupImporter {
                    override val id = "crashing"
                    override val displayName = id

                    override fun detect(file: ImportFile): Int = error("detect crashed")

                    override fun read(file: ImportFile): ImportDraft = error("read crashed")
                }

            assertIs<ImportPreview.Ready>(importer(crashing).preview(quitsFile(), "Imported"))
            val failed = assertIs<ImportPreview.Failed>(importer(crashing).preview(quitsFile(), "Imported", format = crashing))
            assertEquals("read crashed", failed.reason)
        }
}
