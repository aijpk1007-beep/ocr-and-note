package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.LocalDate

class PaperSetsTest {
    private val quiet = PaperSets.Pen({ _, _, _, _, _, _ -> }, { _, _, _, _, _ -> }, { _, _, _, _, _, _ -> })

    private fun planner(year: Int = 2027, monday: Boolean = true, months: Int = 12, from: Int = 1) =
        PaperSets.plan(SetOptions(SetKind.PLANNER, year = year, mondayStart = monday, months = months, firstMonth = from))

    @Test fun plannerOf2027StartingMondayPutsJanuaryFirstOnFriday() {
        val grid = PaperSets.monthGrid(2027, 1, true)
        assertEquals(LocalDate.of(2027, 1, 1), grid[4])
        assertEquals(LocalDate.of(2026, 12, 28), grid[0])
        assertEquals(LocalDate.of(2027, 1, 1), PaperSets.monthGrid(2027, 1, false)[5])
    }

    @Test fun plannerPageCounts() {
        val pages = planner()
        fun count(prefix: String) = pages.count { it.page.startsWith(prefix) && !it.page.startsWith("r-") }
        assertEquals(1, pages.count { it.page == "idx" })
        assertEquals(1, pages.count { it.page == "cal" })
        assertEquals(12, count("m"))
        assertEquals(53, count("w"))
        assertEquals(365, count("d"))
        assertEquals(8, pages.count { it.page.startsWith("r-") })
        assertEquals(1 + 1 + 12 + 53 + 365 + 8, pages.size)
        assertEquals(366, planner(2028).count { it.page.startsWith("d") })
        assertEquals("세트 · 440쪽", PaperSets.badge(SetOptions(SetKind.PLANNER)))
    }

    @Test fun threeMonthPlannerIsSmaller() {
        val pages = planner(months = 3, from = 11)
        assertEquals(3, pages.count { it.page.startsWith("m") })
        assertEquals(31 + 30 + 31, pages.count { it.page.startsWith("d") })
        assertEquals(listOf("m10", "m11", "m12"), pages.filter { it.page.startsWith("m") }.map { it.page })
    }

    @Test fun everyPlannerHotspotReachesAPage() {
        val pages = planner()
        val specs: List<PageSpec?> = pages
        for (spec in pages) {
            for (spot in PaperSets.draw(spec, 595f, 842f, quiet)) {
                val inside = spot.x >= 0 && spot.y >= 0 && spot.x + spot.w <= 595.5f && spot.y + spot.h <= 842.5f
                assertTrue(inside, "${spec.page} -> ${spot.target}")
            }
        }
        val month = PaperSets.draw(pages.first { it.page == "m1" }, 595f, 842f, quiet)
        val friday = month.first { it.target == "d2027-01-01" }
        assertNotNull(resolveTarget(friday.target, specs))
        assertTrue(month.any { it.target == "w1" } && resolveTarget("w1", specs) != null)
        val cal = PaperSets.draw(pages.first { it.page == "cal" }, 595f, 842f, quiet)
        assertEquals(12 + 12, cal.count { it.target.startsWith("m") }) // 탐색 줄 12 + 달 이름 12
        assertEquals(365, cal.count { it.target.startsWith("d") })
    }

    @Test fun cornellTocToToChapterAndBack() {
        val pages = PaperSets.plan(SetOptions(SetKind.CORNELL, count = 5))
        assertEquals(11, pages.size)
        assertEquals("toc", pages.first().page)
        val toc = PaperSets.draw(pages[0], 595f, 842f, quiet)
        assertEquals(5, toc.size)
        val index = resolveTarget(toc[2].target, pages)!!
        assertEquals("c3", pages[index].page)
        val back = PaperSets.draw(pages[index], 595f, 842f, quiet).first { it.target == "toc" }
        assertEquals(0, resolveTarget(back.target, pages))
    }

    @Test fun targetsFollowPagesThroughInsertDeleteAndMove() {
        val pages = PaperSets.plan(SetOptions(SetKind.CORNELL, count = 5)).toMutableList<PageSpec?>()
        val name = "c4"
        assertEquals(7, resolveTarget(name, pages))
        pages.add(1, PageSpec(SetKind.CORNELL, "c1", mapOf("x" to "1")))
        assertEquals(8, resolveTarget(name, pages))
        pages.add(8, PageSpec(SetKind.CORNELL, "c4", mapOf("x" to "1")))
        assertEquals(9, resolveTarget(name, pages)) // 복제 쪽은 대상이 아니다
        pages.removeAt(2)
        assertEquals(8, resolveTarget(name, pages))
        pages.add(0, pages.removeAt(8))
        assertEquals(0, resolveTarget(name, pages))
        pages.removeAll { it?.page == "c4" }
        assertNull(resolveTarget(name, pages))
    }

    @Test fun legalTabsAndSections() {
        val pages = PaperSets.plan(SetOptions(SetKind.LEGAL, count = 6, perSection = 3))
        assertEquals(18, pages.size)
        val tabs = PaperSets.draw(pages[4], 595f, 842f, quiet)
        assertEquals(6, tabs.size)
        assertEquals("s5", tabs[4].target)
        assertEquals(3, resolveTarget("s2", pages))
    }

    @Test fun specRoundTrip() {
        val spec = PageSpec(SetKind.PLANNER, "d2027-02-03", mapOf("y" to "2027", "f" to "0"))
        assertEquals(spec, PageSpec.parse(spec.encode()))
        assertNull(PageSpec.parse(null))
        assertNull(PageSpec.parse("nope;x"))
    }

    @Test fun setPagesStayInsidePage() {
        val kinds = listOf(SetOptions(SetKind.CORNELL, count = 20), SetOptions(SetKind.LEGAL, count = 12), SetOptions(SetKind.PLANNER, months = 3, firstMonth = 5))
        for (o in kinds) for (spec in PaperSets.plan(o).take(80)) {
            PaperSets.draw(spec, 595f, 842f, PaperSets.Pen({ x, y, r, b, _, _ ->
                assertTrue(x in -1f..596f && r in -1f..596f && y in -1f..843f && b in -1f..843f, "${spec.page} $x $y $r $b")
            }, { _, _, _, _, _ -> }, { _, _, _, _, _, _ -> }))
        }
    }
}
