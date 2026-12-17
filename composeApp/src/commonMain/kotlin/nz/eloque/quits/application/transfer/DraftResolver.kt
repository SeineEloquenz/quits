@file:OptIn(ExperimentalTime::class)

package nz.eloque.quits.application.transfer

import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import nz.eloque.quits.application.transfer.ImportOrigin.Kind
import nz.eloque.quits.data.fx.FxRates
import nz.eloque.quits.domain.Category
import nz.eloque.quits.domain.CategoryId
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.Entry
import nz.eloque.quits.domain.EntryId
import nz.eloque.quits.domain.EntryKind
import nz.eloque.quits.domain.FxHistory
import nz.eloque.quits.domain.Group
import nz.eloque.quits.domain.GroupId
import nz.eloque.quits.domain.Member
import nz.eloque.quits.domain.MemberId
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.Payment
import nz.eloque.quits.domain.Settlement
import nz.eloque.quits.domain.SettlementId
import nz.eloque.quits.domain.Split
import nz.eloque.quits.domain.distribute
import nz.eloque.quits.util.newId
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

sealed interface Resolution {
    data object NeedsBaseCurrency : Resolution

    data class Resolved(
        val group: Group,
        val issues: List<ImportIssue>,
    ) : Resolution
}

/** Turns any [ImportDraft] into a valid [Group], leaving out what the domain cannot hold and reporting it as [ImportIssue]s. */
class DraftResolver(
    private val rates: FxRates,
    private val newId: () -> String = ::newId,
    private val history: FxHistory? = null,
    private val timeZone: () -> TimeZone = { TimeZone.currentSystemDefault() },
) {
    /** [baseCurrency] applies only to drafts without one, whose rates are relative to it. Throws [GroupImportException] on duplicate members. */
    suspend fun resolve(
        draft: ImportDraft,
        baseCurrency: Currency?,
        fallbackName: String,
    ): Resolution {
        val base = draft.baseCurrency ?: baseCurrency ?: return Resolution.NeedsBaseCurrency
        val run = Run(draft, base, timeZone())
        val group = run.group(draft.groupName?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackName)
        run.checkBalances(group)
        return Resolution.Resolved(group, run.issues)
    }

    private inner class Run(
        private val draft: ImportDraft,
        private val base: Currency,
        private val zone: TimeZone,
    ) {
        val issues = draft.issues.toMutableList()
        private val memberIds: Map<MemberRef, MemberId>
        private val categoryIds: Map<String, CategoryId>
        private val filledRates = mutableMapOf<Currency, Double?>()
        private val seriesByCurrency = mutableMapOf<Currency, List<Pair<LocalDate, Double>>>()

        /** The dates each currency needs a rate for, so its series is fetched once. */
        private val unratedDates: Map<Currency, List<LocalDate>> =
            (
                draft.entries.map { Triple(it.currency, it.rateToBase, it.time) } +
                    draft.settlements.map { Triple(it.currency, it.rateToBase, it.time) }
            ).filter { (currency, rate, _) -> currency != null && currency != base && rate == null }
                .groupBy({ it.first!! }, { localDate(it.third) })

        init {
            val refs = draft.members.map { it.ref }
            if (refs.toSet().size != refs.size) throw GroupImportException("duplicate member")
            memberIds = refs.zip(List(refs.size) { newId() }.sorted()).associate { (ref, id) -> ref to MemberId(id) }
            categoryIds = draft.categories.associate { it.ref to CategoryId(newId()) }
        }

        suspend fun group(name: String): Group {
            val entries = draft.entries.mapIndexedNotNull { i, e -> entry(origin(Kind.ENTRY, i, e.line, e.title), e) }
            val settlements = draft.settlements.mapIndexedNotNull { i, s -> settlement(origin(Kind.SETTLEMENT, i, s.line, s.note), s) }
            return try {
                Group(
                    id = GroupId(newId()),
                    name = name,
                    baseCurrency = base,
                    members = draft.members.map { Member(memberIds.getValue(it.ref), it.name.trim()) },
                    entries = entries,
                    settlements = settlements,
                    categories =
                        draft.categories.map {
                            Category(categoryIds.getValue(it.ref), it.name, it.icon ?: DEFAULT_ICON, it.color ?: DEFAULT_COLOR)
                        },
                )
            } catch (e: IllegalArgumentException) {
                throw GroupImportException(e.message.orEmpty(), e)
            }
        }

        /** Compares with the balances the source app showed, when the whole group is in one currency. */
        fun checkBalances(group: Group) {
            val expected = draft.expectedBalances ?: return
            if (group.entries.any { it.currency != base } || group.settlements.any { it.amount.currency != base }) return
            val net = group.balances().net
            draft.members.forEach { member ->
                val want = Money(expected[member.ref]?.toMinorUnits(base.decimalDigits) ?: 0L, base)
                val have = net[memberIds.getValue(member.ref)] ?: Money.zero(base)
                if (want != have) issues += ImportIssue.BalanceMismatch(member.name.trim(), want, have)
            }
        }

        private fun origin(
            kind: Kind,
            index: Int,
            line: Int?,
            title: String?,
        ) = if (line != null) ImportOrigin(Kind.LINE, line, title) else ImportOrigin(kind, index + 1, title)

        private suspend fun entry(
            at: ImportOrigin,
            draftEntry: DraftEntry,
        ): Entry? {
            fun skip(reason: SkipReason): Entry? {
                issues += ImportIssue.Skipped(at, reason)
                return null
            }

            if (!draftEntry.refs().all { it in memberIds }) return skip(SkipReason.UnknownMember)
            val total = draftEntry.payments.fold(Decimal.ZERO) { acc, (_, amount) -> acc + amount }
            if (total.signum == 0) return skip(SkipReason.Zero)
            val flip = total.signum < 0
            val payments = if (flip) draftEntry.payments.map { (ref, amount) -> ref to -amount } else draftEntry.payments
            val split = if (flip) draftEntry.split.negated() else draftEntry.split
            if (payments.any { it.second.signum < 0 }) return skip(SkipReason.MixedSigns)
            if (split is DraftSplit.Exact && split.amounts.values.any { it.signum < 0 }) return skip(SkipReason.MixedSigns)

            val currency = draftEntry.currency ?: base
            val rate = rate(currency, draftEntry.rateToBase, draftEntry.time) ?: return skip(SkipReason.NoRate)
            val money = MoneyReader(currency)
            val (spentAt, tzOffset) = time(draftEntry.time)
            return try {
                Entry(
                    id = EntryId(newId()),
                    title = draftEntry.title,
                    payments = payments.map { (ref, amount) -> Payment(memberIds.getValue(ref), money(amount)) },
                    split = split(at, split, money),
                    rateToBase = rate,
                    spentAt = spentAt,
                    tzOffsetMinutes = tzOffset,
                    categoryId =
                        when (val category = draftEntry.category) {
                            is DraftCategoryRef.Custom -> categoryIds[category.ref]
                            is DraftCategoryRef.Preset -> CategoryId(category.id)
                            null -> null
                        },
                    note = draftEntry.note,
                    kind = if (flip) draftEntry.kind.opposite() else draftEntry.kind,
                ).also { if (money.rounded) issues += ImportIssue.AmountRounded(at) }
            } catch (e: IllegalArgumentException) {
                skip(SkipReason.Invalid(e.message.orEmpty()))
            }
        }

        private suspend fun settlement(
            at: ImportOrigin,
            draftSettlement: DraftSettlement,
        ): Settlement? {
            fun skip(reason: SkipReason): Settlement? {
                issues += ImportIssue.Skipped(at, reason)
                return null
            }

            val from = memberIds[draftSettlement.from] ?: return skip(SkipReason.UnknownMember)
            val to = memberIds[draftSettlement.to] ?: return skip(SkipReason.UnknownMember)
            if (from == to) return skip(SkipReason.SameMember)
            if (draftSettlement.amount.signum == 0) return skip(SkipReason.Zero)
            val currency = draftSettlement.currency ?: base
            val rate = rate(currency, draftSettlement.rateToBase, draftSettlement.time) ?: return skip(SkipReason.NoRate)
            val money = MoneyReader(currency)
            val reversed = draftSettlement.amount.signum < 0
            val (paidAt, tzOffset) = time(draftSettlement.time)
            return try {
                Settlement(
                    id = SettlementId(newId()),
                    from = if (reversed) to else from,
                    to = if (reversed) from else to,
                    amount = money(if (reversed) -draftSettlement.amount else draftSettlement.amount),
                    rateToBase = rate,
                    paidAt = paidAt,
                    tzOffsetMinutes = tzOffset,
                    note = draftSettlement.note,
                ).also { if (money.rounded) issues += ImportIssue.AmountRounded(at) }
            } catch (e: IllegalArgumentException) {
                skip(SkipReason.Invalid(e.message.orEmpty()))
            }
        }

        private fun split(
            at: ImportOrigin,
            split: DraftSplit,
            money: MoneyReader,
        ): Split {
            fun id(ref: MemberRef) = memberIds.getValue(ref)
            return when (split) {
                is DraftSplit.Equal -> Split.Equal(split.members.map(::id))
                is DraftSplit.Weighted -> Split.Shares(wholeWeights(split.weights).mapKeys { id(it.key) })
                is DraftSplit.Percentage ->
                    if (split.percent.values.all { it.fitsIn(0) } &&
                        split.percent.values.fold(Decimal.ZERO, Decimal::plus) == Decimal.of(100)
                    ) {
                        Split.Percentage(split.percent.entries.associate { id(it.key) to it.value.toMinorUnits(0).toInt() })
                    } else {
                        Split.Shares(wholeWeights(split.percent).mapKeys { id(it.key) })
                    }
                is DraftSplit.Exact -> Split.Exact(split.amounts.entries.associate { id(it.key) to money(it.value) })
                is DraftSplit.Itemized ->
                    if (split.items.all { it.weights.values.distinct().size <= 1 }) {
                        Split.Itemized(
                            split.items.map {
                                Split.Itemized.Item(it.label, money(it.amount), it.weights.keys.map(::id).toSet())
                            },
                        )
                    } else {
                        issues += ImportIssue.SplitConverted(at)
                        Split.Exact(weightedItems(split.items, money).mapKeys { id(it.key) })
                    }
            }
        }

        private fun weightedItems(
            items: List<DraftItem>,
            money: MoneyReader,
        ): Map<MemberRef, Money> {
            val total = mutableMapOf<MemberRef, Long>()
            items.forEach { item ->
                val weights = wholeWeights(item.weights)
                val members = weights.keys.toList()
                distribute(
                    money(item.amount),
                    members.map { MemberId(it.value) },
                    members.map(weights::getValue),
                ).forEach { (member, share) ->
                    val ref = MemberRef(member.value)
                    total[ref] = (total[ref] ?: 0L) + share.minorUnits
                }
            }
            return total.mapValues { Money(it.value, money.currency) }
        }

        private suspend fun rate(
            currency: Currency,
            given: Double?,
            time: DraftTime,
        ): Double? {
            if (given != null) return given
            if (currency == base) return 1.0
            historicalRate(currency, localDate(time))?.let { return it }
            if (currency !in filledRates) {
                filledRates[currency] =
                    try {
                        rates.fetch(currency, base).rate.also { issues += ImportIssue.RateFilled(it) }.rate
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
            }
            return filledRates[currency]
        }

        /** The rate of the last business day on or before [date], or of the first one after when there is none before. */
        private suspend fun historicalRate(
            currency: Currency,
            date: LocalDate,
        ): Double? {
            val series =
                seriesByCurrency.getOrPut(currency) {
                    val dates = unratedDates[currency].orEmpty()
                    if (history == null || dates.isEmpty()) return@getOrPut emptyList()
                    try {
                        history
                            .series(currency, base, dates.min(), dates.max())
                            .toList()
                            .sortedBy { it.first }
                            .also { if (it.isNotEmpty()) issues += ImportIssue.HistoricalRatesFilled(currency, base) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            return (series.lastOrNull { it.first <= date } ?: series.firstOrNull())?.second
        }

        private fun localDate(time: DraftTime): LocalDate =
            when (time) {
                is DraftTime.Date -> time.date
                is DraftTime.Instant -> {
                    val offset = time.tzOffsetMinutes ?: offsetAt(Instant.fromEpochMilliseconds(time.millis))
                    Instant.fromEpochMilliseconds(time.millis + offset * 60_000L).toLocalDateTime(TimeZone.UTC).date
                }
            }

        private fun time(time: DraftTime): Pair<Long, Int> =
            when (time) {
                is DraftTime.Instant -> time.millis to (time.tzOffsetMinutes ?: offsetAt(Instant.fromEpochMilliseconds(time.millis)))
                is DraftTime.Date -> {
                    val instant = time.date.atTime(12, 0).toInstant(zone)
                    instant.toEpochMilliseconds() to offsetAt(instant)
                }
            }

        private fun offsetAt(instant: Instant): Int = zone.offsetAt(instant).totalSeconds / 60
    }

    private class MoneyReader(
        val currency: Currency,
    ) {
        var rounded = false

        operator fun invoke(amount: Decimal): Money {
            if (!amount.fitsIn(currency.decimalDigits)) rounded = true
            return Money(amount.toMinorUnits(currency.decimalDigits), currency)
        }
    }

    private companion object {
        const val DEFAULT_ICON = "category"
        const val DEFAULT_COLOR = 0xFF9E9E9E
    }
}

/** [weights] as whole numbers in the same proportions. Weights that are already whole stay unchanged. */
internal fun wholeWeights(weights: Map<MemberRef, Decimal>): Map<MemberRef, Long> {
    val scale = weights.values.maxOfOrNull { it.scale } ?: 0
    if (scale == 0) return weights.mapValues { it.value.unscaled }
    val scaled = weights.mapValues { it.value.rescaled(scale) }
    val divisor = scaled.values.filter { it != 0L }.map { kotlin.math.abs(it) }.reduceOrNull(::gcd) ?: 1L
    return scaled.mapValues { it.value / divisor }
}

private tailrec fun gcd(
    a: Long,
    b: Long,
): Long = if (b == 0L) a else gcd(b, a % b)

private fun EntryKind.opposite(): EntryKind = if (this == EntryKind.INCOME) EntryKind.EXPENSE else EntryKind.INCOME

private fun DraftEntry.refs(): Set<MemberRef> =
    buildSet {
        payments.forEach { add(it.first) }
        when (split) {
            is DraftSplit.Equal -> addAll(split.members)
            is DraftSplit.Weighted -> addAll(split.weights.keys)
            is DraftSplit.Percentage -> addAll(split.percent.keys)
            is DraftSplit.Exact -> addAll(split.amounts.keys)
            is DraftSplit.Itemized -> split.items.forEach { addAll(it.weights.keys) }
        }
    }

private fun DraftSplit.negated(): DraftSplit =
    when (this) {
        is DraftSplit.Exact -> DraftSplit.Exact(amounts.mapValues { -it.value })
        is DraftSplit.Itemized -> DraftSplit.Itemized(items.map { it.copy(amount = -it.amount) })
        is DraftSplit.Equal, is DraftSplit.Weighted, is DraftSplit.Percentage -> this
    }
