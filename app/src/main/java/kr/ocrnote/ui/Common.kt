package kr.ocrnote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 앱 공통 색. 디자인이 정해지면 여기만 바꾼다. (gongmu-hub Palette에서 필요한 것만 가져옴) */
object Palette {
    val text = Color(0xFF1B2430)
    val muted = Color(0xFF5B6675)
    val blue = Color(0xFF397BD9)
    val offBg = Color(0xFFEFF0F2)
}

@Composable
fun SectionTitle(text: String) = Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.text)

@Composable
fun Muted(text: String, size: Int = 13, modifier: Modifier = Modifier) =
    Text(text, fontSize = size.sp, color = Palette.muted, modifier = modifier)

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(16.dp))
            .background(if (enabled) Palette.blue else Palette.offBg).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (enabled) Color.White else Palette.muted) }
}
