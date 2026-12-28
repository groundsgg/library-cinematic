package gg.grounds.cinematic.core

import kotlin.math.cos
import kotlin.math.sin

/** Local coordinates. Return null if a moving subject is unavailable. */
public fun interface Aim {
    public fun target(seconds: Double, position: Vec3): Vec3?
}

/** Degrees. Yaw zero looks along +Z, positive yaw turns toward -X, positive pitch looks down. */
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

/** Timed rotation independent of camera travel. Each pair takes the shortest turn. */
public class Pan
@JvmOverloads
constructor(keys: List<PanKey>, public val easing: Easing = Easing.SMOOTHSTEP) : Aim {
    public val keys: List<PanKey> = java.util.Collections.unmodifiableList(keys.toList())

    init {
        require(
            this.keys.isNotEmpty() &&
                this.keys.zipWithNext().all { (a, b) -> a.seconds < b.seconds }
        )
    }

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
