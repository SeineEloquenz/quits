package nz.eloque.quits.application.transfer

import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import nz.eloque.quits.data.fx.FxRates
import nz.eloque.quits.data.fx.RateResult
import nz.eloque.quits.domain.CategoryId
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.EntryKind
import nz.eloque.quits.domain.ExchangeRate
import nz.eloque.quits.domain.FxHistory
import nz.eloque.quits.domain.Group
import nz.eloque.quits.domain.MemberId
import nz.eloque.quits.domain.Money
import nz.eloque.quits.domain.Split
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DraftResolverTest {
    private val eur = Currency.of("EUR")
    private val usd = Currency.of("USD")
    private val a = MemberRef("a")
    private val b = MemberRef("b")
    private val c = MemberRef("c")
    private val at = DraftTime.Instant(1_700_000_000_000L, 60)

    private class FakeRates(
        private val rates: Map<String, Double>,
    ) : FxRates {
        val fetched = mutableListOf<String>()

        override suspend fun fetch(
            from: Currency,
            to: Currency,
        ): RateResult {
            fetched += from.code
            return RateResult.Live(ExchangeRate(from, to, rates[from.code] ?: error("offline")))
        }
    }

    private fun descendingIds(): () -> String {
        var next = 999
        return { "id-${next--}" }
    }

    private fun d(text: String) = Decimal.parse(text)!!

    private fun draft(
        vararg entries: DraftEntry,
        settlements: List<DraftSettlement> = emptyList(),
        baseCurrency: Currency? = eur,
        categories: List<DraftCategory> = emptyList(),
    ) = ImportDraft(
        groupName = "Trip",
        baseCurrency = baseCurrency,
        members = listOf(DraftMember(a, "Ann"), DraftMember(b, " Ben "), DraftMember(c, "Cid")),
        categories = categories,
        entries = entries.toList(),
        settlements = settlements,
    )

    private fun entry(
        payments: List<Pair<MemberRef, Decimal>> = listOf(a to d("30")),
        split: DraftSplit = DraftSplit.Equal(listOf(a, b, c)),
        title: String = "Dinner",
        currency: Currency? = null,
        rateToBase: Double? = null,
        time: DraftTime = at,
        category: DraftCategoryRef? = null,
    ) = DraftEntry(title, payments, split, time, currency, rateToBase, category = category)

    private suspend fun resolve(
        draft: ImportDraft,
        rates: FxRates = FakeRates(emptyMap()),
        baseCurrency: Currency? = null,
        zone: TimeZone = TimeZone.UTC,
        history: FxHistory? = null,
    ): Resolution.Resolved =
        assertIs<Resolution.Resolved>(
            DraftResolver(rates, descendingIds(), history) {
                zone
            }.resolve(draft, baseCurrency, "Fallback"),
        )

    private fun Group.member(name: String): MemberId = members.single { it.name == name }.id

    private class FakeHistory(
        private val series: Map<LocalDate, Double>?,
    ) : FxHistory {
        val requested = mutableListOf<Pair<LocalDate, LocalDate>>()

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

    @Test
    fun foreign_entries_take_the_rate_of_their_date() =
        runTest {
            val history = FakeHistory(mapOf(LocalDate(2024, 1, 5) to 0.9, LocalDate(2024, 1, 8) to 0.8))
            val lateEvening = LocalDateTime(2024, 1, 7, 23, 30).toInstant(TimeZone.UTC).toEpochMilliseconds()
            val resolved =
                resolve(
                    draft(
                        entry(title = "Saturday", currency = usd, time = DraftTime.Date(LocalDate(2024, 1, 6))),
                        entry(title = "Monday", currency = usd, time = DraftTime.Instant(lateEvening, 60)),
                        entry(title = "Before", currency = usd, time = DraftTime.Date(LocalDate(2024, 1, 1))),
                        entry(title = "Given", currency = usd, rateToBase = 0.5, time = DraftTime.Date(LocalDate(2023, 1, 1))),
                    ),
                    history = history,
                )

            assertEquals(listOf(0.9, 0.8, 0.9, 0.5), resolved.group.entries.map { it.rateToBase })
            assertEquals(listOf(LocalDate(2024, 1, 1) to LocalDate(2024, 1, 8)), history.requested)
            assertEquals(listOf<ImportIssue>(ImportIssue.HistoricalRatesFilled(usd, eur)), resolved.issues)
        }

    @Test
    fun todays_rate_fills_in_when_past_rates_are_unavailable() =
        runTest {
            val resolved =
                resolve(
                    draft(entry(currency = usd)),
                    rates = FakeRates(mapOf("USD" to 0.95)),
                    history = FakeHistory(null),
                )

            assertEquals(0.95, resolved.group.entries.single().rateToBase)
            assertEquals(listOf<ImportIssue>(ImportIssue.RateFilled(ExchangeRate(usd, eur, 0.95))), resolved.issues)
        }

    @Test
    fun uses_the_given_base_currency_only_when_the_draft_has_none() =
        runTest {
            val noCurrency = draft(entry(), baseCurrency = null)

            assertEquals(Resolution.NeedsBaseCurrency, DraftResolver(FakeRates(emptyMap())).resolve(noCurrency, null, "x"))
            assertEquals(usd, resolve(noCurrency, baseCurrency = usd).group.baseCurrency)
            assertEquals(eur, resolve(draft(entry()), baseCurrency = usd).group.baseCurrency)
        }

    @Test
    fun members_get_fresh_ids_in_draft_order_and_trimmed_names() =
        runTest {
            val group = resolve(draft()).group

            assertEquals(listOf("Ann", "Ben", "Cid"), group.members.sortedBy { it.id.value }.map { it.name })
            assertEquals("Trip", group.name)
        }

    @Test
    fun rejects_duplicate_members() =
        runTest {
            val duplicate = draft().copy(members = listOf(DraftMember(a, "Ann"), DraftMember(a, "Ann")))

            assertFailsWith<GroupImportException> { resolve(duplicate) }
        }

    @Test
    fun falls_back_to_the_given_name() =
        runTest {
            assertEquals("Fallback", resolve(draft().copy(groupName = " ")).group.name)
        }

    @Test
    fun all_negative_entry_becomes_income() =
        runTest {
            val group =
                resolve(
                    draft(entry(payments = listOf(a to d("-30")), split = DraftSplit.Exact(mapOf(a to d("-10"), b to d("-20"))))),
                ).group

            val income = group.entries.single()
            assertEquals(EntryKind.INCOME, income.kind)
            assertEquals(Money(3000, eur), income.total)
            assertEquals(Money(2000, eur), income.shareOf(group.member("Ben")))
        }

    @Test
    fun skips_mixed_signs_and_zero_totals() =
        runTest {
            val resolved =
                resolve(
                    draft(
                        entry(title = "Mixed payers", payments = listOf(a to d("40"), b to d("-10"))),
                        entry(title = "Mixed shares", split = DraftSplit.Exact(mapOf(a to d("40"), b to d("-10")))),
                        entry(title = "Nothing", payments = listOf(a to d("0"))),
                    ),
                )

            assertTrue(resolved.group.entries.isEmpty())
            assertEquals(
                listOf(SkipReason.MixedSigns, SkipReason.MixedSigns, SkipReason.Zero),
                resolved.issues.map { assertIs<ImportIssue.Skipped>(it).reason },
            )
            assertEquals(listOf(1, 2, 3), resolved.issues.map { (it as ImportIssue.Skipped).at.index })
        }

    @Test
    fun decimal_weights_become_whole_shares() =
        runTest {
            val group =
                resolve(
                    draft(
                        entry(title = "Decimal", split = DraftSplit.Weighted(mapOf(a to d("1.5"), b to d("0.5")))),
                        entry(title = "Whole", split = DraftSplit.Weighted(mapOf(a to d("2"), b to d("4")))),
                    ),
                ).group

            val ann = group.member("Ann")
            val ben = group.member("Ben")
            assertEquals(Split.Shares(mapOf(ann to 3L, ben to 1L)), group.entries.single { it.title == "Decimal" }.split)
            assertEquals(Split.Shares(mapOf(ann to 2L, ben to 4L)), group.entries.single { it.title == "Whole" }.split)
        }

    @Test
    fun percentages_stay_when_whole_and_become_shares_otherwise() =
        runTest {
            val group =
                resolve(
                    draft(
                        entry(title = "Whole", split = DraftSplit.Percentage(mapOf(a to d("25"), b to d("75")))),
                        entry(title = "Fractional", split = DraftSplit.Percentage(mapOf(a to d("33.33"), b to d("66.67")))),
                    ),
                ).group

            val ann = group.member("Ann")
            val ben = group.member("Ben")
            assertEquals(Split.Percentage(mapOf(ann to 25, ben to 75)), group.entries.single { it.title == "Whole" }.split)
            assertEquals(Split.Shares(mapOf(ann to 3333L, ben to 6667L)), group.entries.single { it.title == "Fractional" }.split)
        }

    @Test
    fun equal_receipt_lines_stay_itemized() =
        runTest {
            val one = d("1")
            val items =
                listOf(
                    DraftItem("Pizza", d("20"), mapOf(a to one, b to one)),
                    DraftItem("Beer", d("10"), mapOf(b to d("2"), c to d("2"))),
                )

            val resolved = resolve(draft(entry(split = DraftSplit.Itemized(items))))

            val group = resolved.group
            val split = assertIs<Split.Itemized>(group.entries.single().split)
            assertEquals(
                listOf(setOf("Ann", "Ben"), setOf("Ben", "Cid")),
                split.items.map { item ->
                    item.participants.map { id ->
                        group.members.single {
                            it.id ==
                                id
                        }.name
                    }.toSet()
                },
            )
            assertTrue(resolved.issues.isEmpty())
        }

    @Test
    fun weighted_receipt_lines_become_exact_amounts() =
        runTest {
            val items =
                listOf(
                    DraftItem("Wine", d("20"), mapOf(a to d("3"), b to d("1"))),
                    DraftItem("Bread", d("4"), mapOf(b to d("1"), c to d("1"))),
                    DraftItem("Fries", d("6"), mapOf(a to d("1"), b to d("1"), c to d("1"))),
                )

            val resolved = resolve(draft(entry(split = DraftSplit.Itemized(items))))

            val group = resolved.group
            val entry = group.entries.single()
            assertIs<Split.Exact>(entry.split)
            assertEquals(Money(1700, eur), entry.shareOf(group.member("Ann")))
            assertEquals(Money(900, eur), entry.shareOf(group.member("Ben")))
            assertEquals(Money(400, eur), entry.shareOf(group.member("Cid")))
            assertEquals(
                listOf<ImportIssue>(ImportIssue.SplitConverted(ImportOrigin(ImportOrigin.Kind.ENTRY, 1, "Dinner"))),
                resolved.issues,
            )
        }

    @Test
    fun missing_rates_are_fetched_once_per_currency() =
        runTest {
            val rates = FakeRates(mapOf("USD" to 0.9))

            val resolved =
                resolve(
                    draft(
                        entry(title = "One", currency = usd),
                        entry(title = "Two", currency = usd),
                        entry(title = "Given", currency = usd, rateToBase = 0.8),
                        entry(title = "Base", currency = eur),
                    ),
                    rates,
                )

            assertEquals(listOf("USD"), rates.fetched)
            assertEquals(listOf(0.9, 0.9, 0.8, 1.0), resolved.group.entries.map { it.rateToBase })
            assertEquals(listOf<ImportIssue>(ImportIssue.RateFilled(ExchangeRate(usd, eur, 0.9))), resolved.issues)
        }

    @Test
    fun entries_without_any_rate_are_skipped() =
        runTest {
            val resolved = resolve(draft(entry(currency = usd)))

            assertTrue(resolved.group.entries.isEmpty())
            assertEquals(SkipReason.NoRate, (resolved.issues.single() as ImportIssue.Skipped).reason)
        }

    @Test
    fun dates_without_time_land_at_noon_in_the_device_zone() =
        runTest {
            val auckland = TimeZone.of("Pacific/Auckland")

            val entry = resolve(draft(entry(time = DraftTime.Date(LocalDate(2026, 1, 15)))), zone = auckland).group.entries.single()

            assertEquals(780, entry.tzOffsetMinutes)
            assertEquals(1_768_431_600_000L, entry.spentAt)
        }

    @Test
    fun instants_without_offset_use_the_device_zone() =
        runTest {
            val entry = resolve(draft(entry(time = DraftTime.Instant(0L))), zone = TimeZone.of("Europe/Berlin")).group.entries.single()

            assertEquals(60, entry.tzOffsetMinutes)
        }

    @Test
    fun extra_decimals_are_rounded_and_reported() =
        runTest {
            val resolved = resolve(draft(entry(payments = listOf(a to d("10.005")), split = DraftSplit.Equal(listOf(a, b)))))

            assertEquals(Money(1001, eur), resolved.group.entries.single().total)
            assertEquals(
                listOf<ImportIssue>(ImportIssue.AmountRounded(ImportOrigin(ImportOrigin.Kind.ENTRY, 1, "Dinner"))),
                resolved.issues,
            )
        }

    @Test
    fun negative_settlements_reverse_and_self_payments_are_skipped() =
        runTest {
            val resolved =
                resolve(
                    draft(
                        settlements =
                            listOf(
                                DraftSettlement(a, b, d("-5"), at),
                                DraftSettlement(c, c, d("5"), at, note = "Oops"),
                            ),
                    ),
                )

            val group = resolved.group
            val settlement = group.settlements.single()
            assertEquals(group.member("Ben") to group.member("Ann"), settlement.from to settlement.to)
            assertEquals(Money(500, eur), settlement.amount)
            assertEquals(
                listOf<ImportIssue>(ImportIssue.Skipped(ImportOrigin(ImportOrigin.Kind.SETTLEMENT, 2, "Oops"), SkipReason.SameMember)),
                resolved.issues,
            )
        }

    @Test
    fun categories_get_fresh_ids_and_defaults() =
        runTest {
            val group =
                resolve(
                    draft(
                        entry(title = "Custom", category = DraftCategoryRef.Custom("snacks")),
                        entry(title = "Preset", category = DraftCategoryRef.Preset("dining")),
                        entry(title = "Missing", category = DraftCategoryRef.Custom("gone")),
                        categories = listOf(DraftCategory("snacks", "Snacks")),
                    ),
                ).group

            val snacks = group.categories.single()
            assertEquals("category", snacks.icon)
            assertEquals(snacks.id, group.entries.single { it.title == "Custom" }.categoryId)
            assertEquals(CategoryId("dining"), group.entries.single { it.title == "Preset" }.categoryId)
            assertNull(group.entries.single { it.title == "Missing" }.categoryId)
        }
}
