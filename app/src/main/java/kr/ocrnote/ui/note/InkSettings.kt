package kr.ocrnote.ui.note

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.core.content.edit
import kr.ocrnote.data.InkTool
import kr.ocrnote.core.note.*

internal data class Brush(
    val tool: InkTool = InkTool.PEN,
    val color: Int = 0xff202632.toInt(),
    val size: Int = 2,
    val sensitivity: Int = 30,
    val smoothing: Int = 30,
    val style: LineStyle = LineStyle.SOLID,
    val mode: MarkerMode = MarkerMode.FIT,
    val nib: Nib = Nib.FOUNTAIN,
    val tenths: Int = 0,
    val reach: MarkerReach = MarkerReach.FULL,
    val angle: Int = Chisel.DEFAULT_ANGLE,
) {
    val activeNib get() = if (tool == InkTool.HIGHLIGHTER) Nib.HIGHLIGHT else nib
    val widths get() = if (tool == InkTool.PEN) penWidths else broadWidths
    val width get() = if (tenths == 0) widths[size] else tenths / 10f
    // 손으로 긋는 형광펜은 칠하는 높이만큼 굵기를 줄인다. 글자 맞춤은 줄 높이를 기준으로 한다.
    val drawWidth get() = if (tool == InkTool.HIGHLIGHTER) width * reach.fraction else width
    fun preset(index: Int) = copy(size = index, tenths = 0)
    val kind get() = if (tool == InkTool.PEN) WidthKind.PEN else WidthKind.HIGHLIGHTER
    /** The width as shown to the user: millimetres on the paper, on the 0.05mm grid. */
    val mm get() = snapMm(pointsToMm(width))
    fun withMm(value: Float) = copy(tenths = mmToTenths(kind.clamp(value)))
}

private fun SharedPreferences.readBrush(key: String, default: Brush): Brush = Brush(
    if (getBoolean("$key.tape", default.tool == InkTool.TAPE)) InkTool.TAPE else
    if (getBoolean("$key.marker", default.tool == InkTool.HIGHLIGHTER)) InkTool.HIGHLIGHTER else InkTool.PEN,
    getInt("$key.color", default.color), getInt("$key.size", default.size).coerceIn(0, 6),
    getInt("$key.pressure", default.sensitivity), getInt("$key.smoothing", default.smoothing),
    LineStyle.entries.firstOrNull { it.name == getString("$key.style", null) } ?: LineStyle.SOLID,
    MarkerMode.entries.firstOrNull { it.name == getString("$key.mode", null) } ?: MarkerMode.FIT,
    Nib.pens.firstOrNull { it.name == getString("$key.nib", null) } ?: default.nib,
    getInt("$key.tenths", 0),
    MarkerReach.entries.firstOrNull { it.name == getString("$key.reach", null) } ?: MarkerReach.FULL,
    getInt("$key.angle", Chisel.DEFAULT_ANGLE).coerceIn(0, 90),
)

private fun SharedPreferences.Editor.writeBrush(key: String, brush: Brush) =
    putBoolean("$key.marker", brush.tool == InkTool.HIGHLIGHTER)
        .putBoolean("$key.tape", brush.tool == InkTool.TAPE)
        .putInt("$key.color", brush.color).putInt("$key.size", brush.size)
        .putInt("$key.angle", brush.angle).putInt("$key.tenths", brush.tenths).putString("$key.reach", brush.reach.name)
        .putString("$key.nib", brush.nib.name)
        .putString("$key.style", brush.style.name).putString("$key.mode", brush.mode.name)
        .putInt("$key.pressure", brush.sensitivity).putInt("$key.smoothing", brush.smoothing)

