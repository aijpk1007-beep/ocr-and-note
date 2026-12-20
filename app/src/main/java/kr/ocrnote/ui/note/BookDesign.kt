package kr.ocrnote.ui.note

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kr.ocrnote.data.*
import kr.ocrnote.ui.*

internal val Note.displayTitle get() = title.ifBlank { "제목 없음" }

private enum class Cover(val key: String, val label: String, val color: Color) {
    NAVY("plain", "남색", Color(0xFF253953)),
    MOSS("moss", "이끼", Color(0xFF294C40)),
    ROSE("rose", "장미", Color(0xFF703940)),
    SAND("sand", "모래", Color(0xFFBC9465)),
    STRIPE("stripe", "줄무늬", Color(0xFF383A40)),
    DOT("dot", "물방울", Color(0xFFE1DFD5)),
    GRID("grid", "격자", Color(0xFF607D92)),
    BAND("band", "띠", Color(0xFF70764D));

    companion object {
        fun find(key: String?) = entries.firstOrNull { it.key == key } ?: NAVY
    }
}

@Composable
internal fun BookCover(key: String, title: String?, modifier: Modifier = Modifier) {
    val style = Cover.find(key)
    val photo = key.startsWith("photo:") || key.startsWith("pending:")
    val shape = RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp)
    val cream = Color(0xFFF4ECD6)
    val context = LocalContext.current
    Box(modifier.aspectRatio(.71f).padding(2.dp).shadow(4.dp, shape).background(Color(0xFF998F7C))) {
        Box(Modifier.matchParentSize().padding(end = 1.dp, bottom = 1.dp).background(cream, shape)
            .border(.5.dp, Color(0xFFC9BEAB), shape))
        Box(Modifier.matchParentSize().padding(end = 2.dp, bottom = 3.dp).clip(shape).background(style.color)) {
            if (key.startsWith("photo:")) {
                val path = key.removePrefix("photo:")
                Photo(java.io.File(context.filesDir, path), 400, cover = true)
            } else if (photo) {
                val draft by produceState<android.graphics.Bitmap?>(null, key) {
                    value = withContext(Dispatchers.IO) { runCatching { context.coverBitmap(key) }.getOrNull() }
                }
                draft?.let { Image(it.asImageBitmap(), "사진 표지", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            Canvas(Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val light = Color.White.copy(.09f)
                val shade = Color.Black.copy(.14f)
                val random = kotlin.random.Random(style.ordinal)
                if (!photo) when (style) {
                    Cover.NAVY, Cover.MOSS -> {
                        for (i in 1..100) {
                            val x = i * w / 100
                            val y = i * h / 100
                            drawLine(light, Offset(x, 0f), Offset(x, h))
                            drawLine(shade, Offset(0f, y), Offset(w, y))
                        }
                    }
                    Cover.ROSE, Cover.STRIPE, Cover.SAND -> repeat(650) {
                        val p = Offset(random.nextFloat() * w, random.nextFloat() * h)
                        val ink = if (it % 2 == 0) light else shade
                        if (style == Cover.SAND) drawLine(ink, p, p + Offset(w * .024f, random.nextFloat() * 4 - 2))
                        else drawOval(ink, p, Size(w * .013f, w * .008f))
                    }
                    else -> Unit
                }
                val step = w / 9
                when (style) {
                    Cover.STRIPE -> for (i in -13..9)
                        drawLine(light, Offset(i * step, h), Offset(i * step + h, 0f), step / 4)
                    Cover.DOT -> for (i in 1..8) for (j in 1..12)
                        drawCircle(shade, step / 10, Offset(i * step, j * step))
                    Cover.GRID -> {
                        for (i in 1..8) drawLine(light, Offset(i * step, 0f), Offset(i * step, h))
                        for (j in 1..12) drawLine(light, Offset(0f, j * step), Offset(w, j * step))
                    }
                    Cover.BAND -> drawRect(light, Offset(0f, h * .7f), Size(w, h * .13f))
                    else -> Unit
                }
                drawRect(Brush.verticalGradient(listOf(light, Color.Transparent, Color.Black.copy(.1f))))
                val seam = w * .085f
                when (style) {
                    Cover.DOT, Cover.GRID -> repeat(12) {
                        val y = h * (it + .5f) / 12
                        drawCircle(Color(0xFF383636), w * .026f, Offset(seam, y))
                        val origin = Offset(-w * .035f, y - w * .045f)
                        val ring = Size(w * .12f, w * .09f)
                        drawArc(Color.DarkGray, 0f, -125f, false, origin, ring, style = Stroke(w * .032f))
                        drawArc(cream, 0f, -125f, false, origin, ring, style = Stroke(w * .012f))
                    }
                    Cover.MOSS, Cover.SAND -> repeat(21) {
                        val y = h * (it + .3f) / 21
                        drawLine(cream.copy(.78f), Offset(seam, y), Offset(seam, y + h / 36), 1.dp.toPx())
                    }
                    else -> {
                        drawRect(Color.Black.copy(.22f), size = Size(seam, h))
                        drawLine(Color.Black.copy(.35f), Offset(seam, 0f), Offset(seam, h), 1.dp.toPx())
                        drawLine(cream.copy(.32f), Offset(seam + 2, 0f), Offset(seam + 2, h))
                    }
                }
            }
            val stamped = style == Cover.ROSE || style == Cover.MOSS || style == Cover.STRIPE
            if (title != null) Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.fillMaxHeight(.22f))
                Box(Modifier.fillMaxWidth(.78f).offset(x = 2.dp)
                    .then(if (stamped) Modifier else Modifier.background(cream).padding(2.dp)
                        .border(.5.dp, Color(0xFFAA9675))).padding(3.dp), contentAlignment = Alignment.Center) {
                    Text(title.ifBlank { "제목 없음" }, color = if (stamped) cream else PaperColors.ink,
                        style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, lineHeight = 12.sp, letterSpacing = 0.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun Covers(title: String, key: String, choose: (String) -> Unit) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) choose("pending:$uri")
    }
    val photo = key.contains(':')
    val options = Cover.entries
    val state = androidx.compose.foundation.lazy.rememberLazyListState(Cover.find(key).ordinal)
    LaunchedEffect(photo) { if (photo) state.scrollToItem(0) }
    androidx.compose.foundation.lazy.LazyRow(state = state) {
        item {
            PreviewChoice(photo, { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) {
                if (photo) BookCover(key, title, Modifier.fillMaxWidth())
                else Box(Modifier.fillMaxWidth().aspectRatio(.71f).background(MaterialTheme.colorScheme.surfaceContainer),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.AddPhotoAlternate, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Muted("사진으로")
            }
        }
        items(options.size) { index ->
            val cover = options[index]
            PreviewChoice(cover.key == key, { choose(cover.key) }) {
                BookCover(cover.key, title, Modifier.fillMaxWidth())
                Muted(cover.label)
            }
        }
    }
}

private enum class Format(val label: String, val w: Float, val h: Float) {
    A4("A4", 595f, 842f), B5("B5", 499f, 709f), LETTER("편지 (Letter)", 612f, 792f)
}

@Composable
private fun PaperPreview(paper: Paper) {
    Canvas(Modifier.fillMaxWidth().aspectRatio(.8f).background(PaperColors.sheet)
        .border(1.dp, PaperColors.rule)) {
        val step = size.width / 8
        for (i in 1..9) {
            val y = step * i
            if (paper == Paper.LINED || paper == Paper.GRID)
                drawLine(PaperColors.rule, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            if (paper == Paper.GRID && i < 8)
                drawLine(PaperColors.rule, Offset(y, 0f), Offset(y, size.height), 1.dp.toPx())
            if (paper == Paper.DOT) for (j in 1..7)
                drawCircle(PaperColors.rule, 1.dp.toPx(), Offset(j * step, y))
        }
    }
}

@Composable
internal fun NewBook(model: NotesModel, cancel: () -> Unit) {
    val prefs = LocalContext.current.getSharedPreferences("book_defaults", 0)
    var title by rememberSaveable { mutableStateOf("") }
    var cover by rememberSaveable { mutableStateOf(Cover.find(prefs.getString("cover", null)).key) }
    var paper by rememberSaveable { mutableStateOf(Paper.entries.find { it.name == prefs.getString("paper", null) } ?: Paper.BLANK) }
    var format by rememberSaveable { mutableStateOf(Format.entries.find { it.name == prefs.getString("format", null) } ?: Format.A4) }
    var landscape by rememberSaveable { mutableStateOf(prefs.getBoolean("landscape", false)) }
    BackHandler(onBack = cancel)
    Column {
        AppBar("새 공책", close = cancel)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            EditField(title, "제목 없음", true, true) { title = it }
            SectionTitle("표지")
            Covers(title, cover) { cover = it }
            SectionTitle("속지")
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Paper.entries.forEach { option ->
                    PreviewChoice(option == paper, { paper = option }) {
                        PaperPreview(option)
                        Muted(when (option) {
                            Paper.BLANK -> "빈 종이"
                            Paper.LINED -> "줄"
                            Paper.GRID -> "모눈"
                            Paper.DOT -> "점"
                        })
                    }
                }
            }
            SectionTitle("크기")
            ChoiceRow(Format.entries, format, true, { it.label }, compact = true) { format = it }
            SectionTitle("방향")
            ChoiceRow(listOf(false, true), landscape, true, { if (it) "가로" else "세로" }, compact = true) { landscape = it }
        }
        PrimaryButton("만들기", Modifier.padding(16.dp), !model.busy) {
            val defaults = prefs.edit()
            if (!cover.startsWith("pending:")) defaults.putString("cover", cover)
            defaults.putString("paper", paper.name)
                .putString("format", format.name).putBoolean("landscape", landscape).apply()
            val note = Note(title = title.ifBlank { "" }, cover = cover, paper = paper, folderId = model.folder)
            val page = Page(noteId = note.id, position = 0, paper = paper,
                width = if (landscape) format.h else format.w,
                height = if (landscape) format.w else format.h)
            model.open(newBook = Document(note, listOf(Sheet(page))))
        }
    }
}
