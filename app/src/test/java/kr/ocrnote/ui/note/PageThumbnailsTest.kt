package kr.ocrnote.ui.note

import android.graphics.Bitmap
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PageThumbnailsTest {
    private class Fake(override val count: Int) : PdfImages {
        var renders = 0
        override fun render(index: Int, edge: Int): Bitmap {
            renders++
            return Bitmap.createBitmap(edge * 2 / 3, edge, Bitmap.Config.ARGB_8888)
        }
        override fun close() {}
    }

    @Test fun firstPreviewOfThousandPagesIsFastAndCachedOnDisk() { runBlocking {
        val dir = Files.createTempDirectory("thumb").toFile()
        val source = java.io.File(dir, "book.pdf").apply { writeBytes(ByteArray(10)) }
        val fake = Fake(1000)
        val renderer = BookRenderer().apply { open = { fake } }
        val thumbs = PageThumbnails(renderer, dir)
        val start = System.nanoTime()
        val first = thumbs.load(source, "book", 0)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertNotNull(first)
        assertTrue("첫 미리보기 ${ms}ms", ms < 2000)
        assertEquals(1, fake.renders) // 1000쪽을 모두 그리지 않는다
        // 다시 요청하면 그리지 않는다(메모리).
        thumbs.load(source, "book", 0)
        assertEquals(1, fake.renders)
        // 앱을 다시 열면 디스크에서 바로 읽는다.
        val reopened = PageThumbnails(BookRenderer().apply { open = { fake } }, dir)
        assertNotNull(reopened.load(source, "book", 0))
        assertEquals(1, fake.renders)
        dir.deleteRecursively()
    } }
}
