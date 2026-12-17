package nz.eloque.quits.application.transfer

import kotlinx.datetime.LocalDate
import nz.eloque.quits.domain.CategoryId
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.Decimal
import nz.eloque.quits.domain.EntryKind

/** A group as a [GroupImporter] read it, for [DraftResolver] to turn into a group. */
data class ImportDraft(
    val groupName: String?,
    /** Null when the source does not say, so the user has to choose. */
    val baseCurrency: Currency?,
    /** Fresh member ids keep this order, so rounding ties fall on the same members as in the source. */
    val members: List<DraftMember>,
    val categories: List<DraftCategory> = emptyList(),
    val entries: List<DraftEntry> = emptyList(),
    val settlements: List<DraftSettlement> = emptyList(),
    /** Each member's balance as the source app showed it, in [baseCurrency], to check the import against. */
    val expectedBalances: Map<MemberRef, Decimal>? = null,
    /** What the importer already had to leave out while reading. */
    val issues: List<ImportIssue> = emptyList(),
)

data class MemberRef(
    val value: String,
)

data class DraftMember(
    val ref: MemberRef,
    val name: String,
)

data class DraftCategory(
    val ref: String,
    val name: String,
    val icon: String? = null,
    val color: Long? = null,
)

sealed interface DraftCategoryRef {
    data class Custom(
        val ref: String,
    ) : DraftCategoryRef

    /** A built-in category id, kept as is even when this app version does not know it. */
    data class Preset(
        val id: CategoryId,
    ) : DraftCategoryRef
}

sealed interface DraftTime {
    /** [tzOffsetMinutes] null means the device's offset at that instant. */
    data class Instant(
        val millis: Long,
        val tzOffsetMinutes: Int? = null,
    ) : DraftTime

    data class Date(
        val date: LocalDate,
    ) : DraftTime
}

/** Amounts carry the source's signs. An entry whose amounts are all negative is the opposite [kind]. */
data class DraftEntry(
    val title: String,
    val payments: List<Pair<MemberRef, Decimal>>,
    val split: DraftSplit,
    val time: DraftTime,
    /** Null means the group's base currency. */
    val currency: Currency? = null,
    /** Null means look it up, unless [currency] is the base currency. */
    val rateToBase: Double? = null,
    val kind: EntryKind = EntryKind.EXPENSE,
    val category: DraftCategoryRef? = null,
    val note: String? = null,
    /** The line in the source file. */
    val line: Int? = null,
)

sealed interface DraftSplit {
    data class Equal(
        val members: List<MemberRef>,
    ) : DraftSplit

    data class Weighted(
        val weights: Map<MemberRef, Decimal>,
    ) : DraftSplit

    data class Percentage(
        val percent: Map<MemberRef, Decimal>,
    ) : DraftSplit

    data class Exact(
        val amounts: Map<MemberRef, Decimal>,
    ) : DraftSplit

    data class Itemized(
        val items: List<DraftItem>,
    ) : DraftSplit
}

/** A receipt line shared by [participants], equally or when [proportional] in proportion to their other lines. */
data class DraftItem(
    val label: String,
    val amount: Decimal,
    val participants: Set<MemberRef>,
    val proportional: Boolean = false,
)

data class DraftSettlement(
    val from: MemberRef,
    val to: MemberRef,
    val amount: Decimal,
    val time: DraftTime,
    val currency: Currency? = null,
    val rateToBase: Double? = null,
    val note: String? = null,
    /** The line in the source file. */
    val line: Int? = null,
)
