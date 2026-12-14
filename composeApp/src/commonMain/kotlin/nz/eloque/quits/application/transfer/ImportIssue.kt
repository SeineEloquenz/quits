package nz.eloque.quits.application.transfer

import nz.eloque.quits.domain.ExchangeRate

/** Something an import could not carry over exactly. */
sealed interface ImportIssue {
    data class Skipped(
        val at: ImportOrigin,
        val reason: SkipReason,
    ) : ImportIssue

    /** Weighted receipt lines became exact amounts, because receipt lines here are always split equally. */
    data class SplitConverted(
        val at: ImportOrigin,
    ) : ImportIssue

    /** An amount had more decimals than its currency and was rounded. */
    data class AmountRounded(
        val at: ImportOrigin,
    ) : ImportIssue

    /** The source had no exchange rate, so today's [rate] was used. */
    data class RateFilled(
        val rate: ExchangeRate,
    ) : ImportIssue
}

/** Where in the source an issue comes from. [index] is 1-based, and for [Kind.LINE] it is the line in the file. */
data class ImportOrigin(
    val kind: Kind,
    val index: Int,
    val title: String?,
) {
    enum class Kind { ENTRY, SETTLEMENT, LINE }
}

sealed interface SkipReason {
    data object MixedSigns : SkipReason

    data object Zero : SkipReason

    data object SameMember : SkipReason

    data object UnknownMember : SkipReason

    data object NoRate : SkipReason

    data class Invalid(
        val message: String,
    ) : SkipReason
}
