package gg.grounds.cinematic.editor

/** Viewer-local preview time. A hard cut with simultaneous arrivals has one visible stop. */
class PreviewClock(plan: CompiledCinematic) {
    private val stops = plan.arrivals.map { it.seconds }.distinct()
    val count
        get() = stops.size

    var seconds = 0.0
        private set

    var paused = false
        private set

    private var anchor: Long? = null
    private var offset = 0.0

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

    fun pause() {
        paused = true
    }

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

    fun previous() {
        val i = index
        jump(if (seconds > stops[i]) i else (i - 1).coerceAtLeast(0))
    }

    fun next() = jump((index + 1).coerceAtMost(stops.lastIndex))
}
