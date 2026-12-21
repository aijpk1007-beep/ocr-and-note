package kr.ocrnote.ui

import kr.ocrnote.ui.theme.*
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import kr.ocrnote.core.note.Recall
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal fun Modifier.softCard(radius: Dp = 16.dp) = drawWithCache {
    val corner = radius.toPx()
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = softShadow.toArgb()
        setShadowLayer(8.dp.toPx(), 0f, 2.dp.toPx(), softShadow.toArgb())
    }
    onDrawBehind {
        drawContext.canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, corner, corner, paint)
    }
}

@Composable
fun SectionTitle(text: String, lines: Int = Int.MAX_VALUE) =
    Text(text, style = MaterialTheme.typography.titleMedium, maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
fun IconAction(icon: ImageVector, label: String, enabled: Boolean = true, action: () -> Unit) {
    IconButton(action, enabled = enabled) { Icon(icon, label) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBar(title: String, back: (() -> Unit)? = null, close: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        modifier = Modifier.softCard(0.dp),
        title = { if (title.isNotEmpty()) Text(title) },
        navigationIcon = {
            if (close != null) IconAction(Icons.Default.Close, "닫기", action = close)
            else if (back != null) IconAction(Icons.AutoMirrored.Filled.ArrowBack, "뒤로", action = back)
        },
        actions = actions,
        windowInsets = WindowInsets(0),
    )
}

@Composable
fun RowScope.Tool(icon: ImageVector, label: String, enabled: Boolean = true, action: () -> Unit) {
    Column(
        Modifier.weight(1f).heightIn(min = 64.dp).clip(MaterialTheme.shapes.small)
            .clickable(enabled = enabled, onClick = action).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, null, Modifier.size(28.dp), tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
        Muted(label)
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.softCard().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer), content = content)
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val source = androidx.compose.runtime.remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val fill = if (source.collectIsPressedAsState().value) colors.pressed else colors.primary
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 52.dp), enabled, interactionSource = source,
        colors = ButtonDefaults.buttonColors(containerColor = fill), shape = MaterialTheme.shapes.medium) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun RowScope.ReviewButton(recall: Recall, days: Int, enabled: Boolean, action: () -> Unit) {
    val background = when (recall) {
        Recall.FORGOT -> reviewForgot
        Recall.UNSURE -> reviewUnsure
        Recall.KNOWN -> reviewKnown
    }
    Button(action, Modifier.weight(1f), enabled, shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(containerColor = background, contentColor = PaperColors.ink),
        contentPadding = PaddingValues(6.dp, 10.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(recall.label, style = MaterialTheme.typography.titleMedium)
            Text(if (days == 1) "내일" else "${days}일 뒤", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun SecondaryButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled, shape = MaterialTheme.shapes.medium) {
        Text(text)
    }
}

@Composable
fun <T> ChoiceRow(options: List<T>, selected: T, enabled: Boolean, label: (T) -> String, compact: Boolean = false, select: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { option ->
            val active = option == selected
            Box(
                Modifier.heightIn(min = 48.dp).padding(vertical = if (compact) 7.dp else 0.dp).widthIn(min = 48.dp).clip(MaterialTheme.shapes.small)
                    .background(if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                    .then(if (active) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small) else Modifier)
                    .selectable(active, enabled, role = androidx.compose.ui.semantics.Role.RadioButton) { select(option) }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label(option), style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall, color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.chipText)
            }
        }
    }
}

