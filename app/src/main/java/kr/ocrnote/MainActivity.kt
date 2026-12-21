package kr.ocrnote

import android.os.Bundle
import android.view.MotionEvent
import androidx.compose.runtime.CompositionLocalProvider
import kr.ocrnote.ui.note.HoverButton
import kr.ocrnote.ui.note.LocalHover
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kr.ocrnote.ui.theme.OcrNoteTheme
import androidx.compose.material3.Surface
import kr.ocrnote.ui.note.NotesScreen

class MainActivity : ComponentActivity() {
    private val button = HoverButton()

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        button.observe(ev)
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        button.observe(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OcrNoteTheme {
                Surface {
                    CompositionLocalProvider(LocalHover provides button) {
                        NotesScreen(startReview = intent.action == kr.ocrnote.data.REVIEW_ACTION)
                    }
                }
            }
        }
    }
}
