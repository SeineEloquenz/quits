package nz.eloque.quits.data.ocr

import kotlin.test.Test
import kotlin.test.assertContentEquals

class PixelsTest {
    private fun gray(vararg values: Int) = values.map { (0xFF shl 24) or (it shl 16) or (it shl 8) or it }.toIntArray()

    @Test
    fun warping_an_axis_aligned_box_crops_it() {
        val image = Pixels(4, 3, gray(0, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100, 110))
        val crop = image.warped(listOf(Point(1f, 1f), Point(3f, 1f), Point(3f, 3f), Point(1f, 3f)), 2, 2)
        assertContentEquals(gray(50, 60, 90, 100), crop.argb)
    }

    @Test
    fun rotates_and_shrinks() {
        val square = Pixels(2, 2, gray(1, 2, 3, 4))
        assertContentEquals(gray(3, 1, 4, 2), square.rotatedClockwise().argb)
        val blocks = Pixels(4, 2, gray(0, 10, 100, 100, 20, 30, 200, 200))
        assertContentEquals(gray(15, 150), blocks.scaled(2, 1).argb)
    }
}
