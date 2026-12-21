package kr.ocrnote.ui.note

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush as Gradient
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.*
import kr.ocrnote.core.note.WidthKind
import kr.ocrnote.data.InkTool
import kr.ocrnote.core.note.wheelHS
import kr.ocrnote.ui.*
import kotlin.math.roundToInt

internal val palettes = linkedMapOf(
    "기본" to (PaperColors.palette + listOf(0xff805338.toInt(), 0xff828892.toInt())),
    "파스텔" to listOf(0xfffab5c1,0xffffcfa8,0xffffeca5,0xffceecad,0xff9de8cb,
        0xffa6e9f2,0xffadd2ff,0xffc0c3fa,0xffd8b7ef,0xfff3bced).map { it.toInt() },
    "선명" to listOf(0xffef003a,0xffff6200,0xffffd000,0xff8cca00,0xff00b35b,
        0xff00b7b7,0xff009aff,0xff103cff,0xff8d00e5,0xffff0099).map { it.toInt() },
    "차분" to listOf(0xff752e3e,0xff874724,0xff80631d,0xff535d29,0xff235736,
        0xff185456,0xff1c4768,0xff303463,0xff533467,0xff71335e).map { it.toInt() }
)

@Composable
internal fun Palette(settings: InkSettings) {
    var group by remember { mutableStateOf("기본") }
    ChoiceRow(palettes.keys.toList() + "내 색", group, true, { it }, compact = true) { group = it }
    if (group != "내 색") {
        Colors(settings, palettes.getValue(group))
        return
    }
    Colors(settings, settings.custom)
    var hs by remember { mutableStateOf(0f to 1f) }
    var brightness by remember { mutableFloatStateOf(1f) }
    val color = Color.hsv(hs.first, hs.second, brightness)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(144.dp).pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val radius = size.width / 2f
                fun pick(p: Offset) { hs = wheelHS(p.x / radius - 1, p.y / radius - 1) }
                down.consume()
                pick(down.position)
                drag(down.id) { it.consume(); pick(it.position) }
            }
        }) {
            drawCircle(Gradient.sweepGradient((0..6).map { Color.hsv(it * 60f, 1f, 1f) }))
            drawCircle(Gradient.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)), radius = size.width / 2))
            drawCircle(Color.Black.copy(alpha = 1 - brightness))
            val angle = Math.toRadians(hs.first.toDouble())
            val point = center + Offset(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat()) * (hs.second * size.width / 2)
            drawCircle(Color.Black, 6.dp.toPx(), point)
            drawCircle(Color.White, 4.dp.toPx(), point)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Muted("명도")
            Slider(brightness, { brightness = it })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(24.dp).background(color, CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                SmallAction("내 색 추가") { settings.addColor(color.toArgb()) }
            }
        }
    }
}

@Composable
internal fun WidthChoices(brush: Brush, choose: (Brush) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        brush.widths.indices.forEach { i ->
            val next = brush.preset(i)
            SampleChoice("굵기 ${i + 1}단계", next.width == brush.width, { choose(next) }) { Sample(next) }
        }
    }
}

/** Real size on the screen: dp is 1/160 inch, so 1mm is about 6.3dp. */
internal fun mmDp(mm: Float, min: Float = 2f, max: Float = 30f) = (mm * 160f / 25.4f).coerceIn(min, max).dp

/** A short wavy stroke in the current pen, colour and width. */
@Composable
internal fun StrokePreview(brush: Brush, modifier: Modifier = Modifier) {
    val ink = Color(brush.color)
    val paper = if (ink.luminance() > .4f) PaperColors.ink else PaperColors.sheet
    val alpha = if (brush.tool == InkTool.HIGHLIGHTER) .55f else 1f
    Canvas(modifier.fillMaxWidth().height(40.dp).background(paper, MaterialTheme.shapes.small)
        .semantics { contentDescription = "굵기 미리보기 ${"%.2f".format(brush.mm)}mm" }) {
        val path = androidx.compose.ui.graphics.Path().apply {
            val w = size.width
            val h = size.height
            moveTo(w * .08f, h * .6f)
            cubicTo(w * .25f, h * .1f, w * .4f, h * .1f, w * .5f, h * .5f)
            cubicTo(w * .6f, h * .9f, w * .75f, h * .9f, w * .92f, h * .4f)
        }
        drawPath(path, ink.copy(alpha = alpha), style = androidx.compose.ui.graphics.drawscope.Stroke(
            mmDp(brush.mm * (if (brush.tool == InkTool.HIGHLIGHTER) brush.reach.fraction else 1f), 1f, 36f).toPx(),
            cap = androidx.compose.ui.graphics.StrokeCap.Round))
    }
}

/** A thin bar with a round handle and ticks; the value is shown on the right. */
@Composable
internal fun ValueSlider(label: String, value: String, fraction: Float, ticks: Int,
                         change: (Float) -> Unit, modifier: Modifier = Modifier) {
    val tick = MaterialTheme.colorScheme.outline
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Muted(label, Modifier.width(78.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 11.dp)) {
                for (i in 0..ticks) {
                    val x = size.width * i / ticks
                    drawLine(tick.copy(alpha = .6f), Offset(x, size.height * .72f), Offset(x, size.height), 1.dp.toPx())
                }
            }
            Slider(fraction, change, Modifier.semantics { contentDescription = "$label $value" }, valueRange = 0f..1f)
        }
        Muted(value, Modifier.width(66.dp), )
    }
}

@Composable
internal fun WidthPanel(settings: InkSettings) {
    val brush = settings.brush
    val kind = brush.kind
    val label = if (brush.tool == InkTool.PEN) "굵기" else "높이"
    ValueSlider(label, "%.2fmm".format(brush.mm), kind.fraction(brush.mm),
        ((kind.maxMm - kind.minMm) / if (kind == WidthKind.PEN) .5f else 1f).toInt(),
        { settings.applyBrush(brush.withMm(kind.fromFraction(it))) })
    // Quick picks drawn at their real thickness; a long press stores the current width in that slot.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        settings.presets(kind).forEachIndexed { i, mm ->
            val size = mmDp(mm, 4f, 30f)
            Box(Modifier.size(44.dp).clip(CircleShape)
                .background(if (kotlin.math.abs(mm - brush.mm) < .001f) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                .semantics { contentDescription = "굵기 점 ${i + 1} %.2fmm, 길게 누르면 지금 굵기를 저장".format(mm)
                    role = Role.Button
                    onClick { settings.applyBrush(brush.withMm(mm)); true }
                    onLongClick { settings.savePresetWidth(kind, i, brush.mm); true } }
                .combinedClickable(onLongClick = { settings.savePresetWidth(kind, i, brush.mm) },
                    onClick = { settings.applyBrush(brush.withMm(mm)) }),
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(size).background(MaterialTheme.colorScheme.onSurface, CircleShape))
            }
        }
    }
    Muted("점을 길게 누르면 지금 굵기를 저장해요")
    if (brush.tool != InkTool.TAPE) ValueSlider("압력 감도", "${brush.sensitivity}%", brush.sensitivity / 100f, 10,
        { settings.applyBrush(brush.copy(sensitivity = (it * 100).roundToInt())) })
    ValueSlider("손떨림 보정", "${brush.smoothing}%", brush.smoothing / 100f, 10,
        { settings.applyBrush(brush.copy(smoothing = (it * 100).roundToInt())) })
}
