package gg.grounds.cinematic.core

import java.util.function.BiConsumer

/**
 * Motion leaving one point and ending at the next.
 *
 * @property speed Positive average blocks per second before duration scaling.
 * @property seconds Optional fixed travel duration, excluding holds. Overrides speed.
 * @property easing Maps elapsed fraction to distance fraction.
 * @property cut Hold the outgoing pose for the travel time and jump at arrival.
 */
public data class Leg
@JvmOverloads
constructor(
    public val speed: Double = 5.0,
    public val seconds: Double? = null,
    public val easing: Easing = Easing.CONSTANT,
    public val cut: Boolean = false,
) {
    init {
        require(speed.isFinite() && speed > 0) { "Invalid speed" }
        require(seconds == null || (seconds.isFinite() && seconds > 0)) { "Invalid fixed duration" }
    }
}

/**
 * Immutable, reusable camera path. All times are elapsed seconds.
 *
 * @param points At least two positions with no consecutive duplicates.
 * @param legs One outgoing motion per adjacent pair of points.
 * @param curve Geometry to use between points. Cuts isolate spline tangents.
 * @param totalSeconds Optional target length. Holds and fixed legs keep their durations. Flexible
 *   legs scale proportionally.
 * @throws IllegalArgumentException for inconsistent timing, invalid geometry or excessive
 *   subdivision.
 */
public class Flight
@JvmOverloads
constructor(
    points: List<Point>,
    legs: List<Leg>,
    curve: Curve = Curve.CENTRIPETAL,
    totalSeconds: Double? = null,
) {
    private val points = points.toList()
    private val legs = legs.toList()
    private val arcs: List<Arc>
    private val entrySlope = DoubleArray(legs.size)
    private val exitSlope = DoubleArray(legs.size)
    /** Elapsed seconds at each point before its hold. The first entry is zero. */
    public val arrivals: List<Double>
    /** Length in seconds including the last hold. */
    public val duration: Double

    init {
        require(points.size >= 2 && legs.size == points.size - 1) {
            "Expected one leg between each pair of points"
        }
        // Share one subdivision budget across all legs so a long imported route cannot
        // multiply the maximum work of a single curve by its point count.
        var budget = 500_000
        arcs =
            legs.indices.map { i ->
                Arc(path(this.points, i, if (legs[i].cut) Curve.LINEAR else curve, this.legs)) {
                    require(--budget >= 0) { "Path exceeds arc sample budget" }
                }
            }
        val times =
            DoubleArray(legs.size) { i -> legs[i].seconds ?: (arcs[i].length / legs[i].speed) }
        val fixed = points.sumOf { it.holdSeconds } + legs.sumOf { it.seconds ?: 0.0 }
        val flexible = legs.indices.filter { legs[it].seconds == null }
        if (totalSeconds != null) {
            require(totalSeconds.isFinite() && totalSeconds > 0) { "Invalid target duration" }
            if (flexible.isEmpty())
                require(kotlin.math.abs(totalSeconds - fixed) < 1e-9) { "All durations are fixed" }
            else {
                require(totalSeconds > fixed) { "No time left after holds and fixed legs" }
                val factor = (totalSeconds - fixed) / flexible.sumOf { times[it] }
                for (i in flexible) times[i] *= factor
            }
        }
        // Match physical speed across smooth waypoints after all duration scaling.
        // The harmonic mean gives normalized Hermite slopes in [0, 2], so even a
        // large speed change cannot cause overshoot or reverse motion.
        for (i in 1 until legs.size) {
            val left = legs[i - 1]
            val right = legs[i]
            if (
                points[i].holdSeconds > 0 ||
                    left.cut ||
                    right.cut ||
                    left.easing != Easing.SMOOTHSTEP ||
                    right.easing != Easing.SMOOTHSTEP
            )
                continue
            val incoming = arcs[i - 1].length / times[i - 1]
            val outgoing = arcs[i].length / times[i]
            if (!incoming.isFinite() || !outgoing.isFinite() || incoming == 0.0 || outgoing == 0.0)
                continue
            exitSlope[i - 1] = 2.0 / (1.0 + incoming / outgoing)
            entrySlope[i] = 2.0 / (1.0 + outgoing / incoming)
        }
        val starts = mutableListOf(0.0)
        for (i in times.indices) {
            val departure = starts.last() + points[i].holdSeconds
            val next = departure + times[i]
            require(next.isFinite() && next > departure) { "Invalid duration for leg $i" }
            starts.add(next)
        }
        arrivals = java.util.Collections.unmodifiableList(starts)
        duration = starts.last() + points.last().holdSeconds
        require(duration.isFinite()) { "Invalid flight duration" }
    }

    private fun progress(i: Int, u: Double): Double {
        if (legs[i].easing == Easing.CONSTANT) return u
        val smooth = Easing.SMOOTHSTEP.progress(u)
        val correction = u * (1 - u) * ((1 - u) * entrySlope[i] - u * exitSlope[i])
        return (smooth + correction).coerceIn(0.0, 1.0)
    }

    /** Samples the recorded pose at [seconds], clamped to the flight including its final hold. */
    public fun sample(seconds: Double): Pose = sample(seconds, null)

    /**
     * Samples with an optional [aim] override during travel and holds. Missing or coincident
     * targets fall back to the recorded aim.
     *
     * @throws IllegalArgumentException for nonfinite time or a final target coincident with the
     *   camera.
     */
    public fun sample(seconds: Double, aim: Aim?): Pose {
        require(seconds.isFinite()) { "Invalid sample time" }
        val index = arrivals.binarySearch(seconds)
        val i = if (index >= 0) index else (index.inv() - 1).coerceAtLeast(0)
        val p = points[i]
        val departure = arrivals[i] + p.holdSeconds
        val t =
            if (i == legs.size || legs[i].cut || seconds <= departure) 0.0
            else progress(i, (seconds - departure) / (arrivals[i + 1] - departure))
        val position = if (t == 0.0) p.position else arcs[i].sample(t)
        val target = aim?.target(seconds.coerceIn(0.0, duration), position)
        if (target != null && position.distance(target) > 1e-9) return Pose(position, target)
        return Pose(position, if (t == 0.0) p.lookAt else p.lookAt.mix(points[i + 1].lookAt, t))
    }

    /**
     * Calls [emit] for each visible edge with positive [maxDeviation] in blocks. Cuts leave gaps.
     */
    public fun segments(maxDeviation: Double, emit: BiConsumer<Vec3, Vec3>) {
        var count = 0
        for ((i, arc) in arcs.withIndex()) {
            if (legs[i].cut) continue
            var last = points[i].position
            arc.cubic.flatten(maxDeviation) { _, p ->
                require(++count < 100_000)
                emit.accept(last, p)
                last = p
            }
        }
    }

    /**
     * Returns an adaptive polyline with a positive [maxDeviation] in blocks. Use [segments] to omit
     * cuts.
     */
    public fun polyline(maxDeviation: Double): List<Vec3> = buildList {
        add(points.first().position)
        for (arc in arcs) arc.cubic.flatten(maxDeviation) { _, p ->
            require(size < 100_000) { "Preview exceeds vertex budget" }
            add(p)
        }
    }
}
