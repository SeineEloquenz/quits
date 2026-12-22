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

    /** Samples the rectangle [corners], clockwise from top left, into a [outWidth] by [outHeight] image. */
    fun warped(
        corners: List<Point>,
        outWidth: Int,
        outHeight: Int,
    ): Pixels {
        val (origin, right, _, down) = corners
        return Pixels(
            outWidth,
            outHeight,
            IntArray(outWidth * outHeight) { i ->
                val u = (i % outWidth + 0.5f) / outWidth
                val v = (i / outWidth + 0.5f) / outHeight
                sample(
                    origin.x + (right.x - origin.x) * u + (down.x - origin.x) * v - 0.5f,
                    origin.y + (right.y - origin.y) * u + (down.y - origin.y) * v - 0.5f,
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
