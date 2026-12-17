package nz.eloque.quits.data.transfer

import nz.eloque.quits.application.transfer.Decimal
import nz.eloque.quits.application.transfer.DraftCategory
import nz.eloque.quits.application.transfer.DraftCategoryRef
import nz.eloque.quits.application.transfer.DraftEntry
import nz.eloque.quits.application.transfer.DraftMember
import nz.eloque.quits.application.transfer.DraftSettlement
import nz.eloque.quits.application.transfer.DraftTime
import nz.eloque.quits.application.transfer.GroupImportException
import nz.eloque.quits.application.transfer.GroupImporter
import nz.eloque.quits.application.transfer.ImportDraft
import nz.eloque.quits.application.transfer.ImportFile
import nz.eloque.quits.application.transfer.ImportIssue
import nz.eloque.quits.application.transfer.ImportOrigin
import nz.eloque.quits.application.transfer.MemberRef
import nz.eloque.quits.application.transfer.SkipReason
import nz.eloque.quits.domain.Currencies
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.CurrencyCatalog

/**
 * Cospend's and MoneyBuster's project CSV, made of blank-line separated sections for members, bills,
 * categories, payment modes and currencies. Bill amounts are in the main currency and split by member weight.
 */
class CospendCsvImporter : GroupImporter {
    override val id = "cospend-csv"
    override val displayName = "Cospend / MoneyBuster"

    override fun detect(file: ImportFile): Int {
        val bills = sections(Csv.read(file.text)).firstOrNull { it.kind == Kind.BILLS } ?: return 0
        return if (bills.has("bill_type") || bills.has("currency")) 0 else 85
    }

    override fun read(file: ImportFile): ImportDraft {
        val sections = sections(Csv.read(file.text))
        val bills = sections.filter { it.kind == Kind.BILLS }
        if (bills.isEmpty()) throw GroupImportException("no bills section")

        val members = linkedMapOf<String, Decimal>()
        val idToName = mutableMapOf<String, String>()
        sections.filter { it.kind == Kind.MEMBERS }.forEach { section ->
            section.rows.forEach { row ->
                val name = section.cell(row, "name")
                if (name.isEmpty()) return@forEach
                members.getOrPut(name) { parseAmount(section.cell(row, "weight")) ?: Decimal.of(1) }
                section.cell(row, "id").takeIf { it.isNotEmpty() }?.let { idToName[it] = name }
            }
        }

        val categories = mutableMapOf(BUILT_IN_RENT to DraftCategory(BUILT_IN_RENT, "Rent"))
        val presets = BUILT_IN_PRESETS.toMutableMap()
        sections.filter { it.kind == Kind.CATEGORIES }.forEach { section ->
            section.rows.forEach { row ->
                val id = section.cell(row, "categoryid")
                val preset = DEFAULT_CATEGORY_ICONS[section.cell(row, "icon")]
                if (preset != null) {
                    presets[id] = preset
                } else {
                    categories[id] = DraftCategory(id, section.cell(row, "categoryname"), color = color(section.cell(row, "color")))
                }
            }
        }

        val mainCurrency =
            sections.filter { it.kind == Kind.CURRENCIES }.firstNotNullOfOrNull { section ->
                section.rows.firstOrNull { parseAmount(section.cell(it, "exchange_rate")) == Decimal.of(1) }?.let {
                    currencyNamed(section.cell(it, "currencyname"))
                }
            }

        val entries = mutableListOf<DraftEntry>()
        val settlements = mutableListOf<DraftSettlement>()
        val usedCategories = mutableSetOf<String>()
        val issues = mutableListOf<ImportIssue>()

        bills.forEach { section ->
            section.rows.forEach { row ->
                fun cell(name: String) = section.cell(row, name)
                val title = cell("what")
                if (cell("deleted") == "1") return@forEach
                if (title == PLACEHOLDER_BILL) {
                    cell("payer_name").takeIf { it.isNotEmpty() }?.let {
                        members.getOrPut(it) {
                            parseAmount(cell("payer_weight"))
                                ?: Decimal.of(1)
                        }
                    }
                    return@forEach
                }
                try {
                    val payer = cell("payer_name").ifEmpty { throw IllegalArgumentException("no payer") }
                    members.getOrPut(payer) { parseAmount(cell("payer_weight")) ?: Decimal.of(1) }
                    val owers =
                        cell("owerids").takeIf { it.isNotEmpty() && idToName.isNotEmpty() }?.split(',')?.map {
                            idToName[it.trim()] ?: throw IllegalArgumentException("unknown ower id ${it.trim()}")
                        } ?: cell("owers").split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    if (owers.isEmpty()) throw IllegalArgumentException("no owers")
                    owers.forEach { members.getOrPut(it) { Decimal.of(1) } }

                    val amount = parseAmount(cell("amount")) ?: throw IllegalArgumentException("bad amount \"${cell("amount")}\"")
                    val time = time(cell("timestamp"), cell("date"))
                    val note = urlDecode(cell("comment")).ifEmpty { null }
                    val categoryId = cell("categoryid")
                    val recipient = owers.distinct().singleOrNull()

                    if (categoryId == REIMBURSEMENT_CATEGORY && recipient != null && recipient != payer) {
                        settlements += DraftSettlement(MemberRef(payer), MemberRef(recipient), amount, time, note = note, line = row.line)
                    } else {
                        val category =
                            categories[categoryId]?.let {
                                usedCategories += categoryId
                                DraftCategoryRef.Custom(it.ref)
                            } ?: presets[categoryId]?.let { DraftCategoryRef.Preset(it) }
                        entries +=
                            DraftEntry(
                                title = title,
                                payments = listOf(MemberRef(payer) to amount),
                                split = memberWeightSplit(owers, members),
                                time = time,
                                category = category,
                                note = note,
                                line = row.line,
                            )
                    }
                } catch (e: IllegalArgumentException) {
                    issues +=
                        ImportIssue.Skipped(ImportOrigin(ImportOrigin.Kind.LINE, row.line, title), SkipReason.Invalid(e.message.orEmpty()))
                }
            }
        }

        return ImportDraft(
            groupName = null,
            baseCurrency = mainCurrency,
            members = members.keys.map { DraftMember(MemberRef(it), it) },
            categories = categories.filterKeys { it in usedCategories }.values.toList(),
            entries = entries,
            settlements = settlements,
            issues = issues,
        )
    }

