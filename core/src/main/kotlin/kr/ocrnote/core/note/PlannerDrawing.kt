package kr.ocrnote.core.note

import kr.ocrnote.core.note.PaperSets.CENTER
import kr.ocrnote.core.note.PaperSets.Drawing
import kr.ocrnote.core.note.PaperSets.INK
import kr.ocrnote.core.note.PaperSets.MUTED
import kr.ocrnote.core.note.PaperSets.RECORDS
import kr.ocrnote.core.note.PaperSets.RIGHT
import kr.ocrnote.core.note.PaperSets.RULE
import java.time.LocalDate

/** 연간 플래너의 쪽 그림. 쪽 종류와 날짜만 받아 그때그때 계산한다. */
internal object PlannerDrawing {
    private class Plan(val year: Int, val monday: Boolean, val theme: PlannerTheme, val a: Int, val b: Int)

    private const val NAV = 30f

    fun page(d: Drawing, s: PageSpec) {
        val plan = Plan(s.int("y", 2027), s.int("f", 1) == 1, PlannerTheme.entries.getOrElse(s.int("t")) { PlannerTheme.BLUE },
            s.int("a", 1), s.int("b", 12))
        nav(d, plan, s.page)
        val p = s.page
        when {
            p == "idx" -> index(d, plan)
            p == "cal" -> yearCalendar(d, plan)
            p.startsWith("m") -> month(d, plan, p.drop(1).toInt())
            p.startsWith("w") -> week(d, plan, p.drop(1).toInt())
            p.startsWith("d") -> day(d, plan, LocalDate.parse(p.drop(1)))
            p.startsWith("r-") -> record(d, plan, p.drop(2))
        }
    }

    /** 모든 쪽 위의 탐색 줄: 색인 + 1~12월. */
    private fun nav(d: Drawing, p: Plan, page: String) {
        val m = 14f
        val gap = 3f
        val bw = (d.w - 2 * m - 12 * gap) / 13
        d.button("색인", m, 8f, bw, 20f, "idx", p.theme.main, 0xFFFFFFFF.toInt(), 9f)
        for (i in 1..12) {
            val on = i in p.a..p.b
            val here = page == "m$i"
            d.button("$i", m + (bw + gap) * i, 8f, bw, 20f, if (on) "m$i" else null,
                if (here) p.theme.main else if (on) p.theme.soft else p.theme.faint,
                if (here) 0xFFFFFFFF.toInt() else if (on) INK else RULE, 9f)
        }
    }

    private fun title(d: Drawing, p: Plan, text: String, sub: String? = null) {
        d.label(text, 20f, NAV + 40f, 24f, INK)
        if (sub != null) d.label(sub, d.w - 20f, NAV + 40f, 12f, MUTED, RIGHT)
        d.pen.line(20f, NAV + 50f, d.w - 20f, NAV + 50f, 1.4f, p.theme.main)
    }

    private fun index(d: Drawing, p: Plan) {
        val w = d.w
        title(d, p, "${p.year} 플래너", "바로가기")
        var y = NAV + 74f
        fun heading(text: String) { d.label(text, 20f, y + 12f, 12f, p.theme.main); y += 20f }
        heading("달력")
        d.button("연간 달력", 20f, y, 110f, 26f, "cal", p.theme.soft)
        d.button("연간 목표", 136f, y, 110f, 26f, "r-goal", p.theme.soft)
        y += 40f
        heading("월간")
        val cw = (w - 40f - 5 * 4f) / 6
        for (m in 1..12) {
            val x = 20f + ((m - 1) % 6) * (cw + 4f)
            val yy = y + ((m - 1) / 6) * 30f
            d.button("${m}월", x, yy, cw, 24f, if (m in p.a..p.b) "m$m" else null,
                if (m in p.a..p.b) p.theme.soft else p.theme.faint, if (m in p.a..p.b) INK else RULE)
        }
        y += 70f
        heading("주간")
        val first = PaperSets.weekNumber(LocalDate.of(p.year, p.a, 1), p.monday)
        val last = PaperSets.weekNumber(LocalDate.of(p.year, p.b, 1).let { it.withDayOfMonth(it.lengthOfMonth()) }, p.monday)
        val perRow = 14
        val ww = (w - 40f - (perRow - 1) * 3f) / perRow
        for (k in first..last) {
            val i = k - first
            d.button("$k", 20f + (i % perRow) * (ww + 3f), y + (i / perRow) * 24f, ww, 20f, "w$k", p.theme.faint, INK, 8f)
        }
        y += ((last - first) / perRow + 1) * 24f + 14f
        heading("일간 (각 달 1일)")
        for (m in p.a..p.b) {
            val x = 20f + ((m - p.a) % 6) * (cw + 4f)
            val yy = y + ((m - p.a) / 6) * 30f
            d.button("${m}/1", x, yy, cw, 24f, "d${LocalDate.of(p.year, m, 1)}", p.theme.faint, INK, 10f)
        }
        y += if (p.b - p.a >= 6) 74f else 44f
        heading("기록")
        val rw = (w - 40f - 3 * 6f) / 4
        RECORDS.forEachIndexed { i, (key, name) ->
            d.button(name, 20f + (i % 4) * (rw + 6f), y + (i / 4) * 32f, rw, 26f, "r-$key", p.theme.soft, INK, 10f)
        }
    }

