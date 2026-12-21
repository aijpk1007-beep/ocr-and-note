package kr.ocrnote.ui

import android.view.MotionEvent
import android.view.Window
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.*
import kr.ocrnote.ui.note.PanelInput

// Only a pen can dismiss by default. Editors may also allow a screened short tap.
internal fun outsideDismiss(penDown: Boolean, fingerUp: Boolean = false, input: PanelInput? = null) =
    penDown || (fingerUp && input?.rejectFinger == false)

internal fun MotionEvent.penDown(): Boolean =
    (actionMasked == MotionEvent.ACTION_DOWN || actionMasked == MotionEvent.ACTION_POINTER_DOWN) &&
        (getToolType(actionIndex) == MotionEvent.TOOL_TYPE_STYLUS || getToolType(actionIndex) == MotionEvent.TOOL_TYPE_ERASER)

internal fun Modifier.penOutside(close: () -> Unit) = pointerInput(close) {
    awaitEachGesture {
        val down = awaitFirstDown()
        if (outsideDismiss(down.type == PointerType.Stylus || down.type == PointerType.Eraser)) {
            down.consume()
            close()
        }
    }
}

// Dialogs have their own window. Block the entire outside sequence before Android
// or the Material scrim handles it, leaving back, controls and handwriting intact.
@Composable
internal fun popupGuard(close: () -> Unit, input: PanelInput? = null, sheet: Boolean = false): Modifier {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    val dismiss by rememberUpdatedState(close)
    var bounds by remember { mutableStateOf<Rect?>(null) }
    DisposableEffect(window, input) {
        val original = window?.callback
        if (window == null || original == null) return@DisposableEffect onDispose {}
        val filter = object : Window.Callback by original {
            private var outside = false
            override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
                input?.observe(event)
                return original.dispatchGenericMotionEvent(event)
            }

            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                input?.observe(event)
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    val area = bounds ?: Rect(0f, 0f, window.decorView.width.toFloat(), window.decorView.height.toFloat())
                    outside = Offset(event.x, event.y) !in area
                }
                if (!outside) return original.dispatchTouchEvent(event)
                if (outsideDismiss(event.penDown(), event.actionMasked == MotionEvent.ACTION_UP &&
                        event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER, input)) dismiss()
                return true
            }
        }
        window.callback = filter
        onDispose {
            if (window.callback === filter) window.callback = original
            input?.resetProximity()
        }
    }
    return Modifier.onGloballyPositioned {
        bounds = (if (sheet) it.parentLayoutCoordinates ?: it else it).boundsInWindow()
    }
}

@Composable
internal fun GuardedAlert(onDismissRequest: () -> Unit, title: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit, dismissButton: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null, platformWidth: Boolean = true) {
    AlertDialog(onDismissRequest, confirmButton, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        dismissButton = dismissButton, text = text,
        properties = DialogProperties(dismissOnClickOutside = false,
            usePlatformDefaultWidth = platformWidth),
        modifier = Modifier.composed { popupGuard(onDismissRequest) }, title = title)
}

@Composable
internal fun GuardedMenu(expanded: Boolean, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(expanded, close, containerColor = MaterialTheme.colorScheme.surfaceContainer,
        properties = PopupProperties(focusable = true, dismissOnClickOutside = false)) {
        val root = LocalView.current.rootView
        val dismiss by rememberUpdatedState(close)
        DisposableEffect(root) {
            root.setOnTouchListener { view, event ->
                val outside = event.x < 0 || event.y < 0 || event.x >= view.width || event.y >= view.height
                if (outside && outsideDismiss(event.penDown())) dismiss()
                outside
            }
            onDispose { root.setOnTouchListener(null) }
        }
        content()
    }
}
