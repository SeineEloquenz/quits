package nz.eloque.quits.data.sync

import nz.eloque.quits.data.db.CategoryEntity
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RecordMapperTest {
    private val meta = SyncMeta(updatedAt = 5, deviceId = "dev", deleted = false, dirty = false)

    private fun reencode(record: SyncRecord): SyncRecord = record.copy(payload = SyncJson.decode(SyncJson.encode(record.payload)))

    @Test
    fun group_record_uses_constant_id_and_round_trips() {
        val group = GroupEntity("g1", "Trip", "USD", meta)
        val record = reencode(RecordMapper.record(group))
        assertEquals(RecordMapper.GROUP_RECORD_ID, record.id)
        // Group id is contextual: it comes from the container, not the payload.
        val back = RecordMapper.groupEntity(record.payload as SyncPayload.Group, "g1", RecordMapper.meta(record, dirty = false))
        assertEquals(group, back)
    }

    @Test
    fun member_round_trips() {
        val member = MemberEntity("m1", "g1", "Alice", color = 0xFF00FF, sync = meta)
        val record = reencode(RecordMapper.record(member))
        assertEquals("m1", record.id)
        val back = RecordMapper.memberEntity(record.payload as SyncPayload.Member, "g1", RecordMapper.meta(record, dirty = false))
        assertEquals(member, back)
    }

    @Test
    fun expense_with_lines_round_trips() {
        val entry =
            EntryWithLines(
                EntryEntity("e1", "g1", "Hotel", 10000, "EUR", 1.1, "lodging", 7, 120, "two nights", "SHARES", "INCOME", meta),
                listOf(
                    EntryPayerEntity("e1:payer:0", "e1", "m1", 6000),
                    EntryPayerEntity("e1:payer:1", "e1", "m2", 4000),
                ),
                listOf(
                    EntrySplitEntity("e1:m1", "e1", "m1", 5000, weight = 2.0),
                    EntrySplitEntity("e1:m2", "e1", "m2", 5000, weight = 1.0),
                ),
                emptyList(),
            )
        val record = reencode(RecordMapper.record(entry))
        assertEquals("e1", record.id)
        val back = RecordMapper.entryEntities(record.payload as SyncPayload.Entry, "g1", RecordMapper.meta(record, dirty = false))
        assertEquals(entry, back)
    }

    @Test
    fun itemized_expense_with_items_round_trips() {
        val entry =
            EntryWithLines(
                EntryEntity("e2", "g1", "Groceries", 5000, "USD", 1.0, null, 3, 0, null, "ITEMIZED", "EXPENSE", meta),
                listOf(EntryPayerEntity("e2:payer:0", "e2", "m1", 5000)),
                listOf(
                    EntrySplitEntity("e2:m1", "e2", "m1", 3500, weight = null),
                    EntrySplitEntity("e2:m2", "e2", "m2", 1500, weight = null),
                ),
                listOf(
                    ItemWithParticipants(
                        EntryItemEntity("e2:item:0", "e2", "Pasta", 2000, 0),
                        listOf(EntryItemParticipantEntity("e2:item:0", "m1")),
                    ),
                    ItemWithParticipants(
                        EntryItemEntity("e2:item:1", "e2", "Wine", 3000, 1, proportional = true),
                        listOf(
                            EntryItemParticipantEntity("e2:item:1", "m1"),
                            EntryItemParticipantEntity("e2:item:1", "m2"),
                        ),
                    ),
                ),
            )
        val record = reencode(RecordMapper.record(entry))
        val back = RecordMapper.entryEntities(record.payload as SyncPayload.Entry, "g1", RecordMapper.meta(record, dirty = false))
        assertEquals(entry, back)
    }

    @Test
    fun settlement_round_trips() {
        val settlement = SettlementEntity("s1", "g1", "m2", "m1", 2500, "USD", 1.0, 9, -300, note = null, sync = meta)
        val record = reencode(RecordMapper.record(settlement))
        assertEquals("s1", record.id)
        val back = RecordMapper.settlementEntity(record.payload as SyncPayload.Settlement, "g1", RecordMapper.meta(record, dirty = false))
        assertEquals(settlement, back)
    }

    @Test
    fun category_round_trips() {
        val category = CategoryEntity("cat1", "g1", "Snacks", "fastfood", 0xFF4CAF50, meta)
        val record = reencode(RecordMapper.record(category))
        assertEquals("cat1", record.id)
        val back = RecordMapper.categoryEntity(record.payload as SyncPayload.Category, "g1", RecordMapper.meta(record, dirty = false))
        assertEquals(category, back)
    }

    @Test
    fun tombstone_and_meta_survive() {
        val member = MemberEntity("m1", "g1", "Bob", null, SyncMeta(updatedAt = 99, deviceId = "d2", deleted = true, dirty = false))
        val record = reencode(RecordMapper.record(member))
        assertTrue(record.deleted)
        assertEquals(99, record.updatedAt)
        assertEquals("d2", record.deviceId)
    }

    @Test
    fun payload_json_carries_a_type_discriminator() {
        val json = SyncJson.encode(SyncPayload.Member("m1", "Alice", null))
        assertTrue(json.contains("\"type\":\"member\""), "expected a type discriminator, got: $json")
    }

    @Test
    fun payload_json_carries_the_current_schema_version() {
        val json = SyncJson.encode(SyncPayload.Member("m1", "Alice", null))
        assertTrue(json.contains("\"v\":$CURRENT_PAYLOAD_VERSION"), "expected a schema version, got: $json")

        val decoded = SyncJson.decodeVersioned(json)
        assertEquals(CURRENT_PAYLOAD_VERSION, decoded.v)
        assertEquals("Alice", (decoded.payload as SyncPayload.Member).name)
    }
}
