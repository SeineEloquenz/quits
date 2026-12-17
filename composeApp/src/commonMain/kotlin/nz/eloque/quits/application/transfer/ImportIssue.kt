package nz.eloque.quits.application.transfer

import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.ExchangeRate
import nz.eloque.quits.domain.Money

/** Something an import could not carry over exactly. */
sealed interface ImportIssue {
    data class Skipped(
        val at: ImportOrigin,
        val reason: SkipReason,
    ) : ImportIssue

    /** An amount had more decimals than its currency and was rounded. */
    data class AmountRounded(
        val at: ImportOrigin,
    ) : ImportIssue

    /** Entries in [from] have no rate to [to] until the import fetches them. */
    data class RatesToFetch(
        val from: Currency,
        val to: Currency,
    ) : ImportIssue

    /** Today's [rate] stands in for one the source lacked. */
    data class RateFilled(
        val rate: ExchangeRate,
    ) : ImportIssue

    /** Entries in [from] were converted to [to] at the rate of their date. */
    data class HistoricalRatesFilled(
        val from: Currency,
        val to: Currency,
    ) : ImportIssue

    /** Several payers became payments of what each was owed back. */
    data class PaymentsNetted(
        val at: ImportOrigin,
    ) : ImportIssue

    /** [member] ends at [actual] here but at [expected] in the source app. */
    data class BalanceMismatch(
        val member: String,
        val expected: Money,
        val actual: Money,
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

    data object NoEffect : SkipReason

    data object SameMember : SkipReason

    data object UnknownMember : SkipReason

    data object NoRate : SkipReason

    data class Invalid(
        val message: String,
    ) : SkipReason
}
