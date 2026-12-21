package kr.ocrnote.core.note

// 강의 녹음과 필기 시점을 잇는 계산. 화면·플랫폼과 무관하다.

val PLAYBACK_SPEEDS = listOf(.75f, 1f, 1.25f, 1.5f, 2f)
const val SKIP_MS = 10_000L
const val DIM_ALPHA = 64

/** 획·글상자가 쓰인 시점. 녹음이 지워지면 [id]만 null이 되고 필기는 남는다. */
data class Stamp(val recordingId: String, val ms: Long)

/** 획 하나의 시작 시각(녹음 시작부터의 ms). 마지막 점이 찍힌 지금에서 점 사이 시간을 되감는다. */
fun strokeStartMs(nowMs: Long, deltas: List<Int>): Long = (nowMs - deltas.sumOf { it.coerceAtLeast(0).toLong() }).coerceAtLeast(0)

/** 재생 위치를 [delta]만큼 옮기되 0과 길이 사이로 맞춘다. */
fun seekPosition(position: Long, delta: Long, duration: Long): Long =
    (position + delta).coerceIn(0, maxOf(0, duration))

/** 속도 단추를 누를 때마다 다음 속도(0.75~2배)로 돌아간다. */
fun nextSpeed(speed: Float): Float {
    val at = PLAYBACK_SPEEDS.indexOfFirst { it >= speed - .001f }
    return if (at < 0) PLAYBACK_SPEEDS.first() else PLAYBACK_SPEEDS[(at + 1) % PLAYBACK_SPEEDS.size]
}

fun speedLabel(speed: Float): String = (if (speed % 1f == 0f) "${speed.toInt()}" else "%.2f".format(speed).trimEnd('0')) + "배"

/** 1:05, 1:02:03 처럼 보여 준다. */
fun clock(ms: Long): String {
    val seconds = (ms.coerceAtLeast(0) / 1000)
    val h = seconds / 3600
    val m = seconds / 60 % 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/**
 * 재생 중 그 시점까지 쓴 획만 진하게 보인다. 재생하는 녹음과 다른 녹음의 획,
 * 시점이 없는 획은 흐리게 하지 않는다.
 */
fun isDimmed(stamp: Stamp?, playing: String?, position: Long, enabled: Boolean): Boolean =
    enabled && playing != null && stamp != null && stamp.recordingId == playing && stamp.ms > position

/** 녹음 파일 위치(공책 폴더 기준). id는 UUID 모양만 허용해 경로 조작을 막는다. */
fun recordingPath(id: String): String {
    require(id.matches(Regex("[a-f0-9-]{36}")))
    return "recordings/$id.m4a"
}
