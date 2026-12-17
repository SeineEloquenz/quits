package nz.eloque.quits.data.sync

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The opaque per-record payload the relay stores. Group-id-free: which group a record belongs to is
 * contextual (the sync container), so the same payload works regardless of each device's local id.
 * The `type` discriminator routes a pulled record to the right table.
 */
@Serializable
sealed interface SyncPayload {
    @Serializable
    @SerialName("group")
    data class Group(
        val name: String,
        val baseCurrency: String,
    ) : SyncPayload

    @Serializable
    @SerialName("member")
    data class Member(
        val id: String,
        val name: String,
        val color: Long?,
    ) : SyncPayload

    @Serializable
    @SerialName("entry")
    data class Entry(
        val id: String,
        val title: String,
        val amountMinor: Long,
        val currency: String,
        val rateToBase: Double,
        val categoryId: String?,
        val spentAt: Long,
        val tzOffsetMinutes: Int = 0,
        val note: String?,
        val splitType: String,
        val kind: String = "EXPENSE",
        val payers: List<Payer>,
        val splits: List<SplitLine>,
        /** Line items for an itemized split; null/absent for every other split kind. */
        val items: List<ItemLine>? = null,
    ) : SyncPayload

    @Serializable
    @SerialName("category")
    data class Category(
        val id: String,
        val name: String,
        val icon: String,
        val color: Long,
    ) : SyncPayload

    @Serializable
    @SerialName("settlement")
    data class Settlement(
        val id: String,
        val fromMember: String,
        val toMember: String,
        val amountMinor: Long,
        val currency: String,
        val rateToBase: Double,
        val paidAt: Long,
        val tzOffsetMinutes: Int = 0,
        val note: String?,
    ) : SyncPayload

    @Serializable
    @SerialName("default_split")
    data class DefaultSplit(
        val kind: String,
        val weights: Map<String, Long>,
    ) : SyncPayload

    @Serializable
    data class Payer(
        val id: String,
        val memberId: String,
        val amountMinor: Long,
    )

    @Serializable
    data class SplitLine(
        val id: String,
        val memberId: String,
        val shareMinor: Long,
        val weight: Double?,
    )

    @Serializable
    data class ItemLine(
        val label: String,
        val amountMinor: Long,
        val participants: List<String>,
        val proportional: Boolean = false,
    )
}