internal class InkSettings(context: Context) {
    private val prefs = context.getSharedPreferences("ink", Context.MODE_PRIVATE)
    // 예전 "한 번 누르기" 값: 둥근 메뉴는 새 기본값, 지우개 전환·없음은 누른 채 지우기만 남긴다.
    var penButton by mutableStateOf(PenButtonMode.entries.find { it.name == prefs.getString("penButton", null) }
        ?: if (prefs.getString("singlePress", null) in listOf("ERASE", "NONE")) PenButtonMode.ERASE
        else PenButtonMode.BOTH)
        private set

    fun usePenButton(mode: PenButtonMode) {
        penButton = mode
        prefs.edit { putString("penButton", mode.name) }
    }

    var menuHintSeen by mutableStateOf(prefs.getBoolean("menuHint", false))
        private set

    fun seeMenuHint() {
        menuHintSeen = true
        prefs.edit { putBoolean("menuHint", true) }
    }

    private val presetStore = mutableStateMapOf<WidthKind, List<Float>>().also { map ->
        for (kind in WidthKind.entries) map[kind] = decodePresets(prefs.getString("mm.${kind.name}", null), kind)
    }

    /** Quick-pick dot widths (mm) for a pen kind. */
    fun presets(kind: WidthKind): List<Float> = presetStore.getValue(kind)

    fun savePresetWidth(kind: WidthKind, index: Int, mm: Float) {
        val next = savePreset(presets(kind), index, mm, kind)
        presetStore[kind] = next
        prefs.edit { putString("mm.${kind.name}", encodePresets(next)) }
    }

    /** Each pen type remembers its own pressure sensitivity and shake correction. */
    fun withNib(nib: Nib): Brush = brush.copy(nib = nib,
        sensitivity = prefs.getInt("nib.${nib.name}.pressure", Brush().sensitivity),
        smoothing = prefs.getInt("nib.${nib.name}.smoothing", Brush().smoothing))

    var hideBars by mutableStateOf(prefs.getBoolean("hideBars", true))
        private set
    var hideStatus by mutableStateOf(prefs.getBoolean("hideStatus", false))
        private set

    fun hideSystemBars(navigation: Boolean = hideBars, status: Boolean = hideStatus) {
        hideBars = navigation
        hideStatus = status
        prefs.edit { putBoolean("hideBars", navigation).putBoolean("hideStatus", status) }
    }

    var bar by mutableStateOf(BarPosition(
        Dock.entries.firstOrNull { it.name == prefs.getString("dock", null) } ?: Dock.TOP,
        prefs.getFloat("x", 0f), prefs.getFloat("y", 0f)))
        private set
    var custom by mutableStateOf(prefs.getString("custom", "")!!.split(',').mapNotNull { it.toIntOrNull() })
        private set

    fun moveBar(position: BarPosition) {
        bar = position
        prefs.edit { putString("dock", bar.dock.name).putFloat("x", bar.x).putFloat("y", bar.y) }
    }

    fun addColor(color: Int) {
        custom = (listOf(color) + custom).distinct()
        prefs.edit { putString("custom", custom.joinToString(",")) }
        applyBrush(brush.copy(color = color))
    }

    private val shortcuts = mutableStateMapOf<String, Int>()

    fun shortcut(index: Int): Int {
        val key = "shortcut.${brush.tool}.$index"
        val default = if (index >= 5) listOf(0, 2, 5)[index - 5]
            else kr.ocrnote.ui.PaperColors.palette[index]
        return shortcuts[key] ?: prefs.getInt(key, default)
    }

    fun editShortcut(index: Int, value: Int) {
        val key = "shortcut.${brush.tool}.$index"
        shortcuts[key] = value
        prefs.edit { putInt(key, value) }
    }