    private fun miniMonth(d: Drawing, p: Plan, month: Int, x: Float, y: Float, w: Float, link: Boolean) {
        val cell = w / 7
        val names = PaperSets.dayNames(p.monday)
        d.button("${month}월", x, y, w, 18f, if (link && month in p.a..p.b) "m$month" else null,
            if (month in p.a..p.b) p.theme.soft else p.theme.faint, if (month in p.a..p.b) INK else MUTED, 10f)
        names.forEachIndexed { i, n -> d.label(n, x + cell * i + cell / 2, y + 30f, 7f, MUTED, CENTER) }
        val grid = PaperSets.monthGrid(p.year, month, p.monday)
        for (i in 0 until 42) {
            val date = grid[i]
            if (date.monthValue != month) continue
            val cx = x + (i % 7) * cell
            val cy = y + 34f + (i / 7) * (cell * .8f)
            d.label("${date.dayOfMonth}", cx + cell / 2, cy + cell * .55f, 8f, if (date.dayOfWeek.value == 7) p.theme.main else INK, CENTER)
            if (link && !date.isBefore(LocalDate.of(p.year, p.a, 1)) &&
                !date.isAfter(LocalDate.of(p.year, p.b, 1).let { it.withDayOfMonth(it.lengthOfMonth()) })) {
                d.link(cx, cy, cell, cell * .8f, "d$date")
            }
        }
    }

    private fun yearCalendar(d: Drawing, p: Plan) {
        title(d, p, "${p.year} 연간 달력")
        val cols = 3
        val gap = 14f
        val cw = (d.w - 40f - gap * (cols - 1)) / cols
        val ch = (d.h - NAV - 70f - 14f - 3 * gap) / 4
        for (m in 1..12) {
            miniMonth(d, p, m, 20f + ((m - 1) % cols) * (cw + gap), NAV + 64f + ((m - 1) / cols) * (ch + gap), cw, true)
        }
    }

    private fun month(d: Drawing, p: Plan, month: Int) {
        val w = d.w
        title(d, p, "${p.year}년 ${month}월")
        val left = 20f
        val weekCol = 28f
        val cell = (w - 2 * left - weekCol) / 7
        val top = NAV + 66f
        val rowH = (d.h - top - 200f) / 6
        PaperSets.dayNames(p.monday).forEachIndexed { i, n ->
            d.button(n, left + weekCol + i * cell, top, cell - 2f, 18f, null, p.theme.soft, INK, 10f)
        }
        d.label("주", left + weekCol / 2, top + 13f, 9f, MUTED, CENTER)
        val grid = PaperSets.monthGrid(p.year, month, p.monday)
        val rangeStart = LocalDate.of(p.year, p.a, 1)
        val rangeEnd = LocalDate.of(p.year, p.b, 1).let { it.withDayOfMonth(it.lengthOfMonth()) }
        for (row in 0 until 6) {
            val y = top + 22f + row * rowH
            val rowStart = grid[row * 7]
            val week = PaperSets.weekNumber(rowStart, p.monday, p.year)
            d.label("$week", left + weekCol / 2, y + 14f, 9f, p.theme.main, CENTER)
            if (!rowStart.plusDays(6).isBefore(rangeStart) && !rowStart.isAfter(rangeEnd)) d.link(left, y, weekCol, 20f, "w$week")
            for (col in 0 until 7) {
                val date = grid[row * 7 + col]
                val x = left + weekCol + col * cell
                d.box(x, y, cell - 2f, rowH - 2f, RULE)
                val inMonth = date.monthValue == month
                d.label("${date.dayOfMonth}", x + 4f, y + 12f, 9f, if (inMonth) INK else RULE)
                if (!date.isBefore(rangeStart) && !date.isAfter(rangeEnd)) d.link(x, y, cell - 2f, rowH - 2f, "d$date")
            }
        }
        val by = d.h - 186f
        val half = (w - 2 * left - 10f) / 2
        listOf("이번 달 목표", "돌아보기").forEachIndexed { i, name ->
            val x = left + i * (half + 10f)
            d.pen.fill(x, by, half, 20f, p.theme.soft)
            d.label(name, x + 8f, by + 14f, 10f, INK)
            d.box(x, by, half, 168f, p.theme.soft)
            var y = by + 44f
            while (y < by + 164f) { d.pen.line(x + 6f, y, x + half - 6f, y, .4f, RULE); y += 22f }
        }
    }

