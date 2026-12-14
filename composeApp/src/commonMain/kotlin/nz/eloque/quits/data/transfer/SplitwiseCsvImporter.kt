package nz.eloque.quits.data.transfer

import nz.eloque.quits.application.transfer.Decimal
import nz.eloque.quits.application.transfer.DraftCategory
import nz.eloque.quits.application.transfer.DraftCategoryRef
import nz.eloque.quits.application.transfer.DraftEntry
import nz.eloque.quits.application.transfer.DraftMember
import nz.eloque.quits.application.transfer.DraftSettlement
import nz.eloque.quits.application.transfer.DraftSplit
import nz.eloque.quits.application.transfer.DraftTime
import nz.eloque.quits.application.transfer.GroupImportException
import nz.eloque.quits.application.transfer.GroupImporter
import nz.eloque.quits.application.transfer.ImportDraft
import nz.eloque.quits.application.transfer.ImportFile
import nz.eloque.quits.application.transfer.ImportIssue
import nz.eloque.quits.application.transfer.ImportOrigin
import nz.eloque.quits.application.transfer.MemberRef
import nz.eloque.quits.application.transfer.SkipReason
import nz.eloque.quits.domain.Currency

/**
 * Splitwise's group spreadsheet export. Each member column holds what that member paid minus their share, so
 * who paid what is only known exactly when a single member paid.
 */
class SplitwiseCsvImporter : GroupImporter {
    override val id = "splitwise-csv"
    override val displayName = "Splitwise"

    override fun detect(file: ImportFile): Int = if (header(Csv.read(file.text)) != null) 90 else 0

    override fun read(file: ImportFile): ImportDraft {
        val rows = Csv.read(file.text)
        val headerIndex = header(rows) ?: throw GroupImportException("no Date, Description, Category, Cost and Currency columns")
        val header = rows[headerIndex].cells
        val members =
            (FIRST_MEMBER_COLUMN until header.size).filter {
                header[it].isNotBlank()
            }.map { DraftMember(MemberRef("$it"), header[it].trim()) }
        if (members.isEmpty()) throw GroupImportException("no member columns")

        val entries = mutableListOf<DraftEntry>()
        val settlements = mutableListOf<DraftSettlement>()
        val categories = mutableListOf<String>()
        val currencies = mutableSetOf<Currency>()
        val totals = mutableListOf<Map<MemberRef, Decimal>>()
        val issues = mutableListOf<ImportIssue>()

        rows.drop(headerIndex + 1).filter { row -> row.cells.any { it.isNotBlank() } }.forEach { row ->
            fun cell(column: Int) = row.cells.getOrNull(column)?.trim().orEmpty()
            val title = cell(DESCRIPTION)
            val origin = ImportOrigin(ImportOrigin.Kind.LINE, row.line, title)
            try {
                val values =
                    members.associate { member ->
                        val text = cell(member.ref.value.toInt())
                        member.ref to (parseAmount(text) ?: throw IllegalArgumentException("bad amount \"$text\" for ${member.name}"))
                    }
                if (cell(DATE).isEmpty()) {
                    totals += values
                    return@forEach
                }
                val time = DraftTime.Date(parseDate(cell(DATE)))
                val currency = Currency.parse(cell(CURRENCY)) ?: throw IllegalArgumentException("unknown currency \"${cell(CURRENCY)}\"")
                currencies += currency
                val cost = parseAmount(cell(COST)) ?: throw IllegalArgumentException("bad cost \"${cell(COST)}\"")
                val category = cell(CATEGORY)
                val owed = values.filterValues { it.signum != 0 }
                if (owed.isEmpty()) {
                    issues += ImportIssue.Skipped(origin, SkipReason.NoEffect)
                    return@forEach
                }

                val payer = owed.entries.singleOrNull { it.value.signum > 0 }
                val payee = owed.entries.singleOrNull { it.value.signum < 0 }
                if (category.lowercase() in PAYMENT_CATEGORIES &&
                    owed.size == 2 &&
                    payer != null &&
                    payee != null &&
                    payer.value == -payee.value
                ) {
                    settlements += DraftSettlement(payer.key, payee.key, payer.value, time, currency, note = title, line = row.line)
                    return@forEach
                }

                val (payments, split) = bill(cost, owed) ?: netted(owed).also { issues += ImportIssue.PaymentsNetted(origin) }
                if (category.isNotEmpty() &&
                    !category.equals(UNCATEGORIZED, ignoreCase = true) &&
                    category !in categories
                ) {
                    categories += category
                }
                entries +=
                    DraftEntry(
                        title = title,
                        payments = payments,
                        split = split,
                        time = time,
                        currency = currency,
                        category = category.takeIf { it in categories }?.let { DraftCategoryRef.Custom(it) },
                        line = row.line,
                    )
            } catch (e: IllegalArgumentException) {
                issues += ImportIssue.Skipped(origin, SkipReason.Invalid(e.message.orEmpty()))
            }
        }

        val baseCurrency = currencies.singleOrNull()
        return ImportDraft(
            groupName = null,
            baseCurrency = baseCurrency,
            members = members,
            categories = categories.map { DraftCategory(it, it) },
            entries = entries,
            settlements = settlements,
            expectedBalances = totals.singleOrNull()?.takeIf { baseCurrency != null },
            issues = issues,
        )
    }

    private fun header(rows: List<CsvRow>): Int? =
        rows.indexOfFirst { row ->
            row.cells.size > FIRST_MEMBER_COLUMN && row.cells.take(FIRST_MEMBER_COLUMN).map { it.trim().lowercase() } == COLUMNS
        }.takeIf { it >= 0 }

    /** The bill of a row with a single payer, who paid [cost] and owes whatever the others do not. */
    private fun bill(
        cost: Decimal,
        owed: Map<MemberRef, Decimal>,
    ): Pair<List<Pair<MemberRef, Decimal>>, DraftSplit>? {
        val sign = if (cost.signum < 0) -1 else 1

        fun signed(value: Decimal) = if (sign < 0) -value else value

        val payer = owed.entries.singleOrNull { signed(it.value).signum > 0 } ?: return null
        val others = owed.filterKeys { it != payer.key }.mapValues { -signed(it.value) }
        val payerShare = others.values.fold(signed(cost)) { acc, share -> acc + -share }
        if (signed(cost).signum <= 0 || payerShare.signum < 0) return null
        val shares = (others + (payer.key to payerShare)).filterValues { it.signum != 0 }.mapValues { signed(it.value) }
        return listOf(payer.key to cost) to DraftSplit.Exact(shares)
    }

    /** Pays back each member who is owed and charges each member who owes, which keeps every balance right. */
    private fun netted(owed: Map<MemberRef, Decimal>): Pair<List<Pair<MemberRef, Decimal>>, DraftSplit> =
        owed.filterValues { it.signum > 0 }.toList() to DraftSplit.Exact(owed.filterValues { it.signum < 0 }.mapValues { -it.value })

    private companion object {
        const val DATE = 0
        const val CATEGORY = 2
        const val DESCRIPTION = 1
        const val COST = 3
        const val CURRENCY = 4
        const val FIRST_MEMBER_COLUMN = 5
        val COLUMNS = listOf("date", "description", "category", "cost", "currency")

        /** Splitwise names the category of a settle-up after the account's language. */
        val PAYMENT_CATEGORIES = setOf("payment", "zahlung")
        const val UNCATEGORIZED = "General"
    }
}
