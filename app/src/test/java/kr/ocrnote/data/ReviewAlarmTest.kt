package kr.ocrnote.data

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kr.ocrnote.core.note.Content
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReviewAlarmTest {
    @Test fun countOnlyOnceAndPermissionRequired() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = checkNotNull(app.getSystemService(NotificationManager::class.java))
        val alarm = ReviewAlarm()
        app.reviewPrefs.edit().putBoolean("notify", true).putBoolean("auto", true).apply()
        assertEquals(1200, app.reviewMinute)
        runBlocking(Dispatchers.IO) {
            val db = app.notesDatabase()
            try {
                val store = NoteStore(db, app.filesDir)
                val source = Document(Note(title = "개인 공책")).insert(0, listOf(Content("개인 내용"))).first
                store.save(source)
                val sheet = source.sheets.first()
                store.createExcerpt(source.note, sheet.page, emptyList(), sheet.elements,
                    "개인 내용", listOf("default-0"))
            } finally { db.close() }
            shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
            alarm.notifyDue(app)
            assertTrue(manager.activeNotifications.isEmpty())
            shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            alarm.notifyDue(app)
            val notification = manager.activeNotifications.single().notification
            assertEquals("오늘 복습 1개", notification.extras.getString(Notification.EXTRA_TITLE))
            assertNull(notification.extras.getCharSequence(Notification.EXTRA_TEXT))
            assertEquals(REVIEW_ACTION, shadowOf(notification.contentIntent).savedIntent.action)
            manager.cancelAll()
            alarm.notifyDue(app)
            assertTrue(manager.activeNotifications.isEmpty())
        }
    }
}
