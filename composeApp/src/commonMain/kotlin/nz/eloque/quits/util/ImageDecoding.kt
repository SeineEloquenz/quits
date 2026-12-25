package nz.eloque.quits.util

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import org.jetbrains.compose.resources.decodeToImageBitmap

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
