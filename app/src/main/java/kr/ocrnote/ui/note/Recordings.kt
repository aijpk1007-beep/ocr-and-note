package kr.ocrnote.ui.note

import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kr.ocrnote.Recorder
import kr.ocrnote.core.note.*
import kr.ocrnote.data.*
import kr.ocrnote.ui.*

/** 녹음 이름. 저장 구조를 바꾸지 않으려고 기기 안 설정에 둔다(백업에는 들어가지 않는다). */
internal class RecordingNames(context: android.content.Context) {
    private val prefs = context.getSharedPreferences("recordingNames", android.content.Context.MODE_PRIVATE)
    fun name(id: String): String? = prefs.getString(id, null)?.takeIf { it.isNotBlank() }
    fun rename(id: String, value: String) = prefs.edit {
        if (value.isBlank()) remove(id) else putString(id, value.trim().take(40))
    }
}

/** 강의 녹음 재생기. 필기의 시점과 이어져 재생 위치에 맞춰 획을 흐리게 한다. */
internal class LecturePlayer(private val files: File, private val store: NoteStore) {
    var recordings by mutableStateOf(emptyList<Recording>())
        private set
    var open by mutableStateOf(false)
    var current by mutableStateOf<Recording?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var position by mutableLongStateOf(0)
        private set
    var duration by mutableLongStateOf(0)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var dim by mutableStateOf(true)
    var error by mutableStateOf<String?>(null)
    private var media: MediaPlayer? = null

    suspend fun load(note: String) {
        val list = withContext(Dispatchers.IO) { store.recordings(note) }
        recordings = list
        if (current != null && list.none { it.id == current?.id }) stopPlayback()
    }

    fun dims(stroke: Stroke) = stroke.recordingId != null &&
        isDimmed(Stamp(stroke.recordingId, stroke.recordingMs), current?.id, position, dim && open)

    private fun stopPlayback() {
        media?.release()
        media = null
        current = null
        playing = false
        position = 0
        duration = 0
    }

    private fun applySpeed() {
        val player = media ?: return
        runCatching { player.playbackParams = player.playbackParams.setSpeed(speed) }
    }

    /** 이 녹음의 [from] ms부터 재생한다. 같은 녹음이면 위치만 옮긴다. */
    fun play(recording: Recording, from: Long = 0) {
        if (Recorder.live?.id == recording.id) {
            error = "녹음 중인 파일은 끝낸 뒤에 들을 수 있습니다."
            return
        }
        error = null
        if (current?.id != recording.id || media == null) {
            stopPlayback()
            val player = MediaPlayer()
            try {
                val file = File(files, recordingPath(recording.id))
                if (!file.isFile) throw java.io.FileNotFoundException()
                player.setDataSource(file.path)
                player.prepare()
            } catch (e: Exception) {
                player.release()
                error = "녹음 파일을 열 수 없습니다."
                return
            }
            player.setOnCompletionListener {
                playing = false
                position = duration
            }
            media = player
            current = recording
            duration = player.duration.toLong().coerceAtLeast(recording.durationMs)
        }
        val player = media ?: return
        val at = seekPosition(0, from, duration)
        player.seekTo(at.toInt())
        position = at
        player.start()
        applySpeed()
        playing = true
    }

    /** 획·글상자에 적힌 시점으로 간다. 이 공책의 녹음이 아니면 아무것도 하지 않는다. */
    fun playAt(id: String?, ms: Long): Boolean {
        val recording = recordings.find { it.id == id } ?: return false
        play(recording, ms)
        return true
    }

    fun toggle() {
        val player = media
        if (player == null) {
            (current ?: recordings.lastOrNull())?.let { play(it) }
        } else if (playing) {
            player.pause()
            playing = false
        } else {
            if (position >= duration) player.seekTo(0)
            player.start()
            applySpeed()
            playing = true
        }
    }

    fun skip(delta: Long) {
        val player = media ?: return
        position = seekPosition(player.currentPosition.toLong(), delta, duration)
        player.seekTo(position.toInt())
    }

    fun seek(ms: Long) {
        val player = media ?: return
        position = ms.coerceIn(0, duration)
        player.seekTo(position.toInt())
    }

    fun cycleSpeed() {
        speed = nextSpeed(speed)
        if (playing) applySpeed()
    }

    fun tick() {
        val player = media ?: return
        if (playing) position = player.currentPosition.toLong().coerceAtMost(duration)
    }

    /** 화면 시험용: 소리를 내지 않고 재생 위치만 보인다. */
    internal fun showAt(recording: Recording, at: Long) {
        current = recording
        duration = recording.durationMs
        position = at
    }

