package nz.eloque.quits.application.transfer

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nz.eloque.quits.data.repository.GroupRepository
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.Group
import nz.eloque.quits.domain.GroupId

sealed interface ImportPreview {
    data object Unrecognized : ImportPreview

    sealed interface Recognized : ImportPreview {
        val format: GroupImporter

        /** Other formats that also claim the file, best first. */
        val alternatives: List<GroupImporter>
    }

    data class Failed(
        override val format: GroupImporter,
        override val alternatives: List<GroupImporter>,
        val reason: String,
    ) : Recognized

    data class NeedsBaseCurrency(
        override val format: GroupImporter,
        override val alternatives: List<GroupImporter>,
    ) : Recognized

    data class Ready(
        override val format: GroupImporter,
        override val alternatives: List<GroupImporter>,
        val group: Group,
        val issues: List<ImportIssue>,
    ) : Recognized
}

/** Creates a new, unshared local group from a file of any registered [GroupImporter] format. */
class ImportGroup(
    private val importers: List<GroupImporter>,
    private val resolver: DraftResolver,
    private val repo: GroupRepository,
) {
    /** Reads [file] as [format], or as the best matching format when null. [fallbackName] names a group whose file has none. */
    suspend fun preview(
        file: ImportFile,
        fallbackName: String,
        format: GroupImporter? = null,
        baseCurrency: Currency? = null,
        fetchRates: Boolean = false,
    ): ImportPreview =
        withContext(Dispatchers.Default) {
            val matching =
                importers
                    .map { it to score(it, file) }
                    .filter { it.second > 0 }
                    .sortedWith(compareByDescending<Pair<GroupImporter, Int>> { it.second }.thenBy { it.first.id })
                    .map { it.first }
            val chosen = format ?: matching.firstOrNull() ?: return@withContext ImportPreview.Unrecognized
            val alternatives = matching - chosen
            try {
                val draft = chosen.read(file)
                val name = file.name?.replace(EXTENSION, "")?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackName
                when (val resolution = resolver.resolve(draft, baseCurrency, name, fetchRates)) {
                    Resolution.NeedsBaseCurrency -> ImportPreview.NeedsBaseCurrency(chosen, alternatives)
                    is Resolution.Resolved -> ImportPreview.Ready(chosen, alternatives, resolution.group, resolution.issues)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ImportPreview.Failed(chosen, alternatives, e.message.orEmpty())
            }
        }

    private fun score(
        importer: GroupImporter,
        file: ImportFile,
    ): Int =
        try {
            importer.detect(file)
        } catch (_: Exception) {
            0
        }

    suspend fun save(group: Group): GroupId {
        repo.importGroup(group)
        return group.id
    }
}

private val EXTENSION = Regex("""(\.quits)?\.(json|csv|txt)$""", RegexOption.IGNORE_CASE)
