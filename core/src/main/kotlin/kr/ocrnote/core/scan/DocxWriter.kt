package kr.ocrnote.core.scan

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal fun ZipOutputStream.xml(path: String, body: String) {
    putNextEntry(ZipEntry(path))
    write(body.toByteArray(Charsets.UTF_8))
    closeEntry()
}

fun OcrDocument.writeDocx(output: OutputStream) {
    ZipOutputStream(output).use { zip ->
        zip.xml("[Content_Types].xml", """
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
              <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
              <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
            </Types>
        """.trimIndent())
        zip.xml("_rels/.rels", """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
            </Relationships>
        """.trimIndent())
        zip.xml("word/document.xml", buildString {
            append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")
            paragraphs { block, newPage ->
                append("<w:p><w:r>")
                if (newPage) append("""<w:br w:type="page"/>""")
                block.lines.joinTo(this, "<w:br/>") { """<w:t xml:space="preserve">${it.xmlText()}</w:t>""" }
                append("</w:r></w:p>")
            }
            append("</w:body></w:document>")
        })
    }
}
