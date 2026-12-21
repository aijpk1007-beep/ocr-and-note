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

/** 플래너 색 테마. main=짙은 글자·강조 바탕, accent=차분한 포인트, soft·faint=칸 바탕, paper=쪽 바탕, line=표 선. */
enum class PlannerTheme(val label: String, val main: Int, val accent: Int, val soft: Int, val faint: Int, val paper: Int, val line: Int) {
    BLUE("블루-핑크", 0xFF2F4A6D.toInt(), 0xFFB9777A.toInt(), 0xFFE2D2D1.toInt(), 0xFFF5EDEB.toInt(), 0xFFEEE4E2.toInt(), 0xFFD8C6C6.toInt()),
    LAVENDER("라벤더-네이비", 0xFF2E3A66.toInt(), 0xFF8E7CC3.toInt(), 0xFFDCD5EC.toInt(), 0xFFF0ECF7.toInt(), 0xFFECE9F3.toInt(), 0xFFD0C9E2.toInt()),
    MINT("민트-그레이", 0xFF45565C.toInt(), 0xFF5FA894.toInt(), 0xFFD2E5DE.toInt(), 0xFFEAF3EF.toInt(), 0xFFE7EEEB.toInt(), 0xFFC6D5CF.toInt());
}

/** 세이에스 코넬의 색 테마. 종이는 같은 미색이고 줄 색만 다르다. */
enum class CornellTheme(val label: String, val thick: Int, val thin: Int, val mark: Int) {
    WATER("물빛", 0xFF8FB7E3.toInt(), 0xFFCFE0F2.toInt(), 0xFFD9534F.toInt()),
    GRASS("풀빛", 0xFF9CCFB8.toInt(), 0xFFD8EDE3.toInt(), 0xFF4FA57F.toInt());
}

