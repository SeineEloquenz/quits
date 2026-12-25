package nz.eloque.quits.ui.entry

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import nz.eloque.quits.data.crypto.GroupCrypto
import nz.eloque.quits.data.db.inMemoryDatabase
import nz.eloque.quits.data.fx.FxRates
import nz.eloque.quits.data.fx.RateResult
import nz.eloque.quits.data.repository.GroupRepository
import nz.eloque.quits.data.sync.Relay
import nz.eloque.quits.data.sync.SyncEngine
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.EntryKind
import nz.eloque.quits.domain.Group
import nz.eloque.quits.domain.GroupId
import nz.eloque.quits.domain.Member
import nz.eloque.quits.domain.MemberId
import nz.eloque.quits.domain.receipt.OcrLine
import nz.eloque.quits.domain.receipt.ReceiptOcr
import nz.eloque.quits.domain.receipt.receiptRow
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EntryEditorScanTest {
    private val db = inMemoryDatabase()
    private val repo = GroupRepository(db, deviceId = "dev", now = { 1L })
    private val a = MemberId("a")
    private val turns = mutableListOf<Int>()
    private var failure: Throwable? = null

    private val ocr =
        object : ReceiptOcr {
            override suspend fun read(
                image: ByteArray,
                quarterTurns: Int,
            ): List<OcrLine> {
                failure?.let { throw it }
                turns += quarterTurns
                return receiptRow("Kaffee", "3,40", 0) + receiptRow("Kuchen", "4,10", 1) +
                    receiptRow("Summe", "7,50", 2) + receiptRow("Karte", "7,50", 3)
            }
        }

    private val relay =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Relay::class.java)) { _, method, _ -> error(method.name) } as Relay

    private val noRates =
        object : FxRates {
            override suspend fun fetch(
                from: Currency,
                to: Currency,
            ): RateResult = error("offline")
        }

    @BeforeTest fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest fun tearDown() {
        Dispatchers.resetMain()
        db.close()
    }

    private suspend fun EntryEditorViewModel.await(condition: (EntryEditorUiState) -> Boolean) =
        withTimeout(10_000) { state.first(condition) }

    private suspend fun editor() = loadingEditor().also { it.await { s -> s.loaded } }

    private suspend fun loadingEditor(): EntryEditorViewModel {
        repo.importGroup(Group(GroupId("g"), "Trip", Currency.of("EUR"), listOf(Member(a, "Ann"))))
        val engine = SyncEngine(db, relay, GroupCrypto(), deviceId = "dev")
        return EntryEditorViewModel(repo, engine, noRates, GroupId("g"), null, EntryKind.EXPENSE, ocr)
    }

    @Test
    fun a_scan_opens_the_review_and_applying_it_fills_the_items() =
        runBlocking<Unit> {
            val editor = editor()
            editor.scanReceipt { ByteArray(1) }
            editor.await { it.review != null }
            editor.updateReview { it.withEveryone(listOf(a), onlyUnassigned = false) }
            editor.applyReview()
            val state = editor.state.value
            assertNull(state.review)
            assertEquals(listOf("Kaffee", "Kuchen"), state.form.items.map { it.label })
            assertEquals("7.50", state.form.amount)
        }

    @Test
    fun a_photo_that_arrives_before_the_group_still_shows_the_progress() =
        runBlocking<Unit> {
            val photo = CompletableDeferred<ByteArray>()
            val editor = loadingEditor()
            editor.scanReceipt { photo.await() }
            assertTrue(editor.await { it.loaded && it.scanning }.scanning)
            photo.complete(ByteArray(1))
            assertFalse(editor.await { it.review != null }.scanning)
        }

    @Test
    fun rotating_reads_the_same_photo_again_and_drops_changes() =
        runBlocking<Unit> {
            val editor = editor()
            editor.scanReceipt { ByteArray(1) }
            editor.await { it.review != null }
            editor.updateReview { it.withEveryone(listOf(a), onlyUnassigned = false) }
            editor.rotateReceipt()
            val state = editor.await { it.review?.quarterTurns == 1 }
            assertEquals(listOf(0, 1), turns)
            assertFalse(state.reviewEdited)
            assertEquals(2, state.review?.unassigned?.size)
        }

    @Test
    fun an_unreadable_photo_or_an_error_reports_a_failed_scan() =
        runBlocking<Unit> {
            val editor = editor()
            editor.scanReceipt { null }
            assertFalse(editor.await { it.scanFailed }.scanning)
            editor.dismissScanFailure()
            failure = OutOfMemoryError()
            editor.scanReceipt { ByteArray(1) }
            assertFalse(editor.await { it.scanFailed }.scanning)
        }
}
