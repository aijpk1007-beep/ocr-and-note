package kr.ocrnote.core.scan

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DocxWriterTest {
    @Test fun document() {
        val files = archive { sample.writeDocx(it) }
        assertEquals(setOf("[Content_Types].xml", "_rels/.rels", "word/document.xml"), files.keys)
        val body = files.getValue("word/document.xml").second
        assertTrue("첫 문장 &lt;&amp;&gt;</w:t><w:br/>" in body)
        assertTrue("""<w:br w:type="page"/><w:t xml:space="preserve">한글""" in body)
        assertEquals(3, body.split("<w:p>").size - 1)
    }
}
