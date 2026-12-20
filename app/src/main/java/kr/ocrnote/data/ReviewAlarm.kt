package kr.ocrnote.data

import android.Manifest
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.time.ZonedDateTime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kr.ocrnote.MainActivity
import kr.ocrnote.core.note.nextReminder

internal const val REVIEW_ACTION = "kr.ocrnote.REVIEW"
internal val Context.reviewPrefs get() = getSharedPreferences("reviews", Context.MODE_PRIVATE)
internal val Context.reviewMinute get() = reviewPrefs.getInt("minute", 20 * 60)

internal fun Context.scheduleReview() {
    val alarm = getSystemService(AlarmManager::class.java) ?: return
    val pending = PendingIntent.getBroadcast(this, 0,
        Intent(this, ReviewAlarm::class.java).setAction(REVIEW_ACTION), PendingIntent.FLAG_IMMUTABLE)
    if (!reviewPrefs.getBoolean("notify", false)) {
        alarm.cancel(pending)
        return
    }
    val next = nextReminder(ZonedDateTime.now(), reviewMinute)
    alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), pending)
}

class ReviewAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        context.scheduleReview()
        if (intent.action != REVIEW_ACTION || !context.reviewPrefs.getBoolean("notify", false)) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                notifyDue(context)
            } finally {
                pending.finish()
            }
        }
    }

    internal suspend fun notifyDue(context: Context) {
        val prefs = context.reviewPrefs
        val today = java.time.LocalDate.now().toEpochDay()
        if (prefs.getLong("sent", -1) == today) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (!manager.areNotificationsEnabled()) return
        val db = context.notesDatabase()
        val count = try {
            db.reviews().cards(prefs.getBoolean("auto", false)).first().count { it.due <= today }
        } finally { db.close() }
        if (count == 0 || !prefs.getBoolean("notify", false)) return
        manager.createNotificationChannel(NotificationChannel("review", "복습", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java).setAction(REVIEW_ACTION), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(context, "review")
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("오늘 복습 ${count}개")
            .setContentIntent(open).setAutoCancel(true).build()
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) return
        manager.notify(17, notification)
        prefs.edit().putLong("sent", today).apply()
    }
}
