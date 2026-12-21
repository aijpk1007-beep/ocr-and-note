package kr.ocrnote.core.note

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 여러 쪽짜리 서식(공책 세트). 쪽에는 종류와 날짜 같은 작은 정보(`PageSpec`)만 저장하고,
 * 그림과 바로가기 자리는 그릴 때 계산한다. 모든 그림은 선·칸·글자로 새로 그린 것이다.
 */
enum class SetKind(val code: String, val label: String, val category: String) {
    CORNELL("ses", "세이에스 코넬", "공부"),
    LEGAL("legal", "리걸 패드", "쓰기"),
    PLANNER("plan", "연간 플래너", "계획");

    companion object { fun of(code: String) = entries.firstOrNull { it.code == code } }
}

/** 쪽 하나의 정보. `page`는 같은 공책 안에서 바로가기가 찾는 이름이다. */
data class PageSpec(val kind: SetKind, val page: String, val args: Map<String, String> = emptyMap()) {
    fun encode() = (listOf(kind.code, page) + args.map { "${it.key}=${it.value}" }).joinToString(";")
    fun int(key: String, default: Int = 0) = args[key]?.toIntOrNull() ?: default

    /** "이 장에 쪽 더하기"로 만든 복제 쪽은 바로가기의 대상이 되지 않는다. */
    val copy get() = args["x"] == "1"

    companion object {
        fun parse(text: String?): PageSpec? {
            val parts = text?.split(';') ?: return null
            if (parts.size < 2) return null
            val kind = SetKind.of(parts[0]) ?: return null
            val args = parts.drop(2).mapNotNull { part ->
                part.indexOf('=').takeIf { it > 0 }?.let { part.substring(0, it) to part.substring(it + 1) }
            }.toMap()
            return PageSpec(kind, parts[1], args)
        }
    }
}

/** 쪽 위의 눌러서 이동하는 자리. 좌표는 쪽 좌표(점)이고 `target`은 PageSpec.page 이름이다. */
data class Hotspot(val x: Float, val y: Float, val w: Float, val h: Float, val target: String) {
    fun contains(px: Float, py: Float) = px >= x && px <= x + w && py >= y && py <= y + h
}

/** 대상 이름에 해당하는 쪽의 위치. 복제 쪽은 건너뛴다. 쪽을 더하거나 지우거나 옮겨도 이름으로 찾으므로 맞게 유지된다. */
fun resolveTarget(target: String, specs: List<PageSpec?>): Int? {
    val index = specs.indexOfFirst { it != null && it.page == target && !it.copy }
    return index.takeIf { it >= 0 }
}

enum class PlannerTheme(val label: String, val main: Int, val soft: Int, val faint: Int) {
    BLUE("밝은 파랑", 0xFF3B7BF6.toInt(), 0xFFDCE9FF.toInt(), 0xFFF2F6FF.toInt()),
    PINK("핑크", 0xFFE8639A.toInt(), 0xFFFFE0EC.toInt(), 0xFFFFF4F8.toInt()),
    MINT("민트", 0xFF2FAF92.toInt(), 0xFFD6F5EC.toInt(), 0xFFF0FBF8.toInt());
}

data class SetOptions(
    val kind: SetKind,
    val count: Int = 10,         // 코넬: 장 수 / 리걸: 구역 수
    val perSection: Int = 4,     // 리걸: 구역당 쪽 수
    val year: Int = 2027,
    val mondayStart: Boolean = true,
    val theme: PlannerTheme = PlannerTheme.BLUE,
    val firstMonth: Int = 1,     // 플래너: 시작 달
    val months: Int = 12,        // 플래너: 12 또는 3
)

object PaperSets {
    val CHAPTER_CHOICES = listOf(5, 10, 20)
    const val CHAPTER_CELLS = 20
    const val TABS = 12
    val RECORDS = listOf("goal" to "연간 목표", "retro" to "연간 돌아보기", "habit" to "습관 기록표",
        "books" to "독서 목록", "movies" to "영화·드라마", "money" to "가계부", "bucket" to "버킷 리스트", "memo" to "자유 메모")

