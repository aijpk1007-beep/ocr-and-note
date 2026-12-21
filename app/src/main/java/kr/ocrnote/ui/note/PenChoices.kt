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

@Composable
internal fun FineWidth(settings: InkSettings) {
    val brush = settings.brush
    Row(verticalAlignment = Alignment.CenterVertically) {
        Muted("굵기 ${brush.width}", Modifier.width(82.dp))
        Sample(brush, wide = true)
        Slider(brush.width * 10, { value ->
            val units = value.roundToInt()
            val preset = brush.widths.indexOf(units / 10f)
            settings.applyBrush(if (preset >= 0) brush.preset(preset) else brush.copy(tenths = units))
        }, valueRange = 1f..brush.widths.last() * 10)
    }
}
