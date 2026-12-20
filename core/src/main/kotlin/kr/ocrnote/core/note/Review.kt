package kr.ocrnote.core.note

import java.time.ZonedDateTime

enum class Recall(val label: String) { FORGOT("모름"), UNSURE("헷갈림"), KNOWN("앎") }

// 모르면 처음으로, 헷갈리면 간격을 절반으로 줄인다.
fun nextInterval(days: Int, recall: Recall): Int = when (recall) {
    Recall.FORGOT -> 1
    Recall.UNSURE -> (days / 2).coerceIn(1, 365)
    Recall.KNOWN -> when {
        days < 1 -> 1
        days < 3 -> 3
        days < 7 -> 7
        else -> days.coerceAtMost(183).times(2).coerceAtMost(365)
    }
}

fun nextReminder(now: ZonedDateTime, minute: Int): ZonedDateTime {
    fun at(days: Long) = now.toLocalDate().plusDays(days).atStartOfDay()
        .plusMinutes(minute.toLong()).atZone(now.zone)
    return at(0).takeIf { it.isAfter(now) } ?: at(1)
}
