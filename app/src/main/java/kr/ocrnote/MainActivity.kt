package kr.ocrnote

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kr.ocrnote.ui.theme.OcrNoteTheme
import androidx.compose.material3.Surface
import kr.ocrnote.ui.note.NotesScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OcrNoteTheme {
                Surface {
                    NotesScreen(startReview = intent.action == kr.ocrnote.data.REVIEW_ACTION)
                }
            }
        }
    }
}
