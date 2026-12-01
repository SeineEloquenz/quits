package nz.eloque.quits.data.ocr

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** PaddleOCR's DB text detector, returning quadrilaterals clockwise from top left in reading order. */
internal class TextDetector(
    private val model: OcrModel,
) {
    suspend fun detect(image: Pixels): List<List<Point>> {
        val (resizedWidth, resizedHeight) = resizeDimensions(image.width, image.height)
        val output = model.run(input(image.scaled(resizedWidth, resizedHeight)))
        return sortBoxes(boxes(output.data, image.width, image.height, resizedWidth, resizedHeight))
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
            val rect = minimumAreaRectangle(hull, pointsAreConvex = true)
            if (rect.isEmpty()) continue
            if (boxScore(probabilities, width, height, rect) < BOX_THRESH) continue
            val unclipped = unclip(rect)
            if (unclipped.isEmpty()) continue
            val expanded = minimumAreaRectangle(unclipped, pointsAreConvex = false)
            if (expanded.isEmpty() || minSide(expanded) < MIN_SIZE) continue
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

    private fun minimumAreaRectangle(
        points: List<Point>,
        pointsAreConvex: Boolean,
    ): List<Point> {
        val hull = if (pointsAreConvex) points else convexHull(points)
        if (hull.size < 3) return emptyList()
        var best: List<Point> = emptyList()
        var minArea = Float.MAX_VALUE
        for (i in hull.indices) {
            val p1 = hull[i]
            val edge = normalize(Point(hull[(i + 1) % hull.size].x - p1.x, hull[(i + 1) % hull.size].y - p1.y)) ?: continue
            val normal = Point(-edge.y, edge.x)
            var minProj = Float.MAX_VALUE
            var maxProj = -Float.MAX_VALUE
            var minOrth = Float.MAX_VALUE
            var maxOrth = -Float.MAX_VALUE
            for (pt in hull) {
                val relX = pt.x - p1.x
                val relY = pt.y - p1.y
                val projection = relX * edge.x + relY * edge.y
                val orthogonal = relX * normal.x + relY * normal.y
                minProj = min(minProj, projection)
                maxProj = max(maxProj, projection)
                minOrth = min(minOrth, orthogonal)
                maxOrth = max(maxOrth, orthogonal)
            }
            val width = maxProj - minProj
            val height = maxOrth - minOrth
            if (width * height < minArea && width > 1e-3f && height > 1e-3f) {
                minArea = width * height

                fun corner(
                    proj: Float,
                    orth: Float,
                ) = Point(p1.x + edge.x * proj + normal.x * orth, p1.y + edge.y * proj + normal.y * orth)
                best = listOf(corner(minProj, minOrth), corner(maxProj, minOrth), corner(maxProj, maxOrth), corner(minProj, maxOrth))
            }
        }
        if (best.isNotEmpty()) return best
        val minX = hull.minOf { it.x }
        val maxX = hull.maxOf { it.x }
        val minY = hull.minOf { it.y }
        val maxY = hull.maxOf { it.y }
        return listOf(Point(minX, minY), Point(maxX, minY), Point(maxX, maxY), Point(minX, maxY))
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

    private fun sortBoxes(boxes: List<List<Point>>): List<List<Point>> {
        val byTop = boxes.sortedBy { box -> box.minOf { it.y } }
        val ordered = mutableListOf<List<Point>>()
        var index = 0
        while (index < byTop.size) {
            val referenceY = byTop[index].minOf { it.y }
            var end = index
            while (end < byTop.size && abs(byTop[end].minOf { it.y } - referenceY) <= 10f) end++
            ordered += byTop.subList(index, end).sortedBy { box -> box.minOf { it.x } }
            index = end
        }
        return ordered
    }

    private fun unclip(box: List<Point>): List<Point> {
        val area = signedArea(box)
        val perimeter = box.indices.sumOf { distance(box[it], box[(it + 1) % box.size]).toDouble() }.toFloat()
        if (perimeter <= EPSILON) return emptyList()
        val offset = abs(area) * UNCLIP_RATIO / perimeter
        if (offset <= EPSILON) return box
        val expanded = offsetPolygon(box, offset)
        return if (expanded.size >= 3) expanded else emptyList()
    }

    private fun minSide(box: List<Point>): Float = box.indices.minOf { distance(box[it], box[(it + 1) % box.size]) }

    private fun signedArea(points: List<Point>): Float {
        var area = 0f
        for (i in points.indices) {
            val j = (i + 1) % points.size
            area += points[i].x * points[j].y - points[j].x * points[i].y
        }
        return area / 2f
    }

    private fun offsetPolygon(
        points: List<Point>,
        offset: Float,
    ): List<Point> {
        val count = points.size
        val counterClockwise = signedArea(points) > 0f
        val result = ArrayList<Point>(count)
        for (i in 0 until count) {
            val prev = points[(i - 1 + count) % count]
            val curr = points[i]
            val next = points[(i + 1) % count]
            val dir1 = normalize(Point(curr.x - prev.x, curr.y - prev.y)) ?: continue
            val dir2 = normalize(Point(next.x - curr.x, next.y - curr.y)) ?: continue
            val normal1 = if (counterClockwise) Point(dir1.y, -dir1.x) else Point(-dir1.y, dir1.x)
            val normal2 = if (counterClockwise) Point(dir2.y, -dir2.x) else Point(-dir2.y, dir2.x)
            val from1 = Point(curr.x + normal1.x * offset, curr.y + normal1.y * offset)
            val from2 = Point(curr.x + normal2.x * offset, curr.y + normal2.y * offset)
            result.add(intersect(from1, dir1, from2, dir2) ?: curr)
        }
        return result
    }

    private fun normalize(vector: Point): Point? {
        val length = sqrt(vector.x * vector.x + vector.y * vector.y)
        return if (length < EPSILON) null else Point(vector.x / length, vector.y / length)
    }

    private fun intersect(
        point: Point,
        direction: Point,
        otherPoint: Point,
        otherDirection: Point,
    ): Point? {
        val cross = direction.x * otherDirection.y - direction.y * otherDirection.x
        if (abs(cross) < EPSILON) return null
        val t = ((otherPoint.x - point.x) * otherDirection.y - (otherPoint.y - point.y) * otherDirection.x) / cross
        return Point(point.x + direction.x * t, point.y + direction.y * t)
    }

    private companion object {
        const val MIN_SIDE_LEN = 736
        const val MAX_SIDE_LEN = 2500
        const val THRESH = 0.3f
        const val BOX_THRESH = 0.6f
        const val UNCLIP_RATIO = 1.5f
        const val MIN_SIZE = 3
        const val MAX_CANDIDATES = 1000
        const val EPSILON = 1e-6f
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
