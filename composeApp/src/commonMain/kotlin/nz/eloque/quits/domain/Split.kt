package nz.eloque.quits.domain

/**
 * How an entry's total is divided among participants — a value object (strategy). Every variant
 * guarantees the resulting shares sum exactly to the total, distributing leftover minor units by the
 * largest-remainder method.
 */
sealed interface Split {
    /** Divides [total] into a share per participant. [seed] picks who gets leftover minor units on ties. */
    fun divide(
        total: Money,
        seed: String? = null,
    ): Map<MemberId, Money>

    /** Equal split between [participants]. */
    data class Equal(
        val participants: List<MemberId>,
    ) : Split {
        init {
            require(participants.isNotEmpty()) { "an entry needs at least one participant" }
        }

        override fun divide(
            total: Money,
            seed: String?,
        ) = distribute(total, participants, participants.map { 1L }, seed)
    }

    /** Weighted by share counts (e.g. 2 shares vs 1). */
    data class Shares(
        val shares: Map<MemberId, Long>,
    ) : Split {
        init {
            require(shares.values.all { it >= 0 } && shares.values.sum() > 0) {
                "shares must be non-negative and not all zero"
            }
        }

        override fun divide(
            total: Money,
            seed: String?,
        ): Map<MemberId, Money> {
            val members = shares.keys.toList()
            return distribute(total, members, members.map { shares.getValue(it) }, seed)
        }
    }

    /** Weighted by whole-percent points; must sum to 100. */
    data class Percentage(
        val percent: Map<MemberId, Int>,
    ) : Split {
        init {
            require(percent.values.all { it >= 0 }) { "percentages must be non-negative" }
            require(percent.values.sum() == 100) { "percentages must sum to 100" }
        }

        override fun divide(
            total: Money,
            seed: String?,
        ): Map<MemberId, Money> {
            val members = percent.keys.toList()
            return distribute(total, members, members.map { percent.getValue(it).toLong() }, seed)
        }
    }

    /** Exact amount per participant; must sum to the total. */
    data class Exact(
        val amounts: Map<MemberId, Money>,
    ) : Split {
        init {
            require(amounts.isNotEmpty()) { "an entry needs at least one participant" }
        }

        override fun divide(
            total: Money,
            seed: String?,
        ): Map<MemberId, Money> {
            val sum = amounts.values.fold(Money.zero(total.currency)) { acc, m -> acc + m }
            require(sum == total) {
                "exact amounts (${sum.toDecimalString()}) must equal the total (${total.toDecimalString()})"
            }
            return amounts
        }
    }

    /**
     * Itemized by a receipt's line [items], whose amounts must sum to the total (like [Exact]). Per-item
     * largest-remainder shares are summed per member, so every device computes identical shares.
     */
    data class Itemized(
        val items: List<Item>,
    ) : Split {
        init {
            require(items.isNotEmpty()) { "an itemized split needs at least one item" }
        }

        val hasProportional: Boolean get() = items.any { it.proportional }

        override fun divide(
            total: Money,
            seed: String?,
        ): Map<MemberId, Money> {
            val sum = items.fold(Money.zero(total.currency)) { acc, item -> acc + item.amount }
            require(sum == total) {
                "items (${sum.toDecimalString()}) must equal the total (${total.toDecimalString()})"
            }
            val regular = mutableMapOf<MemberId, Long>()
            items.forEachIndexed { index, item ->
                if (item.proportional) return@forEachIndexed
                val members = item.participants.toList()
                distribute(item.amount, members, members.map { 1L }, seed?.let { "$it/$index" }).forEach { (member, share) ->
                    regular[member] = (regular[member] ?: 0L) + share.minorUnits
                }
            }
            val minorByMember = regular.toMutableMap()
            items.forEachIndexed { index, item ->
                if (!item.proportional) return@forEachIndexed
                val members = item.participants.toList()
                val weights = members.map { (regular[it] ?: 0L).coerceAtLeast(0L) }.takeIf { it.sum() > 0 } ?: members.map { 1L }
                distribute(item.amount, members, weights, seed?.let { "$it/$index" }).forEach { (member, share) ->
                    // Someone without items stays out of the entry, although the line lists them.
                    if (share.isZero && member !in regular) return@forEach
                    minorByMember[member] = (minorByMember[member] ?: 0L) + share.minorUnits
                }
            }
            return minorByMember.mapValues { Money(it.value, total.currency) }
        }

        /**
         * A single receipt line [label], costing [amount], shared among [participants]. Shared equally, or when
         * [proportional] (tax, service, discounts) in proportion to each participant's share of the other lines.
         */
        data class Item(
            val label: String,
            val amount: Money,
            val participants: Set<MemberId>,
            val proportional: Boolean = false,
        ) {
            init {
                require(participants.isNotEmpty()) { "an item needs at least one participant" }
                require(!amount.isZero) { "an item amount must not be zero" }
            }
        }
    }
}

/**
 * Allocates [total] across [members] proportionally to [weights], handing leftover minor units to
 * the largest fractional remainders so the parts sum exactly to [total]. Ties go round-robin by member
 * id, starting at a position derived from [seed] (the first member when null). Pure, so every device
 * computes identical shares.
 */
internal fun distribute(
    total: Money,
    members: List<MemberId>,
    weights: List<Long>,
    seed: String? = null,
): Map<MemberId, Money> {
    val totalWeight = weights.sum()
    require(totalWeight > 0) { "weights must not all be zero" }

    if (total.minorUnits < 0) {
        return distribute(Money(-total.minorUnits, total.currency), members, weights, seed)
            .mapValues { Money(-it.value.minorUnits, total.currency) }
    }

    val portions = weights.map { multiplyDivide(total.minorUnits, it, totalWeight) }
    val amounts = LongArray(members.size) { portions[it].first }
    var leftover = total.minorUnits - amounts.sum()

    val rank = members.indices.sortedBy { members[it].value }.withIndex().associate { (r, i) -> i to r }
    val offset = seed?.let { (fnv1a(it) % members.size.toUInt()).toInt() } ?: 0
    val byRemainder =
        members.indices.sortedWith(
            compareByDescending<Int> { portions[it].second }
                .thenBy { (rank.getValue(it) - offset + members.size) % members.size },
        )
    var i = 0
    while (leftover > 0) {
        amounts[byRemainder[i % byRemainder.size]] += 1
        leftover -= 1
        i += 1
    }
    return members.indices.associate { members[it] to Money(amounts[it], total.currency) }
}

/** Quotient and remainder of [a] times [b] divided by [divisor], exact even where the product overflows. [b] is at most [divisor]. */
private fun multiplyDivide(
    a: Long,
    b: Long,
    divisor: Long,
): Pair<Long, Long> {
    var quotient = 0L
    var remainder = 0L
    for (bit in 62 downTo 0) {
        quotient *= 2
        remainder *= 2
        if ((a shr bit) and 1L == 1L) remainder += b
        while (remainder >= divisor) {
            remainder -= divisor
            quotient++
        }
    }
    return quotient to remainder
}

/** 32-bit FNV-1a over UTF-16 code units. Changing it re-rounds every existing entry. */
private fun fnv1a(value: String): UInt {
    var hash = 0x811c9dc5u
    for (c in value) {
        hash = (hash xor c.code.toUInt()) * 0x01000193u
    }
    return hash
}
