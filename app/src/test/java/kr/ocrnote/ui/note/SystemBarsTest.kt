package kr.ocrnote.ui.note

import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertEquals
import org.junit.Test

class SystemBarsTest {
    private val nav = WindowInsetsCompat.Type.navigationBars()
    private val status = WindowInsetsCompat.Type.statusBars()

    private fun run(hidden: Int): Pair<Int, Int> {
        var hide = 0
        var show = 0
        applyBars({ hide = hide or it }, { show = show or it }, hidden)
        return hide to show
    }

    @Test fun editorHidesOnlyNavigationByDefault() {
        val (hide, show) = run(hiddenBars(navigation = true, status = false))
        assertEquals(nav, hide)
        check(show and status != 0 && show and nav == 0)
    }

    @Test fun statusBarIsHiddenOnRequest() {
        assertEquals(nav or status, run(hiddenBars(true, true)).first)
    }

    @Test fun leavingTheEditorRestoresEverything() {
        val (hide, show) = run(0)
        assertEquals(0, hide)
        assertEquals(WindowInsetsCompat.Type.systemBars(), show)
    }
}
