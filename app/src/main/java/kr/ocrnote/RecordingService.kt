package kr.ocrnote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.UUID
import kr.ocrnote.core.note.recordingPath
import kr.ocrnote.data.Recording
import kr.ocrnote.data.notesDatabase

/** 지금 녹음 중인 것. startedAt은 [SystemClock.elapsedRealtime] 기준이다. */
class LiveRecording(val id: String, val noteId: String, val startedAt: Long)

/** 화면과 서비스가 함께 보는 녹음 상태. 같은 프로세스 안에서만 쓴다. */
object Recorder {
    var live by mutableStateOf<LiveRecording?>(null)
        internal set
    // 녹음이 끝나 목록을 다시 읽어야 할 때마다 올라간다.
    var version by mutableIntStateOf(0)
        internal set
    var failed by mutableStateOf(false)
        internal set

    fun start(context: Context, noteId: String) {
        failed = false
        context.startForegroundService(Intent(context, RecordingService::class.java)
            .setAction(RecordingService.START).putExtra("note", noteId))
    }

    fun stop(context: Context) {
        context.startService(Intent(context, RecordingService::class.java).setAction(RecordingService.STOP))
    }
}

// 앱을 나가도 녹음이 이어지도록 마이크 종류의 foreground service로 돈다.
// 알림에는 공책 이름을 넣지 않는다.
class RecordingService : Service() {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var current: LiveRecording? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> start(intent.getStringExtra("note"))
            else -> stop()
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "강의 녹음", NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, packageManager.getLaunchIntentForPackage(packageName), flags)
        val stop = PendingIntent.getService(this, 1, Intent(this, RecordingService::class.java).setAction(STOP), flags)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("녹음 중")
            .setContentText("필기와 함께 녹음하고 있습니다")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "녹음 끝내기", stop).build())
            .build()
    }

    private fun start(noteId: String?) {
        val notice = notification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(ID, notice)
        if (noteId == null || current != null) return fail()
        val id = UUID.randomUUID().toString()
        val target = File(filesDir, recordingPath(id)).also { it.parentFile!!.mkdirs() }
        try {
            @Suppress("DEPRECATION")
            val media = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
            media.setAudioSource(MediaRecorder.AudioSource.MIC)
            media.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            media.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            media.setAudioEncodingBitRate(64_000)
            media.setAudioSamplingRate(44_100)
            media.setOutputFile(target.path)
            // 저장 공간이 모자라는 등 녹음기가 스스로 멈추면 거기까지를 저장한다.
            media.setOnErrorListener { _, _, _ -> stop() }
            media.prepare()
            media.start()
            recorder = media
        } catch (e: Exception) {
            target.delete()
            return fail()
        }
        file = target
        val live = LiveRecording(id, noteId, SystemClock.elapsedRealtime())
        current = live
        val context = applicationContext
        Thread {
            val db = context.notesDatabase()
            try { db.notes().put(Recording(id, noteId)) } finally { db.close() }
            Recorder.live = live
        }.start()
    }

    private fun fail() {
        Recorder.failed = true
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stop() {
        val live = current
        val media = recorder
        recorder = null
        current = null
        if (live == null || media == null) return fail()
        val length = SystemClock.elapsedRealtime() - live.startedAt
        runCatching { media.stop() }
        media.release()
        val context = applicationContext
        val saved = file
        Thread {
            val db = context.notesDatabase()
            try {
                // 너무 짧아 파일이 만들어지지 않았다면 목록에 남기지 않는다.
                if (saved?.length()?.let { it > 0 } == true) db.notes().setDuration(live.id, length)
                else db.notes().deleteRecording(live.id)
            } finally { db.close() }
            Recorder.live = null
            Recorder.version++
        }.start()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        // 시스템이 서비스를 먼저 끝내도 녹음기를 놓아 파일을 닫는다.
        if (current != null) stop()
        super.onDestroy()
    }

    companion object {
        const val START = "kr.ocrnote.recording.START"
        const val STOP = "kr.ocrnote.recording.STOP"
        private const val CHANNEL = "recording"
        private const val ID = 4101
    }
}