    /** 이미 지워진 녹음을 놓는다. 호출한 쪽이 파일·DB를 먼저 지운다. */
    fun forget(id: String) {
        recordings = recordings.filterNot { it.id == id }
        if (current?.id == id) stopPlayback()
    }

    fun release() {
        media?.release()
        media = null
        playing = false
    }
}

@Composable
internal fun RecordingBadge() {
    val live = Recorder.live ?: return
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(live) {
        while (true) {
            now = android.os.SystemClock.elapsedRealtime()
            delay(500)
        }
    }
    Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(MaterialTheme.colorScheme.error, CircleShape))
        Spacer(Modifier.width(4.dp))
        Text(clock(now - live.startedAt), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun PlaybackBar(model: NotesModel) {
    val player = model.player
    // 재생 단추를 누르면 녹음 목록이 먼저 뜬다.
    var list by remember { mutableStateOf(true) }
    val appContext = LocalContext.current.applicationContext
    val names = remember { RecordingNames(appContext) }
    var renaming by remember { mutableStateOf<Recording?>(null) }
    var removing by remember { mutableStateOf<Recording?>(null) }
    LaunchedEffect(player.playing) {
        while (player.playing) {
            player.tick()
            delay(100)
        }
    }
    renaming?.let { target ->
        NameDialog("녹음 이름", names.name(target.id).orEmpty(), { renaming = null }) {
            names.rename(target.id, it)
            renaming = null
        }
    }
    removing?.let { target ->
        ConfirmDelete("이 녹음을 지울까요? 필기는 남고 녹음과의 연결만 사라집니다.", { removing = null }) {
            removing = null
            model.deleteRecording(target)
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ToolIcon(Icons.Default.Replay10, "10초 뒤로", player.current != null) { player.skip(-SKIP_MS) }
                ToolIcon(if (player.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    if (player.playing) "멈춤" else "재생", player.recordings.isNotEmpty()) { player.toggle() }
                ToolIcon(Icons.Default.Forward10, "10초 앞으로", player.current != null) { player.skip(SKIP_MS) }
                Text("${clock(player.position)} / ${clock(player.duration)}", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                ToolIcon(Icons.AutoMirrored.Filled.QueueMusic, "녹음 목록") { list = !list }
                ToolIcon(Icons.Default.Close, "재생 막대 닫기") {
                    list = false
                    player.open = false
                    player.release()
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                SmallAction(speedLabel(player.speed)) { player.cycleSpeed() }
                SmallAction(if (player.dim) "흐리게 ✓" else "흐리게") { player.dim = !player.dim }
                Slider(player.position.toFloat(), { player.seek(it.toLong()) },
                    Modifier.weight(1f).padding(horizontal = 8.dp), enabled = player.current != null,
                    valueRange = 0f..maxOf(1f, player.duration.toFloat()))
            }
            player.error?.let { Muted(it) }
            if (list || player.recordings.isEmpty()) {
                if (player.recordings.isEmpty()) Muted("이 공책에 녹음이 없습니다. 마이크 단추로 녹음을 시작하세요.")
                for ((index, recording) in player.recordings.withIndex()) Row(verticalAlignment = Alignment.CenterVertically) {
                    val live = Recorder.live?.id == recording.id
                    val doc = model.document
                    val page = doc?.sheets?.indexOfFirst { sheet ->
                        sheet.strokes.any { it.recordingId == recording.id } || sheet.elements.any { it.recordingId == recording.id }
                    }?.takeIf { it >= 0 }
                    val title = names.name(recording.id) ?: "녹음 ${index + 1}"
                    val date = remember(recording.startedAt) {
                        java.text.SimpleDateFormat("M월 d일 HH:mm", java.util.Locale.KOREA).format(java.util.Date(recording.startedAt))
                    }
                    if (doc != null && page != null) Box(Modifier.size(width = 28.dp, height = 36.dp).clipToBounds()) {
                        PaperSheet(doc.sheets[page], model, 28.dp, preview = true)
                    }
                    TextButton({
                        // 녹음할 때 쓰던 쪽으로 가서 재생한다.
                        if (page != null) model.scrollTo = page
                        player.play(recording)
                    }, Modifier.weight(1f), enabled = !live) {
                        Text("$title · $date · ${if (live) "녹음 중" else clock(recording.durationMs)}" +
                            (page?.let { " · ${it + 1}쪽" } ?: ""), maxLines = 2,
                            color = if (player.current?.id == recording.id) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface)
                    }
                    SmallAction("이름", !live) { renaming = recording }
                    SmallAction("삭제", !live) { removing = recording }
                }
            }
        }
    }
}
