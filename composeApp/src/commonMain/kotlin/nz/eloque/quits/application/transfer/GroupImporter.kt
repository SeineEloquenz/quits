package nz.eloque.quits.application.transfer

data class ImportFile(
    val name: String?,
    val text: String,
)

/** Reads one file format into an [ImportDraft]. Register implementations in the import Koin module. */
interface GroupImporter {
    val id: String

    /** The source app's name, which is not translated. */
    val displayName: String

    /** True when the format carries a Quits group exactly, so its imports need no review. */
    val lossless: Boolean get() = false

    /** Confidence that this importer reads [file]. 0 means no, higher wins. */
    fun detect(file: ImportFile): Int

    /** Throws [GroupImportException] when [file] is not readable as this format. */
    fun read(file: ImportFile): ImportDraft
}

/** A file that cannot be turned into a group. */
class GroupImportException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