    /** 처음 만들 때 필요한 쪽 정보 목록. 쪽 수가 수백 장이어도 문자열 목록뿐이라 가볍다. */
    fun plan(o: SetOptions): List<PageSpec> = when (o.kind) {
        SetKind.CORNELL -> buildList {
            val n = o.count.coerceIn(1, CHAPTER_CELLS)
            add(PageSpec(SetKind.CORNELL, "toc", mapOf("n" to "$n")))
            for (c in 1..n) {
                add(PageSpec(SetKind.CORNELL, "c$c", mapOf("n" to "$n", "c" to "$c")))
                add(PageSpec(SetKind.CORNELL, "c${c}b", mapOf("n" to "$n", "c" to "$c")))
            }
        }
        SetKind.LEGAL -> buildList {
            val n = o.count.coerceIn(1, TABS)
            for (s in 1..n) for (p in 0 until o.perSection.coerceIn(1, 50)) {
                add(PageSpec(SetKind.LEGAL, if (p == 0) "s$s" else "s${s}p$p", mapOf("n" to "$n", "s" to "$s")))
            }
        }
        SetKind.PLANNER -> planner(o)
    }

    private fun base(o: SetOptions) = mapOf("y" to "${o.year}", "f" to if (o.mondayStart) "1" else "0",
        "t" to "${o.theme.ordinal}", "a" to "${firstMonth(o)}", "b" to "${lastMonth(o)}")
    private fun firstMonth(o: SetOptions) = if (o.months >= 12) 1 else o.firstMonth.coerceIn(1, 10)
    private fun lastMonth(o: SetOptions) = if (o.months >= 12) 12 else firstMonth(o) + 2

    private fun planner(o: SetOptions): List<PageSpec> {
        val args = base(o)
        val a = firstMonth(o)
        val b = lastMonth(o)
        val first = LocalDate.of(o.year, a, 1)
        val last = LocalDate.of(o.year, b, 1).let { it.withDayOfMonth(it.lengthOfMonth()) }
        fun spec(page: String, extra: Map<String, String> = emptyMap()) = PageSpec(SetKind.PLANNER, page, args + extra)
        return buildList {
            add(spec("idx"))
            add(spec("cal"))
            for (m in a..b) add(spec("m$m"))
            val firstWeek = weekNumber(first, o.mondayStart)
            val lastWeek = weekNumber(last, o.mondayStart)
            for (w in firstWeek..lastWeek) add(spec("w$w"))
            var day = first
            while (!day.isAfter(last)) {
                add(spec("d$day"))
                day = day.plusDays(1)
            }
            for ((key, _) in RECORDS) add(spec("r-$key"))
        }
    }

    /** 그 해 1월 1일이 든 주가 1주. */
    fun weekNumber(date: LocalDate, mondayStart: Boolean, year: Int = date.year): Int {
        val start = weekStart(LocalDate.of(year, 1, 1), mondayStart)
        return (ChronoUnit.DAYS.between(start, date) / 7).toInt() + 1
    }

    fun weekStart(date: LocalDate, mondayStart: Boolean): LocalDate {
        val back = if (mondayStart) date.dayOfWeek.value - 1 else date.dayOfWeek.value % 7
        return date.minusDays(back.toLong())
    }

    /** 한 달 달력 칸(6줄×7칸). 이전·다음 달 날짜도 채운다. 첫 칸은 월요일 또는 일요일. */
    fun monthGrid(year: Int, month: Int, mondayStart: Boolean): List<LocalDate> {
        val start = weekStart(LocalDate.of(year, month, 1), mondayStart)
        return List(42) { start.plusDays(it.toLong()) }
    }

    fun dayNames(mondayStart: Boolean) =
        (if (mondayStart) listOf("월", "화", "수", "목", "금", "토", "일") else listOf("일", "월", "화", "수", "목", "금", "토"))

    fun dayName(date: LocalDate) = dayNames(true)[date.dayOfWeek.value - 1]

