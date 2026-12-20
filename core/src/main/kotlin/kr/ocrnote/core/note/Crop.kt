package kr.ocrnote.core.note

import kotlin.math.roundToInt

data class PixelBox(val left: Int, val top: Int, val right: Int, val bottom: Int)
data class Point(val x: Float, val y: Float)

enum class Grip { MOVE, TL, TR, BL, BR }

// 원본의 픽셀 경계 좌표를 유지한다. 화면이 바뀌면 표시 변환만 다시 만든다.
class CropView(width: Int, height: Int, screenWidth: Int, screenHeight: Int, private val rotation: Int = 0) {
    val full = PixelBox(0, 0, width, height)
    private val w = if (rotation % 180 == 0) width else height
    private val h = if (rotation % 180 == 0) height else width
    private val scale = minOf(screenWidth.toFloat() / w, screenHeight.toFloat() / h)
    private val left = (screenWidth - w * scale) / 2
    private val top = (screenHeight - h * scale) / 2

    init {
        require(minOf(width, height, screenWidth, screenHeight) > 0)
        require(rotation in listOf(0, 90, 180, 270))
    }

    fun screen(x: Int, y: Int): Point {
        val (u, v) = when (rotation) {
            90 -> w - y to x
            180 -> w - x to h - y
            270 -> y to h - x
            else -> x to y
        }
        return Point(left + u * scale, top + v * scale)
    }

    fun original(x: Float, y: Float): Point {
        val u = (x - left) / scale
        val v = (y - top) / scale
        return when (rotation) {
            90 -> Point(v, w - u)
            180 -> Point(w - u, h - v)
            270 -> Point(h - v, u)
            else -> Point(u, v)
        }
    }

    fun grip(box: PixelBox, p: Point, radius: Float): Grip? {
        val r = radius / scale
        if (p.x !in box.left - r..box.right + r || p.y !in box.top - r..box.bottom + r) return null
        val l = p.x - box.left
        val t = p.y - box.top
        val right = box.right - p.x
        val bottom = box.bottom - p.y
        // 작은 틀에서도 중앙은 이동용으로 남긴다.
        val cornerWidth = minOf(r, (box.right - box.left) / 3f)
        val cornerHeight = minOf(r, (box.bottom - box.top) / 3f)
        if (minOf(l, right) > cornerWidth || minOf(t, bottom) > cornerHeight) {
            return if (minOf(l, right, t, bottom) >= 0) Grip.MOVE else null
        }
        return if (l < right) {
            if (t < bottom) Grip.TL else Grip.BL
        } else if (t < bottom) Grip.TR else Grip.BR
    }

    fun drag(box: PixelBox, grip: Grip, start: Point, end: Point, minimum: Float): PixelBox {
        val dx = (end.x - start.x).roundToInt()
        val dy = (end.y - start.y).roundToInt()
        val size = (minimum / scale).roundToInt().coerceAtLeast(1)
        val (l, t, r, b) = box
        if (grip == Grip.MOVE) {
            val x = dx.coerceIn(-l, full.right - r)
            val y = dy.coerceIn(-t, full.bottom - b)
            return PixelBox(l + x, t + y, r + x, b + y)
        }
        val west = grip == Grip.TL || grip == Grip.BL
        val north = grip == Grip.TL || grip == Grip.TR
        val mw = minOf(size, r - l)
        val mh = minOf(size, b - t)
        return PixelBox(
            if (west) (l + dx).coerceIn(0, r - mw) else l,
            if (north) (t + dy).coerceIn(0, b - mh) else t,
            if (west) r else (r + dx).coerceIn(l + mw, full.right),
            if (north) b else (b + dy).coerceIn(t + mh, full.bottom),
        )
    }
}
