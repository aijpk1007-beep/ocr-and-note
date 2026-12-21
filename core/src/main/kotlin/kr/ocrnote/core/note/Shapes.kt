package kr.ocrnote.core.note

import kotlin.math.*

enum class ShapeKind { LINE, ARROW, RECTANGLE, OVAL, TRIANGLE, STAR, POLYGON, ROUND, HEART, BUBBLE, CLOUD, CYLINDER, CUBE, GRID, CHECK, CROSS,
    WAVE, ARC, DOTTED, ARROW_CURVE, ARROW_WAVE, ARROW_ELBOW, AXES2, AXES3, ANGLE, BRACE,
    SQUARE, PILL, TRAPEZOID, PARALLELOGRAM, DIAMOND, PENTAGON, HEXAGON, OCTAGON,
    RIGHT_TRIANGLE, SCALENE, BOX, CONE, PYRAMID3, PYRAMID4, PRISM, SPHERE, HEMISPHERE, FRUSTUM }

private fun InkPoint.distance(other: InkPoint) = hypot(x - other.x, y - other.y)

fun shapePoints(kind: ShapeKind, start: InkPoint, end: InkPoint, fixed: Boolean = false, vertices: Int = 5): InkPoints {
    val a = InkPoint(start.x, start.y)
    val dx = end.x - a.x
    val dy = end.y - a.y
    val side = minOf(abs(dx), abs(dy))
    val b = if (fixed && kind in listOf(ShapeKind.RECTANGLE, ShapeKind.OVAL, ShapeKind.SQUARE))
        InkPoint(a.x + sign(dx) * side, a.y + sign(dy) * side) else InkPoint(end.x, end.y)
    val box = inkBounds(listOf(a, b))
    val cx = box.x + box.w / 2
    val cy = box.y + box.h / 2
    val points = when (kind) {
        ShapeKind.LINE -> listOf(a, b)
        ShapeKind.ARROW -> {
            val length = a.distance(b)
            val k = minOf(.3f, 18f / length.coerceAtLeast(1f))
            fun wing(s: Float) = InkPoint(b.x - k * (dx + s * dy), b.y - k * (dy - s * dx))
            listOf(a, b, wing(.5f), b, wing(-.5f))
        }
        ShapeKind.RECTANGLE -> box.corners() + InkPoint(box.x, box.y)
        ShapeKind.TRIANGLE -> {
            val top = InkPoint(cx, box.y)
            listOf(top, InkPoint(box.x + box.w, box.y + box.h), InkPoint(box.x, box.y + box.h), top)
        }
        ShapeKind.OVAL -> List(129) {
            val angle = 2 * PI * (it % 128) / 128
            InkPoint(cx + box.w / 2 * cos(angle).toFloat(), cy + box.h / 2 * sin(angle).toFloat())
        }
        else -> return figurePoints(kind, box, vertices)
    }
    return InkPoints(points, 0)
}

private fun InkPoint.lineDistance(a: InkPoint, b: InkPoint): Float =
    abs((x - a.x) * (b.y - a.y) - (y - a.y) * (b.x - a.x)) / a.distance(b).coerceAtLeast(.001f)

// Split the loop at its approximate diameter, then simplify each half. Stop
// early for complex handwriting, irrespective of where the pen started.
private fun polygon(points: List<InkPoint>, tolerance: Float): List<InkPoint> {
    fun farthest(p: InkPoint) = points.indices.maxBy { points[it].distance(p) }
    val first = farthest(points.first())
    val opposite = farthest(points[first])
    val ring = points.drop(first) + points.take(first + 1)
    val middle = (opposite - first + points.size) % points.size
    val result = mutableListOf<InkPoint>()
    fun edge(i: Int, j: Int, depth: Int): Boolean {
        if (result.size >= 4) return false
        val k = (i + 1 until j).maxByOrNull { ring[it].lineDistance(ring[i], ring[j]) }
        if (k == null || ring[k].lineDistance(ring[i], ring[j]) < tolerance) {
            result.add(InkPoint(ring[i].x, ring[i].y))
            return true
        }
        return depth < 4 && edge(i, k, depth + 1) && edge(k, j, depth + 1)
    }
    return if (edge(0, middle, 0) && edge(middle, points.size, 0)) result else emptyList()
}

fun recognizeShape(points: List<InkPoint>): InkPoints? {
    if (points.size < 2) return null
    val box = inkBounds(points)
    val size = maxOf(box.w, box.h)
    // A pause on a letter should keep its pressure and curves. Long straight lines
    // can have zero width or height, so test their length before the short side.
    if (size < 36f) return null
    val a = points.first()
    val b = points.last()
    var length = 0f
    for (i in 1 until points.size) length += points[i - 1].distance(points[i])
    if (a.distance(b) > .8f * size && length < 1.4f * a.distance(b) &&
        points.all { it.lineDistance(a, b) < size * .065f }) return shapePoints(ShapeKind.LINE, a, b)
    if (a.distance(b) > size * .22f || minOf(box.w,box.h) < maxOf(24f, size * .2f) || length > size * 6) return null
    val vertices = polygon(points, size * .085f)
    if (vertices.size == 3) return InkPoints(vertices + vertices.first(), 0)
    val corners = box.corners()
    if (vertices.size == 4 && corners.all { c -> vertices.any { it.distance(c) < size * .16f } }) {
        return shapePoints(ShapeKind.RECTANGLE, corners[0], corners[2])
    }
    if (points.size < 9 || length < 2 * size) return null
    val cx = box.x + box.w / 2
    val cy = box.y + box.h / 2
    val error = points.map { abs(hypot(2 * (it.x - cx) / box.w, 2 * (it.y - cy) / box.h) - 1) }
    if (error.average() > .12 || error.max() > .32f) return null
    if (minOf(box.w, box.h) > size * .8f) {
        val r = (box.w + box.h) / 4
        return shapePoints(ShapeKind.OVAL, InkPoint(cx - r, cy - r), InkPoint(cx + r, cy + r))
    }
    return shapePoints(ShapeKind.OVAL, corners[0], corners[2])
}
