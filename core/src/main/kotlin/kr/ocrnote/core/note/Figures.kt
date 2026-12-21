package kr.ocrnote.core.note

import kotlin.math.*

enum class ArrowHead { NONE, TRIANGLE, OPEN, CIRCLE, BOTH }

// Subpaths share the existing sample array so lasso transforms preserve every vertex.
data class Figure(val kind: ShapeKind, val head: ArrowHead = ArrowHead.OPEN, val fill: Int = 0,
    val breaks: List<Int> = emptyList())

fun InkPoints.contours(): List<List<InkPoint>> {
    val cuts = figure?.breaks.orEmpty()
    if (cuts.isEmpty()) return listOf(samples)
    return (listOf(0) + cuts + samples.size).zipWithNext(samples::subList)
}

internal fun Figure.build(paths: List<List<InkPoint>>) = InkPoints(paths.flatten(), 0,
    figure = copy(breaks = paths.dropLast(1).runningFold(0) { n, path -> n + path.size }.drop(1)))

internal fun figurePoints(kind: ShapeKind, box: PaperBox, vertices: Int): InkPoints {
    fun p(x: Double, y: Double) = InkPoint(box.x + box.w * x.toFloat(), box.y + box.h * y.toFloat())
    fun arc(x: Double, y: Double, rx: Double, ry: Double, start: Double, sweep: Double) =
        List(25) { val t = start + sweep * it / 24
            p(x + rx*cos(t), y + ry*sin(t)) }
    fun closed(points: List<InkPoint>) = points + points.first()
    val extra = mutableListOf<List<InkPoint>>()
    val outer = when (kind) {
        ShapeKind.STAR, ShapeKind.POLYGON -> {
            val star = kind == ShapeKind.STAR
            val count = if (star) vertices.coerceIn(4,12)*2 else vertices.coerceIn(3,8)
            closed(List(count) {
                val t = 2*PI*it/count - PI/2
                val r = min(box.w,box.h) * if (star && it%2 == 1) .22f else .5f
                InkPoint(box.x + box.w/2 + r*cos(t).toFloat(), box.y + box.h/2 + r*sin(t).toFloat())
            })
        }
        ShapeKind.ROUND -> closed(arc(.8,.2,.2,.2,-PI/2,PI/2) + arc(.8,.8,.2,.2,0.0,PI/2) +
            arc(.2,.8,.2,.2,PI/2,PI/2) + arc(.2,.2,.2,.2,PI,PI/2))
        ShapeKind.HEART -> closed(List(128) {
            val t = it*PI/64
            p(.5+.5*sin(t).pow(3), (12-13*cos(t)+5*cos(2*t)+2*cos(3*t)+cos(4*t))/29)
        })
        ShapeKind.BUBBLE -> closed(listOf(p(.0,.0),p(1.0,.0),p(1.0,.78),p(.45,.78),p(.2,1.0),p(.25,.78),p(.0,.78)))
        ShapeKind.CLOUD -> closed(List(160) {
            val t = it*PI/80
            val r = .40+.10*abs(sin(4*t)).pow(.65)
            p(.5+r*cos(t),.5+r*sin(t))
        })
        ShapeKind.CYLINDER -> {
            extra += arc(.5,.15,.5,.15,.0,PI)
            extra += arc(.5,.85,.5,.15,PI,PI).zipWithNext().flatMap { (a,b) -> dashes(a,b) }
            closed(arc(.5,.15,.5,.15,PI,PI) + arc(.5,.85,.5,.15,.0,PI))
        }
        ShapeKind.CUBE -> {
            extra += listOf(p(.76,.24),p(1.0,.0))
            extra += dashes(p(.0,.24),p(.76,.24)) + dashes(p(.76,.24),p(.76,1.0))
            closed(listOf(p(.0,.24),p(.24,.0),p(1.0,.0),p(1.0,.76),p(.76,1.0),p(.0,1.0)))
        }
        ShapeKind.GRID -> {
            for (v in listOf(1.0/3,2.0/3)) {
                extra += listOf(p(.0,v),p(1.0,v))
                extra += listOf(p(v,.0),p(v,1.0))
            }
            closed(box.corners())
        }
        ShapeKind.CHECK -> listOf(p(.0,.45),p(.38,1.0),p(1.0,.0))
        ShapeKind.CROSS -> {
            extra += listOf(p(.0,1.0),p(1.0,.0))
            listOf(p(.0,.0),p(1.0,1.0))
        }
        else -> return galleryFigure(kind, box)
    }
    return Figure(kind).build(listOf(outer) + extra)
}

private fun midpoint(a: InkPoint,b: InkPoint) = InkPoint((a.x+b.x)/2,(a.y+b.y)/2)

