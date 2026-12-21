package kr.ocrnote

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.view.SurfaceView
import androidx.annotation.RequiresApi
import androidx.compose.ui.unit.IntOffset
import androidx.graphics.lowlatency.CanvasFrontBufferedRenderer
import kr.ocrnote.core.note.*
import kr.ocrnote.data.Stroke
import kotlin.math.ceil
import kotlin.math.floor

internal fun Path.addPolygon(points: List<InkPoint>) {
    points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
    close()
}

/** 앞 버퍼에서 [dirty](화면 픽셀)만 지우고 그 안을 [path](종이 좌표)로 다시 칠한다. */
internal class WetPatch(private val dirty: Rect, private val path: Path, private val color: Int,
    private val zoom: Float, private val origin: IntOffset) {
    fun draw(canvas: Canvas) {
        canvas.save()
        canvas.clipRect(dirty)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        canvas.translate(-origin.x.toFloat(), -origin.y.toFloat())
        canvas.scale(zoom, zoom)
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = this@WetPatch.color })
        canvas.restore()
    }
}

/**
 * 서예펜의 쓰는 중인 획. 저장된 획과 같은 윤곽선([Chisel.Stream])을 만들고,
 * 지난번과 달라진 곳만 [WetPatch]로 돌려준다.
 */
internal class ChiselWet(private val sensitivity: Int, private val angle: Int, private val origin: IntOffset) {
    private var stream: Chisel.Stream? = null
    private val bounds = ArrayList<FloatArray>()

    fun patch(samples: List<InkPoint>, predicted: InkPoint?, width: Float, color: Int, smoothing: Int,
        zoom: Float, whole: Boolean = false): WetPatch? {
        val outline = stream ?: Chisel.Stream(width * Nib.CALLIGRAPHY.scale, sensitivity, smoothing, angle)
            .also { stream = it }
        val from = outline.update(if (predicted == null) samples else samples + predicted, samples.size)
        val area = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        fun include(b: FloatArray) {
            area[0] = minOf(area[0], b[0])
            area[1] = minOf(area[1], b[1])
            area[2] = maxOf(area[2], b[2])
            area[3] = maxOf(area[3], b[3])
        }
        // 사라지는 다각형 자리와 새 다각형 자리를 모두 다시 칠한다.
        while (bounds.size > from) include(bounds.removeAt(bounds.lastIndex))
        for (i in from until outline.polygons.size) {
            val polygon = outline.polygons[i]
            val b = floatArrayOf(polygon.minOf { it.x }, polygon.minOf { it.y },
                polygon.maxOf { it.x }, polygon.maxOf { it.y })
            bounds.add(b)
            include(b)
        }
        // 그리는 중에는 닿는 다각형만 칠해 빠르게 한다. 가장자리 번짐이 조금 다를 수 있어
        // 펜을 뗄 때([whole])는 저장된 획과 같은 전체 윤곽선으로 한 번 다시 칠한다.
        if (whole) bounds.forEach(::include)
        if (area[0] > area[2]) return null
        // 화면 픽셀에 맞춘 사각형(가장자리 번짐 1~2픽셀 포함).
        val dirty = Rect(floor(area[0] * zoom).toInt() - origin.x - 2, floor(area[1] * zoom).toInt() - origin.y - 2,
            ceil(area[2] * zoom).toInt() - origin.x + 2, ceil(area[3] * zoom).toInt() - origin.y + 2)
        val left = (dirty.left + origin.x - 1) / zoom
        val top = (dirty.top + origin.y - 1) / zoom
        val right = (dirty.right + origin.x + 1) / zoom
        val bottom = (dirty.bottom + origin.y + 1) / zoom
        val path = Path()
        bounds.forEachIndexed { i, b ->
            if (whole || b[0] <= right && b[2] >= left && b[1] <= bottom && b[3] >= top) path.addPolygon(outline.polygons[i])
        }
        return WetPatch(dirty, path, color, zoom, origin)
    }
}

@RequiresApi(29)
internal class ChiselSurface(val view: SurfaceView) : CanvasFrontBufferedRenderer.Callback<WetPatch> {
    init {
        view.setZOrderOnTop(true)
        view.holder.setFormat(PixelFormat.TRANSLUCENT)
    }

    private val renderer = CanvasFrontBufferedRenderer(view, this)
    private val waiting = mutableSetOf<String>()
    private var stroke = 0
    val ready get() = renderer.isValid()

    fun start() {
        stroke++
        clear()
    }

    fun draw(patch: WetPatch) = renderer.renderFrontBufferedLayer(patch)

    fun clear() {
        waiting.clear()
        renderer.clear()
    }

    /** 저장된 획이 화면에 그려질 때까지 앞 버퍼를 남겨 둔다. */
    fun hold(ids: List<String>) {
        if (ids.isEmpty()) clear() else waiting.addAll(ids)
    }

    fun drawn(id: String) {
        if (!waiting.remove(id) || waiting.isNotEmpty()) return
        val done = stroke
        // 저장된 획이 화면에 나온 다음 지운다. 그 사이 새 획이 시작됐으면 건드리지 않는다.
        view.postOnAnimation { if (stroke == done) clear() }
    }

    // 그려지기 전에 지워졌거나 숨겨진 획은 기다리지 않는다.
    fun reconcile(visible: Set<String>) {
        for (id in waiting.toList()) if (id !in visible) drawn(id)
    }

    fun release() = renderer.release(true)

    override fun onDrawFrontBufferedLayer(canvas: Canvas, bufferWidth: Int, bufferHeight: Int, param: WetPatch) =
        param.draw(canvas)

    // commit()을 쓰지 않으므로 뒤 버퍼에는 그릴 것이 없다.
    override fun onDrawMultiBufferedLayer(canvas: Canvas, bufferWidth: Int, bufferHeight: Int,
        params: Collection<WetPatch>) = Unit
}

@RequiresApi(29)
internal class ChiselPen(private val surface: ChiselSurface, sensitivity: Int, angle: Int, origin: IntOffset) : WetPen {
    private val wet = ChiselWet(sensitivity, angle, origin)
    private var drawing: ((List<InkPoint>) -> WetPatch?)? = null

    override fun append(samples: List<InkPoint>, previous: InkPoint?, width: Float, color: Int, smoothing: Int,
        zoom: Float) {
        if (drawing == null) surface.start()
        drawing = { wet.patch(it, null, width, color, smoothing, zoom, whole = true) }
        // Ink 펜과 같은 짧은 예측으로 지연을 줄인다. 저장하는 획에는 들어가지 않는다.
        val predicted = previous?.let { samples.last().predictFrom(it) }
        wet.patch(samples, predicted, width, color, smoothing, zoom)?.let(surface::draw)
    }

    override fun handoff(added: List<Stroke>, samples: List<InkPoint>) {
        val last = drawing ?: return
        drawing = null
        if (added.isNotEmpty()) last(samples)?.let(surface::draw)
        surface.hold(added.map { it.id })
    }

    override fun clear() {
        if (drawing != null) surface.clear()
        drawing = null
    }
}
