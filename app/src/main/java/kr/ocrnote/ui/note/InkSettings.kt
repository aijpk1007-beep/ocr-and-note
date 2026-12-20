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
    val sensitivity: Int = 50,
    val smoothing: Int = 20,
    val style: LineStyle = LineStyle.SOLID,
    val mode: MarkerMode = MarkerMode.FIT,
    val nib: Nib = Nib.FOUNTAIN,
) {
    val activeNib get() = if (tool == InkTool.HIGHLIGHTER) Nib.HIGHLIGHT else nib
    val width get() = if (tool == InkTool.PEN) listOf(1f, 2f, 3f, 5f, 8f)[size]
        else listOf(8f, 12f, 18f, 24f, 32f)[size]
}

private fun SharedPreferences.readBrush(key: String, default: Brush): Brush = Brush(
    if (getBoolean("$key.tape", default.tool == InkTool.TAPE)) InkTool.TAPE else
    if (getBoolean("$key.marker", default.tool == InkTool.HIGHLIGHTER)) InkTool.HIGHLIGHTER else InkTool.PEN,
    getInt("$key.color", default.color), getInt("$key.size", default.size).coerceIn(0, 4),
    getInt("$key.pressure", default.sensitivity), getInt("$key.smoothing", 20),
    LineStyle.entries.firstOrNull { it.name == getString("$key.style", null) } ?: LineStyle.SOLID,
    MarkerMode.entries.firstOrNull { it.name == getString("$key.mode", null) } ?: MarkerMode.FIT,
    Nib.pens.firstOrNull { it.name == getString("$key.nib", null) } ?: default.nib,
)

private fun SharedPreferences.Editor.writeBrush(key: String, brush: Brush) =
    putBoolean("$key.marker", brush.tool == InkTool.HIGHLIGHTER)
        .putBoolean("$key.tape", brush.tool == InkTool.TAPE)
        .putInt("$key.color", brush.color).putInt("$key.size", brush.size)
        .putString("$key.nib", brush.nib.name)
        .putString("$key.style", brush.style.name).putString("$key.mode", brush.mode.name)
        .putInt("$key.pressure", brush.sensitivity).putInt("$key.smoothing", brush.smoothing)

internal class InkSettings(context: Context) {
    private val prefs = context.getSharedPreferences("ink", Context.MODE_PRIVATE)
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
    var panel by mutableStateOf(false)
    var shapePanel by mutableStateOf(false)
    var selectionOption by mutableStateOf<SelectionOption?>(null)

    var lasso by mutableStateOf(false)
    var shapes by mutableStateOf(false)
    var shape by mutableStateOf(ShapeKind.LINE)
    var fixed by mutableStateOf(false)
    var straighten by mutableStateOf(prefs.getBoolean("straighten", true))
        private set

    fun autoShape(value: Boolean) {
        straighten = value
        prefs.edit { putBoolean("straighten", value) }
    }

    fun exitSpecial() {
        shapePanel = false
        selectionOption = null
        lasso = false
        shapes = false
        panel = false
    }

    fun choose(tool: InkTool) {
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
        if (next.color != brush.color) recent = (listOf(next.color, brush.color) + recent).distinct().take(5)
        brush = next
        prefs.edit {
            writeBrush("last", next).writeBrush(next.tool.name, next)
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
