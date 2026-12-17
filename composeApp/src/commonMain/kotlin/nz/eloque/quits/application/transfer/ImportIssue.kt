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

    /** Entries in [from] have no rate to [to] yet. Confirming the import fetches one for each date. */
    data class RatesToFetch(
        val from: Currency,
        val to: Currency,
    ) : ImportIssue

    /** The source had no exchange rate, so today's [rate] was used. */
    data class RateFilled(
        val rate: ExchangeRate,
    ) : ImportIssue

    /** The source had no exchange rates, so the ECB rate of each date was used to convert [from] to [to]. */
    data class HistoricalRatesFilled(
        val from: Currency,
        val to: Currency,
    ) : ImportIssue

    /** The source only had each member's net amount, so several payers became payments of what they were owed back. */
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
