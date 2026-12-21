package kr.ocrnote.ui.note

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import kr.ocrnote.inkColor
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Task038Test {
    private fun stroke(samples: List<InkPoint>, nib: Nib = Nib.HIGHLIGHT, tool: InkTool = InkTool.HIGHLIGHTER) =
        Stroke(layerId = "l", z = 0, tool = tool, color = 0xffcc00 or (0xff shl 24), width = 20f,
            points = InkPoints(samples, 0, nib = nib))

    private fun render(line: Stroke): Bitmap {
        @Suppress("RestrictedApi")
        val renderer = CanvasStrokeRenderer.create(forcePathRendering = true)
        return Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888).also {
            line.trace().draw(Canvas(it), renderer, android.graphics.Matrix())
        }
    }

    // 같은 자리를 왕복하는 한 획
    private val once = (0..20).map { InkPoint(20f + it * 6f, 60f, dt = 8) }
    private val back = once + once.reversed() + once

    @Test fun overlapWithinOneStrokeKeepsOneLayerOfColor() {
        val single = render(stroke(once))
        val repeated = render(stroke(back))
        assertEquals(single.getPixel(80, 60), repeated.getPixel(80, 60))
        assertNotEquals(0, repeated.getPixel(80, 60))
        assertTrue(android.graphics.Color.alpha(repeated.getPixel(80, 60)) < 200)
    }

    @Test fun separateStrokesStillBuildUp() {
        val one = render(stroke(once))
        val two = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
        val c = Canvas(two)
        for (b in listOf(render(stroke(once)), render(stroke(once)))) c.drawBitmap(b, 0f, 0f, null)
        assertTrue(android.graphics.Color.alpha(two.getPixel(80, 60)) > android.graphics.Color.alpha(one.getPixel(80, 60)))
    }

    @Test fun otherPensKeepTheirBrushColor() {
        assertEquals(0xff112233.toInt(), Nib.FOUNTAIN.inkColor(0xff112233.toInt()))
        assertEquals(0xff, Nib.HIGHLIGHT.inkColor(0x00112233) ushr 24)
    }
}
