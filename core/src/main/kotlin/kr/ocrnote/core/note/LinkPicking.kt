package kr.ocrnote.core.note

private val sentenceEnds = setOf('.', '?', '!', '。', '？', '！', '…')

private fun String.endsSentence() = trimEnd().lastOrNull()?.let { it in sentenceEnds } == true

/**
 * 교재 쪽에서 [at](0..1 정규화 좌표)을 누르면 그 자리가 속한 문장의 범위를 돌려준다.
 * 글자 위치 정보가 없거나 글자 위가 아니면 null이다(그림만 있는 곳은 사각형으로 고른다).
 * 문장 끝은 마침표·물음표·느낌표로 보고, 줄이 바뀌어도 이어서 찾는다.
 */
fun sentenceRegion(rows: List<List<PdfBox>>, width: Float, height: Float, at: Point): Region? {
    if (width <= 0f || height <= 0f) return null
    val boxes = rows.flatten().filter { it.text.isNotBlank() }
    val hit = boxes.indexOfFirst { b ->
        at.x * width in b.left..b.right && at.y * height in b.top..b.bottom
    }
    if (hit < 0) return null
    var first = hit
    while (first > 0 && !boxes[first - 1].text.endsSentence()) first--
    var last = hit
    while (last < boxes.lastIndex && !boxes[last].text.endsSentence()) last++
    val span = boxes.subList(first, last + 1)
    return Region(
        (span.minOf { it.left } / width).coerceIn(0f, 1f), (span.minOf { it.top } / height).coerceIn(0f, 1f),
        (span.maxOf { it.right } / width).coerceIn(0f, 1f), (span.maxOf { it.bottom } / height).coerceIn(0f, 1f))
}

/** 범위가 겹치는 두 영역을 하나로 넓힌다(길게 끌어 범위를 넓힐 때). */
fun Region.union(other: Region) = Region(minOf(left, other.left), minOf(top, other.top),
    maxOf(right, other.right), maxOf(bottom, other.bottom))

private val circled = "①②③④⑤⑥⑦⑧⑨⑩⑪⑫⑬⑭⑮⑯⑰⑱⑲⑳"

/** 번호 배지 글자. 20을 넘으면 괄호 숫자. */
fun badgeLabel(number: Int) = if (number in 1..circled.length) circled[number - 1].toString() else "($number)"

/**
 * 연결의 번호를 쪽 순서(같은 쪽이면 위에서 아래)로 1부터 매긴다.
 * 교재 쪽과 공책 쪽이 같은 번호를 쓰도록 키(연결 id)로 돌려준다.
 */
fun badgeNumbers(links: List<Triple<String, Int, Float>>): Map<String, Int> {
    val result = LinkedHashMap<String, Int>()
    links.sortedWith(compareBy({ it.second }, { it.third })).forEachIndexed { i, l -> result[l.first] = i + 1 }
    return result
}
