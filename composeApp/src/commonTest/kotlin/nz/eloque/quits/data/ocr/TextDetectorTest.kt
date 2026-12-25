package nz.eloque.quits.data.ocr

import kotlinx.coroutines.test.runTest
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals

class TextDetectorTest {
    @Test
    fun grows_the_detected_core_of_a_line_on_every_side() =
        runTest {
            val size = 736
            val model =
                object : OcrModel {
                    override suspend fun run(input: OcrTensor) =
                        OcrTensor(
                            FloatArray(size * size) { if (it % size in 100..300 && it / size in 200..220) 1f else 0f },
                            intArrayOf(1, 1, size, size),
                        )

                    override fun close() = Unit
                }

            val box = TextDetector(model).detect(Pixels(size, size, IntArray(size * size))).single()

            // A 200 by 20 core grows by 200 * 20 * 1.4 / (2 * 220) = 12.7.
            assertEquals(listOf(87, 313, 313, 87), box.map { it.x.roundToInt() })
            assertEquals(listOf(187, 187, 233, 233), box.map { it.y.roundToInt() })
        }
}
