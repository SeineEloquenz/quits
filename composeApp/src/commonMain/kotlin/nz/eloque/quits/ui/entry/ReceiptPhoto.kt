package nz.eloque.quits.ui.entry

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import nz.eloque.quits.domain.receipt.ImageBox
import kotlin.math.abs

/** The photo with a box around each line that was read, scrollable past the [bottomPadding] a panel covers. */
@Composable
internal fun ReceiptPhoto(
    bitmap: ImageBitmap?,
    review: ReceiptReview,
    selected: String?,
    onTap: (String) -> Unit,
    bottomPadding: Dp,
    modifier: Modifier,
) {
    val item = MaterialTheme.colorScheme.primary
    val fee = MaterialTheme.colorScheme.tertiary
    val total = MaterialTheme.colorScheme.secondary
    val other = MaterialTheme.colorScheme.outline
    val skipped = review.skipped.map { it.id }.toSet()
    val boxes =
        review.skipped.mapNotNull { line -> review.boxes[line.id]?.let { Triple(line.id, it, other) } } +
            review.lines.mapNotNull { line -> review.boxes[line.id]?.let { Triple(line.id, it, if (line.proportional) fee else item) } } +
            listOfNotNull(review.totalBox?.let { Triple(RECEIPT_TOTAL, it, total) })
    val scroll = rememberScrollState()
    var view by remember { mutableStateOf(IntSize.Zero) }
    var placed by remember { mutableStateOf(false) }
    val firstTop = boxes.minOfOrNull { it.second.top }
    LaunchedEffect(view, scroll.maxValue) {
        if (!placed && bitmap != null && firstTop != null && scroll.maxValue > 0) {
            scroll.scrollTo((firstTop * view.width / bitmap.width - view.height * 0.1f).toInt())
            placed = true
        }
    }
    Box(
        modifier
            .background(Color(0xFF3A3632))
            .onSizeChanged { view = it }
            .verticalScroll(scroll)
            .padding(bottom = bottomPadding),
    ) {
        bitmap ?: return@Box
        Image(
            bitmap,
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(bitmap.width.toFloat() / bitmap.height)
                    .drawWithContent {
                        drawContent()
                        val scale = size.width / bitmap.width
                        val pad = 3.dp.toPx()
                        val dashes = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                        boxes.forEach { (id, box, color) ->
                            val grow = if (id in skipped) -pad else pad
                            val topLeft = Offset(box.left * scale - grow, box.top * scale - grow)
                            val area = Size((box.right - box.left) * scale + 2 * grow, (box.bottom - box.top) * scale + 2 * grow)
                            if (id in skipped) {
                                drawRect(color, topLeft, area, style = Stroke(1.5.dp.toPx(), pathEffect = dashes))
                            } else {
                                drawRect(color.copy(alpha = if (id == selected) 0.35f else 0.15f), topLeft, area)
                                drawRect(color, topLeft, area, style = Stroke(if (id == selected) 3.dp.toPx() else 1.5.dp.toPx()))
                            }
                        }
                    }.pointerInput(boxes) {
                        detectTapGestures { tap ->
                            val scale = size.width.toFloat() / bitmap.width
                            boxes
                                .filter { (_, box, _) ->
                                    tap.x / scale in box.left..box.right && tap.y / scale in box.top - 8f..box.bottom + 8f
                                }.minByOrNull { (_, box, _) -> abs(tap.y / scale - (box.top + box.bottom) / 2) }
                                ?.let { onTap(it.first) }
                        }
                    },
        )
    }
}

/** The strip of the photo that [box] covers, at a fixed height. */
@Composable
internal fun LineCrop(
    bitmap: ImageBitmap,
    box: ImageBox,
) {
    val pad = (box.bottom - box.top) * 0.05f
    val left = (box.left - pad).coerceAtLeast(0f)
    val top = (box.top - pad).coerceAtLeast(0f)
    val right = (box.right + pad).coerceAtMost(bitmap.width.toFloat())
    val bottom = (box.bottom + pad).coerceAtMost(bitmap.height.toFloat())
    if (right <= left || bottom <= top) return
    Canvas(Modifier.fillMaxWidth().height(28.dp).clip(MaterialTheme.shapes.extraSmall)) {
        val scale = minOf(size.height / (bottom - top), size.width / (right - left))
        drawImage(
            bitmap,
            srcOffset = IntOffset(left.toInt(), top.toInt()),
            srcSize = IntSize((right - left).toInt(), (bottom - top).toInt()),
            dstSize = IntSize(((right - left) * scale).toInt(), ((bottom - top) * scale).toInt()),
        )
    }
}
