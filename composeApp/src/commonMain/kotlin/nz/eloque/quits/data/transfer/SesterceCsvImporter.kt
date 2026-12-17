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
import kotlin.math.abs
import kotlin.math.sign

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
                val rate = cell(header.exchangeRate).takeIf { it.isNotEmpty() }?.let { rateToBase(it) }
                if (baseCurrency == null && currency != null && (rate == null || rate == 1.0)) baseCurrency = currency
                val time = DraftTime.Date(parseDate(cell(date)))
                val category = cell(header.category)
                if (category.lowercase() in TRANSFER_CATEGORIES && paid.size == 1 && owed.size == 1) {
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
                    val ref = categoryRef(category)
                    if (ref is DraftCategoryRef.Custom && ref.ref !in categories) categories += ref.ref
                    entries +=
                        DraftEntry(
                            title = rowTitle,
                            payments = paid.toList(),
                            split = split(paid, owed, (currency ?: baseCurrency)?.decimalDigits ?: 2),
                            time = time,
                            currency = currency,
                            rateToBase = rate,
                            category = ref,
                            note = cell(header.comment).ifEmpty { null },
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
            categories = categories.map { DraftCategory(it, categoryName(it)) },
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
        val comment = column("comment")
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

    /**
     * Sesterce rounds each share it exports, so shares can miss the total by a minor unit per member. That residue goes
     * to the members in column order, one unit each.
     */
    private fun split(
        paid: Map<MemberRef, Decimal>,
        owed: Map<MemberRef, Decimal>,
        digits: Int,
    ): DraftSplit {
        val scale = (paid.values + owed.values).maxOfOrNull { it.scale }?.coerceAtLeast(digits) ?: digits
        val residue = (paid.values + owed.values.map { -it }).fold(Decimal.ZERO) { acc, it -> acc + it }.rescaled(scale)
        if (residue == 0L || abs(residue) > owed.size) return DraftSplit.Exact(owed)
        val unit = Decimal.of(residue.sign.toLong(), scale)
        return DraftSplit.Exact(owed.entries.withIndex().associate { (i, e) -> e.key to if (i < abs(residue)) e.value + unit else e.value })
    }

    private fun Map<MemberRef, Int>.amounts(cells: List<String>): Map<MemberRef, Decimal> =
        mapValues { (ref, column) ->
            val text = cells.getOrNull(column).orEmpty()
            parseAmount(text) ?: throw IllegalArgumentException("bad amount \"$text\" for ${ref.value}")
        }.filterValues { it.signum != 0 }

    private companion object {
        /** Sesterce's key for a repayment, and the name tricount-exporter writes for money moved between members. */
        val TRANSFER_CATEGORIES = setOf("refund", "money transfer")

        /** Sesterce exports its category icon keys. Keys missing here stay custom categories. */
        val CATEGORY_KEYS: Map<String, String?> =
            mapOf("misc" to null, "label" to null) +
                presets("groceries", "food grocery bread-slice fruit-strawberry vegetables-plate") +
                presets(
                    "dining",
                    "beer wine-glass champagne-cheers coffee-mug coffee-to-go fast-food-burger-drink fast-food-pizza " +
                        "asian-food-noodles-bowl seafood-sushi exotic-food-kebab barbecue-grill breakfast-croissant-1 ice-cream",
                ) +
                presets(
                    "transport",
                    "transport train bus taxi bicycle scooter-1 scooter-3 scooter-sport gas-load railroad-fast-train",
                ) +
                presets("travel", "plane boat travel-luggage baggage-1 passport-ticket beach-parasol-water-1 camping-tent-2") +
                presets("accommodation", "bed") +
                presets(
                    "entertainment",
                    "leisure party ticket card-game-dice movies-film concert-sing music-note-2 show-theater-mask-happy " +
                        "night-club-disco-ball amusement-park-rollercoaster bowling-set casino-777-slot-machine",
                ) +
                presets(
                    "shopping",
                    "e-commerce-cart-laptop shirt-plain bag-carry dress-1 footwear-sneakers footwear-heels-1 sofa-double-modern " +
                        "appliances-fridge",
                ) +
                presets("utilities", "phone renewable-energy-accumulator water-protection-faucet") +
                presets("health", "health drugs-pills-box dentistry-tooth bandage medical-hospital-1 glasses") +
                presets("gifts", "gift cake-birthday christmas-tree")

        val PRESET_IDS = CATEGORY_KEYS.values.filterNotNull().toSet()

        private fun presets(
            preset: String,
            keys: String,
        ) = keys.split(" ").associateWith { preset }

        fun categoryRef(category: String): DraftCategoryRef? {
            val key = category.lowercase()
            return when {
                category.isEmpty() -> null
                key in CATEGORY_KEYS -> CATEGORY_KEYS[key]?.let { DraftCategoryRef.Preset(it) }
                key in PRESET_IDS -> DraftCategoryRef.Preset(key)
                else -> DraftCategoryRef.Custom(category)
            }
        }

        /** Turns a key like "card-game-dice" into "Card game dice". */
        fun categoryName(key: String): String =
            key
                .replace(Regex("-\\d+$"), "")
                .replace('-', ' ')
                .replaceFirstChar { it.uppercase() }

        /** Sesterce's rate is units of the expense currency per one unit of the group currency. */
        fun rateToBase(text: String): Double {
            val rate = parseAmount(text)?.toString()?.toDouble()
            if (rate == null || rate <= 0.0) throw IllegalArgumentException("bad exchange rate \"$text\"")
            return 1.0 / rate
        }
    }
}
