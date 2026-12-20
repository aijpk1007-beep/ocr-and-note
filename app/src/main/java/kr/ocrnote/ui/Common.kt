package kr.ocrnote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material3.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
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

@Composable
fun <T> ChoiceRow(options: List<T>, selected: T, enabled: Boolean, label: (T) -> String, select: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { option ->
            val active = option == selected
            Box(
                Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (active) Palette.blue else Palette.offBg)
                    .selectable(active, enabled, role = androidx.compose.ui.semantics.Role.RadioButton) { select(option) }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label(option), fontSize = 13.sp, color = if (active) Palette.offBg else Palette.text)
            }
        }
    }
}

@Composable
fun EditField(value: String, hint: String, enabled: Boolean, singleLine: Boolean = false, focused: () -> Unit = {}, change: (String) -> Unit) {
    OutlinedTextField(
        value, change, Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) focused() }, enabled = enabled, singleLine = singleLine,
        placeholder = { Muted(hint) },
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Palette.text, unfocusedTextColor = Palette.text,
            focusedBorderColor = Palette.blue, unfocusedBorderColor = Palette.muted,
            cursorColor = Palette.blue,
        ),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EntryRow(title: String, subtitle: String, open: () -> Unit, longPress: () -> Unit) {
    Column(Modifier.fillMaxWidth().combinedClickable(onLongClick = longPress, onClick = open).padding(8.dp)) {
        SectionTitle(title)
        Muted(subtitle)
    }
}

@Composable
fun SmallAction(label: String, enabled: Boolean = true, action: () -> Unit) {
    TextButton(onClick = action, enabled = enabled) {
        Text(label, color = if (enabled) Palette.blue else Palette.muted, fontSize = 13.sp)
    }
}

@Composable
fun ConfirmDelete(message: String, cancel: () -> Unit, confirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = cancel,
        title = { SectionTitle(message) },
        confirmButton = { SmallAction("삭제", action = confirm) },
        dismissButton = { SmallAction("취소", action = cancel) },
    )
}
