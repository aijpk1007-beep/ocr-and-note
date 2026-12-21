package kr.ocrnote.core.note

import java.io.*
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.*

data class BackupInfo(val date: Long, val count: Int, val version: Int = 2)

class BackupIds(private val occupied: (String, String) -> Boolean) {
    private val changes = mutableMapOf<Pair<String, String>, String>()
    fun map(table: String, id: String): String = changes.getOrPut(table to id) {
        if (occupied(table, id)) UUID.randomUUID().toString() else id
    }
}

fun InputStream.transferBackup(out: OutputStream, tick: () -> Unit) {
    val buffer = ByteArray(65536)
    while (true) {
        tick()
        val n = read(buffer)
        if (n < 0) break
        out.write(buffer, 0, n)
    }
}

fun ZipOutputStream.part(name: String, write: (OutputStream) -> Unit) {
    putNextEntry(ZipEntry(name))
    write(this)
    closeEntry()
}

fun ZipOutputStream.header(info: BackupInfo) = part("format") {
    DataOutputStream(it).apply {
        writeInt(info.version)
        writeLong(info.date)
        writeInt(info.count)
    }
}

fun ZipFile.preview(): BackupInfo {
    require(getEntry("rows.jsonl") != null && getEntry("end") != null)
    return verified("format") { stream ->
        val input = DataInputStream(stream)
        val version = input.readInt()
        require(version in 1..2)
        BackupInfo(input.readLong(), input.readInt(), version).also { require(it.count >= 0) }
    }
}

fun <T> ZipFile.verified(name: String, read: (InputStream) -> T): T {
    val entry = requireNotNull(getEntry(name))
    return CheckedInputStream(getInputStream(entry), CRC32()).use {
        val result = read(it)
        require(it.read() == -1 && it.checksum.value == entry.crc)
        result
    }
}

fun File.backupHash(tick: () -> Unit): String = inputStream().use { it.backupHash(tick) }

fun InputStream.backupHash(tick: () -> Unit): String {
    val hash = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(65536)
    while (true) {
        tick()
        val n = read(buffer)
        if (n < 0) break
        hash.update(buffer, 0, n)
    }
    return hash.digest().joinToString("") { "%02x".format(it) }
}

// 첫 형식은 Room 8에 해당한다. 2부터 여백과 다시 풀기 상태를 함께 보관한다.
fun BackupInfo.migrationDefaults(table: String): Map<String, Int?> = when {
    version != 1 -> emptyMap()
    table == "Page" -> mapOf("rightMargin" to 0, "bottomMargin" to 0, "retryFrom" to null)
    table == "Layer" -> mapOf("hiddenForRetry" to 0)
    else -> emptyMap()
}

private val references = mapOf("folderId" to "Folder", "noteId" to "Note", "bookId" to "Note",
    "snapshotId" to "Note", "src_bookId" to "Note", "pageId" to "Page", "src_pageId" to "Page",
    "layerId" to "Layer", "retryFrom" to "Layer", "excerptId" to "Excerpt", "tagId" to "Tag")

fun BackupIds.reference(key: String, id: String): String? = references[key]?.let { map(it, id) }