    private fun week(d: Drawing, p: Plan, number: Int) {
        val w = d.w
        val start = PaperSets.weekStart(LocalDate.of(p.year, 1, 1), p.monday).plusDays((number - 1) * 7L)
        val end = start.plusDays(6)
        title(d, p, "${p.year} 제 ${number}주", "${start.monthValue}/${start.dayOfMonth} ~ ${end.monthValue}/${end.dayOfMonth}")
        val left = 20f
        val hours = 24 - 6
        val timeW = 26f
        val tableW = (w - 2 * left) * .64f
        val col = (tableW - timeW) / 7
        val top = NAV + 66f
        val rowH = (d.h - top - 24f) / (hours + 1)
        val rangeStart = LocalDate.of(p.year, p.a, 1)
        val rangeEnd = LocalDate.of(p.year, p.b, 1).let { it.withDayOfMonth(it.lengthOfMonth()) }
        for (i in 0 until 7) {
            val date = start.plusDays(i.toLong())
            val x = left + timeW + i * col
            val linked = !date.isBefore(rangeStart) && !date.isAfter(rangeEnd)
            d.button("${PaperSets.dayName(date)} ${date.dayOfMonth}", x, top, col - 2f, rowH, if (linked) "d$date" else null,
                p.theme.soft, INK, 8f)
        }
        for (hour in 0 until hours) {
            val y = top + rowH * (hour + 1)
            d.label("${6 + hour}", left + timeW - 4f, y + rowH * .7f, 8f, MUTED, RIGHT)
            d.pen.line(left + timeW, y, left + tableW, y, .4f, RULE)
        }
        for (i in 0..7) d.pen.line(left + timeW + i * col, top + rowH, left + timeW + i * col, top + rowH * (hours + 1), .4f, RULE)
        sideBoxes(d, p, left + tableW + 12f, top, w - left - (left + tableW + 12f), d.h - top - 24f)
    }

    /** 할 일(체크 칸)과 메모 칸. */
    private fun sideBoxes(d: Drawing, p: Plan, x: Float, top: Float, bw: Float, bh: Float) {
        val todoH = bh * .55f
        d.pen.fill(x, top, bw, 20f, p.theme.soft)
        d.label("할 일", x + 8f, top + 14f, 10f, INK)
        var y = top + 40f
        while (y < top + todoH) {
            d.box(x + 4f, y - 11f, 10f, 10f, p.theme.main, .6f)
            d.pen.line(x + 20f, y, x + bw, y, .4f, RULE)
            y += 24f
        }
        val memoTop = top + todoH + 10f
        d.pen.fill(x, memoTop, bw, 20f, p.theme.soft)
        d.label("메모", x + 8f, memoTop + 14f, 10f, INK)
        y = memoTop + 40f
        while (y < top + bh) { d.pen.line(x, y, x + bw, y, .4f, RULE); y += 24f }
    }

    private fun day(d: Drawing, p: Plan, date: LocalDate) {
        val w = d.w
        title(d, p, "${date.monthValue}월 ${date.dayOfMonth}일 ${PaperSets.dayName(date)}요일", "${date.year}")
        val left = 20f
        val top = NAV + 62f
        val week = PaperSets.weekNumber(date, p.monday)
        d.button("주간", w - 20f - 150f, NAV + 58f - 36f, 46f, 18f, "w$week", p.theme.soft, INK, 9f)
        d.button("월간", w - 20f - 98f, NAV + 58f - 36f, 46f, 18f, "m${date.monthValue}", p.theme.soft, INK, 9f)
        val tableW = (w - 2 * left) * .56f
        val hours = 24 - 5
        val rowH = (d.h - top - 24f) / hours
        for (hour in 0 until hours) {
            val y = top + rowH * hour
            d.label("${5 + hour}", left + 20f, y + rowH * .7f, 9f, MUTED, RIGHT)
            d.pen.line(left + 26f, y + rowH, left + tableW, y + rowH, .4f, RULE)
        }
        d.pen.line(left + 26f, top, left + 26f, top + rowH * hours, .6f, p.theme.main)
        sideBoxes(d, p, left + tableW + 12f, top, w - left - (left + tableW + 12f), d.h - top - 24f)
    }

