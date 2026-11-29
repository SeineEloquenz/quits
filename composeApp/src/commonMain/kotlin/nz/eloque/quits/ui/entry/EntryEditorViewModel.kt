package nz.eloque.quits.ui.entry

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nz.eloque.quits.data.fx.FxRates
import nz.eloque.quits.data.fx.RateResult
import nz.eloque.quits.data.repository.GroupRepository
import nz.eloque.quits.data.sync.SyncEngine
import nz.eloque.quits.data.sync.syncQuietly
import nz.eloque.quits.domain.Category
import nz.eloque.quits.domain.CategoryId
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.DefaultSplit
import nz.eloque.quits.domain.Entry
import nz.eloque.quits.domain.EntryId
import nz.eloque.quits.domain.EntryKind
import nz.eloque.quits.domain.Group
import nz.eloque.quits.domain.GroupId
import nz.eloque.quits.domain.Split
import nz.eloque.quits.domain.receipt.ReceiptOcr
import nz.eloque.quits.domain.receipt.detectCurrency
import nz.eloque.quits.resources.Res
import nz.eloque.quits.resources.error_discount_too_large
import nz.eloque.quits.resources.error_exact_sum
import nz.eloque.quits.resources.error_invalid_amount
import nz.eloque.quits.resources.error_invalid_paid
import nz.eloque.quits.resources.error_invalid_percent
import nz.eloque.quits.resources.error_invalid_rate
import nz.eloque.quits.resources.error_invalid_share
import nz.eloque.quits.resources.error_invalid_split
import nz.eloque.quits.resources.error_invalid_total
import nz.eloque.quits.resources.error_items_sum
import nz.eloque.quits.resources.error_no_exact
import nz.eloque.quits.resources.error_no_items
import nz.eloque.quits.resources.error_no_participant
import nz.eloque.quits.resources.error_no_payer
import nz.eloque.quits.resources.error_no_share
import nz.eloque.quits.resources.error_paid_sum
import nz.eloque.quits.resources.error_percent_sum
import nz.eloque.quits.resources.rate_cached
import nz.eloque.quits.resources.rate_fetch_failed
import nz.eloque.quits.resources.scan_failed
import nz.eloque.quits.util.currentOffsetMinutes
import nz.eloque.quits.util.formatLocalDate
import nz.eloque.quits.util.newId
import nz.eloque.quits.util.nowMillis
import org.jetbrains.compose.resources.getString

data class EntryEditorUiState(
    val loaded: Boolean = false,
    val editing: Boolean = false,
    val form: EntryFormState = EntryFormState(),
    val title: String = "",
    val categoryId: CategoryId? = null,
    /** The group's custom categories, for the editor's chips (presets come from the catalog). */
    val categories: List<Category> = emptyList(),
    val note: String = "",
    val error: String? = null,
    /** When the entry was incurred (epoch millis). Defaults to now for a new entry. */
    val spentAt: Long = 0L,
    /** UTC offset the date was entered in. Captured on create, preserved on edit. */
    val tzOffsetMinutes: Int = 0,
    /** The group default as it applies to the current members, for comparing against [form]. */
    val groupDefault: DefaultSplit? = null,
    val scanning: Boolean = false,
    /** Whether the menu to take or choose a receipt photo is open. */
    val scanMenu: Boolean = false,
    /** The one-time download of the text recognition files, while it is offered, running or failed. */
    val scanDownload: ScanDownload? = null,
    /** A scanned receipt awaiting review, shown over the editor. */
    val review: ReceiptReview? = null,
    /** Whether [review] was opened again from lines already applied. */
    val reviewReopened: Boolean = false,
    /** Whether the user changed [review] since it opened. */
    val reviewEdited: Boolean = false,
    /** The receipt the itemized lines came from, for checking them against it again. */
    val appliedReview: ReceiptReview? = null,
    /** The currencies of the group's latest entries, newest first. */
    val recentCurrencies: List<Currency> = emptyList(),
) {
    val kind: EntryKind get() = form.kind
}

sealed interface ScanDownload {
    data class Offered(
        val bytes: Long,
        val source: String,
    ) : ScanDownload

    data class Running(
        val progress: Float,
    ) : ScanDownload

    data object Failed : ScanDownload
}

