package kr.ocrnote.core.note

import kotlin.math.*

/** 닫힌 영역이 없어 채울 수 없는 도형. */
val OPEN_SHAPES = setOf(ShapeKind.LINE, ShapeKind.ARROW, ShapeKind.CHECK, ShapeKind.CROSS,
    ShapeKind.WAVE, ShapeKind.ARC, ShapeKind.DOTTED, ShapeKind.ARROW_CURVE, ShapeKind.ARROW_WAVE,
    ShapeKind.ARROW_ELBOW, ShapeKind.AXES2, ShapeKind.AXES3, ShapeKind.ANGLE, ShapeKind.BRACE)

/** 입체 도형(보이지 않는 모서리를 점선으로 그린다). */
val SOLID_SHAPES = setOf(ShapeKind.CUBE, ShapeKind.CYLINDER, ShapeKind.BOX, ShapeKind.CONE, ShapeKind.PYRAMID3,
    ShapeKind.PYRAMID4, ShapeKind.PRISM, ShapeKind.SPHERE, ShapeKind.HEMISPHERE, ShapeKind.FRUSTUM)

/** 갤러리의 도형 묶음. 화면의 격자와 즐겨찾기가 쓴다. */
enum class ShapeGroup(val label: String, val kinds: List<ShapeKind>) {
    LINES("선·화살표", listOf(ShapeKind.LINE, ShapeKind.WAVE, ShapeKind.ARC, ShapeKind.DOTTED, ShapeKind.ARROW,
        ShapeKind.ARROW_CURVE, ShapeKind.ARROW_WAVE, ShapeKind.ARROW_ELBOW, ShapeKind.AXES2, ShapeKind.AXES3,
        ShapeKind.ANGLE, ShapeKind.BRACE)),
    PLANE("평면 도형", listOf(ShapeKind.SQUARE, ShapeKind.RECTANGLE, ShapeKind.ROUND, ShapeKind.PILL,
        ShapeKind.TRAPEZOID, ShapeKind.PARALLELOGRAM, ShapeKind.DIAMOND, ShapeKind.PENTAGON, ShapeKind.HEXAGON,
        ShapeKind.OCTAGON, ShapeKind.OVAL, ShapeKind.STAR, ShapeKind.RIGHT_TRIANGLE, ShapeKind.TRIANGLE,
        ShapeKind.SCALENE, ShapeKind.HEART, ShapeKind.BUBBLE, ShapeKind.CLOUD, ShapeKind.CHECK, ShapeKind.CROSS,
        ShapeKind.POLYGON, ShapeKind.GRID)),
    SOLID("입체 도형", listOf(ShapeKind.CUBE, ShapeKind.BOX, ShapeKind.CYLINDER, ShapeKind.CONE, ShapeKind.PYRAMID3,
        ShapeKind.PYRAMID4, ShapeKind.PRISM, ShapeKind.SPHERE, ShapeKind.HEMISPHERE, ShapeKind.FRUSTUM));
}

/** [a]에서 [b]까지 점선(짧은 선 여러 개). 한 획 안의 끊긴 윤곽으로 들어간다. */
internal fun dashes(a: InkPoint, b: InkPoint, dash: Float = 5f, gap: Float = 4f): List<List<InkPoint>> {
    val length = hypot(b.x - a.x, b.y - a.y)
    if (length < 1e-3f) return listOf(listOf(a, b))
    val count = max(1, ceil(length / (dash + gap)).toInt())
    val unit = length / count
    val d = unit * dash / (dash + gap)
    fun at(t: Float) = InkPoint(a.x + (b.x - a.x) * t / length, a.y + (b.y - a.y) * t / length)
    return List(count) { listOf(at(it * unit), at(it * unit + d)) }
}

private fun dashedPath(points: List<InkPoint>) = points.zipWithNext().flatMap { (a, b) -> dashes(a, b) }

