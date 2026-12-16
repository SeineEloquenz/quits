package nz.eloque.quits.data.fx

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.serialization.kotlinx.json.json
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.ExchangeRate
import nz.eloque.quits.domain.FxHistory
import nz.eloque.quits.domain.FxRateProvider

/**
 * [FxRateProvider] backed by Frankfurter (https://frankfurter.dev) — keyless ECB reference rates.
 * `GET /v1/latest?base=USD&symbols=EUR` -> `{"base":"USD","date":"…","rates":{"EUR":0.86}}`.
 * `GET /v1/2024-01-06..2024-01-10?base=USD&symbols=EUR` -> `{"rates":{"2024-01-05":{"EUR":0.91},…}}`, starting at the business day before.
 */
class FrankfurterFxRateProvider(
    engine: HttpClientEngine,
    private val baseUrl: String = "https://api.frankfurter.dev/v1",
) : FxRateProvider,
    FxHistory {
    private val client =
        HttpClient(engine) {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true })
            }
        }

    override suspend fun rate(
        from: Currency,
        to: Currency,
    ): ExchangeRate {
        if (from == to) return ExchangeRate.identity(from)

        val response: LatestResponse =
            client
                .get("$baseUrl/latest") {
                    parameter("base", from.code)
                    parameter("symbols", to.code)
                }.body()

        val value =
            response.rateFor(to)
                ?: error("Frankfurter returned no rate for ${from.code}->${to.code}")
        return ExchangeRate(from, to, value)
    }

    override suspend fun series(
        from: Currency,
        to: Currency,
        start: LocalDate,
        end: LocalDate,
    ): Map<LocalDate, Double> {
        if (from == to) return mapOf(start to 1.0)
        val response: SeriesResponse =
            client
                .get("$baseUrl/$start..$end") {
                    parameter("base", from.code)
                    parameter("symbols", to.code)
                }.body()
        return response.rates.entries
            .mapNotNull { (date, rates) ->
                rates.entries.firstOrNull { it.key.equals(to.code, ignoreCase = true) }?.let { LocalDate.parse(date) to it.value }
            }.toMap()
    }

    @Serializable
    private data class SeriesResponse(
        val rates: Map<String, Map<String, Double>>,
    )

    @Serializable
    private data class LatestResponse(
        val rates: Map<String, Double>,
    ) {
        /** Looks up [currency]'s rate independent of how the vendor cased its keys. */
        fun rateFor(currency: Currency): Double? =
            rates.entries
                .firstOrNull { it.key.equals(currency.code, ignoreCase = true) }
                ?.value
    }
}
