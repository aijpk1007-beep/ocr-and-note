package kr.ocrnote.core.note

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 서예펜: 납작한 펜촉(폭 W, 두께 t)이 점을 따라 쓸고 지나간 영역.
 * 화면·저장·PDF가 모두 이 결과를 쓴다. 각도는 가로에서 "\" 방향으로 잰다(y는 아래로 증가).
 */
object Chisel {
    // 각도 표기가 없는 획도 이 값으로 그린다.
    const val DEFAULT_ANGLE = 8
    const val THICKNESS = .08f
    // 새 굵기·각도를 이전 값과 섞는 비율.
    private const val BLEND = .35f
    // 펜을 이만큼(라디안) 넘게 눕히면 펜촉이 조금 돌아간다.
    private const val TILT_FROM = .8f
    private const val TILT_TURN = 12f
    // 시작과 끝의 짧은 잉크 머금음.
    private val pool = floatArrayOf(1.08f, 1.05f, 1.02f)

    /** 필압에 따른 폭 배율(0.7~1.15). 감도 0이면 1. */
    fun pressureScale(pressure: Float, sensitivity: Int): Float =
        (1f + (.7f + .45f * pressure.coerceIn(0f, 1f) - 1f) * (sensitivity / 30f).coerceIn(0f, 1f))
            .coerceIn(.7f, 1.15f)

    /**
     * 채울 볼록 다각형들. 모두 같은 방향으로 감겨 있어, 한 Path에 넣고 한 번에 채우면(nonzero)
     * 겹친 곳이 진해지거나 뚫리지 않는다. [width]는 펜촉 폭 W.
     */
    fun outline(samples: List<InkPoint>, width: Float, sensitivity: Int, smoothing: Int,
        angle: Int = DEFAULT_ANGLE): List<List<InkPoint>> =
        Stream(width, sensitivity, smoothing, angle).apply { update(samples) }.polygons

    /**
     * 쓰는 중인 획의 윤곽선. 점이 늘어도 바뀌지 않는 앞부분은 다시 계산하지 않는다.
     * 저장된 획([outline])도 같은 계산을 쓴다.
     */
    class Stream(private val width: Float, private val sensitivity: Int, private val smoothing: Int,
        private val angle: Int) {
        private val shapes = ArrayList<List<InkPoint>>()
        val polygons: List<List<InkPoint>> get() = shapes

        // 더는 바뀌지 않는 펜촉 수와 그 마지막 펜촉의 상태.
        private var fixed = 0
        private var fixedNib = emptyList<InkPoint>()
        private var fixedScale = 0f
        private var fixedTurn = 0f

        /**
         * [samples]는 지난번 점들 뒤에 점을 더한 것이어야 한다. [count]개까지가 실제 점이고
         * 그 뒤는 다음 번에 바뀔 수 있는 예측 점이다. 돌려주는 번호부터의 다각형이 새로 계산됐다.
         */
        fun update(samples: List<InkPoint>, count: Int = samples.size): Int {
            val changed = maxOf(0, fixed - 1)
            while (shapes.size > changed) shapes.removeAt(shapes.lastIndex)
            var previous = fixedNib
            var scale = fixedScale
            var turn = fixedTurn
            if (fixed == 0 && samples.isNotEmpty()) {
                scale = pressureScale(samples[0].pressure, sensitivity)
                turn = turn(samples[0].tilt)
            }
            // 마지막 세 점은 잉크 머금음 때문에, 그 앞 점은 떨림 보정이 다음 점을 보기 때문에 아직 바뀔 수 있다.
            val settled = count - pool.size
            for (i in fixed until samples.size) {
                val p = smooth(samples, i)
                scale += (pressureScale(p.pressure, sensitivity) - scale) * BLEND
                turn += (turn(p.tilt) - turn) * BLEND
                val end = minOf(i, samples.lastIndex - i)
                val nib = nib(p, width * scale * pool.getOrElse(end) { 1f }, width * THICKNESS,
                    (angle + turn) * PI.toFloat() / 180f)
                if (i > 0) shapes.add(hull(previous + nib))
                previous = nib
                if (i < settled) {
                    fixed = i + 1
                    fixedNib = nib
                    fixedScale = scale
                    fixedTurn = turn
                }
            }
            if (samples.size == 1) shapes.add(hull(previous))
            return changed
        }

        // 손떨림 보정. 양 끝 점과 꺾이는 점은 그대로 두어 끝과 모서리가 뭉개지지 않는다.
        private fun smooth(samples: List<InkPoint>, i: Int): InkPoint {
            val p = samples[i]
            val weight = smoothing.coerceIn(0, 100) / 200f
            if (weight == 0f || i == 0 || i == samples.lastIndex) return p
            val a = samples[i - 1]
            val b = samples[i + 1]
            return if ((p.x - a.x) * (b.x - p.x) + (p.y - a.y) * (b.y - p.y) <= 0) p
            else p.copy(x = p.x + ((a.x + b.x) / 2 - p.x) * weight, y = p.y + ((a.y + b.y) / 2 - p.y) * weight)
        }
    }

    private fun turn(tilt: Float) = (tilt - TILT_FROM).coerceIn(0f, .75f) * TILT_TURN

    private fun nib(p: InkPoint, w: Float, t: Float, radians: Float): List<InkPoint> {
        val ux = cos(radians)
        val uy = sin(radians)
        fun corner(along: Float, across: Float) =
            InkPoint(p.x + ux * along - uy * across, p.y + uy * along + ux * across)
        return listOf(corner(-w / 2, -t / 2), corner(w / 2, -t / 2), corner(w / 2, t / 2), corner(-w / 2, t / 2))
    }

    // Andrew monotone chain.
    private fun hull(points: List<InkPoint>): List<InkPoint> {
        val sorted = points.sortedWith(compareBy({ it.x }, { it.y }))
        val result = ArrayList<InkPoint>(points.size + 1)
        fun add(p: InkPoint, floor: Int) {
            while (result.size >= floor + 2) {
                val a = result[result.size - 2]
                val b = result.last()
                if (hypot(b.x - a.x, b.y - a.y) > 0f &&
                    (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x) > 0f) break
                result.removeAt(result.lastIndex)
            }
            result.add(p)
        }
        for (p in sorted) add(p, 0)
        val lower = result.size - 1
        for (i in sorted.lastIndex - 1 downTo 0) add(sorted[i], lower)
        result.removeAt(result.lastIndex)
        return result
    }
}
