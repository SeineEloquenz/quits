package nz.eloque.quits.data.transfer

import kotlinx.serialization.json.Json
import nz.eloque.quits.application.transfer.DraftCategory
import nz.eloque.quits.application.transfer.DraftCategoryRef
import nz.eloque.quits.application.transfer.DraftEntry
import nz.eloque.quits.application.transfer.DraftItem
import nz.eloque.quits.application.transfer.DraftMember
import nz.eloque.quits.application.transfer.DraftSettlement
import nz.eloque.quits.application.transfer.DraftSplit
import nz.eloque.quits.application.transfer.DraftTime
import nz.eloque.quits.application.transfer.GroupImportException
import nz.eloque.quits.application.transfer.ImportDraft
import nz.eloque.quits.application.transfer.MemberRef
import nz.eloque.quits.domain.CategoryId
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.Decimal
import nz.eloque.quits.domain.Entry
import nz.eloque.quits.domain.EntryKind
import nz.eloque.quits.domain.Group
import nz.eloque.quits.domain.Settlement
import nz.eloque.quits.domain.Split

/** Lossless JSON codec for a whole [Group]. */
object GroupJson {
    private val json =
        Json {
            prettyPrint = true
            ignoreUnknownKeys = true
        }

    fun encode(group: Group): String = json.encodeToString(GroupDocument.serializer(), group.toDocument())

    /** Whether [text] looks like a Quits group file, without validating its contents. */
    fun isGroupDocument(text: String): Boolean = formatMarker.containsMatchIn(text)

    private val formatMarker = Regex("\"format\"\\s*:\\s*\"$GROUP_DOCUMENT_FORMAT\"")

    fun read(text: String): ImportDraft {
        val document = document(text)
        if (document.version > GROUP_DOCUMENT_VERSION) throw GroupImportException("made by a newer version of Quits")
        return document.toDraft()
    }

    private fun document(text: String): GroupDocument {
        val document =
            try {
                json.decodeFromString(GroupDocument.serializer(), text)
            } catch (e: IllegalArgumentException) {
                throw GroupImportException("not a Quits group file", e)
            }
        if (document.format != GROUP_DOCUMENT_FORMAT) throw GroupImportException("not a Quits group file")
        return document
    }
}

private fun Group.toDocument(): GroupDocument =
    GroupDocument(
        format = GROUP_DOCUMENT_FORMAT,
        version = GROUP_DOCUMENT_VERSION,
        group = GroupDto(name, baseCurrency.code),
        members = members.sortedBy { it.id.value }.map { MemberDto(it.id.value, it.name) },
        categories = categories.map { CategoryDto(it.id.value, it.name, it.icon, it.color) },
        entries = entries.sortedBy { it.spentAt }.map { it.toDto() },
        settlements = settlements.sortedBy { it.paidAt }.map { it.toDto() },
    )

private fun Entry.toDto(): EntryDto =
    EntryDto(
        id = id.value,
        kind = if (kind == EntryKind.INCOME) EntryKindDto.INCOME else EntryKindDto.EXPENSE,
        title = title,
        currency = currency.code,
        rateToBase = rateToBase,
        spentAt = spentAt,
        tzOffsetMinutes = tzOffsetMinutes,
        categoryId = categoryId?.value,
        note = note,
        payments = payments.map { PaymentDto(it.member.value, it.amount.minorUnits) },
        split = split.toDto(),
    )

private fun Split.toDto(): SplitDto =
    when (this) {
        is Split.Equal -> SplitDto.Equal(participants.map { it.value })
        is Split.Shares -> SplitDto.Shares(shares.mapKeys { it.key.value })
        is Split.Percentage -> SplitDto.Percentage(percent.mapKeys { it.key.value })
        is Split.Exact -> SplitDto.Exact(amounts.entries.associate { it.key.value to it.value.minorUnits })
        is Split.Itemized -> {
            val dtos = items.map { ItemDto(it.label, it.amount.minorUnits, it.participants.map { m -> m.value }, it.proportional) }
            if (hasProportional) SplitDto.ItemizedProportional(dtos) else SplitDto.Itemized(dtos)
        }
    }

