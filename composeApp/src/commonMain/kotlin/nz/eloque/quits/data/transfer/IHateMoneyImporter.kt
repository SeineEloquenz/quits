package nz.eloque.quits.data.transfer

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import nz.eloque.quits.application.transfer.Decimal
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
import nz.eloque.quits.domain.Currency

/**
 * IHateMoney's bill export, as JSON or CSV. Amounts are in each bill's own currency and bills are split by
 * member weight, which the file only records for members who paid.
 */
class IHateMoneyImporter : GroupImporter {
    override val id = "ihatemoney"
    override val displayName = "IHateMoney"

    override fun detect(file: ImportFile): Int =
        when {
            jsonBills(file.text) != null -> 95
            csvHeader(Csv.read(file.text)) != null -> 88
            else -> 0
        }

    override fun read(file: ImportFile): ImportDraft {
        val issues = mutableListOf<ImportIssue>()
        val bills =
            jsonBills(file.text)?.mapIndexedNotNull { index, bill ->
                val title = (bill["what"] as? JsonPrimitive)?.content.orEmpty()
                parse(ImportOrigin(ImportOrigin.Kind.ENTRY, index + 1, title), issues) {
                    fun text(key: String) = (bill[key] as? JsonPrimitive)?.takeUnless { it.content == "null" }?.content.orEmpty()
                    Bill(
                        what = title,
                        reimbursement = text("bill_type") == REIMBURSEMENT,
                        amount = text("amount"),
                        currency = text("currency"),
                        date = text("date"),
                        payer = text("payer_name"),
                        payerWeight = text("payer_weight"),
                        owers = bill["owers"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty(),
                        line = null,
                    )
                }
            } ?: csvBills(file.text, issues)

        val weights = linkedMapOf<String, Decimal>()
        bills.forEach { weights.getOrPut(it.payer) { parseAmount(it.payerWeight) ?: Decimal.of(1) } }
        bills.forEach { bill -> bill.owers.forEach { weights.getOrPut(it) { Decimal.of(1) } } }

        val currencies = bills.mapNotNull { currency(it.currency) }.toSet()
        val entries = mutableListOf<DraftEntry>()
        val settlements = mutableListOf<DraftSettlement>()
        bills.forEachIndexed { index, bill ->
            val origin =
                bill.line?.let { ImportOrigin(ImportOrigin.Kind.LINE, it, bill.what) }
                    ?: ImportOrigin(ImportOrigin.Kind.ENTRY, index + 1, bill.what)
            parse(origin, issues) {
                val amount = parseAmount(bill.amount) ?: throw IllegalArgumentException("bad amount \"${bill.amount}\"")
                val time = DraftTime.Date(parseDate(bill.date))
                val currency = currency(bill.currency)
                val recipient = bill.owers.distinct().singleOrNull()
                if (bill.reimbursement && recipient != null && recipient != bill.payer) {
                    settlements += DraftSettlement(MemberRef(bill.payer), MemberRef(recipient), amount, time, currency, line = bill.line)
                } else {
                    entries +=
                        DraftEntry(
                            title = bill.what,
                            payments = listOf(MemberRef(bill.payer) to amount),
                            split = memberWeightSplit(bill.owers, weights),
                            time = time,
                            currency = currency,
                            line = bill.line,
                        )
                }
            }
        }

        return ImportDraft(
            groupName = null,
            baseCurrency = currencies.singleOrNull(),
            members = weights.keys.map { DraftMember(MemberRef(it), it) },
            categories = emptyList(),
            entries = entries,
            settlements = settlements,
            issues = issues,
        )
    }

    private class Bill(
        val what: String,
        val reimbursement: Boolean,
        val amount: String,
        val currency: String,
        val date: String,
        val payer: String,
        val payerWeight: String,
        val owers: List<String>,
        val line: Int?,
    ) {
        init {
            require(payer.isNotEmpty()) { "no payer" }
            require(owers.isNotEmpty()) { "no owers" }
        }
    }

    private fun <T> parse(
        origin: ImportOrigin,
        issues: MutableList<ImportIssue>,
        block: () -> T,
    ): T? =
        try {
            block()
        } catch (e: IllegalArgumentException) {
            issues += ImportIssue.Skipped(origin, SkipReason.Invalid(e.message.orEmpty()))
            null
        }

    private fun jsonBills(text: String): List<JsonObject>? {
        val root =
            try {
                Json.parseToJsonElement(text)
            } catch (_: SerializationException) {
                return null
            }
        val bills = (root as? JsonArray)?.map { it as? JsonObject ?: return null } ?: return null
        return bills.takeIf { list -> list.isNotEmpty() && list.all { "payer_name" in it && "owers" in it } }
    }

    private fun csvHeader(rows: List<CsvRow>): Map<String, Int>? {
        val header = rows.firstOrNull { it.cells.isNotEmpty() }?.cells ?: return null
        val columns = header.withIndex().associate { it.value.trim() to it.index }
        return columns.takeIf {
            it.keys.containsAll(listOf("what", "amount", "date", "payer_name", "payer_weight", "owers")) &&
                ("bill_type" in it || "currency" in it)
        }
    }

    private fun csvBills(
        text: String,
        issues: MutableList<ImportIssue>,
    ): List<Bill> {
        val rows = Csv.read(text).filter { row -> row.cells.any { it.isNotBlank() } }
        val columns = csvHeader(rows) ?: throw GroupImportException("not an IHateMoney export")
        return rows.drop(1).mapNotNull { row ->
            fun cell(name: String) = columns[name]?.let { row.cells.getOrNull(it) }?.trim().orEmpty()
            val title = unescape(cell("what"))
            parse(ImportOrigin(ImportOrigin.Kind.LINE, row.line, title), issues) {
                Bill(
                    what = title,
                    reimbursement = cell("bill_type") == REIMBURSEMENT,
                    amount = cell("amount"),
                    currency = cell("currency"),
                    date = cell("date"),
                    payer = unescape(cell("payer_name")),
                    payerWeight = cell("payer_weight"),
                    owers = cell("owers").split(',').map { unescape(it.trim()) }.filter { it.isNotEmpty() },
                    line = row.line,
                )
            }
        }
    }

    private companion object {
        const val REIMBURSEMENT = "Reimbursement"

        /** IHateMoney's code for bills without a currency. */
        const val NO_CURRENCY = "XXX"

        fun currency(code: String): Currency? = code.takeUnless { it == NO_CURRENCY }?.let { Currency.parse(it) }

        /** Strips the quote IHateMoney puts before text that a spreadsheet would read as a formula. */
        fun unescape(text: String): String = if (text.length > 1 && text[0] == '\'' && text[1] in "=+-@\t\n") text.substring(1) else text
    }
}
