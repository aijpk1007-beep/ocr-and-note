package kr.ocrnote.ui.note

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

// Which system bars are hidden while writing. Everything else is shown again on leaving.
internal fun hiddenBars(navigation: Boolean, status: Boolean): Int =
    (if (navigation) WindowInsetsCompat.Type.navigationBars() else 0) or
        (if (status) WindowInsetsCompat.Type.statusBars() else 0)

internal fun applyBars(hide: (Int) -> Unit, show: (Int) -> Unit, hidden: Int) {
    val all = WindowInsetsCompat.Type.systemBars()
    show(all and hidden.inv())
    if (hidden != 0) hide(hidden)
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

// Bars slide in briefly on an edge swipe and hide again. Leaving the editor (or this composition
// for any reason, such as rotation) always restores them; resuming re-hides them.
@Composable
internal fun HideSystemBars(navigation: Boolean, status: Boolean) {
    val view = LocalView.current
    val window = view.context.activity()?.window ?: return
    val controller = remember(window, view) { WindowCompat.getInsetsController(window, view) }
    fun apply() {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        applyBars(controller::hide, controller::show, hiddenBars(navigation, status))
    }
    DisposableEffect(controller, navigation, status) {
        apply()
        onDispose { applyBars(controller::hide, controller::show, 0) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { apply() }
}
