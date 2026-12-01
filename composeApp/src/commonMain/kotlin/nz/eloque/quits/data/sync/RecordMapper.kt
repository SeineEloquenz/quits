package nz.eloque.quits.data.sync

import kotlinx.serialization.json.Json
import nz.eloque.quits.data.db.CategoryEntity
import nz.eloque.quits.data.db.DefaultSplitEntity
import nz.eloque.quits.data.db.EntryEntity
import nz.eloque.quits.data.db.EntryItemEntity
import nz.eloque.quits.data.db.EntryItemParticipantEntity
import nz.eloque.quits.data.db.EntryPayerEntity
import nz.eloque.quits.data.db.EntrySplitEntity
import nz.eloque.quits.data.db.EntryWithLines
import nz.eloque.quits.data.db.GroupEntity
import nz.eloque.quits.data.db.ItemWithParticipants
import nz.eloque.quits.data.db.MemberEntity
import nz.eloque.quits.data.db.SettlementEntity
import nz.eloque.quits.data.db.SyncMeta

/**
 * Converts Room rows to/from opaque [SyncRecord]s. Payloads never carry the group id (it's
 * contextual); on apply the caller supplies the local `groupId` of the sync container.
 */
object RecordMapper {
    /** The singleton group record's id within a container (the group has no row-level id to use). */
    const val GROUP_RECORD_ID = "group"

    const val DEFAULT_SPLIT_RECORD_ID = "default_split"

    fun record(defaultSplit: DefaultSplitEntity): SyncRecord =
        SyncRecord(
            id = DEFAULT_SPLIT_RECORD_ID,
            updatedAt = defaultSplit.sync.updatedAt,
            deviceId = defaultSplit.sync.deviceId,
            deleted = defaultSplit.sync.deleted,
            payload = SyncPayload.DefaultSplit(defaultSplit.kind, Json.decodeFromString(defaultSplit.weights)),
        )

    fun defaultSplitEntity(
        payload: SyncPayload.DefaultSplit,
        groupId: String,
        meta: SyncMeta,
    ): DefaultSplitEntity = DefaultSplitEntity(groupId, payload.kind, Json.encodeToString(payload.weights), meta)

    fun record(group: GroupEntity): SyncRecord =
        SyncRecord(
            id = GROUP_RECORD_ID,
            updatedAt = group.sync.updatedAt,
            deviceId = group.sync.deviceId,
            deleted = group.sync.deleted,
            payload = SyncPayload.Group(group.name, group.baseCurrency),
        )

    fun record(member: MemberEntity): SyncRecord =
        SyncRecord(
            id = member.id,
            updatedAt = member.sync.updatedAt,
            deviceId = member.sync.deviceId,
            deleted = member.sync.deleted,
            payload = SyncPayload.Member(member.id, member.name, member.color),
        )

    fun record(withLines: EntryWithLines): SyncRecord {
        val e = withLines.entry
        return SyncRecord(
            id = e.id,
            updatedAt = e.sync.updatedAt,
            deviceId = e.sync.deviceId,
            deleted = e.sync.deleted,
            payload =
                SyncPayload.Entry(
                    id = e.id,
                    title = e.title,
                    amountMinor = e.amountMinor,
                    currency = e.currency,
                    rateToBase = e.rateToBase,
                    categoryId = e.categoryId,
                    spentAt = e.spentAt,
                    tzOffsetMinutes = e.tzOffsetMinutes,
                    note = e.note,
                    splitType = e.splitType,
                    kind = e.kind,
                    payers = withLines.payers.map { SyncPayload.Payer(it.id, it.memberId, it.amountMinor) },
                    splits = withLines.splits.map { SyncPayload.SplitLine(it.id, it.memberId, it.shareMinor, it.weight) },
                    items =
                        withLines.items
                            .sortedBy { it.item.position }
                            .map { iwp ->
                                SyncPayload.ItemLine(
                                    iwp.item.label,
                                    iwp.item.amountMinor,
                                    iwp.participants.map { it.memberId },
                                    iwp.item.proportional,
                                )
                            }.ifEmpty { null },
                ),
        )
    }

