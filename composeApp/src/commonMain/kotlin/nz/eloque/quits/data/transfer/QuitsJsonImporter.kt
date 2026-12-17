package nz.eloque.quits.data.transfer

import nz.eloque.quits.application.transfer.GroupImporter
import nz.eloque.quits.application.transfer.ImportDraft
import nz.eloque.quits.application.transfer.ImportFile

class QuitsJsonImporter : GroupImporter {
    override val id = "quits-json"
    override val displayName = "Quits"
    override val lossless = true

    override fun detect(file: ImportFile): Int = if (GroupJson.isGroupDocument(file.text)) GroupImporter.CERTAIN else 0

    override fun read(file: ImportFile): ImportDraft = GroupJson.read(file.text)
}
