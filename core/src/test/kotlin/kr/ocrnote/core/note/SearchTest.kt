package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SearchTest {
    @Test fun keyIgnoresSpacesAndCase() {
        assertEquals("abc가나", searchKey(" A b\nC 가 나"))
    }

    @Test fun initials() {
        assertEquals("ㅁㅇㅅㅎ", searchInitials("물의 순환"))
        assertEquals("ㄲㅏ", searchInitials("깎ㅏ"))
        assertEquals("ab1ㅎ", searchInitials("AB1 한"))
    }

    @Test fun initialQuery() {
        assertTrue(isInitialQuery("ㅁㅇ ㅅㅎ"))
        assertFalse(isInitialQuery("물ㅇ"))
        assertFalse(isInitialQuery(""))
        assertFalse(isInitialQuery("ㅏ"))
    }

    @Test fun matchIgnoresSpacing() {
        val m = findMatch("물의  순환 과정", "의순환")!!
        assertEquals("의  순환", "물의  순환 과정".substring(m.start, m.end))
    }

    @Test fun matchByInitialsReturnsOriginalRange() {
        val text = "1단원 물의 순환 정리"
        val m = findMatch(text, "ㅁㅇㅅㅎ")!!
        assertEquals("물의 순환", text.substring(m.start, m.end))
    }

    @Test fun matchIsCaseInsensitiveAndMissesReturnNull() {
        assertNotNull(findMatch("Newton Law", "newton LAW"))
        assertNull(findMatch("뉴턴", "ㅁㅇ"))
        assertNull(findMatch("abc", "   "))
    }

    @Test fun snippetKeepsOneLineAndMarksCuts() {
        val text = "앞줄\n" + "가".repeat(40) + "찾는말" + "나".repeat(40) + "\n뒷줄"
        val s = snippetOf(text, findMatch(text, "찾는말")!!)
        assertEquals("찾는말", s.match)
        assertTrue(s.before.startsWith("…") && s.after.endsWith("…"))
        assertFalse((s.before + s.after).contains("줄"))
    }

    @Test fun likeEscapeProtectsWildcards() {
        assertEquals("a\\%b\\_c\\\\", likeEscape("a%b_c\\"))
    }
}
