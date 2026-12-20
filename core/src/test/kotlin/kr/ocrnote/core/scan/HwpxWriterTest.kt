package kr.ocrnote.core.scan

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.zip.ZipEntry

class HwpxWriterTest {
    @Test fun document() {
        val files = archive { sample.writeHwpx(it) }
        assertEquals("mimetype", files.keys.first())
        assertEquals(ZipEntry.STORED to "application/hwp+zip", files.getValue("mimetype"))
        assertEquals(setOf(
            "mimetype", "version.xml", "META-INF/container.xml", "META-INF/manifest.xml",
            "Contents/content.hpf", "Contents/header.xml", "Contents/section0.xml", "settings.xml",
        ), files.keys)
        val body = files.getValue("Contents/section0.xml").second
        assertTrue("첫 문장 &lt;&amp;&gt;<hp:lineBreak/>다음 줄" in body)
        val paragraphs = body.split("<hp:p ").drop(1)
        assertEquals(listOf(false, false, true), paragraphs.map { "pageBreak=\"1\"" in it })
        assertTrue("한글" in paragraphs.last())
    }
}
