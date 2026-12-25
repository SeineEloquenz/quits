package nz.eloque.quits.ui.entry

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import nz.eloque.quits.domain.MemberId

/** What the user has picked and opened while reviewing a receipt. Lines go by their id, the total by [RECEIPT_TOTAL]. */
@Stable
internal class ReviewSelection(
    person: MemberId? = null,
    selected: String? = null,
    editing: String? = null,
) {
    /** Whose lines a tap marks. */
    var person by mutableStateOf(person)
    var selected by mutableStateOf(selected)
        private set
    var editing by mutableStateOf(editing)

    /** Counts up with every selection, so selecting the same line twice scrolls to it again. */
    var scrollRequest by mutableIntStateOf(0)
        private set

    fun select(id: String) {
        selected = id
        scrollRequest++
    }

    fun togglePerson(id: MemberId) {
        person = if (person == id) null else id
        selected = null
        editing = null
    }

    companion object {
        val Saver =
            listSaver<ReviewSelection, String?>(
                save = { listOf(it.person?.value, it.selected, it.editing) },
                restore = { (person, selected, editing) -> ReviewSelection(person?.let(::MemberId), selected, editing) },
            )
    }
}
