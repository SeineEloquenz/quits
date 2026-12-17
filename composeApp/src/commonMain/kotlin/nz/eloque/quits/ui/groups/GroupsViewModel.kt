package nz.eloque.quits.ui.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import nz.eloque.quits.application.transfer.GroupImporter
import nz.eloque.quits.application.transfer.ImportFile
import nz.eloque.quits.application.transfer.ImportGroup
import nz.eloque.quits.application.transfer.ImportIssue
import nz.eloque.quits.application.transfer.ImportPreview
import nz.eloque.quits.application.transfer.SkipReason
import nz.eloque.quits.data.invite.InviteLink
import nz.eloque.quits.data.repository.GroupRepository
import nz.eloque.quits.data.repository.GroupSummary
import nz.eloque.quits.data.sync.SyncEngine
import nz.eloque.quits.data.sync.SyncSettings
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.Group
import nz.eloque.quits.domain.GroupId
import nz.eloque.quits.domain.deviceCurrency
import nz.eloque.quits.resources.Res
import nz.eloque.quits.resources.add_group_import_failed
import nz.eloque.quits.resources.groups_join_not_found
import nz.eloque.quits.resources.import_default_name
import nz.eloque.quits.resources.import_unrecognized
import nz.eloque.quits.ui.sync.toSyncMessage
import nz.eloque.quits.util.newId
import org.jetbrains.compose.resources.getString

data class GroupsUiState(
    val groups: List<GroupSummary> = emptyList(),
    val loaded: Boolean = false,
)

/** A row for the Groups home list: the summary plus what only a loaded [Group] can tell us. */
data class GroupHomeRow(
    val id: GroupId,
    val name: String,
    val baseCurrency: Currency,
    val memberCount: Int,
    /** True once every member's net balance is zero (or there are no members yet). */
    val settled: Boolean,
    val archived: Boolean,
)

sealed interface GroupsEvent {
    data class GroupReady(
        val id: GroupId,
    ) : GroupsEvent
}

