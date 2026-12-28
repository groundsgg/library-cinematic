package gg.grounds.cinematic.core

import kotlin.math.cos
import kotlin.math.sin

/** Local coordinates. Return null if a moving subject is unavailable. */
public fun interface Aim {
    /**
     * Returns the subject at elapsed [seconds] in the same frame as the camera [position], or null
     * to use the recorded aim.
     */
    public fun target(seconds: Double, position: Vec3): Vec3?
}

/**
 * An orientation at a time relative to the shot.
 *
 * @property seconds Nonnegative elapsed time, including holds.
 * @property yaw Heading in degrees. Zero faces +Z and positive values turn toward −X.
 * @property pitch Vertical angle in degrees from −90 (up) through 90 (down).
 */
public data class PanKey(
    public val seconds: Double,
    public val yaw: Double,
    public val pitch: Double,
) {
    init {
        require(seconds.isFinite() && seconds >= 0)
        require(yaw.isFinite() && pitch in -90.0..90.0)
    }
}

/**
 * Rotation independent of travel. Holds the first and last orientations outside the key range.
 *
 * @param keys Nonempty list in strictly increasing time order.
 * @property easing Interpolation applied separately to each shortest yaw turn.
 */
public class Pan
@JvmOverloads
constructor(keys: List<PanKey>, public val easing: Easing = Easing.SMOOTHSTEP) : Aim {
    /** Immutable snapshot of the supplied keys in playback order. */
    public val keys: List<PanKey> = java.util.Collections.unmodifiableList(keys.toList())

    init {
        require(
            this.keys.isNotEmpty() &&
                this.keys.zipWithNext().all { (a, b) -> a.seconds < b.seconds }
        )
    }

    /** Returns a point one block along the interpolated viewing direction from [position]. */
    override fun target(seconds: Double, position: Vec3): Vec3 {
        require(seconds.isFinite())
        val index = keys.binarySearchBy(seconds) { it.seconds }
        val next = if (index >= 0) index else index.inv()
        val a = keys[(next - 1).coerceAtLeast(0)]
        val b = keys[next.coerceAtMost(keys.lastIndex)]
        val t =
            if (a == b) 0.0 else easing.progress((seconds - a.seconds) / (b.seconds - a.seconds))
        val start = a.yaw % 360.0
        val delta = Math.IEEEremainder(b.yaw % 360.0 - start, 360.0)
        val yaw = Math.toRadians(start + delta * t)
        val pitch = Math.toRadians(a.pitch + (b.pitch - a.pitch) * t)
        return position + Vec3(-sin(yaw) * cos(pitch), -sin(pitch), cos(yaw) * cos(pitch))
    }
}
