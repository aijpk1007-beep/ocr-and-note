package kr.ocrnote.ui.note

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import kr.ocrnote.ui.*

/** 눌러서 이동할 자리와 이동할 쪽 번호. 상자는 누른 쪽의 쪽 좌표다. */
internal class ShortcutHit(val box: Hotspot, val index: Int)

private val QUIET = PaperSets.Pen({ _, _, _, _, _, _ -> }, { _, _, _, _, _ -> }, { _, _, _, _, _, _ -> })

/** 쪽 좌표 (x, y)에 있는 바로가기. 사용자가 만든 것과 서식이 만든 것을 모두 보고, 겹치면 더 작은 칸을 고른다. */
internal fun Document.shortcutAt(sheet: Sheet, x: Float, y: Float): ShortcutHit? {
    val hits = mutableListOf<ShortcutHit>()
    for (s in sheet.shortcuts) {
        val box = Hotspot(s.x, s.y, s.w, s.h, s.targetPageId)
        if (!box.contains(x, y)) continue
        val index = sheets.indexOfFirst { it.page.id == s.targetPageId }
        if (index >= 0) hits += ShortcutHit(box, index)
    }
    val spec = sheet.page.spec
    if (sheet.page.paper == Paper.SET && spec != null) {
        val specs by lazy { sheets.map { if (it.page.paper == Paper.SET) it.page.spec else null } }
        for (spot in PaperSets.draw(spec, sheet.page.width, sheet.page.height, QUIET)) {
            if (!spot.contains(x, y)) continue
            resolveTarget(spot.target, specs)?.let { hits += ShortcutHit(spot, it) }
        }
    }
    return hits.minByOrNull { it.box.w * it.box.h }
}

/** 쪽을 고르는 목록에 보여줄 이름. */
internal fun Sheet.pageName(index: Int): String {
    val name = page.bookmark?.takeIf { it.isNotBlank() }
        ?: page.spec?.takeIf { page.paper == Paper.SET }?.let(PaperSets::title)
    return "${index + 1}쪽" + (name?.let { " · $it" } ?: "")
}

/** 바로가기를 누른 순간 그 칸이 살짝 반짝인다. */
@Composable
internal fun BoxScope.PressMark(model: NotesModel, pageId: String, scale: PageScale) {
    val press = model.pressed?.takeIf { it.pageId == pageId } ?: return
    val alpha = remember(press) { Animatable(.9f) }
    LaunchedEffect(press) {
        alpha.animateTo(0f, tween(450))
        if (model.pressed === press) model.pressed = null
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    with(density) {
        Box(Modifier.offset(scale.screen(press.x).toDp(), scale.screen(press.y).toDp())
            .size(scale.screen(press.w).toDp(), scale.screen(press.h).toDp())
            .alpha(alpha.value)
            .background(PaperColors.selection.copy(alpha = .28f), MaterialTheme.shapes.extraSmall))
    }
}

/** 사용자가 만든 바로가기는 옅은 점선 테두리로 보여 준다. 서식이 만든 것은 테두리가 없다. */
@Composable
internal fun BoxScope.ShortcutOutlines(sheet: Sheet, scale: PageScale) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    for (s in sheet.shortcuts) with(density) {
        Box(Modifier.offset(scale.screen(s.x).toDp(), scale.screen(s.y).toDp())
            .size(scale.screen(s.w).toDp(), scale.screen(s.h).toDp())
            .border(BorderStroke(1.dp, PaperColors.selection.copy(alpha = .45f)), MaterialTheme.shapes.extraSmall))
    }
}

/** 고른 영역에서 다른 쪽으로 가는 바로가기를 만들고, 이 쪽의 바로가기를 지운다. */
@Composable
internal fun ShortcutDialog(model: NotesModel, sheet: Sheet, area: PaperBox?, close: () -> Unit) {
    val doc = model.document ?: return
    GuardedAlert(onDismissRequest = close, title = { SectionTitle("바로가기") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (sheet.shortcuts.isNotEmpty()) {
                Muted("이 쪽의 바로가기")
                for (s in sheet.shortcuts) {
                    val target = doc.sheets.indexOfFirst { it.page.id == s.targetPageId }
                    SmallAction("지우기 · " + if (target >= 0) doc.sheets[target].pageName(target) else "없는 쪽") {
                        model.removeShortcut(sheet.page.id, s.id)
                        close()
                    }
                }
            }
            if (area != null) {
                Muted("선택한 곳을 누르면 이동할 쪽")
                doc.sheets.forEachIndexed { i, other ->
                    if (other.page.id != sheet.page.id) SmallAction(other.pageName(i)) {
                        model.addShortcut(sheet.page.id, area, other.page.id)
                        close()
                    }
                }
            }
        }
    }, confirmButton = { SmallAction("닫기", action = close) })
}
