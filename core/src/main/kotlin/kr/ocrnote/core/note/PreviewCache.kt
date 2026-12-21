package kr.ocrnote.core.note

import kotlin.math.max
import kotlin.math.roundToInt

/** 쪽 미리보기 폭(픽셀). 수백 쪽에서도 빠르게 그리려고 작게 잡는다. */
const val PREVIEW_WIDTH = 120

/** 쪽 크기 비율을 지켜 미리보기 크기를 정한다. */
fun previewSize(pageWidth: Float, pageHeight: Float, width: Int = PREVIEW_WIDTH): Pair<Int, Int> {
    if (pageWidth <= 0f || pageHeight <= 0f) return width to width
    return width to max(1, (width * pageHeight / pageWidth).roundToInt())
}

/** 개수 기준 LRU 메모리 캐시. 가장 오래 안 쓴 항목부터 버린다. */
class LruCache<K : Any, V : Any>(private val capacity: Int) {
    private val map = object : LinkedHashMap<K, V>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>) = size > capacity
    }

    init { require(capacity > 0) }

    @Synchronized operator fun get(key: K): V? = map[key]
    @Synchronized operator fun set(key: K, value: V) { map[key] = value }
    @Synchronized fun remove(key: K) { map.remove(key) }
    @Synchronized fun clear() = map.clear()
    @get:Synchronized val size get() = map.size
}

/** 스크롤 중에는 회색 자리만, 멈추면 그린다. */
class ScrollSettle(private val quietMs: Long = 120) {
    private var last = Long.MIN_VALUE / 2
    fun scrolled(now: Long) { last = now }
    fun settled(now: Long) = now - last >= quietMs
}

/** 보이는 쪽 범위 밖의 요청은 취소한다. */
fun staleRequests(pending: Collection<Int>, visible: IntRange, margin: Int = 6): List<Int> =
    pending.filter { it < visible.first - margin || it > visible.last + margin }

/** 미리보기 디스크 캐시 파일 이름. 쪽 내용이 바뀌면 [version]이 달라진다. */
fun previewFileName(source: String, page: Int, version: Long) = "p-${source.hashCode().toUInt()}-$page-$version.png"