/** 리걸 패드 종이 색. */
enum class LegalPaper(val label: String, val paper: Int, val rule: Int, val margin: Int) {
    PLATINUM("미색", 0xFFF8F3EC.toInt(), 0xFFDDD5C8.toInt(), 0xFFE9B7BE.toInt()),
    WHITE("흰색", 0xFFFFFFFF.toInt(), 0xFFD9DEE4.toInt(), 0xFFEBB9C0.toInt()),
    YELLOW("연노랑", 0xFFFFF7C9.toInt(), 0xFFD9CC8A.toInt(), 0xFFE79A9A.toInt());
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
    val cornell: CornellTheme = CornellTheme.WATER,
    val korean: Boolean = false, // 코넬: 머리글을 장·제목·날짜로
    val legalPaper: LegalPaper = LegalPaper.PLATINUM,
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
            val look = mapOf("k" to "${o.cornell.ordinal}", "h" to if (o.korean) "1" else "0")
            add(PageSpec(SetKind.CORNELL, "toc", mapOf("n" to "$n") + look))
            for (c in 1..n) {
                add(PageSpec(SetKind.CORNELL, "c$c", mapOf("n" to "$n", "c" to "$c") + look))
                add(PageSpec(SetKind.CORNELL, "c${c}b", mapOf("n" to "$n", "c" to "$c") + look))
            }
        }
        SetKind.LEGAL -> buildList {
            val n = o.count.coerceIn(1, TABS)
            for (s in 1..n) for (p in 0 until o.perSection.coerceIn(1, 50)) {
                add(PageSpec(SetKind.LEGAL, if (p == 0) "s$s" else "s${s}p$p", mapOf("n" to "$n", "s" to "$s", "lp" to "${o.legalPaper.ordinal}")))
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
    /** 글자 모양 표시. align 값에 더해 보낸다(고정폭 글자 / 세리프 글자). 정렬은 `align and 3`. */
    const val MONO = 4
    const val SERIF = 8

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
        /** 양 끝이 둥근 알약 모양 칸. 작은 칸에서 둥글게 보이도록 끝을 몇 겹으로 깎는다. */
        fun pill(x: Float, y: Float, bw: Float, bh: Float, argb: Int) {
            val r = bh / 2
            if (bw < bh * 1.5f) { pen.fill(x, y, bw, bh, argb); return }
            pen.fill(x + r, y, bw - 2 * r, bh, argb)
            pen.fill(x + r * .45f, y + bh * .08f, r * .55f, bh * .84f, argb)
            pen.fill(x + r * .15f, y + bh * .22f, r * .3f, bh * .56f, argb)
            pen.fill(x + bw - r, y + bh * .08f, r * .55f, bh * .84f, argb)
            pen.fill(x + bw - r * .45f, y + bh * .22f, r * .3f, bh * .56f, argb)
        }
        /** 글자를 가운데에 둔 눌러지는 칸. */
        fun button(text: String, x: Float, y: Float, bw: Float, bh: Float, target: String?, fill: Int, ink: Int = INK, size: Float = 11f,
                   round: Boolean = false) {
            if (round) pill(x, y, bw, bh, fill) else pen.fill(x, y, bw, bh, fill)
            label(text, x + bw / 2, y + bh / 2 + size * .35f, size, ink, CENTER)
            if (target != null) link(x, y, bw, bh, target)
        }
    }

    /** 쪽 하나를 그리고, 누르면 이동하는 자리 목록을 돌려준다. 문자열 정보만으로 계산한다. */
    fun draw(spec: PageSpec, w: Float, h: Float, pen: Pen): List<Hotspot> {
        val d = Drawing(pen, w, h)
        pen.fill(0f, 0f, w, h, paperOf(spec))
        when (spec.kind) {
            SetKind.CORNELL -> cornell(d, spec)
            SetKind.LEGAL -> legal(d, spec)
            SetKind.PLANNER -> PlannerDrawing.page(d, spec)
        }
        return d.hotspots
    }

    /** 쪽 바탕색. 서식 세트는 쪽마다 정해진 종이 색을 쓴다. */
    fun paperOf(spec: PageSpec): Int = when (spec.kind) {
        SetKind.CORNELL -> 0xFFFBFAF6.toInt()
        SetKind.LEGAL -> LegalPaper.entries.getOrElse(spec.int("lp")) { LegalPaper.PLATINUM }.paper
        SetKind.PLANNER -> PlannerTheme.entries.getOrElse(spec.int("t")) { PlannerTheme.BLUE }.paper
    }

    // 세이에스 줄: 굵은 가로줄 8mm(22.7점) 사이에 가는 줄 3개.
    const val SES_STEP = 22.68f

    fun ses(w: Float, top: Float, bottom: Float, left: Float, thick: Int = BLUE_RULE, thin: Int = BLUE_THIN,
            d: (Float, Float, Float, Float, Float, Int) -> Unit) {
        var y = top
        var i = 0
        while (y <= bottom + .1f) {
            d(left, y, w, y, if (i % 4 == 0) 1f else .55f, if (i % 4 == 0) thick else thin)
            y += SES_STEP / 4
            i++
        }
    }

    fun sesVertical(top: Float, bottom: Float, left: Float, right: Float, color: Int = BLUE_THIN,
                    d: (Float, Float, Float, Float, Float, Int) -> Unit) {
        var x = left
        while (x <= right + .1f) {
            d(x, top, x, bottom, .45f, color)
            x += SES_STEP
        }
    }

    private fun cornell(d: Drawing, s: PageSpec) {
        val w = d.w
        val h = d.h
        val m = w * .06f
        val t = CornellTheme.entries.getOrElse(s.int("k")) { CornellTheme.WATER }
        val ko = s.int("h") == 1
        if (s.page == "toc") {
            d.label(if (ko) "목차" else "CONTENTS", m, 52f, 17f, t.mark, MONO)
            val n = s.int("n", 10)
            val cols = 2
            val top = 76f
            ses(w - m, top, h - m, m, t.thick, t.thin, d.pen.line)
            val cell = (h - top - m) / (CHAPTER_CELLS / cols)
            val cw = (w - 2 * m) / cols
            for (c in 1..CHAPTER_CELLS) {
                val col = (c - 1) / (CHAPTER_CELLS / cols)
                val row = (c - 1) % (CHAPTER_CELLS / cols)
                val x = m + col * cw
                val y = top + row * cell
                val active = c <= n
                d.pen.line(x, y + cell, x + cw - 8f, y + cell, 1.1f, if (active) t.thick else t.thin)
                val no = if (c < 10) "0$c" else "$c"
                d.label(if (ko) "${c}장" else "ch.$no", x + 6f, y + cell * .62f, 13f, if (active) t.mark else t.thin, MONO)
                if (active) d.link(x, y, cw - 8f, cell, "c$c")
            }
            return
        }
        val titled = !s.page.endsWith("b")
        val top = if (titled) 78f else 56f
        val summary = w * .26f
        val bottom = h - m
        if (titled) {
            val mono = 0xFF6F6A60.toInt()
            val dateW = w * .27f
            val ch = if (ko) "장" else "ch."
            val ti = if (ko) "제목" else "Title"
            val da = if (ko) "날짜" else "date"
            d.label(ch, m, 58f, 9f, mono, MONO)
            d.pen.line(m + 20f, 60f, m + 56f, 60f, .5f, mono)
            d.label(ti, m + 70f, 58f, 9f, mono, MONO)
            d.pen.line(m + 70f + (if (ko) 20f else 28f), 60f, w - m - dateW - 10f, 60f, .5f, mono)
            d.label(da, w - m - dateW, 58f, 9f, mono, MONO)
            d.pen.line(w - m - dateW + (if (ko) 20f else 26f), 60f, w - m - 8f, 60f, .5f, mono)
            d.label("/", w - m - 4f, 58f, 9f, mono, MONO)
        }
        // 목차로 가는 둥근 알약 버튼(옅은 그림자)
        d.pill(m + .5f, 14.8f, 54f, 20f, 0xFFE6E3DC.toInt())
        d.button("목차로", m, 14f, 54f, 20f, "toc", 0xFFFFFFFF.toInt(), 0xFF5C5A55.toInt(), 10f, round = true)
        ses(w - m, top, bottom, summary, t.thick, t.thin, d.pen.line)
        sesVertical(top, bottom, summary + SES_STEP, w - m, t.thin, d.pen.line)
        d.pen.line(summary, top, summary, bottom, .8f, t.mark)
        d.pen.line(summary + 3f, top, summary + 3f, bottom, .8f, t.mark)
        d.label("요약", m, top + 14f, 11f, t.mark)
        d.pen.line(m, top + 22f, summary - 10f, top + 22f, .5f, t.thick)
    }

    private fun legal(d: Drawing, s: PageSpec) {
        val w = d.w
        val h = d.h
        val p = LegalPaper.entries.getOrElse(s.int("lp")) { LegalPaper.PLATINUM }
        val margin = w * .13f
        val n = s.int("n", 12)
        var y = 80f
        while (y < h - 34f) {
            d.pen.line(0f, y, w - 18f, y, .5f, p.rule)
            y += 26f
        }
        d.pen.line(margin, 0f, margin, h, .7f, p.margin)
        d.pen.line(margin + 3f, 0f, margin + 3f, h, .7f, p.margin)
        val section = s.int("s", 1)
        val inSection = s.page.substringAfter('p', "0").toIntOrNull()?.plus(1) ?: 1
        d.label("$section-$inSection", w - 26f, h - 16f, 8f, MUTED, RIGHT)
        val tab = (h - 80f) / TABS
        for (i in 1..n.coerceAtMost(TABS)) {
            val ty = 40f + (i - 1) * tab
            d.label("$i", w - 9f, ty + tab / 2 + 3f, 8f, if (i == section) INK else MUTED, CENTER)
            d.link(w - 18f, ty, 18f, tab, "s$i")
        }
    }
}
