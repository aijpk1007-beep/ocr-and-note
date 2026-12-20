package kr.ocrnote.core.note

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.io.File
import java.util.zip.*

class BackupTest {
    @Test fun stableKeysAndVersionChecks() {
        val ids = BackupIds { table, _ -> table == "Note" }
        assertEquals("a", ids.map("Page", "a"))
        assertNotEquals("a", ids.map("Note", "a"))
        assertEquals(ids.map("Note", "a"), ids.map("Note", "a"))
        assertEquals(ids.map("Note", "a"), ids.reference("src_bookId", "a"))
        assertEquals("a", ids.reference("src_pageId", "a"))
        assertEquals(0, BackupInfo(0, 1, 1).migrationDefaults("Page")["rightMargin"])
        assertTrue(BackupInfo(0, 1).migrationDefaults("Page").isEmpty())
        val file = File.createTempFile("test", ".zip")
        try {
            for (version in 1..3) {
                val info = BackupInfo(123, 4, version)
                ZipOutputStream(file.outputStream()).use { zip ->
                    zip.header(info)
                    zip.part("rows.jsonl") {}
                    zip.part("end") {}
                }
                ZipFile(file).use { zip ->
                    if (version <= 2) assertEquals(info, zip.preview())
                    else assertThrows(IllegalArgumentException::class.java) { zip.preview() }
                }
            }
        } finally { file.delete() }
    }
}