    private val marker = Brush(InkTool.HIGHLIGHTER, 0xffffdc31.toInt())
    var brush by mutableStateOf(prefs.readBrush("last", Brush()))
        private set
    var favorites by mutableStateOf(List(prefs.getInt("count", 0)) { prefs.readBrush("fav$it", Brush()) })
        private set
    var recent by mutableStateOf(prefs.getString("recent", "")!!.split(',').mapNotNull { it.toIntOrNull() })
        private set
    var finger by mutableStateOf(prefs.getBoolean("finger", false))
        private set
    var whole by mutableStateOf(prefs.getBoolean("whole", true))
        private set
    var eraserSize by mutableIntStateOf(prefs.getInt("radius", 1))
        private set
    val radius get() = listOf(5f, 12f, 24f)[eraserSize]
    var erasing by mutableStateOf(false)
    var anchor by mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
    var panel by mutableStateOf(false)
    var shapePanel by mutableStateOf(false)
    var selectionOption by mutableStateOf<SelectionOption?>(null)

    var lasso by mutableStateOf(false)
    var shapes by mutableStateOf(false)
    var vertices by mutableIntStateOf(5)
    var shapeId by mutableStateOf<String?>(null)
    var shapeMenu by mutableStateOf(false)
    var shape by mutableStateOf(ShapeKind.LINE)
    var fixed by mutableStateOf(false)
    var pageSidebar by mutableStateOf(prefs.getBoolean("pageSidebar", false))
        private set

    fun showPageSidebar(on: Boolean) {
        pageSidebar = on
        prefs.edit { putBoolean("pageSidebar", on) }
    }
    var laser by mutableStateOf(false)
    var laserColor by mutableStateOf(LaserColor.RED)
    var laserShape by mutableStateOf(LaserShape.TRAIL)
    var laserFade by mutableStateOf(LaserFade.ONE)
    val laserBoard = LaserBoard()
    var favoriteShapes by mutableStateOf(prefs.getString("favShapes", "").orEmpty().split(",")
        .mapNotNull { name -> ShapeKind.entries.find { it.name == name } })
        private set

    fun toggleFavorite(kind: ShapeKind) {
        favoriteShapes = if (kind in favoriteShapes) favoriteShapes - kind else (favoriteShapes + kind).takeLast(12)
        prefs.edit { putString("favShapes", favoriteShapes.joinToString(",") { it.name }) }
    }
    var straighten by mutableStateOf(prefs.getBoolean("straighten", true))
        private set

    fun autoShape(value: Boolean) {
        straighten = value
        prefs.edit { putBoolean("straighten", value) }
    }

    fun exitSpecial() {
        laser = false
        shapePanel = false
        selectionOption = null
        lasso = false
        shapes = false
        panel = false
    }

    fun choose(tool: InkTool) {
        laser = false
        panel = !shapes && !lasso && !erasing && tool == brush.tool && !panel
        shapes = false
        lasso = false
        erasing = false
        if (tool != brush.tool) applyBrush(prefs.readBrush(tool.name, when (tool) {
            InkTool.PEN -> Brush()
            InkTool.TAPE -> marker.copy(tool = tool, color = kr.ocrnote.ui.PaperColors.tape.first(), sensitivity = 0)
            else -> marker
        }))
    }

    fun applyBrush(next: Brush) {
        if (next.color != brush.color) recent = (listOf(next.color, brush.color) + recent).distinct().take(6)
        brush = next
        prefs.edit {
            writeBrush("last", next).writeBrush(next.tool.name, next)
            if (next.tool == InkTool.PEN) putInt("nib.${next.nib.name}.pressure", next.sensitivity)
                .putInt("nib.${next.nib.name}.smoothing", next.smoothing)
            putString("recent", recent.joinToString(","))
        }
    }

    fun favorite() {
        favorites = if (brush in favorites) favorites - brush else (listOf(brush) + favorites).take(5)
        prefs.edit {
            putInt("count", favorites.size)
            favorites.forEachIndexed { i, item -> writeBrush("fav$i", item) }
        }
    }

    fun useFinger(value: Boolean) {
        finger = value
        prefs.edit { putBoolean("finger", value) }
    }

    fun eraser(all: Boolean = whole, size: Int = eraserSize) {
        whole = all
        eraserSize = size
        prefs.edit { putBoolean("whole", all).putInt("radius", size) }
    }
}