    private fun record(d: Drawing, p: Plan, key: String) {
        val name = RECORDS.first { it.first == key }.second
        title(d, p, name, "${p.year}")
        val left = 20f
        val top = NAV + 66f
        val bw = d.w - 2 * left
        val bottom = d.h - 24f
        fun rows(count: Int, from: Float = top, to: Float = bottom) {
            val step = (to - from) / count
            for (i in 0..count) d.pen.line(left, from + i * step, left + bw, from + i * step, .4f, RULE)
        }
        fun columns(heads: List<String>, widths: List<Float>, rowCount: Int, header: Float = 22f) {
            val total = widths.sum()
            var x = left
            d.pen.fill(left, top, bw, header, p.theme.soft)
            heads.forEachIndexed { i, head ->
                val cw = bw * widths[i] / total
                d.label(head, x + cw / 2, top + 15f, 9f, INK, CENTER)
                if (i > 0) d.pen.line(x, top, x, bottom, .4f, RULE)
                x += cw
            }
            rows(rowCount, top + header)
            d.pen.line(left, top + header, left + bw, top + header, .8f, p.theme.main)
        }
        when (key) {
            "goal" -> {
                for (i in 0 until 3) {
                    val y = top + i * (bottom - top) / 3
                    d.box(left, y, bw, (bottom - top) / 3 - 10f, p.theme.soft)
                    d.label(listOf("올해의 큰 목표", "나누어 할 일", "다짐")[i], left + 10f, y + 18f, 11f, p.theme.main)
                }
            }
            "retro" -> {
                val ys = listOf("잘한 일", "아쉬운 일", "배운 것", "내년에는")
                ys.forEachIndexed { i, text ->
                    val y = top + i * (bottom - top) / 4
                    d.label(text, left + 4f, y + 14f, 11f, p.theme.main)
                    var line = y + 36f
                    while (line < y + (bottom - top) / 4 - 6f) { d.pen.line(left, line, left + bw, line, .4f, RULE); line += 22f }
                }
            }
            "habit" -> {
                val head = 22f
                val cols = 10
                val nameW = 90f
                val step = (bw - nameW) / cols
                val rowH = (bottom - top - head) / 31
                d.pen.fill(left, top, bw, head, p.theme.soft)
                d.label("날짜", left + 22f, top + 15f, 9f, INK, CENTER)
                for (c in 0 until cols) d.pen.line(left + nameW + c * step, top, left + nameW + c * step, bottom, .4f, RULE)
                for (r in 0 until 31) {
                    val y = top + head + r * rowH
                    d.label("${r + 1}", left + 22f, y + rowH * .72f, 8f, MUTED, CENTER)
                    d.pen.line(left, y, left + bw, y, .4f, RULE)
                }
                d.pen.line(left, bottom, left + bw, bottom, .4f, RULE)
                d.label("습관", left + nameW + step * cols / 2, top + 15f, 9f, INK, CENTER)
            }
            "books" -> columns(listOf("번호", "제목", "지은이", "읽은 날", "별점"), listOf(1f, 4f, 2.5f, 2f, 1.5f), 20)
            "movies" -> columns(listOf("번호", "제목", "본 날", "어디서", "별점"), listOf(1f, 4f, 2f, 2f, 1.5f), 20)
            "money" -> columns(listOf("날짜", "내용", "수입", "지출", "남은 돈"), listOf(1.5f, 4f, 2f, 2f, 2f), 24)
            "bucket" -> {
                val count = 20
                val step = (bottom - top) / count
                for (i in 0 until count) {
                    val y = top + i * step
                    d.box(left + 2f, y + step * .3f, 12f, 12f, p.theme.main, .7f)
                    d.pen.line(left + 24f, y + step, left + bw, y + step, .4f, RULE)
                }
            }
            else -> {
                var y = top
                while (y < bottom) { d.pen.line(left, y, left + bw, y, .4f, RULE); y += 26f }
            }
        }
    }
}