    /** 쪽 목록에서 보여줄 이름. */
    fun title(spec: PageSpec): String {
        val p = spec.page
        return when (spec.kind) {
            SetKind.CORNELL -> if (p == "toc") "목차" else "${spec.int("c", 1)}장" + if (p.endsWith("b")) " (뒷쪽)" else ""
            SetKind.LEGAL -> "${spec.int("s", 1)}구역" + if (p.contains('p')) " ${p.substringAfter('p').toIntOrNull()?.plus(1) ?: ""}쪽" else ""
            SetKind.PLANNER -> when {
                p == "idx" -> "색인"
                p == "cal" -> "연간 달력"
                p.startsWith("m") -> "${p.drop(1)}월"
                p.startsWith("w") -> "${p.drop(1)}주"
                p.startsWith("d") -> p.drop(1)
                p.startsWith("r-") -> RECORDS.firstOrNull { it.first == p.drop(2) }?.second ?: p
                else -> p
            }
        }
    }

    /** 쪽 종류의 보여줄 쪽 수 안내. 예: "세트 · 42쪽" */
    fun badge(o: SetOptions) = "세트 · ${plan(o).size}쪽"

    // ---- 그리기와 바로가기 자리 ----

    /** 그림 도구. 색은 ARGB. 쪽 바탕 색은 따로 칠한다. */
    class Pen(
        val line: (x1: Float, y1: Float, x2: Float, y2: Float, width: Float, argb: Int) -> Unit,
        val fill: (x: Float, y: Float, w: Float, h: Float, argb: Int) -> Unit,
        val text: (text: String, x: Float, y: Float, size: Float, argb: Int, align: Int) -> Unit,
    )

    const val LEFT = 0
    const val CENTER = 1
    const val RIGHT = 2

    internal const val INK = 0xFF1F2430.toInt()
    internal const val MUTED = 0xFF6B7380.toInt()
    internal const val RULE = 0xFFDCE0E5.toInt()
    internal const val BLUE_RULE = 0xFFAFC4EA.toInt()
    internal const val BLUE_THIN = 0xFFD5E0F5.toInt()
    internal const val RED = 0xFFE5757B.toInt()

    class Drawing(val pen: Pen, val w: Float, val h: Float) {
        val hotspots = mutableListOf<Hotspot>()
        fun box(x: Float, y: Float, bw: Float, bh: Float, argb: Int, weight: Float = .7f) {
            pen.line(x, y, x + bw, y, weight, argb); pen.line(x, y + bh, x + bw, y + bh, weight, argb)
            pen.line(x, y, x, y + bh, weight, argb); pen.line(x + bw, y, x + bw, y + bh, weight, argb)
        }
        fun link(x: Float, y: Float, bw: Float, bh: Float, target: String) { hotspots.add(Hotspot(x, y, bw, bh, target)) }
        fun label(text: String, x: Float, y: Float, size: Float = 11f, argb: Int = INK, align: Int = LEFT) =
            pen.text(text, x, y, size, argb, align)
        /** 글자를 가운데에 둔 눌러지는 칸. */
        fun button(text: String, x: Float, y: Float, bw: Float, bh: Float, target: String?, fill: Int, ink: Int = INK, size: Float = 11f) {
            pen.fill(x, y, bw, bh, fill)
            label(text, x + bw / 2, y + bh / 2 + size * .35f, size, ink, CENTER)
            if (target != null) link(x, y, bw, bh, target)
        }
    }

    /** 쪽 하나를 그리고, 누르면 이동하는 자리 목록을 돌려준다. 문자열 정보만으로 계산한다. */
    fun draw(spec: PageSpec, w: Float, h: Float, pen: Pen): List<Hotspot> {
        val d = Drawing(pen, w, h)
        when (spec.kind) {
            SetKind.CORNELL -> cornell(d, spec)
            SetKind.LEGAL -> legal(d, spec)
            SetKind.PLANNER -> PlannerDrawing.page(d, spec)
        }
        return d.hotspots
    }

    // 세이에스 줄: 굵은 가로줄 8mm(22.7점) 사이에 가는 줄 3개.
    const val SES_STEP = 22.68f

    fun ses(w: Float, top: Float, bottom: Float, left: Float, d: (Float, Float, Float, Float, Float, Int) -> Unit) {
        var y = top
        var i = 0
        while (y <= bottom + .1f) {
            d(left, y, w, y, if (i % 4 == 0) .8f else .35f, if (i % 4 == 0) BLUE_RULE else BLUE_THIN)
            y += SES_STEP / 4
            i++
        }
    }

