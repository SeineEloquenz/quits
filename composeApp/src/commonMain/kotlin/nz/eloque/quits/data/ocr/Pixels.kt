package nz.eloque.quits.data.ocr

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.floor
import kotlin.math.min

internal data class Point(
    val x: Float,
    val y: Float,
)

/** An image as ARGB pixels, row by row. */
internal class Pixels(
    val width: Int,
    val height: Int,
    val argb: IntArray,
) {
    fun scaled(
        newWidth: Int,
        newHeight: Int,
    ): Pixels {
        if (newWidth == width && newHeight == height) return this
        val factor = min(width / newWidth, height / newHeight)
        if (factor >= 2) return shrunk(factor).scaled(newWidth, newHeight)
        val sx = width.toFloat() / newWidth
        val sy = height.toFloat() / newHeight
        return Pixels(
            newWidth,
            newHeight,
            IntArray(newWidth * newHeight) { i ->
                sample(
                    (i % newWidth + 0.5f) * sx - 0.5f,
                    (i / newWidth + 0.5f) * sy - 0.5f,
                    clamp = true,
                )
            },
        )
    }

    /** Averages each [factor] by [factor] block into one pixel. */
    private fun shrunk(factor: Int): Pixels {
        val w = width / factor
        val h = height / factor
        val area = factor * factor
        return Pixels(
            w,
            h,
            IntArray(w * h) { i ->
                val x0 = i % w * factor
                val y0 = i / w * factor
                var result = 0
                for (shift in 0..24 step 8) {
                    var sum = 0
                    for (y in y0 until y0 + factor) for (x in x0 until x0 + factor) sum += (argb[y * width + x] ushr shift) and 0xFF
                    result = result or ((sum + area / 2) / area shl shift)
                }
                result
            },
        )
    }

    fun rotatedClockwise(): Pixels =
        Pixels(
            height,
            width,
            IntArray(argb.size) { i ->
                argb[(height - 1 - i % height) * width + i / height]
            },
        )

    /** Samples the quadrilateral [corners], clockwise from top left, into a [outWidth] by [outHeight] image. */
    fun warped(
        corners: List<Point>,
        outWidth: Int,
        outHeight: Int,
    ): Pixels {
        val h =
            homography(
                listOf(
                    Point(0f, 0f),
                    Point(outWidth.toFloat(), 0f),
                    Point(outWidth.toFloat(), outHeight.toFloat()),
                    Point(0f, outHeight.toFloat()),
                ),
                corners,
            )
        return Pixels(
            outWidth,
            outHeight,
            IntArray(outWidth * outHeight) { i ->
                val x = i % outWidth + 0.5
                val y = i / outWidth + 0.5
                val w = h[6] * x + h[7] * y + h[8]
                sample(
                    ((h[0] * x + h[1] * y + h[2]) / w - 0.5).toFloat(),
                    ((h[3] * x + h[4] * y + h[5]) / w - 0.5).toFloat(),
                    clamp = false,
                )
            },
        )
    }

    /** Bilinear sample at pixel coordinates. Outside the image counts as transparent black unless [clamp]. */
    private fun sample(
        x: Float,
        y: Float,
        clamp: Boolean,
    ): Int {
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        val p00 = at(x0, y0, clamp)
        val p10 = at(x0 + 1, y0, clamp)
        val p01 = at(x0, y0 + 1, clamp)
        val p11 = at(x0 + 1, y0 + 1, clamp)
        var result = 0
        for (shift in 0..24 step 8) {
            fun c(p: Int) = (p ushr shift) and 0xFF
            val top = c(p00) + (c(p10) - c(p00)) * fx
            val bottom = c(p01) + (c(p11) - c(p01)) * fx
            result = result or (((top + (bottom - top) * fy) + 0.5f).toInt().coerceIn(0, 255) shl shift)
        }
        return result
    }

    private fun at(
        x: Int,
        y: Int,
        clamp: Boolean,
    ): Int =
        if (clamp) {
            argb[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)]
        } else if (x in 0 until width && y in 0 until height) {
            argb[y * width + x]
        } else {
            0
        }
}

/** The 3x3 projective transform, row-major, that maps each of [from] to the matching point of [to]. */
internal fun homography(
    from: List<Point>,
    to: List<Point>,
): DoubleArray {
    val m = Array(8) { DoubleArray(9) }
    for (i in 0 until 4) {
        val (x, y) = from[i]
        val (u, v) = to[i]
        m[2 * i] = doubleArrayOf(x.toDouble(), y.toDouble(), 1.0, 0.0, 0.0, 0.0, -u.toDouble() * x, -u.toDouble() * y, u.toDouble())
        m[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x.toDouble(), y.toDouble(), 1.0, -v.toDouble() * x, -v.toDouble() * y, v.toDouble())
    }
    for (col in 0 until 8) {
        val pivot = (col until 8).maxBy { kotlin.math.abs(m[it][col]) }
        m[col] = m[pivot].also { m[pivot] = m[col] }
        for (row in 0 until 8) {
            if (row == col || m[col][col] == 0.0) continue
            val f = m[row][col] / m[col][col]
            for (k in col until 9) m[row][k] -= f * m[col][k]
        }
    }
    return DoubleArray(9) { i ->
        if (i == 8) {
            1.0
        } else if (m[i][i] == 0.0) {
            0.0
        } else {
            m[i][8] / m[i][i]
        }
    }
}

/** Decodes [image] and turns it clockwise by [quarterTurns]. */
internal fun decodeTurned(
    image: ByteArray,
    quarterTurns: Int,
): ImageBitmap {
    var bitmap = image.decodeToImageBitmap()
    repeat(quarterTurns) {
        val turned = ImageBitmap(bitmap.height, bitmap.width)
        Canvas(turned).apply {
            translate(turned.width.toFloat(), 0f)
            rotate(90f)
            drawImage(bitmap, Offset.Zero, Paint())
        }
        bitmap = turned
    }
    return bitmap
}
