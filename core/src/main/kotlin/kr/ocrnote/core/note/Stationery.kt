package kr.ocrnote.core.note

enum class Stationery(val label: String, val category: String = "기본") {
    BLANK("빈 종이"), LINED("가는 줄"), BOLD("굵은 줄"), GRID("모눈"), DOT("점"), SES("세이에스 줄"),
    CORNELL("코넬", "공부"), WIDE("코넬 넓게", "공부"), TOP("코넬 위", "공부"),
    ERRORS("오답 노트", "공부"), WORDS("단어장", "공부"), STUDY("공부 계획표", "공부"),
    DAY("하루 계획", "계획"), WEEK("주간", "계획"), TODO("할 일", "계획"),
    WRITING("원고지", "쓰기"), MUSIC("오선지", "그 밖"),
    // 여러 쪽 세트의 쪽. 그림은 쪽에 저장된 정보(PageSpec)로 PaperSets가 그린다.
    SET("세트 쪽", "세트");

    // Coordinates are page points, measured from the upper left.
    fun draw(w: Float, h: Float, line: (Float, Float, Float, Float) -> Unit) {
        fun horizontal(y: Float) = line(0f, y, w, y)
        fun vertical(x: Float) = line(x, 0f, x, h)
        fun rows(step: Float, draw: (Float) -> Unit) {
            for (i in 1..(h / step).toInt().coerceAtMost(200)) if (i * step < h) draw(i * step)
        }
        when (this) {
            BLANK, SET -> Unit
            SES -> {
                PaperSets.ses(w, SES_TOP, h - SES_TOP, 0f) { x, y, r, b, _, _ -> line(x, y, r, b) }
                PaperSets.sesVertical(SES_TOP, h - SES_TOP, 0f, w) { x, y, r, b, _, _ -> line(x, y, r, b) }
            }
            DOT -> rows(LINE) { y ->
                for (i in 1..(w / LINE).toInt().coerceAtMost(200)) {
                    val x = i * LINE
                    if (x < w) line(x, y, x, y)
                }
            }
            GRID, WRITING -> {
                val step = if (this == GRID) LINE else w / 20
                rows(step, ::horizontal)
                for (i in 1..(w / step).toInt().coerceAtMost(200)) if (i * step < w) vertical(i * step)
            }
            CORNELL, WIDE, TOP -> {
                val top = if (this == TOP) h * .22f else 0f
                val bottom = when (this) { TOP -> h; WIDE -> h * .65f; else -> h * .8f }
                horizontal(if (this == TOP) top else bottom)
                line(w * .3f, top, w * .3f, bottom)
                rows(LINE) { y -> if (y > top && y < bottom) line(w * .3f, y, w, y) }
            }
            ERRORS -> {
                vertical(w / 2)
                for (i in 1..3) horizontal(h * i / 4)
            }
            WEEK -> {
                vertical(w / 2)
                for (i in 1..3) horizontal(h * i / 4)
                rows(h / 4) { y -> horizontal(y - h / 5) }
                horizontal(h * .8f)
            }
            MUSIC -> {
                // A4보다 긴 화면 맞춤 종이에서는 오선을 늘리지 않고 A4 간격으로 더 그린다.
                val unit = if (w == PAGE_WIDTH) minOf(h, PAGE_HEIGHT) else h
                rows(unit / 11) { y -> if (y + unit / 35 < h) for (i in -2..2) horizontal(y + i * unit / 70) }
            }
            TODO -> rows(42f) { y ->
                line(40f, y, w, y)
                line(12f, y, 26f, y)
                line(12f, y - 14, 26f, y - 14)
                for (x in listOf(12f, 26f)) line(x, y - 14, x, y)
            }
            else -> {
                when (this) {
                    WORDS -> vertical(w * .4f)
                    STUDY -> for (i in 1..7) vertical(w * (i + 2) / 10)
                    DAY -> vertical(w * .16f)
                    else -> Unit
                }
                rows(if (this == DAY) h / 24 else LINE, ::horizontal)
            }
        }
    }
}

private const val SES_TOP = 45.36f
