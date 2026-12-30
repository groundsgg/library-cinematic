package gg.grounds.cinematic.scene

import gg.grounds.cinematic.core.*
import kotlin.math.*

/** Weather targets for the current viewer. */
public enum class Sky {
    CLEAR,
    RAIN,
    THUNDER,
}

/**
 * Optional changes at a camera point. Unspecified fields leave other tracks alone.
 *
 * @property timeOfDay Minecraft day tick from 0 to 23999. Consecutive keys advance through
 *   midnight.
 * @property weather Target sky conditions. Rain and thunder levels blend between consecutive keys.
 * @property shake Peak angular displacement in degrees per axis, from zero to ten.
 * @property shakeSeconds Local shake duration in seconds. A new shake replaces a running one.
 * @property event Namespaced marker for host plugins, never executed as a command.
 */
public data class SceneCue
@JvmOverloads
constructor(
    val timeOfDay: Int? = null,
    val weather: Sky? = null,
    val shake: Double? = null,
    val shakeSeconds: Double = 1.0,
    val event: String? = null,
) {
    init {
        require(timeOfDay == null || timeOfDay in 0..23999)
        require(shake == null || shake in 0.0..10.0)
        require(shakeSeconds.isFinite() && shakeSeconds > 0 && shakeSeconds <= 600)
        require(shake != null || shakeSeconds == 1.0)
        require(event == null || event.matches(Regex("[a-z0-9._-]{1,48}:[a-z0-9._/-]{1,80}")))
    }
}

/**
 * Viewer-local state. Null values leave the corresponding world settings untouched.
 *
 * @property timeOfDay Day tick with sub-tick precision.
 * @property rain Rain intensity from zero to one.
 * @property thunder Thunder intensity from zero to one.
 */
@ConsistentCopyVisibility
public data class Environment
internal constructor(val timeOfDay: Double?, val rain: Float?, val thunder: Float?) {
    /** Inherit only channels the new scene has not authored yet. */
    public fun inherit(previous: Environment?): Environment =
        Environment(
            timeOfDay ?: previous?.timeOfDay,
            rain ?: previous?.rain,
            thunder ?: previous?.thunder,
        )
}

internal class SceneTrack(arrivals: List<Arrival>) {
    // At a cut, both markers must fire, but only the last key on each track owns the frame.
    private val keys = arrivals.filter { it.cue.scene != null }
    private val clocks = keys.track { it.timeOfDay != null }
    private val skies = keys.track { it.weather != null }
    private val shakes = keys.track { it.shake != null }
    val hasEnvironment = clocks.isNotEmpty() || skies.isNotEmpty()
    val shakeEnd =
        shakes.lastOrNull()?.let { key ->
            val cue = key.cue.scene!!
            if (cue.shake == 0.0) 0.0 else key.seconds + cue.shakeSeconds
        } ?: 0.0

    private fun List<Arrival>.track(include: (SceneCue) -> Boolean) =
        filter { include(it.cue.scene!!) }.associateBy { it.seconds }.values.toList()

    private fun List<Arrival>.index(time: Double): Int {
        val hit = binarySearchBy(time) { it.seconds }
        return if (hit >= 0) hit else hit.inv() - 1
    }

    private fun List<Arrival>.blend(
        time: Double,
        value: (SceneCue) -> Double,
        period: Double? = null,
    ): Double? {
        val i = index(time)
        val a = getOrNull(i) ?: return null
        val start = value(a.cue.scene!!)
        val b = getOrNull(i + 1) ?: return start
        val delta = value(b.cue.scene!!) - start
        val t = (time - a.seconds) / (b.seconds - a.seconds)
        if (period == null) return start + delta * t
        return (start + ((delta + period) % period) * t) % period
    }

    fun environment(time: Double): Environment {
        require(time.isFinite())
        return Environment(
            clocks.blend(time, { it.timeOfDay!!.toDouble() }, 24000.0),
            skies.blend(time, { if (it.weather == Sky.CLEAR) 0.0 else 1.0 })?.toFloat(),
            skies.blend(time, { if (it.weather == Sky.THUNDER) 1.0 else 0.0 })?.toFloat(),
        )
    }

    fun shake(pose: Pose, time: Double): Pose {
        val key = shakes.getOrNull(shakes.index(time)) ?: return pose
        val cue = key.cue.scene!!
        val t = time - key.seconds
        if (t <= 0 || t >= cue.shakeSeconds || cue.shake == 0.0) return pose
        // Absolute time keeps viewers and seeks deterministic. Rotate the aim instead of
        // translating the camera through walls. Ease both ends to avoid snapping on release.
        val amplitude = Math.toRadians(cue.shake!!) * sin(PI * t / cue.shakeSeconds)
        val p = pose.position
        val x = pose.lookAt.x - p.x
        val y = pose.lookAt.y - p.y
        val z = pose.lookAt.z - p.z
        val radius = hypot(x, z)
        val length = hypot(radius, y)
        val yaw = atan2(x, z) + amplitude * sin(2 * PI * 4.3 * t)
        val pitch = (atan2(y, radius) + amplitude * sin(2 * PI * 6.7 * t)).coerceIn(-PI / 2, PI / 2)
        val r = length * cos(pitch)
        return Pose(p, Vec3(p.x + r * sin(yaw), p.y + length * sin(pitch), p.z + r * cos(yaw)))
    }
}
