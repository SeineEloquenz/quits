package nz.eloque.quits.data.ocr

import android.graphics.Bitmap
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PaddleOcrTest {
    /** Finds one line in the second quarter of the width, a quarter down, and reads it as "AAB". */
    private val runtime =
        object : OcrRuntime {
            override suspend fun model(name: String) =
                object : OcrModel {
                    override suspend fun run(input: OcrTensor) = if (name == "det.ort") detect(input) else recognize()

                    override fun close() = Unit
                }

            override suspend fun dictionary() = listOf("A", "B")
        }

    private fun detect(input: OcrTensor): OcrTensor {
        val (_, _, height, width) = input.shape
        val line = height / 4..height / 4 + 20
        return OcrTensor(
            FloatArray(width * height) { if (it / width in line && it % width in width / 4..width / 2) 1f else 0f },
            intArrayOf(1, 1, height, width),
        )
    }

    /** Classes are blank, A, B and space. A repeat only counts after a blank. */
    private fun recognize(): OcrTensor {
        val steps = listOf(1, 1, 0, 1, 2)
        return OcrTensor(FloatArray(steps.size * 4) { if (it % 4 == steps[it / 4]) 1f else 0f }, intArrayOf(1, steps.size, 4))
    }

    @Test
    fun reads_a_line_and_places_it_in_the_coordinates_of_a_photo_above_the_size_limit() =
        runTest {
            val photo =
                ByteArrayOutputStream().use {
                    Bitmap.createBitmap(4000, 2000, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
                    it.toByteArray()
                }

            val line = PaddleOcr(runtime).read(photo).single()

            assertEquals("AAB", line.text)
            assertEquals(1000f, line.box.left, 40f)
            assertEquals(2000f, line.box.right, 40f)
            assertEquals(500f, line.box.top, 40f)
        }
}