@Composable
fun EditField(value: String, hint: String, enabled: Boolean, singleLine: Boolean = false, focused: () -> Unit = {}, change: (String) -> Unit) {
    val style = if (singleLine) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.bodyLarge
    BasicTextField(
        value, change, Modifier.fillMaxWidth().heightIn(min = 48.dp).onFocusChanged { if (it.isFocused) focused() },
        enabled = enabled, singleLine = singleLine,
        textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { field ->
            Box(Modifier.padding(vertical = 8.dp)) {
                if (value.isEmpty()) Text(hint, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
                field()
            }
        },
    )
}

@Composable
fun SmallAction(label: String, enabled: Boolean = true, action: () -> Unit) {
    TextButton(onClick = action, enabled = enabled) {
        Text(label, color = if (label == "삭제" || label == "전부 바꾸기") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ConfirmDelete(message: String, cancel: () -> Unit, confirm: () -> Unit) {
    GuardedAlert(
        onDismissRequest = cancel,
        title = { SectionTitle(message) },
        confirmButton = { SmallAction("삭제", action = confirm) },
        dismissButton = { SmallAction("취소", action = cancel) },
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun EntryRow(title: String, subtitle: String, open: () -> Unit, longPress: () -> Unit, preview: @Composable () -> Unit) {
    Panel(Modifier.fillMaxWidth().combinedClickable(onLongClick = longPress, onClick = open)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SectionTitle(title, 1)
                Muted(subtitle, lines = 3)
            }
            preview()
        }
    }
}

object PaperColors {
    val tape = listOf(0xffa9e4d2, 0xffffebad, 0xffffc6d6, 0xffcdc9f6).map { it.toInt() }
    val palette = listOf(0xff202632, 0xff245bc4, 0xffcf3434, 0xff18825a, 0xff8245bf, 0xffed70ad, 0xffff912a, 0xffffdc31).map { it.toInt() }
    val sheet = androidx.compose.ui.graphics.Color.White
    val ink = kr.ocrnote.ui.theme.Paper.onSurface
    val rule = kr.ocrnote.ui.theme.Paper.outlineVariant
    val selection = kr.ocrnote.ui.theme.Paper.primary
}

@Composable
fun AddButton(action: () -> Unit) {
    FloatingActionButton(onClick = action) { Icon(Icons.Default.Add, "추가") }
}

@Composable
fun PreviewChoice(selected: Boolean, action: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val shape = MaterialTheme.shapes.small
    Column(Modifier.width(82.dp).clip(shape)
        .border(2.dp, if (selected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent, shape)
        .selectable(selected, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = action)
        .padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolIcon(icon: ImageVector, label: String, enabled: Boolean = true, action: () -> Unit) {
    TooltipBox(TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } }, state = rememberTooltipState()) {
        IconAction(icon, label, enabled, action)
    }
}

@Composable
fun FolderButton(icon: ImageVector, name: String, selected: Boolean = false, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tint = if (selected) colors.primary else colors.onSurfaceVariant
    Row(Modifier.fillMaxWidth().height(48.dp).padding(vertical = 6.dp).clip(MaterialTheme.shapes.small)
        .background(if (selected) colors.primaryContainer else colors.surfaceContainer).clickable(onClick = open)
        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, Modifier.size(17.dp), tint = tint)
        Text(name, color = tint, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun ToolChoice(icon: ImageVector, label: String, enabled: Boolean, selected: Boolean = false, action: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.clip(MaterialTheme.shapes.small)
        .background(if (selected) colors.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)) {
        androidx.compose.runtime.CompositionLocalProvider(
            LocalMinimumInteractiveComponentSize provides 40.dp,
            LocalContentColor provides if (selected) colors.primary else LocalContentColor.current,
        ) {
            ToolIcon(icon, label, enabled, action)
        }
    }
}

@Composable
fun SampleChoice(label: String, active: Boolean, action: () -> Unit,
    edit: (() -> Unit)? = null, enabled: Boolean = true, sample: @Composable () -> Unit) {
    val shape = MaterialTheme.shapes.small
    Box(Modifier.size(40.dp).clip(shape)
        .border(2.dp, if (active) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent, shape)
        .then(if (edit == null) Modifier.selectable(active, enabled, androidx.compose.ui.semantics.Role.RadioButton, action)
            else Modifier.combinedClickable(enabled = enabled, onLongClickLabel = "편집", onLongClick = edit, onClick = action)
                .semantics { selected = active })
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) { sample() }
}

val EraserIcon: ImageVector by lazy {
    ImageVector.Builder("Eraser", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(androidx.compose.ui.graphics.Color.Black),
            pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd) {
            moveTo(2f, 14f)
            lineTo(14f, 2f)
            lineTo(22f, 10f)
            lineTo(13f, 19f)
            lineTo(22f, 19f)
            lineTo(22f, 21f)
            lineTo(8f, 21f)
            lineTo(2f, 15f)
            close()
            moveTo(4.4f, 14.5f)
            lineTo(8f, 10.9f)
            lineTo(13.1f, 16f)
            lineTo(10.1f, 19f)
            lineTo(8.9f, 19f)
            close()
        }
    }.build()
}

@Composable
fun RowScope.SelectionAction(icon: ImageVector, label: String, enabled: Boolean = true, action: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tint = when {
        !enabled -> colors.onSurface.copy(alpha = .38f)
        label == "삭제" -> colors.error
        else -> colors.onSurface
    }
    Column(Modifier.weight(1f).heightIn(min = 48.dp).clickable(enabled = enabled, onClick = action)
        .padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(20.dp), tint)
        Text(label, color = tint, style = MaterialTheme.typography.labelSmall, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun PaperDot(name: String, color: androidx.compose.ui.graphics.Color, active: Boolean, action: () -> Unit) {
    val shape = androidx.compose.foundation.shape.CircleShape
    Box(Modifier.size(48.dp).selectable(active, onClick = action).padding(10.dp)
        .background(color, shape).border(if (active) 3.dp else 1.dp,
            if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, shape),
        contentAlignment = Alignment.Center) {
        Icon(androidx.compose.material.icons.Icons.Default.Check, name, Modifier.size(16.dp),
            tint = if (active) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent)
    }
}
