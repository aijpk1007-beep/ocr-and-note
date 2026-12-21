package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TextEditingTest {
    @Test fun backspaceRemovesSelectionOrOneCharacter() {
        assertEquals(TextChange("가다", 1), deleteBackward("가나다", 1, 2))
        assertEquals(TextChange("가다", 1), deleteBackward("가나다", 2, 2))
        assertNull(deleteBackward("가나다", 0, 0))
        assertEquals(TextChange("a", 1), deleteBackward("a😀", 3, 3))
    }

    @Test fun lineBreakReplacesSelection() {
        assertEquals(TextChange("가\n다", 2), insertLineBreak("가나다", 1, 2))
        assertEquals(TextChange("\n", 1), insertLineBreak("", 0, 0))
    }
}
