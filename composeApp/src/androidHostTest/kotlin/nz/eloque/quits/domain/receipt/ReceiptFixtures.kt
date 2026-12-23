package nz.eloque.quits.domain.receipt

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import nz.eloque.quits.domain.Currency
import java.io.File

/** A labelled receipt with its OCR output and the item and fee amounts and total it should parse to, in minor units. */
internal class ReceiptFixture(
    val name: String,
    val set: String,
    val currency: Currency,
    val lines: List<Long>,
    val total: Long?,
    val ocr: List<OcrLine>,
)

/** Reads `labels.jsonl` and `ocr/<name>.json` from [dir], in the layout of `resources/receipts`. */
internal fun loadFixtures(dir: File): List<ReceiptFixture> =
    File(dir, "labels.jsonl").readLines().filter { it.isNotBlank() }.map { line ->
        val o = Json.parseToJsonElement(line).jsonObject
        val name = o["name"]!!.jsonPrimitive.content
        ReceiptFixture(
            name,
            o["set"]!!.jsonPrimitive.content,
            Currency.of(o["currency"]!!.jsonPrimitive.content),
            (o["items"]!!.jsonArray + o["fees"]!!.jsonArray).map { it.jsonPrimitive.long },
            o["total"]!!.jsonPrimitive.longOrNull,
            (Json.parseToJsonElement(File(dir, "ocr/$name.json").readText()) as JsonArray).map { e ->
                val b = e.jsonObject["b"]!!.jsonArray.map { it.jsonPrimitive.float }
                OcrLine(e.jsonObject["t"]!!.jsonPrimitive.content, ImageBox(b[0], b[1], b[2], b[3]))
            },
        )
    }

/** Accuracy of the parser over a number of receipts. */
internal class ReceiptScore {
    var receipts = 0
    var totals = 0
    var totalsKnown = 0
    var matched = 0
    var found = 0
    var expected = 0
    var exact = 0

    fun add(
        fixture: ReceiptFixture,
        parsed: ParsedReceipt,
    ): Pair<Int, Boolean> {
        val lines = (parsed.items + parsed.fees).map { it.price.minorUnits }
        val remaining = fixture.lines.toMutableList()
        val matched = lines.count { remaining.remove(it) }
        val totalRight = fixture.total != null && parsed.total?.minorUnits == fixture.total
        receipts++
        if (fixture.total != null) totalsKnown++
        if (totalRight) totals++
        this.matched += matched
        found += lines.size
        expected += fixture.lines.size
        if (totalRight && matched == lines.size && matched == fixture.lines.size) exact++
        return matched to totalRight
    }

    private fun percent(
        a: Int,
        b: Int,
    ) = if (b == 0) "-" else "${a * 100 / b}%"

    override fun toString() =
        "$receipts receipts: total ${percent(totals, totalsKnown)}, " +
            "line precision ${percent(matched, found)}, recall ${percent(matched, expected)}, fully right ${percent(exact, receipts)}"
}
