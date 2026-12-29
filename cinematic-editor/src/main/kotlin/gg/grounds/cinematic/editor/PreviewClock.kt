package gg.grounds.cinematic.editor

/** Viewer-local preview time. A hard cut with simultaneous arrivals has one visible stop. */
public class PreviewClock(plan: CompiledCinematic) {
    private val stops = plan.arrivals.map { it.seconds }.distinct()
    /** Number of distinct visible stops across all shots. */
    public val count: Int
        get() = stops.size

    /** Current elapsed seconds, including any time after the last camera point. */
    public var seconds: Double = 0.0
        private set

    /** True when ticks retain the current time. */
    public var paused: Boolean = false
        private set

    private val duration = plan.duration
    /** Rate changes re-anchor on the next tick without moving the playhead. */
    public var speed: Double = 1.0
        set(value) {
            require(value in 0.1..4.0)
            field = value
            offset = seconds
            anchor = null
        }

    /** Increments when a tick wraps, even if it skips a whole loop. Seek visual state on change. */
    public var wraps: Long = 0L
        private set

    /** Active loop bounds. The endpoint wraps to the start. */
    public var range: ClosedFloatingPointRange<Double>? = null
        private set

    /** Restrict playback to [start] inclusive through [end] exclusive. */
    public fun loop(start: Double, end: Double) {
        require(start >= 0 && end <= duration && end - start >= 0.001)
        range = start..end
        if (seconds < start || seconds >= end) {
            seconds = start
            offset = start
            anchor = null
        }
    }

    /** Continue from the current frame without wrapping. */
    public fun clearLoop() {
        range = null
    }

    /** Inspect an absolute frame. Seeking outside the loop cancels the loop. */
    public fun seek(time: Double) {
        require(time in 0.0..duration)
        range?.let { if (time < it.start || time >= it.endInclusive) clearLoop() }
        seconds = time
        pause()
    }

    /** Step in server frames, clamped to the camera timeline. */
    public fun step(frames: Int): Unit = seek((seconds + frames / 20.0).coerceIn(0.0, duration))

    private var anchor: Long? = null
    private var offset = 0.0

    /** Zero-based visible stop at or immediately before the current time. */
    public val index: Int
        get() {
            val hit = stops.binarySearch(seconds)
            return if (hit >= 0) hit else hit.inv() - 1
        }

    /** Call only after camera preparation. Allow time for final captions beyond the last point. */
    public fun tick(now: Long): Double {
        if (!paused) {
            val start = anchor ?: now.also { anchor = it }
            seconds = offset + (now - start) / 1e9 * speed
            range?.let {
                if (seconds >= it.endInclusive) {
                    seconds = it.start + (seconds - it.start) % (it.endInclusive - it.start)
                    wraps++
                    offset = seconds
                    anchor = now
                }
            }
        }
        return seconds
    }

    /** Hold the current frame. The host freezes visual effects separately. */
    public fun pause() {
        paused = true
    }

    /** Use the next tick as a fresh time anchor so paused time never enters playback. */
    public fun resume() {
        if (!paused) return
        offset = seconds
        anchor = null
        paused = false
    }

    /** Seek to a zero-based visible point and stay paused for inspection. */
    public fun jump(index: Int) {
        require(index in stops.indices)
        seek(stops[index])
    }

    /** Pause at the start of this leg, or one stop earlier if already on a stop. */
    public fun previous() {
        val i = index
        jump(if (seconds > stops[i]) i else (i - 1).coerceAtLeast(0))
    }

    /** Pause on the next visible stop, clamped to the last. */
    public fun next(): Unit = jump((index + 1).coerceAtMost(stops.lastIndex))
}
