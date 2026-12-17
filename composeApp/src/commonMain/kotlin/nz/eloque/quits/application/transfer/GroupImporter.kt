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

    /** Confidence that this importer reads [file], 0 for no or one of the levels below. Higher wins. */
    fun detect(file: ImportFile): Int

    /** Throws [GroupImportException] when [file] is not readable as this format. */
    fun read(file: ImportFile): ImportDraft

    companion object {
        /** The file names the format outright. */
        const val CERTAIN = 100

        /** The file parses as the format with its distinctive fields. */
        const val STRUCTURE = 95

        /** The file has the format's header row. */
        const val HEADER = 80
    }
}

/** A file that cannot be turned into a group. */
class GroupImportException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