    fun sesVertical(top: Float, bottom: Float, left: Float, right: Float, d: (Float, Float, Float, Float, Float, Int) -> Unit) {
        var x = left
        while (x <= right + .1f) {
            d(x, top, x, bottom, .35f, BLUE_THIN)
            x += SES_STEP
        }
    }

    private fun cornell(d: Drawing, s: PageSpec) {
        val w = d.w
        val h = d.h
        val m = w * .06f
        if (s.page == "toc") {
            d.label("목차", m, 58f, 26f)
            val n = s.int("n", 10)
            val cols = 2
            val top = 90f
            val cell = (h - top - m) / (CHAPTER_CELLS / cols)
            val cw = (w - 2 * m) / cols
            for (c in 1..CHAPTER_CELLS) {
                val col = (c - 1) / (CHAPTER_CELLS / cols)
                val row = (c - 1) % (CHAPTER_CELLS / cols)
                val x = m + col * cw
                val y = top + row * cell
                val active = c <= n
                d.pen.line(x, y + cell, x + cw - 8f, y + cell, .7f, if (active) BLUE_RULE else RULE)
                d.label("$c", x + 6f, y + cell * .62f, 16f, if (active) 0xFF3B7BF6.toInt() else RULE)
                if (active) {
                    d.label("제 $c 장", x + 40f, y + cell * .62f, 11f, MUTED)
                    d.link(x, y, cw - 8f, cell, "c$c")
                }
            }
            return
        }
        val titled = !s.page.endsWith("b")
        val c = s.int("c", 1)
        val top = if (titled) 92f else 56f
        val summary = w * .26f
        val bottom = h - m
        if (titled) {
            d.label("제 $c 장", m, 52f, 14f, 0xFF3B7BF6.toInt())
            d.pen.line(m, 76f, w - m, 76f, 1f, INK)
        }
        d.button("목차로", w - m - 62f, 14f, 62f, 24f, "toc", 0xFFEAF1FF.toInt(), 0xFF3B7BF6.toInt(), 11f)
        ses(w - m, top, bottom, summary, d.pen.line)
        sesVertical(top, bottom, summary + SES_STEP, w - m, d.pen.line)
        d.pen.line(summary, top, summary, bottom, 1f, RED)
        d.label("요약", m, top + 14f, 11f, MUTED)
        d.pen.line(m, top + 22f, summary - 10f, top + 22f, .5f, RULE)
    }

    val LEGAL_INDEX = intArrayOf(
        0xFFF4A6A6.toInt(), 0xFFF7C28B.toInt(), 0xFFF2DC7A.toInt(), 0xFFB9E08F.toInt(), 0xFF8FD9B4.toInt(), 0xFF8ADAD9.toInt(),
        0xFF93C4F2.toInt(), 0xFFA9B3F2.toInt(), 0xFFC9A8F0.toInt(), 0xFFEBA6DC.toInt(), 0xFFF0A3BE.toInt(), 0xFFBDC3CC.toInt())

    private fun legal(d: Drawing, s: PageSpec) {
        val w = d.w
        val h = d.h
        val margin = w * .14f
        val n = s.int("n", 12)
        var y = 96f
        while (y < h - 28f) {
            d.pen.line(0f, y, w - 22f, y, .6f, 0xFF9FB3CF.toInt())
            y += 26f
        }
        d.pen.line(0f, 70f, w - 22f, 70f, 1f, RED)
        d.pen.line(margin, 0f, margin, h, .9f, RED)
        d.pen.line(margin + 4f, 0f, margin + 4f, h, .9f, RED)
        val tab = (h - 40f) / TABS
        for (i in 1..TABS) {
            val ty = 20f + (i - 1) * tab
            val on = i <= n
            d.pen.fill(w - 22f, ty + 1f, 22f, tab - 2f, if (on) LEGAL_INDEX[i - 1] else 0xFFEEF0F3.toInt())
            d.label("$i", w - 11f, ty + tab / 2 + 4f, 11f, if (on) INK else RULE, CENTER)
            if (on) d.link(w - 22f, ty, 22f, tab, "s$i")
        }
    }
}
