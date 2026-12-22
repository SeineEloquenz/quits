package nz.eloque.quits.data.ocr

import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** PaddleOCR's DB text detector, returning rectangles as corners clockwise from top left. */
internal class TextDetector(
    private val model: OcrModel,
) {
    suspend fun detect(image: Pixels): List<List<Point>> {
        val (resizedWidth, resizedHeight) = resizeDimensions(image.width, image.height)
        val output = model.run(input(image.scaled(resizedWidth, resizedHeight)))
        return boxes(output.data, image.width, image.height, resizedWidth, resizedHeight)
    }

    private fun input(image: Pixels): OcrTensor {
        val plane = image.width * image.height
        val data = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val pixel = image.argb[i]
            // Channel order is BGR to match PaddleOCR's training data.
            data[i] = ((pixel and 0xFF) / 255f - MEAN[0]) / STD[0]
            data[i + plane] = (((pixel shr 8) and 0xFF) / 255f - MEAN[1]) / STD[1]
            data[i + 2 * plane] = (((pixel shr 16) and 0xFF) / 255f - MEAN[2]) / STD[2]
        }
        return OcrTensor(data, intArrayOf(1, 3, image.height, image.width))
    }

    private fun resizeDimensions(
        width: Int,
        height: Int,
    ): Pair<Int, Int> {
        val minSide = min(width, height)
        val maxSide = max(width, height)
        val ratio =
            if (minSide < MIN_SIDE_LEN) {
                minOf(MIN_SIDE_LEN.toFloat() / minSide, MAX_SIDE_LEN.toFloat() / maxSide)
            } else if (maxSide > MAX_SIDE_LEN) {
                MAX_SIDE_LEN.toFloat() / maxSide
            } else {
                1.0f
            }
        val resizedWidth = max(1, (width * ratio).roundToInt())
        val resizedHeight = max(1, (height * ratio).roundToInt())
        return max(((resizedWidth + 31) / 32) * 32, 32) to max(((resizedHeight + 31) / 32) * 32, 32)
    }

    private fun boxes(
        probabilities: FloatArray,
        originalWidth: Int,
        originalHeight: Int,
        width: Int,
        height: Int,
    ): List<List<Point>> {
        val components = connectedComponents(probabilities, width, height).sortedByDescending { it.size }.take(MAX_CANDIDATES)
        val scaleX = originalWidth.toFloat() / width
        val scaleY = originalHeight.toFloat() / height
        val boxes = mutableListOf<List<Point>>()
        for (component in components) {
            if (component.size < 4) continue
            val hull = convexHull(component)
            if (hull.size < 3) continue
            val rect = minimumAreaRectangle(hull)
            if (boxScore(probabilities, width, height, rect) < BOX_THRESH) continue
            val expanded = unclip(rect)
            if (min(distance(expanded[0], expanded[1]), distance(expanded[1], expanded[2])) < MIN_SIZE) continue
            val clipped = expanded.map { Point(it.x.coerceIn(0f, width - 1f), it.y.coerceIn(0f, height - 1f)) }
            boxes += orderClockwise(clipped.map { Point(it.x * scaleX, it.y * scaleY) })
        }
        return boxes
    }

    private fun connectedComponents(
        probabilities: FloatArray,
        width: Int,
        height: Int,
    ): List<List<Point>> {
        val visited = BooleanArray(width * height)
        val components = mutableListOf<List<Point>>()
        var stack = IntArray(1024)
        for (start in 0 until width * height) {
            if (probabilities[start] <= THRESH || visited[start]) continue
            val points = mutableListOf<Point>()
            var size = 0
            stack[size++] = start
            visited[start] = true
            while (size > 0) {
                val index = stack[--size]
                val cx = index % width
                val cy = index / width
                points.add(Point(cx.toFloat(), cy.toFloat()))
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = cx + dx
                        val ny = cy + dy
                        if (nx !in 0 until width || ny !in 0 until height) continue
                        val next = ny * width + nx
                        if (probabilities[next] > THRESH && !visited[next]) {
                            visited[next] = true
                            if (size == stack.size) stack = stack.copyOf(size * 2)
                            stack[size++] = next
                        }
                    }
                }
            }
            components.add(points)
        }
        return components
    }

    private fun boxScore(
        probabilities: FloatArray,
        width: Int,
        height: Int,
        polygon: List<Point>,
    ): Float {
        val minX = floor(polygon.minOf { it.x }).toInt().coerceIn(0, width - 1)
        val maxX = ceil(polygon.maxOf { it.x }).toInt().coerceIn(0, width - 1)
        val minY = floor(polygon.minOf { it.y }).toInt().coerceIn(0, height - 1)
        val maxY = ceil(polygon.maxOf { it.y }).toInt().coerceIn(0, height - 1)
        var sum = 0f
        var count = 0
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                if (insideQuad(x + 0.5f, y + 0.5f, polygon)) {
                    sum += probabilities[y * width + x]
                    count++
                }
            }
        }
        return if (count > 0) sum / count else 0f
    }

    /** The smallest rectangle around a convex [hull] of at least three points. */
    private fun minimumAreaRectangle(hull: List<Point>): List<Point> {
        var best: List<Point> = emptyList()
        var minArea = Float.MAX_VALUE
        for (i in hull.indices) {
            val p1 = hull[i]
            val p2 = hull[(i + 1) % hull.size]
            val length = distance(p1, p2)
            val edge = Point((p2.x - p1.x) / length, (p2.y - p1.y) / length)
            val along = hull.map { (it.x - p1.x) * edge.x + (it.y - p1.y) * edge.y }
            val across = hull.map { (it.y - p1.y) * edge.x - (it.x - p1.x) * edge.y }
            val area = (along.max() - along.min()) * (across.max() - across.min())
            if (area < minArea) {
                minArea = area

                fun corner(
                    a: Float,
                    b: Float,
                ) = Point(p1.x + edge.x * a - edge.y * b, p1.y + edge.y * a + edge.x * b)
                best =
                    listOf(
                        corner(along.min(), across.min()),
                        corner(along.max(), across.min()),
                        corner(along.max(), across.max()),
                        corner(along.min(), across.max()),
                    )
            }
        }
        return best
    }

    private fun insideQuad(
        x: Float,
        y: Float,
        quad: List<Point>,
    ): Boolean {
        var hasPositive = false
        var hasNegative = false
        for (i in quad.indices) {
            val p1 = quad[i]
            val p2 = quad[(i + 1) % quad.size]
            val cross = (p2.x - p1.x) * (y - p1.y) - (p2.y - p1.y) * (x - p1.x)
            if (cross > 0) {
                hasPositive = true
            } else if (cross < 0) {
                hasNegative = true
            }
            if (hasPositive && hasNegative) return false
        }
        return true
    }

    private fun convexHull(points: List<Point>): List<Point> {
        if (points.size < 3) return points
        val sorted = points.sortedWith(compareBy({ it.x }, { it.y }))

        fun half(ordered: List<Point>): MutableList<Point> {
            val chain = mutableListOf<Point>()
            for (point in ordered) {
                while (chain.size >= 2 && cross(chain[chain.size - 2], chain[chain.size - 1], point) <= 0) chain.removeAt(chain.lastIndex)
                chain.add(point)
            }
            chain.removeAt(chain.lastIndex)
            return chain
        }
        return half(sorted) + half(sorted.reversed())
    }

    private fun cross(
        o: Point,
        a: Point,
        b: Point,
    ) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

    /** Moves each side of the rectangle [box] outward, since the detector marks a shrunken core of the text. */
    private fun unclip(box: List<Point>): List<Point> {
        val (a, b, c, d) = box
        val width = distance(a, b)
        val height = distance(b, c)
        val offset = width * height * UNCLIP_RATIO / (2 * (width + height))
        val x = Point((b.x - a.x) / width * offset, (b.y - a.y) / width * offset)
        val y = Point((c.x - b.x) / height * offset, (c.y - b.y) / height * offset)
        return listOf(
            Point(a.x - x.x - y.x, a.y - x.y - y.y),
            Point(b.x + x.x - y.x, b.y + x.y - y.y),
            Point(c.x + x.x + y.x, c.y + x.y + y.y),
            Point(d.x - x.x + y.x, d.y - x.y + y.y),
        )
    }

    private companion object {
        const val MIN_SIDE_LEN = 736
        const val MAX_SIDE_LEN = 2500
        const val THRESH = 0.2f
        const val BOX_THRESH = 0.4f
        const val UNCLIP_RATIO = 1.4f
        const val MIN_SIZE = 3
        const val MAX_CANDIDATES = 1000
        val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        val STD = floatArrayOf(0.229f, 0.224f, 0.225f)
    }
}

internal fun distance(
    a: Point,
    b: Point,
): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    return sqrt(dx * dx + dy * dy)
}

/** Orders four corners clockwise from the one nearest the top left. */
internal fun orderClockwise(points: List<Point>): List<Point> {
    if (points.size != 4) return points
    val centerX = points.sumOf { it.x.toDouble() }.toFloat() / 4
    val centerY = points.sumOf { it.y.toDouble() }.toFloat() / 4
    val sorted = points.sortedBy { atan2((it.y - centerY).toDouble(), (it.x - centerX).toDouble()) }
    val topLeft = sorted.indices.minBy { sorted[it].x + sorted[it].y }
    return List(4) { sorted[(topLeft + it) % 4] }
}
