package kr.ocrnote.core.note

fun <T> List<T>.moveBlock(index: Int, offset: Int): List<T> {
    val target = index + offset
    if (index !in indices || target !in indices) return this
    return toMutableList().apply { add(target, removeAt(index)) }
}

fun <T> List<T>.insertBlock(block: T, index: Int = size): List<T> =
    toMutableList().apply { add(index, block) }

fun <T> List<T>.deleteBlock(index: Int): List<T> =
    toMutableList().apply { removeAt(index) }

// 그림은 null로 전달한다. 입력 중인 빈 칸은 저장할 때만 제외한다.
fun <T> List<T>.withoutEmptyText(text: (T) -> String?): List<T> =
    filterNot { text(it)?.isBlank() == true }
