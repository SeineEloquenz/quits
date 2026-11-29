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
import kotlin.test.Test
import kotlin.test.assertTrue

/** Fails when [parseReceipt] scores below the baseline on `resources/receipts`, and reports to `build/receipt-benchmark.txt`. */
class ReceiptBenchmarkTest {
    private class Label(
        val name: String,
        val set: String,
        val currency: Currency,
        val lines: List<Long>,
        val total: Long?,
    )

    private class Score(
        var receipts: Int = 0,
        var totals: Int = 0,
        var totalsKnown: Int = 0,
        var matched: Int = 0,
        var found: Int = 0,
        var expected: Int = 0,
        var exact: Int = 0,
    ) {
        fun percent(
            a: Int,
            b: Int,
        ) = if (b == 0) "-" else "${a * 100 / b}%"

        override fun toString() =
            "$receipts receipts: total ${percent(totals, totalsKnown)}, " +
                "line precision ${percent(matched, found)}, recall ${percent(matched, expected)}, fully right ${percent(exact, receipts)}"
    }

    private fun resource(path: String) = File(javaClass.classLoader!!.getResource(path)!!.toURI())

    private fun labels(): List<Label> =
        resource("receipts/labels.jsonl").readLines().filter { it.isNotBlank() }.map { line ->
            val o = Json.parseToJsonElement(line).jsonObject
            Label(
                o["name"]!!.jsonPrimitive.content,
                o["set"]!!.jsonPrimitive.content,
                Currency.of(o["currency"]!!.jsonPrimitive.content),
                (o["items"]!!.jsonArray + o["fees"]!!.jsonArray).map { it.jsonPrimitive.long },
                o["total"]!!.jsonPrimitive.longOrNull,
            )
        }

    private fun ocr(name: String): List<OcrLine> =
        (Json.parseToJsonElement(resource("receipts/ocr/$name.json").readText()) as JsonArray).map { e ->
            val o = e.jsonObject
            val b = o["b"]!!.jsonArray.map { it.jsonPrimitive.float }
            OcrLine(o["t"]!!.jsonPrimitive.content, b[0], b[1], b[2], b[3])
        }

    @Test
    fun benchmark() {
        val scores = sortedMapOf<String, Score>()
        val report = StringBuilder()
        for (label in labels()) {
            val parsed = parseReceipt(ocr(label.name), label.currency)
            val lines = (parsed.items + parsed.fees).map { it.price.minorUnits }
            val remaining = label.lines.toMutableList()
            val matched = lines.count { remaining.remove(it) }
            val totalRight = label.total != null && parsed.total?.minorUnits == label.total
            val group = if (label.set.startsWith("held-out")) "held-out" else "all"
            for (score in listOf(scores.getOrPut(label.set) { Score() }, scores.getOrPut(group) { Score() })) {
                score.receipts++
                if (label.total != null) score.totalsKnown++
                if (totalRight) score.totals++
                score.matched += matched
                score.found += lines.size
                score.expected += label.lines.size
                if (totalRight && matched == lines.size && matched == label.lines.size) score.exact++
            }
            report.appendLine(
                "${label.name}: total ${if (totalRight) "ok" else "${parsed.total?.minorUnits} != ${label.total}"}, " +
                    "lines $matched/${label.lines.size} (found ${lines.size}) " +
                    parsed.items.joinToString(" | ") { "${it.label}=${it.price.minorUnits}" } +
                    " || " + parsed.fees.joinToString(" | ") { "${it.label}=${it.price.minorUnits}" },
            )
        }
        val summary = scores.entries.joinToString("\n") { (set, score) -> "$set: $score" }
        File("build/receipt-benchmark.txt").writeText(summary + "\n\n" + report)
        println(summary)
        val all = scores.getValue("all")
        assertTrue(all.totals * 100 >= BASELINE_TOTAL_PERCENT * all.totalsKnown, summary)
        assertTrue(all.exact * 100 >= BASELINE_FULLY_RIGHT_PERCENT * all.receipts, summary)
    }

    private companion object {
        const val BASELINE_TOTAL_PERCENT = 90
        const val BASELINE_FULLY_RIGHT_PERCENT = 75
    }
}
