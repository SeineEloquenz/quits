package nz.eloque.quits.domain.receipt

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Fails when [parseReceipt] scores below the baseline on `resources/receipts`, and reports to `build/receipt-benchmark.txt`. */
class ReceiptBenchmarkTest {
    @Test
    fun benchmark() {
        val scores = sortedMapOf<String, ReceiptScore>()
        val report = StringBuilder()
        for (fixture in loadFixtures(File(javaClass.classLoader!!.getResource("receipts")!!.toURI()))) {
            val parsed = parseReceipt(fixture.ocr, fixture.currency)
            val group = if (fixture.set.startsWith("held-out")) "held-out" else "all"
            val (matched, totalRight) = scores.getOrPut(fixture.set) { ReceiptScore() }.add(fixture, parsed)
            scores.getOrPut(group) { ReceiptScore() }.add(fixture, parsed)
            report.appendLine(
                "${fixture.name}: total ${if (totalRight) "ok" else "${parsed.total?.minorUnits} != ${fixture.total}"}, " +
                    "lines $matched/${fixture.lines.size} (found ${parsed.items.size + parsed.fees.size}) " +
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
        const val BASELINE_TOTAL_PERCENT = 89
        const val BASELINE_FULLY_RIGHT_PERCENT = 75
    }
}
