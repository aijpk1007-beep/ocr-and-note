package kr.ocrnote.perf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kr.ocrnote.core.note.InkPoint
import kr.ocrnote.core.note.InkPoints
import kr.ocrnote.core.note.Nib
import kr.ocrnote.data.*

/** 속도 재기용 시험 자료. 씨앗이 고정돼 있어 매번 같은 자료가 나온다. */
internal object PerfFixtures {
    /** 손글씨처럼 고리를 그리며 옆으로 가는 획. 만년필(지금 앱의 기본 펜)이다. */
    fun stroke(layer: String, z: Int, points: Int, pageWidth: Float, pageHeight: Float, random: Random): Stroke {
        val x = 20f + random.nextFloat() * (pageWidth - 100f)
        val y = 20f + random.nextFloat() * (pageHeight - 40f)
        val phase = random.nextFloat() * 6f
        val samples = List(points) { i ->
            val t = i.toFloat() / points
            InkPoint(x + 55f * t + 4f * cos(phase + t * 25f), y + 6f * sin(phase + t * 25f),
                .4f + .2f * random.nextFloat(), if (i == 0) 0 else 8, .4f)
        }
        return Stroke(layerId = layer, z = z, tool = InkTool.PEN, color = 0xff202632.toInt(), width = 1.6f,
            points = InkPoints(samples, 30, nib = Nib.FOUNTAIN, smoothing = 30))
    }

    fun notebook(pages: Int, strokes: Int, points: Int): Document {
        val random = Random(34)
        val note = Note(title = "속도 시험")
        return Document(note, List(pages) { position ->
            val sheet = Sheet(Page(noteId = note.id, position = position, paper = Paper.LINED))
            sheet.copy(strokes = List(strokes) {
                stroke(sheet.activeId, it, points, sheet.page.width, sheet.page.height, random)
            })
        })
    }

    /** 흰 바탕에 검은 글자 같은 줄과 잡티가 있는 스캔 그림. noise가 클수록 파일이 커진다. */
    fun scanJpeg(width: Int, height: Int, noise: Int, quality: Int = 90): ByteArray {
        val random = Random(7)
        val pixels = IntArray(width * height) {
            val v = 255 - random.nextInt(noise + 1)
            Color.rgb(v, v, v)
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        val canvas = Canvas(bitmap)
        val ink = Paint().apply { color = Color.BLACK }
        for (row in 4 until 56) for (col in 5 until 55) if (random.nextInt(5) != 0) {
            val x = col * width / 60f
            val y = row * height / 60f
            canvas.drawRect(x, y, x + width / 90f, y + height / 110f, ink)
        }
        val out = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out))
        bitmap.recycle()
        return out.toByteArray()
    }

    /** 쪽마다 따로 저장된 JPEG 한 장이 있는 스캔 PDF를 메모리를 거의 쓰지 않고 이어 쓴다. 글자층은 없다. */
    fun scanPdf(file: File, pages: Int, jpeg: ByteArray, width: Int, height: Int,
        pageWidth: Float = 595f, pageHeight: Float = 842f) {
        var position = 0L
        val offsets = ArrayList<Long>()
        file.outputStream().buffered(1 shl 20).use { out ->
            fun write(bytes: ByteArray) { out.write(bytes); position += bytes.size }
            fun text(value: String) = write(value.toByteArray(Charsets.US_ASCII))
            fun begin() { offsets.add(position); text("${offsets.size} 0 obj\n") }
            fun end() = text("\nendobj\n")
            text("%PDF-1.4\n")
            begin(); text("<< /Type /Catalog /Pages 2 0 R >>"); end()
            begin()
            text("<< /Type /Pages /Count $pages /Kids [")
            repeat(pages) { text("${3 + it * 3} 0 R ") }
            text("] >>"); end()
            repeat(pages) { i ->
                val page = 3 + i * 3
                begin()
                text("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $pageWidth $pageHeight] " +
                    "/Resources << /XObject << /I ${page + 2} 0 R >> >> /Contents ${page + 1} 0 R >>")
                end()
                val content = "q $pageWidth 0 0 $pageHeight 0 0 cm /I Do Q"
                begin(); text("<< /Length ${content.length} >>\nstream\n$content\nendstream"); end()
                begin()
                text("<< /Type /XObject /Subtype /Image /Width $width /Height $height /ColorSpace /DeviceRGB " +
                    "/BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n")
                write(jpeg)
                text("\nendstream"); end()
            }
            val xref = position
            text("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
            offsets.forEach { text(String.format(Locale.US, "%010d 00000 n \n", it)) }
            text("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        }
    }
}

internal fun usedHeap(): Long {
    repeat(3) { System.gc(); Thread.sleep(50) }
    return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
}

/** 일하는 동안 2ms마다 힙 사용량을 보고 가장 컸던 증가분을 돌려준다. 치워지기 전 쓰레기도 들어간다. */
internal fun <T> peakHeap(work: () -> T): Pair<T, Long> {
    val base = usedHeap()
    val runtime = Runtime.getRuntime()
    val running = java.util.concurrent.atomic.AtomicBoolean(true)
    val peak = java.util.concurrent.atomic.AtomicLong(base)
    val sampler = Thread {
        while (running.get()) {
            peak.accumulateAndGet(runtime.totalMemory() - runtime.freeMemory(), ::maxOf)
            Thread.sleep(2)
        }
    }.apply { start() }
    val result = try { work() } finally { running.set(false); sampler.join() }
    return result to (peak.get() - base)
}

internal inline fun <T> timed(work: () -> T): Pair<T, Double> {
    val start = System.nanoTime()
    val result = work()
    return result to (System.nanoTime() - start) / 1e6
}

/** 첫 번(준비 운동)은 버리고 가운데 값을 쓴다. */
internal fun median(repeats: Int, work: () -> Unit): Double {
    work()
    return List(repeats) { timed(work).second }.sorted()[repeats / 2]
}

internal class PerfReport(private val name: String, title: String) {
    private val lines = mutableListOf("## $title", "", "| 항목 | 값 |", "|---|---|")

    fun ms(label: String, value: Double) = row(label, String.format(Locale.US, if (value < 10) "%.2f ms" else "%.0f ms", value))
    fun bytes(label: String, value: Long) = row(label, String.format(Locale.US, "%.1f MiB", value / 1048576.0))
    fun row(label: String, value: String) { lines.add("| $label | $value |") }

    fun write() {
        val text = lines.joinToString("\n", postfix = "\n")
        File("build/outputs/perf").apply { mkdirs() }.resolve("$name.md").writeText(text)
        println(text)
    }
}
