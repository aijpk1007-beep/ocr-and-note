package kr.ocrnote.core.scan

enum class ScanFormat(val label: String, val extension: String, val mime: String) {
    PDF("PDF", ".pdf", "application/pdf"),
    TEXT("텍스트", ".txt", "text/plain"),
    MARKDOWN("마크다운", ".md", "text/markdown"),
    WORD("Word", ".docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    HWPX("한글", ".hwpx", "application/hwp+zip");

    fun fileName(title: String) = if (title.endsWith(extension, true)) title else title + extension
}

data class OcrBlock(val lines: List<String>)
data class OcrPage(val blocks: List<OcrBlock>)

data class OcrDocument(val pages: List<OcrPage>) {
    fun toPlainText() = pages.mapIndexed { index, page ->
        val separator = if (index == 0) "" else "--- ${index + 1}쪽 ---\n\n"
        separator + page.blocks.joinToString("\n\n") { it.lines.joinToString("\n") }
    }.joinToString("\n\n")

    fun toMarkdown(title: String) = buildString {
        append("# ").append(title.markdownEscape())
        pages.forEachIndexed { index, page ->
            append("\n\n## ${index + 1}쪽")
            page.blocks.forEach { block ->
                append("\n\n")
                block.lines.joinTo(this, "\n") { it.markdownEscape() }
            }
        }
    }

    // 빈 쪽도 문단 하나로 남겨 쪽 나누기를 유지한다.
    internal fun paragraphs(emit: (OcrBlock, Boolean) -> Unit) {
        pages.forEachIndexed { pageIndex, page ->
            page.blocks.ifEmpty { listOf(OcrBlock(emptyList())) }.forEachIndexed { index, block ->
                emit(block, pageIndex > 0 && index == 0)
            }
        }
    }
}

private fun String.markdownEscape() = buildString {
    for (c in this@markdownEscape) {
        if (c in "*_#`[]\\") append('\\')
        append(c)
    }
}

internal fun String.xmlText() = buildString {
    for (c in this@xmlText) when (c) {
        '&' -> append("&amp;")
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '"' -> append("&quot;")
        '\'' -> append("&apos;")
        '\t', '\n', '\r', in ' '..'\uFFFD' -> append(c)
    }
}
