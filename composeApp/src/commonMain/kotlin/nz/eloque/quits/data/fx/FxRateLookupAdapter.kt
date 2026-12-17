package nz.eloque.quits.data.fx

import kotlinx.datetime.LocalDate
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.ExchangeRate
import nz.eloque.quits.domain.FxRateLookup

/** [FxRateLookup] from the cached live [rates] and Frankfurter's daily [history]. */
class FxRateLookupAdapter(
    private val rates: FxRates,
    private val history: FrankfurterFxRateProvider,
) : FxRateLookup {
    override suspend fun latest(
        from: Currency,
        to: Currency,
    ): ExchangeRate = rates.fetch(from, to).rate

    override suspend fun series(
        from: Currency,
        to: Currency,
        start: LocalDate,
        end: LocalDate,
    ): Map<LocalDate, Double> = history.series(from, to, start, end)
}