class EntryEditorViewModel(
    private val repo: GroupRepository,
    private val engine: SyncEngine,
    private val fxRates: FxRates,
    private val groupId: GroupId,
    private val entryId: String?,
    private val kind: EntryKind,
    private val ocr: ReceiptOcr?,
) : EntryFormViewModel() {
    private var rateJob: Job? = null
    private val _state = MutableStateFlow(EntryEditorUiState())
    val state: StateFlow<EntryEditorUiState> = _state.asStateFlow()

    private val _saved = Channel<Unit>(Channel.BUFFERED)
    val saved: Flow<Unit> = _saved.receiveAsFlow()

    init {
        viewModelScope.launch {
            val group = repo.load(groupId) ?: return@launch
            val existing = entryId?.let { id -> group.entries.firstOrNull { it.id.value == id } }
            val recent = group.entries.sortedByDescending { it.spentAt }.map { it.currency }.distinct().take(RECENT_CURRENCIES)
            _state.value = initialState(group, existing, repo.defaultSplitFlow(groupId).first()).copy(recentCurrencies = recent)
        }
    }

    override fun updateForm(transform: (EntryFormState) -> EntryFormState) =
        _state.update {
            it.copy(form = transform(it.form), error = null)
        }

    /** Saves the current split as the group default. */
    fun saveAsDefault() {
        val defaultSplit = _state.value.form.toDefaultSplit() ?: return
        _state.update { it.copy(groupDefault = defaultSplit) }
        viewModelScope.launch {
            repo.setDefaultSplit(groupId, defaultSplit)
            engine.syncQuietly(groupId)
        }
    }

    private fun initialState(
        group: Group,
        existing: Entry?,
        groupDefault: DefaultSplit?,
    ): EntryEditorUiState {
        val members = group.members.map { MemberInput(it.id, it.name) }
        val allIds = members.map { it.id }.toSet()
        val defaultSplit = groupDefault?.takeIf { allIds.isNotEmpty() }?.splitFor(allIds.toList())
        val normalizedDefault = defaultSplit?.let { DefaultSplit.from(it, allIds.toList()) }
        if (existing == null) {
            val now = nowMillis()
            val form =
                EntryFormState(
                    kind = kind,
                    baseCurrency = group.baseCurrency,
                    members = members,
                    currency = group.baseCurrency,
                    equalSelected = allIds,
                    seed = now,
                )
            return EntryEditorUiState(
                loaded = true,
                editing = false,
                form = if (defaultSplit != null && kind == EntryKind.EXPENSE) form.withSplit(defaultSplit) else form,
                groupDefault = normalizedDefault,
                categories = group.categories,
                spentAt = now,
                tzOffsetMinutes = currentOffsetMinutes(),
            )
        }
        val paidMoney = existing.payments.map { it.member }.distinct().associateWith(existing::paymentsBy)
        val paid = paidMoney.entries.associate { (member, money) -> member to money.toDecimalString() }
        val distinctPayers = paidMoney.keys.toList()
        val isEvenSplit =
            distinctPayers.isNotEmpty() &&
                try {
                    val even = Split.Equal(distinctPayers).divide(existing.total)
                    distinctPayers.all { even[it] == paidMoney[it] }
                } catch (_: IllegalArgumentException) {
                    false
                }
        return EntryEditorUiState(
            loaded = true,
            editing = true,
            form =
                EntryFormState(
                    kind = existing.kind,
                    baseCurrency = group.baseCurrency,
                    members = members,
                    amount = existing.total.toDecimalString(),
                    currency = existing.currency,
                    rate = existing.rateToBase.toString(),
                    payerMode = if (isEvenSplit) PayerMode.EQUAL else PayerMode.CUSTOM,
                    payerSelected = distinctPayers.toSet(),
                    paid = paid,
                    seed = existing.spentAt,
                ).withSplit(existing.split),
            groupDefault = normalizedDefault,
            categories = group.categories,
            title = existing.title,
            categoryId = existing.categoryId,
            note = existing.note.orEmpty(),
            spentAt = existing.spentAt,
            tzOffsetMinutes = existing.tzOffsetMinutes,
        )
    }

    fun setTitle(value: String) = _state.update { it.copy(title = value) }

    fun setSpentAt(millis: Long) = _state.update { it.copy(spentAt = millis, form = it.form.copy(seed = millis)) }

    fun setCategoryId(value: CategoryId?) = _state.update { it.copy(categoryId = value) }

    /** Creates a custom category, selects it, and persists it (optimistic: state updates immediately). */
    fun createCategory(
        name: String,
        icon: String,
        color: Long,
    ) {
        val category = Category(CategoryId(newId()), name.trim(), icon, color)
        _state.update { it.copy(categories = it.categories + category, categoryId = category.id) }
        viewModelScope.launch {
            repo.upsertCategory(groupId, category)
            engine.syncQuietly(groupId)
        }
    }

    fun updateCategory(
        id: CategoryId,
        name: String,
        icon: String,
        color: Long,
    ) {
        val category = Category(id, name.trim(), icon, color)
        _state.update { s -> s.copy(categories = s.categories.map { if (it.id == id) category else it }) }
        viewModelScope.launch {
            repo.upsertCategory(groupId, category)
            engine.syncQuietly(groupId)
        }
    }

    fun deleteCategory(id: CategoryId) {
        _state.update { s ->
            s.copy(
                categories = s.categories.filterNot { it.id == id },
                categoryId = if (s.categoryId == id) null else s.categoryId,
            )
        }
        viewModelScope.launch {
            repo.deleteCategory(id)
            engine.syncQuietly(groupId)
        }
    }

    fun setNote(value: String) = _state.update { it.copy(note = value) }

    override fun setCurrency(value: Currency) {
        super.setCurrency(value)
        val base = _state.value.form.baseCurrency
        if (base != null && value != base) {
            fetchRate(value, base)
        }
    }

    /** Fetches the live rate from the entry currency into the group base and prefills the field. */
    private fun fetchRate(
        from: Currency,
        to: Currency,
    ) {
        rateJob?.cancel()
        rateJob =
            viewModelScope.launch {
                updateForm { it.copy(fetchingRate = true, rateNotice = null) }
                try {
                    val result = fxRates.fetch(from, to)
                    val notice =
                        when (result) {
                            is RateResult.Live -> null
                            is RateResult.Cached -> getString(Res.string.rate_cached, formatLocalDate(result.asOf))
                        }
                    updateForm { it.copy(rate = result.rate.rate.toString(), fetchingRate = false, rateNotice = notice) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    val notice = getString(Res.string.rate_fetch_failed)
                    updateForm { it.copy(fetchingRate = false, rateNotice = notice) }
                }
            }
    }

    fun save() {
        viewModelScope.launch {
            if (_state.value.form.splitKind == SplitKind.ITEMIZED) submitDraft()
            val s = _state.value
            val validated =
                when (val outcome = s.form.validate()) {
                    is EntryValidation.Invalid -> {
                        setError(outcome.reason.message())
                        return@launch
                    }

                    is EntryValidation.Valid -> {
                        outcome
                    }
                }

            val entry =
                Entry(
                    EntryId(entryId ?: newId()),
                    s.title.trim().ifEmpty { getString(s.kind.fallbackTitleRes()) },
                    validated.bill.payments,
                    validated.bill.split,
                    validated.rate,
                    spentAt = s.spentAt.takeIf { it > 0L } ?: nowMillis(),
                    tzOffsetMinutes = s.tzOffsetMinutes,
                    categoryId = s.categoryId,
                    note = s.note.trim().ifEmpty { null },
                    kind = s.kind,
                )

            repo.upsertEntry(groupId, entry)
            engine.syncQuietly(groupId)
            _state.update { it.copy(error = null) }
            _saved.send(Unit)
        }
    }

    val canScan: Boolean get() = ocr != null

    private var downloadJob: Job? = null

    /** Opens the scan menu, or first offers to download what text recognition needs. */
    fun openScan() {
        val ocr = ocr ?: return
        viewModelScope.launch {
            val missing = ocr.missingBytes()
            _state.update {
                if (missing ==
                    0L
                ) {
                    it.copy(scanMenu = true)
                } else {
                    it.copy(scanDownload = ScanDownload.Offered(missing, ocr.source))
                }
            }
        }
    }

    fun closeScanMenu() = _state.update { it.copy(scanMenu = false) }

    fun downloadOcr() {
        val ocr = ocr ?: return
        downloadJob?.cancel()
        downloadJob =
            viewModelScope.launch {
                _state.update { it.copy(scanDownload = ScanDownload.Running(0f)) }
                try {
                    ocr.download { progress -> _state.update { it.copy(scanDownload = ScanDownload.Running(progress)) } }
                    _state.update { it.copy(scanDownload = null, scanMenu = true) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    _state.update { it.copy(scanDownload = ScanDownload.Failed) }
                }
            }
    }

    fun dismissOcrDownload() {
        downloadJob?.cancel()
        _state.update { it.copy(scanDownload = null) }
    }

    fun scanReceipt(image: ByteArray) {
        val ocr = ocr ?: return
        _state.update { it.copy(scanning = true) }
        viewModelScope.launch {
            val lines =
                try {
                    ocr.read(image)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            if (lines == null) {
                _state.update { it.copy(scanning = false, error = getString(Res.string.scan_failed)) }
            } else {
                val currency = _state.value.form.currency
                val review =
                    withContext(Dispatchers.Default) {
                        val detected = detectCurrency(lines)
                        receiptReview(image, lines, detected ?: currency, detected)
                    }
                _state.update { it.copy(scanning = false, review = review, reviewReopened = false, reviewEdited = false) }
            }
        }
    }

    fun updateReview(transform: (ReceiptReview) -> ReceiptReview) =
        _state.update { it.copy(review = it.review?.let(transform), reviewEdited = it.review != null) }

    fun dismissReview() = _state.update { it.copy(review = null) }

    fun setReviewCurrency(currency: Currency) =
        _state.update { s ->
            val review = s.review ?: return@update s
            val read = review.inCurrency(currency)
            s.copy(review = read, reviewEdited = s.reviewEdited || read != review)
        }

    fun applyReview() {
        val review = _state.value.review ?: return
        if (review.currency != _state.value.form.currency) setCurrency(review.currency)
        _state.update {
            it.copy(form = it.form.withReview(review), review = null, appliedReview = review.takeIf { review.itemized })
        }
    }

    /** Opens the receipt again with the itemized lines as they are now. */
    fun reopenReview() =
        _state.update { s ->
            val applied = s.appliedReview ?: return@update s
            val review = applied.reopened(s.form.items).inCurrency(s.form.currency)
            s.copy(review = review, reviewReopened = true, reviewEdited = false)
        }

    private fun setError(message: String) = _state.update { it.copy(error = message) }
}

suspend fun EntryValidationError.message(): String =
    when (this) {
        is EntryValidationError.InvalidRate -> getString(Res.string.error_invalid_rate, baseCode)
        is EntryValidationError.InvalidTotal -> getString(Res.string.error_invalid_total)
        is EntryValidationError.InvalidPaid -> getString(Res.string.error_invalid_paid, memberName)
        is EntryValidationError.NoPayer -> getString(Res.string.error_no_payer)
        is EntryValidationError.PaidSumMismatch -> getString(Res.string.error_paid_sum, totalText)
        is EntryValidationError.InvalidSplit -> getString(Res.string.error_invalid_split)
        is EntryValidationError.NoParticipant -> getString(Res.string.error_no_participant)
        is EntryValidationError.InvalidShare -> getString(Res.string.error_invalid_share, memberName)
        is EntryValidationError.NoShare -> getString(Res.string.error_no_share)
        is EntryValidationError.InvalidPercent -> getString(Res.string.error_invalid_percent, memberName)
        is EntryValidationError.PercentSum -> getString(Res.string.error_percent_sum)
        is EntryValidationError.InvalidAmount -> getString(Res.string.error_invalid_amount, memberName)
        is EntryValidationError.NoExact -> getString(Res.string.error_no_exact)
        is EntryValidationError.ExactSum -> getString(Res.string.error_exact_sum)
        is EntryValidationError.NoItems -> getString(Res.string.error_no_items)
        is EntryValidationError.ItemsSum -> getString(Res.string.error_items_sum)
        is EntryValidationError.DiscountTooLarge -> getString(Res.string.error_discount_too_large)
    }

private const val RECENT_CURRENCIES = 3
