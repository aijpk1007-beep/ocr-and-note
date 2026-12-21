package kr.ocrnote.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.Room
import androidx.work.*
import kotlinx.coroutines.*
import java.util.concurrent.TimeUnit

const val BACKUP_MIME = "application/vnd.ocrnote"

internal fun Context.notesDatabase() = Room.databaseBuilder(this, NoteDatabase::class.java, "notes.db")
    .addMigrations(PaperMigration(filesDir), FolderMigration, StrokeMigration, TextScaleMigration,
        PdfMigration, LinkMigration, SearchMigration, PracticeMigration, ReviewMigration, RecordingMigration, FormattingMigration, LibraryMigration).build()

internal fun Context.scheduleBackup(tree: Uri?, days: Int, keep: Int) {
    val work = WorkManager.getInstance(this)
    val prefs = getSharedPreferences("automatic", 0)
    if (tree == null) {
        work.cancelUniqueWork("automatic")
        prefs.edit().remove("days").apply()
        return
    }
    require(tree.authority == "com.android.externalstorage.documents")
    contentResolver.takePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    val request = PeriodicWorkRequestBuilder<AutomaticBackup>(days.toLong(), TimeUnit.DAYS)
        .setInputData(workDataOf("tree" to tree.toString(), "keep" to keep)).build()
    work.enqueueUniquePeriodicWork("automatic", ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request)
    prefs.edit().putInt("days", days).putInt("keep", keep).apply()
}

class AutomaticBackup(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork() = withContext(Dispatchers.IO) {
        val context = applicationContext
        val resolver = context.contentResolver
        val tree = Uri.parse(inputData.getString("tree")!!)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val prefs = context.getSharedPreferences("automatic", 0)
        var partial: Uri? = null
        try {
            val target = checkNotNull(DocumentsContract.createDocument(resolver, parent, BACKUP_MIME,
                "OCR-${System.currentTimeMillis()}.ocrnote"))
            partial = target
            val db = context.notesDatabase()
            try {
                checkNotNull(resolver.openOutputStream(target)).use { output ->
                    db.backup(context.filesDir, BackupScope(), output) { ensureActive() }
                }
            } finally { db.close() }
            partial = null
            val key = tree.toString()
            val history = prefs.getString(key, "").orEmpty().lines().filter { it.isNotEmpty() } + target.toString()
            val keep = inputData.getInt("keep", 3).coerceAtLeast(1)
            val failed = history.dropLast(keep).filter {
                !runCatching { DocumentsContract.deleteDocument(resolver, Uri.parse(it)) }.getOrDefault(false)
            }
            prefs.edit().putString(key, (failed + history.takeLast(keep)).joinToString("\n")).apply()
            Result.success()
        } catch (e: Exception) {
            partial?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
            ensureActive()
            Result.retry()
        }
    }
}
