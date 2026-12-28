package gg.grounds.cinematic.core

/** Speed is in blocks per second. Fixed seconds override speed and resist rescaling. */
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

/** Immutable, reusable flight. All times are seconds relative to the start. */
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
    public val arrivals: List<Double>
    public val duration: Double

    init {
        require(points.size >= 2 && legs.size == points.size - 1) {
            "Expected one leg between each pair of points"
        }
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

    /** Clamps elapsed time to the clip, including the final hold. */
    public fun sample(seconds: Double): Pose = sample(seconds, null)

    /**
     * The optional aim runs during holds too. A missing or coincident target falls back to the
     * path.
     */
    public fun sample(seconds: Double, aim: Aim?): Pose {
        require(seconds.isFinite()) { "Invalid sample time" }
        val index = arrivals.binarySearch(seconds)
        val i = if (index >= 0) index else (index.inv() - 1).coerceAtLeast(0)
        val p = points[i]
        val departure = arrivals[i] + p.holdSeconds
        val t =
            if (i == legs.size || legs[i].cut || seconds <= departure) 0.0
            else legs[i].easing.progress((seconds - departure) / (arrivals[i + 1] - departure))
        val position = if (t == 0.0) p.position else arcs[i].sample(t)
        val target = aim?.target(seconds.coerceIn(0.0, duration), position)
        if (target != null && position.distance(target) > 1e-9) return Pose(position, target)
        return Pose(position, if (t == 0.0) p.lookAt else p.lookAt.mix(points[i + 1].lookAt, t))
    }

    /** Renderable edges only. Hard cuts are gaps in the route. */
    public fun segments(maxDeviation: Double, emit: (Vec3, Vec3) -> Unit) {
        var count = 0
        for ((i, arc) in arcs.withIndex()) {
            if (legs[i].cut) continue
            var last = points[i].position
            arc.cubic.flatten(maxDeviation) { _, p ->
                require(++count < 100_000)
                emit(last, p)
                last = p
            }
        }
    }

    /** Adaptive polyline in blocks. Shared endpoints occur once. */
    public fun polyline(maxDeviation: Double): List<Vec3> = buildList {
        add(points.first().position)
        for (arc in arcs) arc.cubic.flatten(maxDeviation) { _, p ->
            require(size < 100_000) { "Preview exceeds vertex budget" }
            add(p)
        }
    }
}
