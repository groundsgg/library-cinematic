package gg.grounds.cinematic.editor

/** Viewer-local preview time. A hard cut with simultaneous arrivals has one visible stop. */
class PreviewClock(plan: CompiledCinematic) {
    private val stops = plan.arrivals.map { it.seconds }.distinct()
    /** Number of distinct visible stops across all shots. */
    val count
        get() = stops.size

    /** Current elapsed seconds, including any time after the last camera point. */
    var seconds = 0.0
        private set

    /** True when ticks retain the current time. */
    var paused = false
        private set

    private var anchor: Long? = null
    private var offset = 0.0

    /** Zero-based visible stop at or immediately before the current time. */
    val index: Int
        get() {
            val hit = stops.binarySearch(seconds)
            return if (hit >= 0) hit else hit.inv() - 1
        }

    /** Call only after camera preparation. Allow time for final captions beyond the last point. */
    fun tick(now: Long): Double {
        if (!paused) {
            val start = anchor ?: now.also { anchor = it }
            seconds = offset + (now - start) / 1e9
        }
        return seconds
    }

    /** Hold the current frame. The host freezes visual effects separately. */
    fun pause() {
        paused = true
    }

    /** Use the next tick as a fresh time anchor so paused time never enters playback. */
    fun resume() {
        if (!paused) return
        offset = seconds
        anchor = null
        paused = false
    }

    /** Seek to a zero-based visible point and stay paused for inspection. */
    fun jump(index: Int) {
        require(index in stops.indices)
        seconds = stops[index]
        pause()
    }

    /** Pause at the start of this leg, or one stop earlier if already on a stop. */
    fun previous() {
        val i = index
        jump(if (seconds > stops[i]) i else (i - 1).coerceAtLeast(0))
    }

    /** Pause on the next visible stop, clamped to the last. */
    fun next() = jump((index + 1).coerceAtMost(stops.lastIndex))
}
