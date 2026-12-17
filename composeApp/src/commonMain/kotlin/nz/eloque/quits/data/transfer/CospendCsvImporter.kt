package nz.eloque.quits.data.transfer

import nz.eloque.quits.application.transfer.DraftCategory
import nz.eloque.quits.application.transfer.DraftCategoryRef
import nz.eloque.quits.application.transfer.DraftEntry
import nz.eloque.quits.application.transfer.DraftSettlement
import nz.eloque.quits.application.transfer.DraftTime
import nz.eloque.quits.application.transfer.GroupImportException
import nz.eloque.quits.application.transfer.GroupImporter
import nz.eloque.quits.application.transfer.ImportDraft
import nz.eloque.quits.application.transfer.ImportFile
import nz.eloque.quits.application.transfer.ImportIssue
import nz.eloque.quits.application.transfer.ImportOrigin
import nz.eloque.quits.application.transfer.MemberRef
import nz.eloque.quits.domain.Currency
import nz.eloque.quits.domain.Decimal
import nz.eloque.quits.domain.PresetCategoryIds
import kotlin.time.Duration.Companion.seconds

/** Cospend's and MoneyBuster's project CSV, made of blank-line separated sections. */
class CospendCsvImporter : GroupImporter {
    override val id = "cospend-csv"
    override val displayName = "Cospend / MoneyBuster"

    override fun detect(file: ImportFile): Int {
        val bills = sections(Csv.read(file.text))[Kind.BILLS]?.first() ?: return 0
        return if (bills.has("bill_type") || bills.has("currency")) 0 else GroupImporter.HEADER
    }

