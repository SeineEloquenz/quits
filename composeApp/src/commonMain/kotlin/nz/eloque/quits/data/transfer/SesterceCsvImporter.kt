package nz.eloque.quits.data.transfer

import kotlinx.datetime.LocalDate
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
 * Sesterce's "Paid by" and "Paid for" CSV, which Sesterce exports and tricount-exporter writes for Tricount groups.
 * See https://sesterce.io/docs/import.
 */
class SesterceCsvImporter : GroupImporter {
    override val id = "sesterce-csv"
    override val displayName = "Sesterce"

    override fun detect(file: ImportFile): Int {
        val header = Csv.read(file.text).firstOrNull { it.cells.isNotEmpty() }?.let { Header(it.cells) } ?: return 0
        return if (header.date != null && header.title != null && header.paidBy.isNotEmpty() && header.paidFor.isNotEmpty()) 80 else 0
    }

    override fun read(file: ImportFile): ImportDraft {
        val rows = Csv.read(file.text).filter { row -> row.cells.any { it.isNotBlank() } }
        val header = rows.firstOrNull()?.let { Header(it.cells) } ?: throw GroupImportException("the file is empty")
        val date = header.date ?: throw GroupImportException("no Date column")
        val title = header.title ?: throw GroupImportException("no Title column")
        if (header.paidBy.isEmpty() || header.paidFor.isEmpty()) throw GroupImportException("no Paid by and Paid for columns")

        val names = (header.paidBy.keys + header.paidFor.keys).distinct()
        val categories = mutableListOf<String>()
        val entries = mutableListOf<DraftEntry>()
        val settlements = mutableListOf<DraftSettlement>()
        val issues = mutableListOf<ImportIssue>()
        var baseCurrency: Currency? = null

        rows.drop(1).forEach { row ->
            fun cell(column: Int?) = column?.let { row.cells.getOrNull(it) }?.trim().orEmpty()
            val rowTitle = cell(title)
            try {
                val paid = header.paidBy.amounts(row.cells)
                val owed = header.paidFor.amounts(row.cells)
                val currency =
                    cell(header.currency).takeIf { it.isNotEmpty() }?.let {
                        Currency.parse(it)
                            ?: throw IllegalArgumentException("unknown currency $it")
                    }
                if (baseCurrency == null && currency != null) baseCurrency = currency
                val rate = cell(header.exchangeRate).takeIf { it.isNotEmpty() }?.let { rateToBase(it) }
                val time = DraftTime.Date(parseDate(cell(date)))
                val category = cell(header.category)
                if (category.equals(TRANSFER_CATEGORY, ignoreCase = true) && paid.size == 1 && owed.size == 1) {
                    settlements +=
                        DraftSettlement(
                            paid.keys.single(),
                            owed.keys.single(),
                            paid.values.single(),
                            time,
                            currency,
                            rate,
                            rowTitle,
                            row.line,
                        )
                } else {
                    if (category.isNotEmpty() && category !in categories) categories += category
                    entries +=
                        DraftEntry(
                            title = rowTitle,
                            payments = paid.toList(),
                            split = DraftSplit.Exact(owed),
                            time = time,
                            currency = currency,
                            rateToBase = rate,
                            category = category.takeIf { it.isNotEmpty() }?.let { DraftCategoryRef.Custom(it) },
                            line = row.line,
                        )
                }
            } catch (e: IllegalArgumentException) {
                issues +=
                    ImportIssue.Skipped(ImportOrigin(ImportOrigin.Kind.LINE, row.line, rowTitle), SkipReason.Invalid(e.message.orEmpty()))
            }
        }

        return ImportDraft(
            groupName = null,
            baseCurrency = baseCurrency,
            members = names.map { DraftMember(it, it.value) },
            categories = categories.map { DraftCategory(it, it) },
            entries = entries,
            settlements = settlements,
            issues = issues,
        )
    }

    /** Column positions, matched by name and ignoring case. Member columns are keyed by the member's name. */
    private class Header(
        cells: List<String>,
    ) {
        private val names = cells.map { it.trim().lowercase() }

        val date = column("date")
        val title = column("title") ?: column("description")
        val currency = column("currency")
        val category = column("category")
        val exchangeRate = column("exchange rate")
        val paidBy = members(cells, "paid by ")
        val paidFor = members(cells, "paid for ")

        private fun column(name: String): Int? = names.indexOf(name).takeIf { it >= 0 }

        private fun members(
            cells: List<String>,
            prefix: String,
        ): Map<MemberRef, Int> =
            cells
                .withIndex()
                .filter { it.value.trim().lowercase().startsWith(prefix) }
                .associate { MemberRef(it.value.trim().substring(prefix.length).trim()) to it.index }
                .filterKeys { it.value.isNotEmpty() }
    }

    private fun Map<MemberRef, Int>.amounts(cells: List<String>): Map<MemberRef, Decimal> =
        mapValues { (ref, column) ->
            val text = cells.getOrNull(column).orEmpty()
            parseAmount(text) ?: throw IllegalArgumentException("bad amount \"$text\" for ${ref.value}")
        }.filterValues { it.signum != 0 }

    private companion object {
        /** The category tricount-exporter writes for money moved between members. */
        const val TRANSFER_CATEGORY = "Money Transfer"

        private val separated = Regex("""(\d{4})[-/](\d{1,2})[-/](\d{1,2}).*""")
        private val compact = Regex("""(\d{4})(\d{2})(\d{2})""")

        fun parseDate(text: String): LocalDate {
            val match = separated.matchEntire(text) ?: compact.matchEntire(text) ?: throw IllegalArgumentException("bad date \"$text\"")
            val (year, month, day) = match.destructured
            return LocalDate(year.toInt(), month.toInt(), day.toInt())
        }

        /** Sesterce's rate is units of the expense currency per one unit of the group currency. */
        fun rateToBase(text: String): Double {
            val rate = parseAmount(text)?.toString()?.toDouble()
            if (rate == null || rate <= 0.0) throw IllegalArgumentException("bad exchange rate \"$text\"")
            return 1.0 / rate
        }
    }
}
