package nz.eloque.quits.data.transfer

import nz.eloque.quits.application.transfer.Decimal
import nz.eloque.quits.application.transfer.DraftSplit
import nz.eloque.quits.application.transfer.MemberRef

/** A member weight cell, where blank or unreadable means the default weight of 1. */
internal fun parseWeight(text: String): Decimal = text.takeIf { it.isNotBlank() }?.let { parseAmount(it) } ?: Decimal.of(1)

/** Weighs each ower by their member weight, counted once per listing, and evenly when all weights are zero. */
internal fun memberWeightSplit(
    owers: List<String>,
    weights: Map<String, Decimal>,
): DraftSplit {
    val listed = owers.map { MemberRef(it) }.groupingBy { it }.eachCount()
    val weighted = listed.mapValues { (name, count) -> (1..count).fold(Decimal.ZERO) { acc, _ -> acc + weights.getValue(name.value) } }
    return when {
        weighted.values.all { it.signum == 0 } -> DraftSplit.Weighted(listed.mapValues { Decimal.of(it.value.toLong()) })
        weighted.values.any { it.signum < 0 } -> throw IllegalArgumentException("negative member weight")
        listed.values.all { it == 1 } && weighted.values.distinct().size == 1 -> DraftSplit.Equal(listed.keys.toList())
        else -> DraftSplit.Weighted(weighted.filterValues { it.signum != 0 })
    }
}
