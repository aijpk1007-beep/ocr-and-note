package kr.ocrnote

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import kr.ocrnote.ui.scan.ScanScreen

/** 임시 첫 화면: gongmu-hub에서 가져온 스캔·OCR 화면만 띄운다. 노트 화면이 생기면 바뀐다. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                Surface {
                    ScanScreen(onClose = { finish() })
                }
            }
        }
    }
}