    override fun read(file: ImportFile): ImportDraft {
        val sections = sections(Csv.read(file.text))
        val bills = sections[Kind.BILLS] ?: throw GroupImportException("no bills section")

        val members = linkedMapOf<String, Decimal>()
        val idToName = mutableMapOf<String, String>()
        sections[Kind.MEMBERS].orEmpty().forEach { section ->
            section.rows.forEach { row ->
                val name = section.cell(row, "name")
                if (name.isEmpty()) return@forEach
                members.getOrPut(name) { parseWeight(section.cell(row, "weight")) }
                section.cell(row, "id").takeIf { it.isNotEmpty() }?.let { idToName[it] = name }
            }
        }

        val categories = mutableMapOf(BUILT_IN_RENT to DraftCategory(BUILT_IN_RENT, "Rent"))
        val presets = BUILT_IN_PRESETS.toMutableMap()
        sections[Kind.CATEGORIES].orEmpty().forEach { section ->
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
            sections[Kind.CURRENCIES].orEmpty().firstNotNullOfOrNull { section ->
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
                val payer = cell("payer_name")
                if (payer.isNotEmpty()) members.getOrPut(payer) { parseWeight(cell("payer_weight")) }
                if (title == PLACEHOLDER_BILL) return@forEach
                issues.skipOnError(ImportOrigin(ImportOrigin.Kind.LINE, row.line, title)) {
                    if (payer.isEmpty()) throw IllegalArgumentException("no payer")
                    val owers =
                        cell("owerids").takeIf { it.isNotEmpty() && idToName.isNotEmpty() }?.split(',')?.map {
                            idToName[it.trim()] ?: throw IllegalArgumentException("unknown ower id ${it.trim()}")
                        } ?: cell("owers").split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    if (owers.isEmpty()) throw IllegalArgumentException("no owers")
                    owers.forEach { members.getOrPut(it) { Decimal.of(1) } }

                    val amount = requireAmount(cell("amount"))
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
                }
            }
        }

        return ImportDraft(
            groupName = null,
            baseCurrency = mainCurrency,
            members = members.keys.map(::namedMember),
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
        timestamp.toLongOrNull()?.let { DraftTime.Instant(it.seconds.inWholeMilliseconds) }
            ?: DraftTime.Date(parseDate(date))

    private fun color(text: String): Long? = text.removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16)?.let { OPAQUE or it }

    private enum class Kind { MEMBERS, BILLS, CATEGORIES, PAYMENT_MODES, CURRENCIES }

    /** The file's blank-line separated tables by what they hold, in file order. */
    private fun sections(rows: List<CsvRow>): Map<Kind, List<CsvTable>> {
        val sections = mutableListOf<CsvTable>()
        var header: List<String>? = null
        val body = mutableListOf<CsvRow>()

        fun close() {
            header?.let { sections += CsvTable(it, body.toList()) }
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
        return sections.mapNotNull { table -> kind(table)?.let { it to table } }.groupBy({ it.first }, { it.second })
    }

    private fun kind(table: CsvTable): Kind? {
        fun hasAll(vararg names: String) = names.all(table::has)
        return when {
            hasAll("what", "amount", "payer_name", "payer_weight", "owers") && (table.has("date") || table.has("timestamp")) -> Kind.BILLS
            hasAll("name", "weight", "active") -> Kind.MEMBERS
            hasAll("paymentmodename", "paymentmodeid") -> Kind.PAYMENT_MODES
            hasAll("categoryname", "categoryid") -> Kind.CATEGORIES
            hasAll("currencyname", "exchange_rate") -> Kind.CURRENCIES
            else -> null
        }
    }

    private companion object {
        const val OPAQUE = 0xFF000000
        const val REIMBURSEMENT_CATEGORY = "-11"
        const val BUILT_IN_RENT = "-3"

        /** MoneyBuster's and older Cospend's built-in categories, which the file references by id only. */
        val BUILT_IN_PRESETS =
            mapOf(
                "-1" to PresetCategoryIds.GROCERIES,
                "-2" to PresetCategoryIds.ENTERTAINMENT,
                "-4" to PresetCategoryIds.UTILITIES,
                "-5" to PresetCategoryIds.ENTERTAINMENT,
                "-6" to PresetCategoryIds.HEALTH,
                "-10" to PresetCategoryIds.SHOPPING,
                "-12" to PresetCategoryIds.DINING,
                "-13" to PresetCategoryIds.ACCOMMODATION,
                "-14" to PresetCategoryIds.TRANSPORT,
                "-15" to PresetCategoryIds.ENTERTAINMENT,
            )

        /** The icons of the categories Cospend creates for a new project, whose names are localized. */
        val DEFAULT_CATEGORY_ICONS =
            mapOf(
                "🛒" to PresetCategoryIds.GROCERIES,
                "🎉" to PresetCategoryIds.ENTERTAINMENT,
                "🌩" to PresetCategoryIds.UTILITIES,
                "🚸" to PresetCategoryIds.ENTERTAINMENT,
                "💚" to PresetCategoryIds.HEALTH,
                "🛍" to PresetCategoryIds.SHOPPING,
                "🍴" to PresetCategoryIds.DINING,
                "🛌" to PresetCategoryIds.ACCOMMODATION,
                "🚌" to PresetCategoryIds.TRANSPORT,
                "🎾" to PresetCategoryIds.ENTERTAINMENT,
            )

        /** Cospend's currency names are free text, such as "EUR", "€" or "Euro". */
        fun currencyNamed(name: String): Currency? = Currency.parse(name) ?: CURRENCY_NAMES[name.trim().lowercase()]?.let(Currency::of)

        /** Unambiguous symbols and English names, so the result does not depend on the device's language. */
        val CURRENCY_NAMES =
            mapOf(
                "€" to "EUR",
                "euro" to "EUR",
                "euros" to "EUR",
                "£" to "GBP",
                "pound sterling" to "GBP",
                "us$" to "USD",
                "us dollar" to "USD",
                "us dollars" to "USD",
                "¥" to "JPY",
                "yen" to "JPY",
                "₹" to "INR",
                "₩" to "KRW",
                "₺" to "TRY",
                "₽" to "RUB",
                "₪" to "ILS",
                "₫" to "VND",
                "zł" to "PLN",
                "kč" to "CZK",
                "r$" to "BRL",
                "a$" to "AUD",
                "c$" to "CAD",
                "chf" to "CHF",
                "fr." to "CHF",
            )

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
