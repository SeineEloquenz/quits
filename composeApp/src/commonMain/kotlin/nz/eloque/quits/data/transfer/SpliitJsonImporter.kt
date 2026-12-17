package nz.eloque.quits.data.transfer

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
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
import kotlin.math.pow

/** Spliit's JSON group export. Amounts are in minor units, and split shares are always in the group currency. */
class SpliitJsonImporter : GroupImporter {
    override val id = "spliit-json"
    override val displayName = "Spliit"

    override fun detect(file: ImportFile): Int = if (marker.containsMatchIn(file.text) && parse(file.text) != null) 95 else 0

    override fun read(file: ImportFile): ImportDraft {
        val export = parse(file.text) ?: throw GroupImportException("not a Spliit export")
        val currency = export.currencyCode?.let { Currency.parse(it) }
        val digits = currency?.let { SPLIIT_DIGITS[it.code] } ?: 2

        fun amount(minor: Long) = Decimal.of(minor, digits)

        fun paid(expense: SpliitExpense): Paid {
            val original = expense.originalCurrency?.takeIf { it.isNotEmpty() && it != currency?.code }?.let { Currency.parse(it) }
            val originalMinor = expense.originalAmount?.takeIf { it != 0L }
            if (original == null || originalMinor == null) return Paid(amount(expense.amount), null, null)
            val originalDigits = SPLIIT_DIGITS[original.code] ?: 2
            val rate = expense.amount.toDouble() / originalMinor * 10.0.pow(originalDigits - digits)
            if (rate <= 0.0) throw IllegalArgumentException("bad conversion from ${original.code}")
            return Paid(Decimal.of(originalMinor, originalDigits), original, rate)
        }

        val categories = mutableListOf<String>()
        val entries = mutableListOf<DraftEntry>()
        val settlements = mutableListOf<DraftSettlement>()
        val issues = mutableListOf<ImportIssue>()

        export.expenses.forEachIndexed { index, expense ->
            val origin = ImportOrigin(ImportOrigin.Kind.ENTRY, index + 1, expense.title)
            try {
                val time = DraftTime.Date(parseDate(expense.expenseDate))
                val payer = MemberRef(expense.paidById)
                val recipient = expense.paidFor.singleOrNull()
                val paid = paid(expense)
                if (expense.isReimbursement && recipient != null) {
                    settlements +=
                        DraftSettlement(
                            payer,
                            MemberRef(recipient.participantId),
                            paid.amount,
                            time,
                            paid.currency,
                            paid.rateToBase,
                            note = expense.notes,
                        )
                    return@forEachIndexed
                }
                val category = expense.category?.let { category(it) }
                if (category is DraftCategoryRef.Custom && category.ref !in categories) categories += category.ref
                entries +=
                    DraftEntry(
                        title = expense.title,
                        payments = listOf(payer to paid.amount),
                        split = split(expense, ::amount, foreign = paid.currency != null),
                        currency = paid.currency,
                        rateToBase = paid.rateToBase,
                        time = time,
                        category = category,
                        note = expense.notes,
                    )
            } catch (e: IllegalArgumentException) {
                issues += ImportIssue.Skipped(origin, SkipReason.Invalid(e.message.orEmpty()))
            }
        }

        return ImportDraft(
            groupName = export.name.takeIf { it.isNotBlank() },
            baseCurrency = currency,
            members = export.participants.map { DraftMember(MemberRef(it.id), it.name) },
            categories = categories.map { DraftCategory(it, it) },
            entries = entries,
            settlements = settlements,
            issues = issues,
        )
    }

    private fun parse(text: String): SpliitExport? =
        try {
            json.decodeFromString(SpliitExport.serializer(), text)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    /** Spliit splits every mode by ratio, so a by-amount split whose shares miss the total is weighted. */
    private fun split(
        expense: SpliitExpense,
        amount: (Long) -> Decimal,
        foreign: Boolean,
    ): DraftSplit {
        val shares = expense.paidFor.associate { MemberRef(it.participantId) to it.shares }
        return when (expense.splitMode) {
            "EVENLY" -> DraftSplit.Equal(shares.keys.toList())
            "BY_SHARES" -> DraftSplit.Weighted(shares.mapValues { Decimal.of(it.value, 2) })
            "BY_PERCENTAGE" -> DraftSplit.Percentage(shares.mapValues { Decimal.of(it.value, 2) })
            "BY_AMOUNT" ->
                if (!foreign && shares.values.sum() == expense.amount) {
                    DraftSplit.Exact(shares.mapValues { amount(it.value) })
                } else {
                    DraftSplit.Weighted(shares.mapValues { Decimal.of(it.value) })
                }
            else -> throw IllegalArgumentException("unknown split mode ${expense.splitMode}")
        }
    }

    private fun category(category: SpliitCategory): DraftCategoryRef? {
        if (category.grouping == UNCATEGORIZED) return null
        val preset = PRESETS[category.name] ?: PRESETS[category.grouping]
        return if (preset != null) DraftCategoryRef.Preset(preset) else DraftCategoryRef.Custom(category.name)
    }

    private class Paid(
        val amount: Decimal,
        val currency: Currency?,
        val rateToBase: Double?,
    )

    @Serializable
    private data class SpliitExport(
        val name: String,
        val currencyCode: String? = null,
        val participants: List<SpliitParticipant>,
        val expenses: List<SpliitExpense>,
    )

    @Serializable
    private data class SpliitParticipant(
        val id: String,
        val name: String,
    )

    @Serializable
    private data class SpliitExpense(
        val expenseDate: String,
        val title: String,
        val category: SpliitCategory? = null,
        val amount: Long,
        val originalAmount: Long? = null,
        val originalCurrency: String? = null,
        val paidById: String,
        val paidFor: List<SpliitPaidFor>,
        val isReimbursement: Boolean = false,
        val splitMode: String = "EVENLY",
        val notes: String? = null,
    )

    @Serializable
    private data class SpliitCategory(
        val grouping: String,
        val name: String,
    )

    @Serializable
    private data class SpliitPaidFor(
        val participantId: String,
        val shares: Long = 1,
    )

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        val marker = Regex("\"paidById\"")

        const val UNCATEGORIZED = "Uncategorized"

        /** Spliit's minor-unit digits where they are not 2, which differ from ISO 4217 for some currencies like HUF. */
        val SPLIIT_DIGITS: Map<String, Int> =
            (
                "AFN ALL AMD BIF CLP COP CRC DJF GNF HUF IDR IQD IRR ISK JPY KMF KRW LBP MGA MMK MUR PKR PYG RSD RWF SOS SYP TZS " +
                    "UGX UZS VND XAF XOF YER"
            ).split(" ").associateWith { 0 } +
                "BHD JOD KWD LYD OMR TND".split(" ").associateWith { 3 }

        /** Spliit's fixed categories, by name and then by grouping. */
        val PRESETS: Map<String, String> =
            mapOf(
                "Groceries" to "groceries",
                "Food and Drink" to "dining",
                "Hotel" to "accommodation",
                "Plane" to "travel",
                "Transportation" to "transport",
                "Entertainment" to "entertainment",
                "Utilities" to "utilities",
                "Medical Expenses" to "health",
                "Gifts" to "gifts",
                "Clothing" to "shopping",
                "Electronics" to "shopping",
                "Furniture" to "shopping",
                "Household Supplies" to "shopping",
            )
    }
}
