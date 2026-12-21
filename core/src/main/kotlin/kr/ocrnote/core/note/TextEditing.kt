package kr.ocrnote.core.note

import kotlin.math.max
import kotlin.math.min

// 글상자 손글씨 입력 중 쓰는 고치기 단추. 선택이 있으면 선택을, 없으면 커서 앞 글자 한 개를 지운다.
data class TextChange(val text: String, val cursor: Int)

fun deleteBackward(text: String, start: Int, end: Int): TextChange? {
    val a = min(start, end).coerceIn(0, text.length)
    val b = max(start, end).coerceIn(0, text.length)
    if (a != b) return TextChange(text.removeRange(a, b), a)
    if (a == 0) return null
    val from = text.offsetByCodePoints(a, -1)
    return TextChange(text.removeRange(from, a), from)
}

fun insertLineBreak(text: String, start: Int, end: Int): TextChange {
    val a = min(start, end).coerceIn(0, text.length)
    val b = max(start, end).coerceIn(0, text.length)
    return TextChange(text.replaceRange(a, b, "\n"), a + 1)
}
