package kr.ocrnote.ui.note

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kr.ocrnote.data.pdfFile
import kr.ocrnote.ui.*

/** 왼쪽에 모든 쪽의 작은 그림을 세로로 보여 준다. 보이는 것만 그리고, 스크롤이 멈추면 채운다. */
@Composable
internal fun PageSidebar(model: NotesModel, close: () -> Unit, modifier: Modifier = Modifier) {
    val doc = model.document ?: return
    val context = LocalContext.current.applicationContext
    val thumbs = remember(model) { PageThumbnails(model.renderer, context.cacheDir) }
    val list = rememberLazyListState(model.current)
    val count = doc.sheets.size
    var source by remember { mutableStateOf<Int?>(null) }
    var finger by remember { mutableFloatStateOf(0f) }
    fun hit(y: Float) = list.layoutInfo.visibleItemsInfo.find { y >= it.offset && y < it.offset + it.size }?.index
    val target = if (source == null) null else hit(finger)
    LaunchedEffect(model.current, count) {
        val visible = list.layoutInfo.visibleItemsInfo
        if (model.current !in visible.map { it.index }.drop(1).dropLast(1).ifEmpty { visible.map { it.index } })
            list.animateScrollToItem(model.current.coerceIn(0, count - 1))
    }
    Column(modifier.width(92.dp).background(MaterialTheme.colorScheme.surface)) {
        ToolIcon(Icons.Default.Close, "쪽 미리보기 패널 닫기", true, close)
        LazyColumn(Modifier.weight(1f).pointerInput(count) {
            detectDragGesturesAfterLongPress(
                onDragStart = { finger = it.y; source = hit(it.y) },
                onDragCancel = { source = null },
                onDragEnd = {
                    source?.let { from -> hit(finger)?.let { to -> model.movePage(from, to) } }
                    source = null
                },
            ) { change, _ -> change.consume(); finger = change.position.y }
        }, state = list, horizontalAlignment = Alignment.CenterHorizontally) {
            items(count, key = { doc.sheets[it].page.id }) { i ->
                val page = doc.sheets[i].page
                val scrolling = list.isScrollInProgress
                val file = remember(page.pdfId) { page.pdfId?.let { pdfFile(context.filesDir, it) } }
                val bitmap by produceState(
                    file?.let { thumbs.cached(it, page.pdfId!!, page.pdfPage ?: 0) }, page.id, scrolling, file) {
                    if (value == null && file != null && !scrolling) {
                        delay(40)
                        value = runCatching { thumbs.load(file, page.pdfId!!, page.pdfPage ?: 0) }.getOrNull()
                    }
                }
                val current = i == model.current
                val color = when {
                    i == target || i == source -> MaterialTheme.colorScheme.tertiary
                    current -> MaterialTheme.colorScheme.primary
                    else -> Color.Transparent
                }
                Column(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                    .semantics { contentDescription = "${i + 1}쪽 미리보기" + if (current) ", 지금 보는 쪽" else "" }
                    .clickable { model.scrollTo = i },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().aspectRatio((page.width / page.height).coerceIn(.3f, 3f))
                        .border(if (current || i == target) 3.dp else 1.dp,
                            if (color == Color.Transparent) MaterialTheme.colorScheme.outlineVariant else color)
                        .background(Color(0xFFE6E6E6))) {
                        bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                    }
                    Muted("${i + 1}")
                }
            }
        }
    }
}
