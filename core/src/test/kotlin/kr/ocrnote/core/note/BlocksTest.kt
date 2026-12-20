package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BlocksTest {
    private val blocks = listOf("a", "b")

    @Test fun move() {
        assertEquals(blocks.reversed(), blocks.moveBlock(0, 1))
        assertEquals(blocks.reversed(), blocks.moveBlock(1, -1))
        assertEquals(blocks, blocks.moveBlock(0, -1))
        assertEquals(blocks, blocks.moveBlock(1, 1))
    }

    @Test fun insert() = assertEquals(listOf("a", "c", "b"), blocks.insertBlock("c", 1))

    @Test fun delete() = assertEquals(listOf("b"), blocks.deleteBlock(0))

    @Test fun clean() {
        val mixed = listOf("", "a", "  ", null)
        assertEquals(listOf("a", null), mixed.withoutEmptyText { it })
    }
}