internal fun galleryFigure(kind: ShapeKind, box: PaperBox): InkPoints {
    fun p(x: Double, y: Double) = InkPoint(box.x + box.w * x.toFloat(), box.y + box.h * y.toFloat())
    fun closed(points: List<InkPoint>) = points + points.first()
    fun arc(x: Double, y: Double, rx: Double, ry: Double, start: Double, sweep: Double, n: Int = 32) =
        List(n + 1) { val t = start + sweep * it / n
            p(x + rx * cos(t), y + ry * sin(t)) }
    fun poly(n: Int, rotation: Double = -PI / 2) = closed(List(n) {
        val t = 2 * PI * it / n + rotation
        p(.5 + .5 * cos(t), .5 + .5 * sin(t))
    })
    fun wave(y0: Double, amp: Double, waves: Int = 3) = List(97) {
        val x = it / 96.0
        p(x, y0 + amp * sin(2 * PI * waves * x))
    }
    fun head(tip: InkPoint, from: InkPoint): List<InkPoint> {
        val angle = atan2(tip.y - from.y, tip.x - from.x)
        val l = min(14f, max(6f, min(box.w, box.h)) * .5f)
        fun w(s: Float) = InkPoint(tip.x - l * cos(angle + s), tip.y - l * sin(angle + s))
        return listOf(w(.5f), tip, w(-.5f))
    }
    val solid = mutableListOf<List<InkPoint>>()
    val hidden = mutableListOf<List<InkPoint>>()
    when (kind) {
        ShapeKind.WAVE -> solid += wave(.5, .3)
        ShapeKind.ARC -> solid += arc(.5, 1.0, .5, 1.0, PI, PI)
        ShapeKind.DOTTED -> solid += dashes(p(.0, .5), p(1.0, .5), 2f, 5f)
        ShapeKind.ARROW_CURVE -> {
            val line = arc(.0, 1.0, 1.0, 1.0, -PI / 2, PI / 2, 40)
            solid += line; solid += head(line.last(), line[line.size - 3])
        }
        ShapeKind.ARROW_WAVE -> {
            val line = wave(.5, .25)
            solid += line; solid += head(line.last(), line[line.size - 3])
        }
        ShapeKind.ARROW_ELBOW -> {
            val line = listOf(p(.0, 1.0), p(.0, .0), p(1.0, .0))
            solid += line; solid += head(line.last(), line[1])
        }
        ShapeKind.AXES2 -> {
            solid += listOf(p(.0, 1.0), p(1.0, 1.0)); solid += head(p(1.0, 1.0), p(.0, 1.0))
            solid += listOf(p(.0, 1.0), p(.0, .0)); solid += head(p(.0, .0), p(.0, 1.0))
        }
        ShapeKind.AXES3 -> {
            val o = p(.25, .75)
            for (end in listOf(p(1.0, .75), p(.25, .0), p(.0, 1.0))) {
                solid += listOf(o, end); solid += head(end, o)
            }
        }
        ShapeKind.ANGLE -> {
            solid += listOf(p(1.0, 1.0), p(.0, 1.0), p(.8, .1))
            solid += arc(.0, 1.0, .35, .35, -.7, .7, 12)
        }
        ShapeKind.BRACE -> solid += arc(1.0, .125, .5, .125, PI / 2, PI / 2, 12) +
            arc(.0, .375, .5, .125, 0.0, -PI / 2, 12) + arc(.0, .625, .5, .125, PI / 2, -PI / 2, 12) +
            arc(1.0, .875, .5, .125, PI, PI / 2, 12)
        ShapeKind.SQUARE -> solid += closed(box.corners())
        ShapeKind.PILL -> {
            val r = min(.5, .5 * box.h / max(box.w, 1f))
            solid += closed(arc(1 - r, .5, r, .5, -PI / 2, PI, 16) + arc(r, .5, r, .5, PI / 2, PI, 16))
        }
        ShapeKind.TRAPEZOID -> solid += closed(listOf(p(.2, .0), p(.8, .0), p(1.0, 1.0), p(.0, 1.0)))
        ShapeKind.PARALLELOGRAM -> solid += closed(listOf(p(.25, .0), p(1.0, .0), p(.75, 1.0), p(.0, 1.0)))
        ShapeKind.DIAMOND -> solid += closed(listOf(p(.5, .0), p(1.0, .5), p(.5, 1.0), p(.0, .5)))
        ShapeKind.PENTAGON -> solid += poly(5)
        ShapeKind.HEXAGON -> solid += poly(6, 0.0)
        ShapeKind.OCTAGON -> solid += poly(8, PI / 8)
        ShapeKind.RIGHT_TRIANGLE -> solid += closed(listOf(p(.0, .0), p(.0, 1.0), p(1.0, 1.0)))
        ShapeKind.SCALENE -> solid += closed(listOf(p(.7, .0), p(1.0, 1.0), p(.0, 1.0)))
        ShapeKind.BOX -> {
            solid += closed(listOf(p(.0, .3), p(.3, .0), p(1.0, .0), p(1.0, .6), p(.7, .9), p(.0, .9)))
            solid += listOf(p(.0, .3), p(.7, .3), p(1.0, .0)); solid += listOf(p(.7, .3), p(.7, .9))
        }
        ShapeKind.CONE -> {
            solid += listOf(p(.0, .85), p(.5, .0), p(1.0, .85))
            solid += arc(.5, .85, .5, .15, 0.0, PI, 24)
            hidden += dashedPath(arc(.5, .85, .5, .15, PI, PI, 24))
        }
        ShapeKind.PYRAMID3 -> {
            solid += closed(listOf(p(.5, .0), p(1.0, .9), p(.35, 1.0)))
            solid += listOf(p(.5, .0), p(.0, .8), p(.35, 1.0))
            hidden += dashes(p(.0, .8), p(1.0, .9))
        }
        ShapeKind.PYRAMID4 -> {
            solid += listOf(p(.0, .75), p(.5, .0), p(1.0, .75), p(.75, 1.0), p(.0, .75), p(.25, 1.0))
            solid += listOf(p(.25, 1.0), p(.75, 1.0), p(.5, .0), p(.25, 1.0))
            hidden += dashes(p(.0, .75), p(.5, .75)); hidden += dashes(p(.5, .75), p(1.0, .75))
            hidden += dashes(p(.5, .0), p(.5, .75))
        }
        ShapeKind.PRISM -> {
            solid += closed(listOf(p(.0, .2), p(.5, .0), p(.7, .2), p(.7, 1.0), p(.2, 1.0), p(.0, .8)))
            solid += listOf(p(.0, .2), p(.2, .4), p(.7, .2)); solid += listOf(p(.2, .4), p(.2, 1.0))
        }
        ShapeKind.SPHERE -> {
            solid += arc(.5, .5, .5, .5, .0, 2 * PI, 64)
            solid += arc(.5, .5, .5, .15, .0, PI, 24)
            hidden += dashedPath(arc(.5, .5, .5, .15, PI, PI, 24))
        }
        ShapeKind.HEMISPHERE -> {
            solid += arc(.5, .6, .5, .6, PI, PI, 48) + p(1.0, .6)
            solid += arc(.5, .6, .5, .2, .0, PI, 24)
            hidden += dashedPath(arc(.5, .6, .5, .2, PI, PI, 24))
        }
        ShapeKind.FRUSTUM -> {
            solid += listOf(p(.25, .15), p(.0, .85)); solid += listOf(p(.75, .15), p(1.0, .85))
            solid += arc(.5, .15, .25, .1, .0, 2 * PI, 32)
            solid += arc(.5, .85, .5, .15, .0, PI, 24)
            hidden += dashedPath(arc(.5, .85, .5, .15, PI, PI, 24))
        }
        else -> error("Unsupported figure")
    }
    return Figure(kind).build(solid + hidden)
}