    private fun time(
        timestamp: String,
        date: String,
    ): DraftTime =
        timestamp.toLongOrNull()?.let { DraftTime.Instant(it * 1000) }
            ?: DraftTime.Date(parseDate(date))

    private fun color(text: String): Long? = text.removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16)?.let { 0xFF000000 or it }

    private enum class Kind { MEMBERS, BILLS, CATEGORIES, PAYMENT_MODES, CURRENCIES }

    private class Section(
        val kind: Kind?,
        header: List<String>,
        val rows: List<CsvRow>,
    ) {
        private val columns = header.withIndex().associate { it.value.trim() to it.index }

        fun has(name: String) = name in columns

        fun cell(
            row: CsvRow,
            name: String,
        ): String = columns[name]?.let { row.cells.getOrNull(it) }?.trim().orEmpty()
    }

    private fun sections(rows: List<CsvRow>): List<Section> {
        val sections = mutableListOf<Section>()
        var header: List<String>? = null
        val body = mutableListOf<CsvRow>()

        fun close() {
            header?.let { sections += Section(kind(it), it, body.toList()) }
            header = null
            body.clear()
        }
        rows.forEach { row ->
            when {
                row.cells.all { it.isBlank() } -> close()
                header == null -> header = row.cells
                else -> body += row
            }
        }
        close()
        return sections
    }

    private fun kind(header: List<String>): Kind? {
        val names = header.map { it.trim() }.toSet()
        return when {
            names.containsAll(listOf("what", "amount", "payer_name", "payer_weight", "owers")) &&
                ("date" in names || "timestamp" in names) -> Kind.BILLS
            names.containsAll(listOf("name", "weight", "active")) -> Kind.MEMBERS
            names.containsAll(listOf("paymentmodename", "paymentmodeid")) -> Kind.PAYMENT_MODES
            names.containsAll(listOf("categoryname", "categoryid")) -> Kind.CATEGORIES
            names.containsAll(listOf("currencyname", "exchange_rate")) -> Kind.CURRENCIES
            else -> null
        }
    }

    private companion object {
        const val REIMBURSEMENT_CATEGORY = "-11"
        const val BUILT_IN_RENT = "-3"

        /** MoneyBuster's and older Cospend's built-in categories, which the file references by id only. */
        val BUILT_IN_PRESETS =
            mapOf(
                "-1" to "groceries",
                "-2" to "entertainment",
                "-4" to "utilities",
                "-5" to "entertainment",
                "-6" to "health",
                "-10" to "shopping",
                "-12" to "dining",
                "-13" to "accommodation",
                "-14" to "transport",
                "-15" to "entertainment",
            )

        /** The icons of the categories Cospend creates for a new project, whose names are localized. */
        val DEFAULT_CATEGORY_ICONS =
            mapOf(
                "🛒" to "groceries",
                "🎉" to "entertainment",
                "🌩" to "utilities",
                "🚸" to "entertainment",
                "💚" to "health",
                "🛍" to "shopping",
                "🍴" to "dining",
                "🛌" to "accommodation",
                "🚌" to "transport",
                "🎾" to "entertainment",
            )

        /** Cospend's currency names are free text, such as "EUR", "€" or "Euro". */
        fun currencyNamed(name: String): Currency? =
            Currency.parse(name) ?: name.trim().takeIf { it.isNotEmpty() }?.let { text ->
                Currencies.all
                    .filter { CurrencyCatalog.symbolOf(it.code) == text || Currencies.displayName(it).equals(text, ignoreCase = true) }
                    .singleOrNull()
            }

        /** The sample row of Cospend's import template. */
        const val PLACEHOLDER_BILL = "deleteMeIfYouWant"

        /** Reverses PHP's urlencode, which Cospend applies to comments. */
        fun urlDecode(text: String): String {
            val bytes = mutableListOf<Byte>()
            var i = 0
            while (i < text.length) {
                val c = text[i]
                val hex = if (c == '%' && i + 2 < text.length) text.substring(i + 1, i + 3).toIntOrNull(16) else null
                when {
                    hex != null -> bytes += hex.toByte()
                    c == '+' -> bytes += ' '.code.toByte()
                    else -> bytes += c.toString().encodeToByteArray().toList()
                }
                i += if (hex != null) 3 else 1
            }
            return bytes.toByteArray().decodeToString()
        }
    }
}