class GroupsViewModel(
    private val repo: GroupRepository,
    private val engine: SyncEngine,
    private val settings: SyncSettings,
    private val importGroup: ImportGroup,
) : ViewModel() {
    val state: StateFlow<GroupsUiState> =
        repo
            .groupsFlow()
            .map { GroupsUiState(it, loaded = true) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GroupsUiState())

    private val _events = MutableSharedFlow<GroupsEvent>()
    val events = _events.asSharedFlow()

    /** [state]'s groups, each paired with its live balance status; rebuilds the inner combine when the set of groups changes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val homeRows: StateFlow<List<GroupHomeRow>> =
        state
            .flatMapLatest { s ->
                if (s.groups.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    combine(s.groups.map { summary -> repo.groupFlow(summary.id).map { summary to it } }) { pairs ->
                        pairs.map { (summary, group) -> summary.toHomeRow(group) }
                    }
                }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * The group the home screen should show: the persisted selection when it still exists,
     * otherwise the first group, or null while loading / when there are none.
     */
    val activeGroup: StateFlow<GroupId?> =
        combine(state, settings.activeGroupIdFlow) { s, activeId ->
            val active = activeId?.let(::GroupId)
            when {
                !s.loaded -> null
                active != null && s.groups.any { it.id == active } -> active
                else -> s.groups.firstOrNull()?.id
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var synced = false

    /** Syncs every shared group, at most once per view model. */
    fun syncOnce() {
        if (synced) return
        synced = true
        viewModelScope.launch {
            engine.syncAll()
        }
    }

    suspend fun setActiveGroup(id: GroupId) {
        settings.activeGroupId = id.value
        _events.emit(GroupsEvent.GroupReady(id))
    }

    fun createGroup(
        name: String,
        currency: Currency,
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        viewModelScope.launch {
            val id = GroupId(newId())
            repo.saveGroup(Group(id, trimmedName, currency, members = emptyList()))
            setActiveGroup(id)
        }
    }

    fun join(code: String) {
        val trimmed = code.trim().let { InviteLink.parse(it) ?: it }
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            try {
                val id = engine.join(trimmed)
                if (id == null) {
                    _error.value = getString(Res.string.groups_join_not_found, trimmed)
                } else {
                    _error.value = null
                    setActiveGroup(id)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = e.toSyncMessage()
            }
        }
    }

    fun clearError() {
        _error.value = null
    }

    private val _importError = MutableStateFlow<String?>(null)
    val importError: StateFlow<String?> = _importError.asStateFlow()

    private val _importReview = MutableStateFlow<ImportReview?>(null)
    val importReview: StateFlow<ImportReview?> = _importReview.asStateFlow()

    private var importJob: Job? = null

    /** Runs [block] as the only import work, cancelling what an earlier pick or choice started. */
    private fun importWork(block: suspend () -> Unit) {
        importJob?.cancel()
        importJob = viewModelScope.launch { block() }
    }

    /** Reads a picked file. Imports a lossless file right away when nothing needs attention, otherwise opens [importReview]. */
    fun importFile(
        name: String?,
        text: String,
    ) {
        importWork {
            _importError.value = null
            val review = review(ImportFile(name, text))
            val preview = review?.preview
            when {
                review == null -> _importError.value = getString(Res.string.import_unrecognized)
                preview is ImportPreview.Failed && preview.alternatives.isEmpty() ->
                    _importError.value = getString(Res.string.add_group_import_failed, preview.reason)
                preview is ImportPreview.Ready &&
                    preview.format.lossless &&
                    preview.issues.isEmpty() &&
                    preview.alternatives.isEmpty() &&
                    !review.askCurrency ->
                    save(preview.group)
                else -> _importReview.value = review
            }
        }
    }

    fun chooseImportFormat(format: GroupImporter) {
        val review = _importReview.value ?: return
        importWork { _importReview.value = review(review.file, format) ?: review }
    }

    fun chooseImportCurrency(currency: Currency) {
        val review = _importReview.value ?: return
        importWork { _importReview.value = review(review.file, review.preview.format, currency) ?: review }
    }

    /** Saves the reviewed group, first fetching the rates it lacks. Keeps the review open when they cannot be fetched. */
    fun confirmImport() {
        val review = _importReview.value ?: return
        val ready = review.preview as? ImportPreview.Ready ?: return
        if (ready.issues.none { it is ImportIssue.RatesToFetch }) {
            _importReview.value = null
            importWork { save(ready.group) }
            return
        }
        _importReview.value = review.copy(fetching = true, fetchFailed = false)
        importWork {
            val fallbackName = getString(Res.string.import_default_name)
            val fetched = importGroup.preview(review.file, fallbackName, ready.format, review.baseCurrency, fetchRates = true)
            if (fetched is ImportPreview.Ready && fetched.issues.none { it is ImportIssue.Skipped && it.reason == SkipReason.NoRate }) {
                _importReview.value = null
                save(fetched.group)
            } else {
                _importReview.value = review.copy(fetchFailed = true)
            }
        }
    }

    fun dismissImport() {
        importJob?.cancel()
        _importReview.value = null
    }

    /** Previews [file], asking for a currency, preset to the device's, when the file does not name one. */
    private suspend fun review(
        file: ImportFile,
        format: GroupImporter? = null,
        baseCurrency: Currency? = null,
    ): ImportReview? {
        val fallbackName = getString(Res.string.import_default_name)
        val preview = importGroup.preview(file, fallbackName, format, baseCurrency)
        if (preview !is ImportPreview.NeedsBaseCurrency) {
            return (preview as? ImportPreview.Recognized)?.let { ImportReview(file, it, baseCurrency) }
        }
        val currency = baseCurrency ?: deviceCurrency()
        val withCurrency = importGroup.preview(file, fallbackName, preview.format, currency) as? ImportPreview.Recognized ?: return null
        return ImportReview(file, withCurrency, currency)
    }

    private suspend fun save(group: Group) {
        setActiveGroup(importGroup.save(group))
    }
}

/** A picked file awaiting the user's go-ahead. A non-null [baseCurrency] was chosen here because the file names none. */
data class ImportReview(
    val file: ImportFile,
    val preview: ImportPreview.Recognized,
    val baseCurrency: Currency? = null,
    val fetching: Boolean = false,
    val fetchFailed: Boolean = false,
) {
    val askCurrency: Boolean get() = baseCurrency != null
}

private fun GroupSummary.toHomeRow(group: Group?): GroupHomeRow =
    GroupHomeRow(
        id = id,
        name = name,
        baseCurrency = baseCurrency,
        memberCount = group?.members?.size ?: 0,
        settled = group?.balances()?.net?.values?.all { it.isZero } ?: true,
        archived = archived,
    )
