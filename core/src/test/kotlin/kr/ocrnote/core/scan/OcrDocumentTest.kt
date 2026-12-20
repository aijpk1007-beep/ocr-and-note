package kr.ocrnote.core.scan

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

internal val sample = OcrDocument(listOf(
    OcrPage(listOf(OcrBlock(listOf("첫 문장 <&>", "다음 줄")), OcrBlock(listOf("두 번째 문단")))),
    OcrPage(listOf(OcrBlock(listOf("한글 *_#`[]\\")))),
))

internal fun archive(write: (ByteArrayOutputStream) -> Unit): Map<String, Pair<Int, String>> {
    val bytes = ByteArrayOutputStream().also(write).toByteArray()
    val parser = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
    return ZipInputStream(bytes.inputStream()).use { input ->
        buildMap {
            while (true) {
                val entry = input.nextEntry ?: break
                val data = input.readBytes()
                if (entry.name != "mimetype") parser.parse(data.inputStream())
                put(entry.name, entry.method to data.decodeToString())
            }
        }
    }
}

class OcrDocumentTest {
    @Test fun plainText() {
        assertEquals("첫 문장 <&>\n다음 줄\n\n두 번째 문단\n\n--- 2쪽 ---\n\n한글 *_#`[]\\", sample.toPlainText())
    }

    @Test fun markdown() {
        assertEquals(
            "# 제목\\#\n\n## 1쪽\n\n첫 문장 <&>\n다음 줄\n\n두 번째 문단\n\n## 2쪽\n\n한글 \\*\\_\\#\\`\\[\\]\\\\",
            sample.toMarkdown("제목#"),
        )
    }

    @Test fun extensions() {
        assertEquals(listOf("책.pdf", "책.txt", "책.md", "책.docx", "책.hwpx"), ScanFormat.entries.map { it.fileName("책") })
        assertEquals("책.PDF", ScanFormat.PDF.fileName("책.PDF"))
    }
}
