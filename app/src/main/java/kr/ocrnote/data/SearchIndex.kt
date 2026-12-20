package kr.ocrnote.data

import kr.ocrnote.core.note.*
import kr.ocrnote.pdf.readCachedRows
import java.io.File

private fun entry(note: String, page: String?, kind: SearchKind, text: String,
    x: Float = 0f, y: Float = 0f, w: Float = 0f, h: Float = 0f) =
    SearchEntry(noteId = note, pageId = page, kind = kind, text = text, norm = searchKey(text),
        cho = searchInitials(text), x = x, y = y, w = w, h = h)

internal fun titleEntry(note: Note) = entry(note.id, null, SearchKind.TITLE, note.title)

// 제목을 뺀 필기·글상자·그림 글자·연결 칩 색인. PDF 글자는 pdfEntries가 따로 만든다.
internal fun contentEntries(note: Note, sheets: List<Sheet>): List<SearchEntry> = buildList {
    for (sheet in sheets) for (e in sheet.elements) {
        if (e.text.isNotBlank()) add(entry(note.id, sheet.page.id,
            if (e.type == BlockType.TEXT) SearchKind.TEXT else SearchKind.OCR, e.text, e.x, e.y, e.w, e.h))
        e.link?.label?.takeIf { it.isNotBlank() }?.let {
            add(entry(note.id, sheet.page.id, SearchKind.LINK, it, e.x, e.y, e.w, e.h))
        }
    }
}

// 010에서 저장해 둔 글자 위치 파일에서 줄 단위로 읽는다. 아직 저장하지 않은 쪽은 건너뛴다.
internal fun pdfEntries(files: File, page: Page): List<SearchEntry> {
    val file = File(files, "pdfs/${page.pdfId}/${page.pdfPage}.v2.boxes")
    if (page.pdfId == null || !file.isFile || file.length() == 0L) return emptyList()
    val rows = runCatching { readCachedRows(file) }.getOrDefault(emptyList())
    return rows.mapNotNull { row ->
        val cells = row.sortedBy { it.left }
        val text = buildString {
            var prev: PdfBox? = null
            for (c in cells) {
                if (prev != null && c.left - prev.right > (c.bottom - c.top) * .3f) append(' ')
                append(c.text)
                prev = c
            }
        }.trim()
        if (text.isEmpty()) null else {
            val left = cells.minOf { it.left }
            val top = cells.minOf { it.top }
            entry(page.noteId, page.id, SearchKind.PDF, text, left, top,
                cells.maxOf { it.right } - left, cells.maxOf { it.bottom } - top)
        }
    }
}

// 검색어를 색인에서 찾는다. 초성만 입력하면 초성 열에서, 아니면 띄어쓰기를 없앤 열에서 찾는다.
internal fun SearchDao.find(query: String, note: String? = null): List<SearchHit> {
    val key = searchKey(query)
    if (key.isEmpty()) return emptyList()
    val like = likeEscape(key)
    return if (isInitialQuery(query)) byInitials(like, note) else byText(like, note)
}