    fun record(category: CategoryEntity): SyncRecord =
        SyncRecord(
            id = category.id,
            updatedAt = category.sync.updatedAt,
            deviceId = category.sync.deviceId,
            deleted = category.sync.deleted,
            payload = SyncPayload.Category(category.id, category.name, category.icon, category.color),
        )

    fun record(settlement: SettlementEntity): SyncRecord =
        SyncRecord(
            id = settlement.id,
            updatedAt = settlement.sync.updatedAt,
            deviceId = settlement.sync.deviceId,
            deleted = settlement.sync.deleted,
            payload =
                SyncPayload.Settlement(
                    id = settlement.id,
                    fromMember = settlement.fromMember,
                    toMember = settlement.toMember,
                    amountMinor = settlement.amountMinor,
                    currency = settlement.currency,
                    rateToBase = settlement.rateToBase,
                    paidAt = settlement.paidAt,
                    tzOffsetMinutes = settlement.tzOffsetMinutes,
                    note = settlement.note,
                ),
        )

    /** The [SyncMeta] to stamp on a row reconstructed from [record]; [dirty] is false for pulls. */
    fun meta(
        record: SyncRecord,
        dirty: Boolean,
    ): SyncMeta = SyncMeta(record.updatedAt, record.deviceId, record.deleted, dirty)

    fun groupEntity(
        payload: SyncPayload.Group,
        groupId: String,
        meta: SyncMeta,
    ): GroupEntity = GroupEntity(groupId, payload.name, payload.baseCurrency, meta)

    fun memberEntity(
        payload: SyncPayload.Member,
        groupId: String,
        meta: SyncMeta,
    ): MemberEntity = MemberEntity(payload.id, groupId, payload.name, payload.color, meta)

    fun entryEntities(
        payload: SyncPayload.Entry,
        groupId: String,
        meta: SyncMeta,
    ): EntryWithLines =
        EntryWithLines(
            EntryEntity(
                id = payload.id,
                groupId = groupId,
                title = payload.title,
                amountMinor = payload.amountMinor,
                currency = payload.currency,
                rateToBase = payload.rateToBase,
                categoryId = payload.categoryId,
                spentAt = payload.spentAt,
                tzOffsetMinutes = payload.tzOffsetMinutes,
                note = payload.note,
                splitType = payload.splitType,
                kind = payload.kind,
                sync = meta,
            ),
            payload.payers.map { EntryPayerEntity(it.id, payload.id, it.memberId, it.amountMinor) },
            payload.splits.map { EntrySplitEntity(it.id, payload.id, it.memberId, it.shareMinor, it.weight) },
            (payload.items ?: emptyList()).mapIndexed { i, line ->
                val itemId = "${payload.id}:item:$i"
                ItemWithParticipants(
                    EntryItemEntity(itemId, payload.id, line.label, line.amountMinor, i, line.proportional),
                    line.participants.map { EntryItemParticipantEntity(itemId, it) },
                )
            },
        )

    fun categoryEntity(
        payload: SyncPayload.Category,
        groupId: String,
        meta: SyncMeta,
    ): CategoryEntity =
        CategoryEntity(
            id = payload.id,
            groupId = groupId,
            name = payload.name,
            icon = payload.icon,
            color = payload.color,
            sync = meta,
        )

    fun settlementEntity(
        payload: SyncPayload.Settlement,
        groupId: String,
        meta: SyncMeta,
    ): SettlementEntity =
        SettlementEntity(
            id = payload.id,
            groupId = groupId,
            fromMember = payload.fromMember,
            toMember = payload.toMember,
            amountMinor = payload.amountMinor,
            currency = payload.currency,
            rateToBase = payload.rateToBase,
            paidAt = payload.paidAt,
            tzOffsetMinutes = payload.tzOffsetMinutes,
            note = payload.note,
            sync = meta,
        )
}
