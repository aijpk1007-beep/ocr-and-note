package kr.ocrnote.ui.note

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.ocrnote.core.note.LruCache
import kr.ocrnote.core.note.PREVIEW_WIDTH
import kr.ocrnote.core.note.previewFileName
import java.io.File

/**
 * 쪽 미리보기 패널용 작은 그림. 메모리 LRU → 앱 캐시 폴더 → PDF 그리기 순으로 찾는다.
 * PDF 그리기는 [BookRenderer]의 한 줄(쓰레드)에서만 하고, 화면을 벗어난 요청은 코루틴 취소로 버린다.
 */
internal class PageThumbnails(private val renderer: BookRenderer, cache: File, capacity: Int = 300) {
    private val folder = File(cache, "previews")
    private val memory = LruCache<String, Bitmap>(capacity)
    @Volatile var rendered = 0
        private set

    fun cached(source: File, id: String, page: Int): Bitmap? = memory[previewFileName(id, page, source.length())]

    suspend fun load(source: File, id: String, page: Int, width: Int = PREVIEW_WIDTH): Bitmap? {
        val name = previewFileName(id, page, source.length())
        memory[name]?.let { return it }
        val disk = File(folder, name)
        val fromDisk = withContext(Dispatchers.IO) {
            if (disk.isFile) runCatching { BitmapFactory.decodeFile(disk.path) }.getOrNull() else null
        }
        if (fromDisk != null) return fromDisk.also { memory[name] = it }
        // 긴 변을 쪽 폭의 1.5배 안으로 잡아 가로로 긴 쪽도 폭 120px 안에 들어오게 한다.
        val bitmap = withContext(renderer.worker) { renderer.renderSmall(source, page, width * 3 / 2) }
        rendered++
        memory[name] = bitmap
        withContext(Dispatchers.IO) {
            runCatching {
                folder.mkdirs()
                File(folder, "$name.tmp").let { tmp ->
                    tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
                    tmp.renameTo(disk)
                }
            }
        }
        return bitmap
    }
}
