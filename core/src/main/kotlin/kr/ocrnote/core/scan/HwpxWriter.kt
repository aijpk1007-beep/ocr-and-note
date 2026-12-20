package kr.ocrnote.core.scan

import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private fun template(name: String) =
    checkNotNull(OcrDocument::class.java.getResourceAsStream("/hwpx/$name"))
        .bufferedReader(Charsets.UTF_8).use { it.readText() }

fun OcrDocument.writeHwpx(output: OutputStream) {
    ZipOutputStream(output).use { zip ->
        val mime = ScanFormat.HWPX.mime.toByteArray(Charsets.UTF_8)
        zip.putNextEntry(ZipEntry("mimetype").apply {
            method = ZipEntry.STORED
            size = mime.size.toLong()
            compressedSize = size
            crc = CRC32().apply { update(mime) }.value
        })
        zip.write(mime)
        zip.closeEntry()

        for (path in listOf(
            "version.xml", "META-INF/container.xml", "META-INF/manifest.xml",
            "Contents/content.hpf", "Contents/header.xml", "settings.xml",
        )) {
            zip.xml(path, template(path.substringAfterLast('/')))
        }
        zip.xml("Contents/section0.xml", buildString {
            append("""<hs:sec xmlns:hs="http://www.hancom.co.kr/hwpml/2011/section" xmlns:hp="http://www.hancom.co.kr/hwpml/2011/paragraph">""")
            var id = 0
            paragraphs { block, newPage ->
                val pageBreak = if (newPage) 1 else 0
                append("""<hp:p id="$id" paraPrIDRef="0" styleIDRef="0" pageBreak="$pageBreak" columnBreak="0" merged="0">""")
                append("""<hp:run charPrIDRef="0">""")
                if (id == 0) {
                    append(template("section-properties.xml"))
                    append("""<hp:ctrl><hp:colPr id="0" type="NEWSPAPER" layout="LEFT" colCount="1" sameSz="1" sameGap="0"/></hp:ctrl>""")
                }
                block.lines.joinTo(this, "<hp:lineBreak/>", "<hp:t>", "</hp:t>") { it.xmlText() }
                append("</hp:run></hp:p>")
                id++
            }
            append("</hs:sec>")
        })
    }
}
