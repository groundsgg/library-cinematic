package gg.grounds.cinematic.minestom.playback

import net.minestom.server.coordinate.Pos

/**
 * Starts viewers together on a shared monotonic clock. Supply distinct, unstarted [members] of the
 * same flight or compiled sequence. Drive controls and ticks through this group on one owner
 * thread. Individual viewers may leave via [Playback.skip] or [Playback.close].
 *
 * A failed viewer releases its own resources. Other viewers continue and the first exception is
 * rethrown after processing the entire frame. Do not change group speed or pause inside a callback.
 */
public class PlaybackGroup(members: Collection<Playback>) : AutoCloseable {
    private val viewers = members.toList()
    private val ready = mutableMapOf<Playback, Pos>()
    private var running = false
    private var ticking = false

    init {
        require(viewers.isNotEmpty() && viewers.distinct().size == viewers.size)
        require(
            viewers.all {
                it.fresh && it.source === viewers.first().source && it.speed == 1.0 && !it.paused
            }
        )
    }

    /** True when all viewers have completed, left, or failed. */
    public val finished: Boolean
        get() = viewers.all { it.result != null }

    /** Rate shared by all viewers. Set a positive finite multiplier between frames. */
    public var speed: Double = 1.0
        set(value) {
            check(!ticking)
            require(value.isFinite() && value > 0)
            field = value
            each { it.speed = value }
        }

    /** Hold the same frame for every viewer. Keep ticking for disconnect detection. */
    public fun pause() {
        check(!ticking)
        each { it.pause() }
    }

    /** Resume active viewers together on the next tick. */
    public fun resume() {
        check(!ticking)
        each { it.resume() }
    }

    /** Skip the remaining sequence for all viewers. */
    public fun skip(): Unit = each { it.skip() }

    /** Release all active viewers, including those still preparing terrain. */
    override fun close(): Unit = each { it.close() }

    /**
     * Supply monotonic nanoseconds once per group frame. A slow viewer has five seconds to become
     * ready before timing out. Prepared viewers keep their first pose until the barrier opens.
     */
    public fun tick(now: Long) {
        check(!ticking)
        ticking = true
        try {
            if (running) {
                each { it.tick(now) }
                return
            }
            each { viewer ->
                if (viewer !in ready) viewer.prepareFrame(now)?.let { ready[viewer] = it }
                else viewer.checkAttachment()
            }
            if (viewers.any { it.result == null && it !in ready }) return
            running = true
            try {
                each { it.begin(now, ready.getValue(it)) }
            } finally {
                ready.clear()
            }
        } finally {
            ticking = false
        }
    }

    private inline fun each(action: (Playback) -> Unit) {
        var failure: Exception? = null
        for (viewer in viewers) {
            if (viewer.result != null) continue
            try {
                action(viewer)
            } catch (e: Exception) {
                val first = failure
                if (first == null) failure = e else if (first !== e) first.addSuppressed(e)
            }
        }
        failure?.let { throw it }
    }
}
