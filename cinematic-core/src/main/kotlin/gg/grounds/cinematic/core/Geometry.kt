package gg.grounds.cinematic.core

import kotlin.math.sqrt

/**
 * A finite coordinate in blocks.
 *
 * @property x Horizontal X coordinate.
 * @property y Height.
 * @property z Horizontal Z coordinate.
 */
public data class Vec3(public val x: Double, public val y: Double, public val z: Double) {
    init {
        require(x.isFinite() && y.isFinite() && z.isFinite()) { "Coordinates must be finite" }
    }

    @JvmSynthetic internal operator fun plus(v: Vec3) = Vec3(x + v.x, y + v.y, z + v.z)

    @JvmSynthetic internal operator fun minus(v: Vec3) = Vec3(x - v.x, y - v.y, z - v.z)

    @JvmSynthetic internal operator fun times(t: Double) = Vec3(x * t, y * t, z * t)

    @JvmSynthetic internal fun mix(v: Vec3, t: Double) = this + (v - this) * t

    @JvmSynthetic internal fun distance(v: Vec3) = Math.hypot(Math.hypot(x - v.x, y - v.y), z - v.z)
}

/** Interpolation of camera positions between nodes. */
public enum class Curve {
    /** Connect points with straight segments. */
    LINEAR,
    /** Follow a centripetal Catmull–Rom spline through the points. */
    CENTRIPETAL,
}

/** Progress within one leg, pan interval or intensity interval. */
public enum class Easing {
    /** Linear progress over time. */
    CONSTANT,
    /**
     * Ease in and out. Consecutive smooth flight legs share speed at unheld waypoints. Other
     * intervals ease to rest at both ends.
     */
    SMOOTHSTEP;

    @JvmSynthetic
    internal fun progress(u: Double): Double =
        when (this) {
            CONSTANT -> u
            SMOOTHSTEP -> (u * u * (3 - 2 * u)).coerceIn(0.0, 1.0)
        }
}

/**
 * Camera key before its outgoing leg.
 *
 * @property position Eye coordinates.
 * @property lookAt Target in the same coordinate system, distinct from the eye.
 * @property holdSeconds Nonnegative time at this position before travel resumes.
 */
public data class Point
@JvmOverloads
constructor(
    public val position: Vec3,
    public val lookAt: Vec3,
    public val holdSeconds: Double = 0.0,
) {
    init {
        require(position.distance(lookAt) > 1e-9) { "A camera point cannot target itself" }
        require(holdSeconds.isFinite() && holdSeconds >= 0) { "Invalid hold time" }
    }
}

/**
 * A sampled camera frame.
 *
 * @property position Eye coordinates in blocks.
 * @property lookAt Point that defines the viewing direction from the eye.
 */
public data class Pose(public val position: Vec3, public val lookAt: Vec3) {
    init {
        require(position.distance(lookAt) > 1e-9) { "Camera and target coincide during playback" }
    }
}

internal data class Cubic(val a: Vec3, val b: Vec3, val c: Vec3, val d: Vec3) {
    fun at(t: Double): Vec3 {
        if (t == 0.0) return a
        if (t == 1.0) return d
        val middle = b.mix(c, t)
        return a.mix(b, t).mix(middle, t).mix(middle.mix(c.mix(d, t), t), t)
    }

    // The difference from the chord is itself a Bezier curve. Its control polygon
    // bounds both lateral deviation and uneven parameter speed on straight lines.
    @JvmSynthetic
    fun flatten(tolerance: Double, emit: (Double, Vec3) -> Unit) {
        require(tolerance.isFinite() && tolerance > 0) { "Invalid path tolerance" }
        fun split(q: Cubic, lo: Double, hi: Double, depth: Int) {
            if (
                q.b.distance(q.a.mix(q.d, 1.0 / 3)) <= tolerance &&
                    q.c.distance(q.a.mix(q.d, 2.0 / 3)) <= tolerance
            ) {
                emit(hi, q.d)
                return
            }
            require(depth < 24) { "Path precision exceeds subdivision limit" }
            val ab = q.a.mix(q.b, 0.5)
            val bc = q.b.mix(q.c, 0.5)
            val cd = q.c.mix(q.d, 0.5)
            val left = ab.mix(bc, 0.5)
            val right = bc.mix(cd, 0.5)
            val mid = left.mix(right, 0.5)
            val time = (lo + hi) / 2
            split(Cubic(q.a, ab, left, mid), lo, time, depth + 1)
            split(Cubic(mid, right, cd, q.d), time, hi, depth + 1)
        }
        split(this, 0.0, 1.0, 0)
    }
}

// Convert nonuniform Catmull-Rom tangents to Bezier controls once per leg.
// One-sided endpoint tangents are equivalent to reflected phantom points.
@JvmSynthetic
internal fun path(points: List<Point>, i: Int, curve: Curve, legs: List<Leg>): Cubic {
    val a = points[i].position
    val d = points[i + 1].position
    val h = sqrt(a.distance(d))
    require(h > 0 && h.isFinite()) { "Invalid leg $i: use holdSeconds for a stationary camera" }
    fun control(start: Vec3, end: Vec3, previous: Vec3?): Vec3 {
        if (previous == null || curve == Curve.LINEAR) return start.mix(end, 1.0 / 3)
        val k = sqrt(previous.distance(start))
        require(k > 0 && k.isFinite()) { "Duplicate or invalid adjacent points near leg $i" }
        val tangent = (start - previous) * (h / (h + k) * (h / k)) + (end - start) * (k / (h + k))
        return start + tangent * (1.0 / 3)
    }
    return Cubic(
        a,
        control(
            a,
            d,
            if (legs.getOrNull(i - 1)?.cut == true) null else points.getOrNull(i - 1)?.position,
        ),
        control(
            d,
            a,
            if (legs.getOrNull(i + 1)?.cut == true) null else points.getOrNull(i + 2)?.position,
        ),
        d,
    )
}

// Equal steps in the cubic parameter do not cover equal distances. Cache a distance-to-parameter
// table once so each viewer can sample the original curve at constant speed with one binary search.
internal class Arc(val cubic: Cubic, consume: Runnable) {
    private val distances = ArrayList<Double>()
    private val parameters = ArrayList<Double>()
    val length: Double
        get() = distances.last()

    init {
        var previous = cubic.a
        distances.add(0.0)
        parameters.add(0.0)
        cubic.flatten(0.0001) { t, p ->
            consume.run()
            val next = length + previous.distance(p)
            require(next.isFinite() && next > length) { "Unresolvable path segment" }
            distances.add(next)
            parameters.add(t)
            previous = p
        }
    }

    fun sample(fraction: Double): Vec3 {
        val distance = fraction * length
        val found = distances.binarySearch(distance)
        if (found >= 0) return cubic.at(parameters[found])
        val upper = found.inv()
        val lower = upper - 1
        val u = (distance - distances[lower]) / (distances[upper] - distances[lower])
        return cubic.at(parameters[lower] + u * (parameters[upper] - parameters[lower]))
    }
}