private fun Settlement.toDto(): SettlementDto =
    SettlementDto(
        id = id.value,
        from = from.value,
        to = to.value,
        amountMinor = amount.minorUnits,
        currency = amount.currency.code,
        rateToBase = rateToBase,
        paidAt = paidAt,
        tzOffsetMinutes = tzOffsetMinutes,
        note = note,
    )

private fun GroupDocument.toDraft(): ImportDraft {
    if (members.map { it.id }.toSet().size != members.size) throw GroupImportException("duplicate member id")
    val customCategories = categories.map { it.id }.toSet()
    return ImportDraft(
        groupName = group.name,
        baseCurrency = importing("group") { Currency.of(group.baseCurrency) },
        members = members.sortedBy { it.id }.map { DraftMember(MemberRef(it.id), it.name) },
        categories = categories.map { DraftCategory(it.id, it.name, it.icon, it.color) },
        entries =
            entries.mapIndexed { index, dto ->
                importing("entry ${index + 1} (${dto.title})") { dto.toDraft(customCategories) }
            },
        settlements = settlements.mapIndexed { index, dto -> importing("settlement ${index + 1}") { dto.toDraft() } },
    )
}

private fun EntryDto.toDraft(customCategories: Set<String>): DraftEntry {
    val currency = Currency.of(currency)

    fun amount(minor: Long) = Decimal.of(minor, currency.decimalDigits)
    return DraftEntry(
        title = title,
        payments = payments.map { MemberRef(it.member) to amount(it.amountMinor) },
        split =
            when (val split = split) {
                is SplitDto.Equal -> DraftSplit.Equal(split.participants.map(::MemberRef))
                is SplitDto.Shares -> DraftSplit.Weighted(split.shares.entries.associate { MemberRef(it.key) to Decimal.of(it.value) })
                is SplitDto.Percentage ->
                    DraftSplit.Percentage(
                        split.percent.entries.associate {
                            MemberRef(it.key) to
                                Decimal.of(it.value.toLong())
                        },
                    )
                is SplitDto.Exact -> DraftSplit.Exact(split.amounts.entries.associate { MemberRef(it.key) to amount(it.value) })
                is SplitDto.Itemized, is SplitDto.ItemizedProportional -> DraftSplit.Itemized(split.items().map { it.toDraft(::amount) })
            },
        time = DraftTime.Instant(spentAt, tzOffsetMinutes),
        currency = currency,
        rateToBase = rateToBase,
        kind = if (kind == EntryKindDto.INCOME) EntryKind.INCOME else EntryKind.EXPENSE,
        category = categoryId?.let { if (it in customCategories) DraftCategoryRef.Custom(it) else DraftCategoryRef.Preset(CategoryId(it)) },
        note = note,
    )
}

private fun ItemDto.toDraft(amount: (Long) -> Decimal): DraftItem =
    DraftItem(label, amount(amountMinor), participants.map { MemberRef(it) }.toSet(), proportional)

private fun SettlementDto.toDraft(): DraftSettlement {
    val currency = Currency.of(currency)
    return DraftSettlement(
        from = MemberRef(from),
        to = MemberRef(to),
        amount = Decimal.of(amountMinor, currency.decimalDigits),
        time = DraftTime.Instant(paidAt, tzOffsetMinutes),
        currency = currency,
        rateToBase = rateToBase,
        note = note,
    )
}

private inline fun <T> importing(
    what: String,
    block: () -> T,
): T =
    try {
        block()
    } catch (e: IllegalArgumentException) {
        throw GroupImportException("$what: ${e.message}", e)
    }

/** A filesystem-safe export file name derived from a group name, e.g. "Trip to Rome" -> "Trip to Rome.quits.json". */
fun exportFileName(groupName: String): String {
    val cleaned =
        groupName
            .map { if (it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_') it else '_' }
            .joinToString("")
            .trim()
            .ifEmpty { "group" }
    return "$cleaned.quits.json"
}

private fun SplitDto.items(): List<ItemDto> =
    when (this) {
        is SplitDto.Itemized -> items
        is SplitDto.ItemizedProportional -> items
        else -> emptyList()
    }
