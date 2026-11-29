package nz.eloque.quits.domain.receipt

import java.io.File
import kotlin.test.Test

/** Fits the [ReceiptTuning] defaults. Only runs with `RECEIPT_TUNING` set. */
class ReceiptTuningTest {
    private fun score(
        fixtures: List<ReceiptFixture>,
        tuning: ReceiptTuning,
    ) = ReceiptScore().apply { fixtures.forEach { add(it, parseReceipt(it.ocr, it.currency, tuning)) } }

    private fun objective(score: ReceiptScore) = score.exact + score.totals / 2.0

    private val candidates: List<(ReceiptTuning) -> List<ReceiptTuning>> =
        listOf(
            { t -> listOf(0.0, 1.0, 2.0, 3.0, 4.0, 6.0).map { t.copy(subtotalBonus = it) } },
            { t -> listOf(0.0, 1.0, 2.0, 3.0, 4.0, 6.0).map { t.copy(confirmationBonus = it) } },
            { t -> listOf(0.0, 0.05, 0.1, 0.2, 0.5, 1.0).map { t.copy(gapPenalty = it) } },
            { t -> listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f).map { t.copy(alignment = it) } },
            { t -> (1..6).map { t.copy(maxFees = it) } },
            { t -> listOf(0.0, 0.1, 0.2, 0.3, 0.4, 0.5).map { t.copy(unreadFeeShare = it) } },
            { t -> (2..5).map { t.copy(columnSize = it) } },
            { t -> listOf(ReceiptTuning().confusions, emptyMap(), ANY_DIGIT).map { t.copy(confusions = it) } },
        )

    private companion object {
        val ANY_DIGIT = ('0'..'9').associateWith { d -> ('0'..'9').filter { it != d }.joinToString("") }
    }

    @Test
    fun tune() {
        if (System.getenv("RECEIPT_TUNING") == null) return

        fun fixtures(path: String) = loadFixtures(File(javaClass.classLoader!!.getResource(path)!!.toURI()))
        val (heldOut, benchmark) = fixtures("receipts").partition { it.set.startsWith("held-out") }
        val tuningSet = fixtures("receipts-tuning") + benchmark
        var best = ReceiptTuning()
        var bestScore = objective(score(tuningSet, best))
        val log = StringBuilder("start: ${score(tuningSet, best)}\n")
        do {
            var improved = false
            for (vary in candidates) {
                val (tuning, value) = vary(best).map { it to objective(score(tuningSet, it)) }.maxBy { it.second }
                if (value > bestScore) {
                    best = tuning
                    bestScore = value
                    improved = true
                    log.appendLine("$tuning: ${score(tuningSet, tuning)}")
                }
            }
        } while (improved)
        log.appendLine("\nfitted: $best")
        log.appendLine("tuning set, default: ${score(tuningSet, ReceiptTuning())}")
        log.appendLine("tuning set, fitted:  ${score(tuningSet, best)}")
        log.appendLine("held-out, default:   ${score(heldOut, ReceiptTuning())}")
        log.appendLine("held-out, fitted:    ${score(heldOut, best)}")
        File("build/receipt-tuning.txt").writeText(log.toString())
        println(log)
    }
}