// The dragged point lies ON the quadratic at t=.5, so the control is 2M - (A+B)/2.
fun arrow(a: InkPoint, b: InkPoint, middle: InkPoint = midpoint(a,b), head: ArrowHead = ArrowHead.OPEN): InkPoints {
    val center = midpoint(a,b)
    val shaft = List(65) {
        val t = it/64f
        val k = 4*t*(1-t)
        InkPoint((1-t)*a.x+t*b.x+k*(middle.x-center.x), (1-t)*a.y+t*b.y+k*(middle.y-center.y))
    }
    fun tip(end: InkPoint, near: InkPoint): List<InkPoint> {
        val angle = atan2(end.y-near.y,end.x-near.x)
        val length = min(18f,hypot(end.x-middle.x,end.y-middle.y)*.6f)
        fun local(x: Float,y: Float) = InkPoint(end.x+length*(x*cos(angle)-y*sin(angle)),
            end.y+length*(x*sin(angle)+y*cos(angle)))
        if (head == ArrowHead.CIRCLE) return List(33) {
            val t = (it%32)*PI/16
            local(.45f*cos(t).toFloat(),.45f*sin(t).toFloat())
        }
        val wings = listOf(local(-1f,.5f), end, local(-1f,-.5f))
        return if (head == ArrowHead.TRIANGLE) wings + wings.first() else wings
    }
    val paths = mutableListOf(shaft)
    if (head != ArrowHead.NONE) paths += tip(b,shaft[63])
    if (head == ArrowHead.BOTH) paths += tip(a,shaft[1])
    return Figure(ShapeKind.ARROW,head).build(paths)
}

fun InkPoints.editable(): InkPoints {
    if (figure != null) return this
    if (samples.size == 5 && samples[1] == samples[3])
        return arrow(samples.first(),samples[1]).copy(style = style)
    return copy(figure = Figure(if (samples.size > 2 && samples.first() == samples.last())
        ShapeKind.RECTANGLE else ShapeKind.LINE))
}

val InkPoints.closedShape get() = figure != null && figure.kind !in OPEN_SHAPES

fun InkPoints.hitsShape(at: InkPoint, radius: Float): Boolean {
    if (!near(at,at,radius)) return false
    val paths = contours()
    return (closedShape && Lasso(paths.first()).contains(at.x,at.y)) ||
        paths.any { InkPoints(it,0).hitsTape(at,2*radius) }
}

fun InkPoints.grips(offset: Float): List<InkPoint> {
    if (figure?.kind == ShapeKind.ARROW) return listOf(samples[0],samples[64],samples[32])
    val box = inkBounds(samples)
    return box.corners() + InkPoint(box.x+box.w/2, max(offset/4, box.y-offset))
}

fun InkPoints.changeHead(head: ArrowHead) = arrow(samples[0],samples[64],samples[32],head).copy(style = style)

fun InkPoints.dragShape(handle: Int, start: InkPoint, at: InkPoint, width: Float, height: Float): InkPoints {
    val box = inkBounds(samples)
    val dx = at.x-start.x
    val dy = at.y-start.y
    if (handle < 0) return box.drag(-1,dx,dy,width,height).apply(this)
    fun shifted(p: InkPoint) = InkPoint((p.x+dx).coerceIn(0f,width),(p.y+dy).coerceIn(0f,height))
    if (figure?.kind == ShapeKind.ARROW) {
        val (a,b,m) = grips(0f)
        val first = if (handle == 0) shifted(a) else a
        val last = if (handle == 1) shifted(b) else b
        val mid = if (handle == 2) shifted(m) else InkPoint(m.x+(first.x-a.x+last.x-b.x)/2,m.y+(first.y-a.y+last.y-b.y)/2)
        return arrow(first,last,mid,figure.head).copy(style = style)
    }
    if (handle < 4) return box.drag(handle,dx,dy,width,height).apply(this)
    val x = box.x+box.w/2
    val y = box.y+box.h/2
    val t = atan2(at.y-y,at.x-x)-atan2(start.y-y,start.x-x)
    return copy(samples = samples.map {
        InkPoint(x+(it.x-x)*cos(t)-(it.y-y)*sin(t), y+(it.x-x)*sin(t)+(it.y-y)*cos(t))
    })
}

fun InkPoints.interior(color: Int): Pair<List<InkPoint>,Int>? = when {
    figure == null -> null
    closedShape && figure.fill != 0 -> contours().first() to figure.fill
    figure.kind == ShapeKind.ARROW && figure.head == ArrowHead.TRIANGLE ->
        contours().getOrNull(1)?.let { it to color }
    else -> null
}

fun InkPoints.shapeHandle(at: InkPoint, radius: Float): Int? {
    val handles = grips(2 * radius)
    fun distance(index: Int) = hypot(handles[index].x - at.x, handles[index].y - at.y)
    return handles.indices.minBy(::distance).takeIf { distance(it) <= radius }
}
