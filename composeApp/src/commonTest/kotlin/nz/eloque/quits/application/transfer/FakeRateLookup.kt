package nz.eloque.quits.application.transfer

import kotlinx.datetime.LocalDate
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.ExchangeRate
import nz.eloque.quits.domain.FxRateLookup

/** Knows today's [latest] rates by currency code, or [anyLatest] for all, and one past [series]. Fails like an offline device otherwise. */
internal class FakeRateLookup(
    private val latest: Map<String, Double> = emptyMap(),
    private val series: Map<LocalDate, Double>? = null,
    private val anyLatest: Double? = null,
) : FxRateLookup {
    val fetched = mutableListOf<String>()
    val requested = mutableListOf<Pair<LocalDate, LocalDate>>()

    override suspend fun latest(
        from: Currency,
        to: Currency,
    ): ExchangeRate {
        fetched += from.code
        return ExchangeRate(from, to, latest[from.code] ?: anyLatest ?: error("offline"))
    }

    override suspend fun series(
        from: Currency,
        to: Currency,
        start: LocalDate,
        end: LocalDate,
    ): Map<LocalDate, Double> {
        requested += start to end
        return series ?: error("offline")
    }
}
