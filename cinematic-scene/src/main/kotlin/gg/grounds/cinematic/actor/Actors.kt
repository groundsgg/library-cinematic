package gg.grounds.cinematic.actor

import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.validation.SceneError
import gg.grounds.cinematic.validation.assetId
import gg.grounds.cinematic.validation.failScene
import java.util.Collections
import kotlin.math.*

/** How a host resolves an actor. Shared world control always requires explicit authorization. */
public enum class ActorSource {
    /** Temporary instance created from a catalog model. */
    MODEL,
    /** Private copy of an existing character. */
    TEMPLATE,
    /** Exclusive control of a shared character. */
    WORLD,
}

/** Automatic clip selection during a leg. */
public enum class Motion {
    /** Regular movement. */
    WALK,
    /** Fast movement. */
    RUN,
    /** Crouched movement. */
    SNEAK,
    /** Airborne movement. */
    FLY,
    /** Model-specific clip. */
    CUSTOM,
}

private val resource = Regex("[a-zA-Z0-9_][a-zA-Z0-9_.:/-]{0,127}")

/** Check all axes against the portable world bounds. */
@JvmSynthetic public fun coordinate(v: Vec3): Boolean = maxOf(abs(v.x), abs(v.y), abs(v.z)) <= 3e7

@JvmSynthetic
internal fun distance(a: Vec3, b: Vec3) = hypot(hypot(a.x - b.x, a.z - b.z), a.y - b.y)

private fun mix(a: Vec3, b: Vec3, t: Double) =
    Vec3(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t)

private fun <T> snapshot(items: List<T>): List<T> = Collections.unmodifiableList(items.toList())

/**
 * A route key in scene space. Movement settings apply to the outgoing leg.
 *
 * @property position Feet in blocks.
 * @property yaw Body heading in degrees.
 * @property hold Seconds before leaving this point.
 * @property speed Blocks per second.
 * @property motion Automatic movement style.
 * @property cut Jump to the next point after holding.
 * @property custom Model clip ID for custom motion.
 */
public data class Waypoint
@JvmOverloads
constructor(
    val position: Vec3,
    val yaw: Double = 0.0,
    val hold: Double = 0.0,
    val speed: Double = 2.0,
    val motion: Motion = Motion.WALK,
    val cut: Boolean = false,
    val custom: String? = null,
) {
    init {
        require(coordinate(position) && yaw.isFinite() && hold in 0.0..600.0 && speed in 0.1..100.0)
        require(
            (motion == Motion.CUSTOM) == (custom != null) &&
                (custom == null || resource.matches(custom))
        )
    }
}

/**
 * Explicit clip window on the absolute sequence clock.
 *
 * @property start Inclusive start in seconds.
 * @property duration Positive length in seconds.
 * @property clip Model clip ID.
 * @property loop Repeat until the window ends.
 * @property speed Playback multiplier.
 * @property blend Transition time in seconds for renderers supporting blending.
 */
public data class ClipWindow
@JvmOverloads
constructor(
    val start: Double,
    val duration: Double,
    val clip: String,
    val loop: Boolean = false,
    val speed: Double = 1.0,
    val blend: Double = 0.0,
) {
    init {
        require(
            start in 0.0..86400.0 &&
                duration in 0.001..86400.0 &&
                speed in 0.01..100.0 &&
                blend in 0.0..duration &&
                resource.matches(clip)
        )
    }
}

/**
 * A gaze change on the absolute clock. Targets are actor IDs or camera, player, fixed and recorded.
 *
 * @property start Start in seconds.
 * @property target Role or reserved target.
 * @property anchor Model anchor, normally head, body or feet.
 * @property offset Scene-space offset, or absolute point for fixed.
 * @property transition Seconds to blend from the preceding target.
 * @property easing Angular interpolation curve.
 */
public data class FocusKey
@JvmOverloads
constructor(
    val start: Double,
    val target: String,
    val anchor: String = "head",
    val offset: Vec3 = Vec3(0.0, 0.0, 0.0),
    val transition: Double = 0.0,
    val easing: Easing = Easing.SMOOTHSTEP,
) {
    init {
        require(
            start in 0.0..86400.0 &&
                transition in 0.0..600.0 &&
                assetId.matches(target) &&
                resource.matches(anchor) &&
                coordinate(offset)
        )
    }
}

/**
 * Current root transform and automatic animation.
 *
 * @property position Feet.
 * @property yaw Body heading in degrees.
 * @property automatic Suggested motion or idle clip.
 * @property since Sequence time at which this movement started.
 */
public data class RootPose(
    val position: Vec3,
    val yaw: Double,
    val automatic: String,
    val since: Double,
)

/**
 * Resolved animation. Missing idle means a neutral pose.
 *
 * @property clip Model ID or null for rest.
 * @property seconds Sample time within the clip, never wall time.
 * @property blend Requested blend duration, zero for automatic movement.
 */
public data class ClipPose(val clip: String?, val seconds: Double, val blend: Double)

/**
 * A named role and its reproducible movement and animation tracks.
 *
 * @property id Unique local name.
 * @property reference Opaque host lookup key. Never interpret this as a file path.
 * @property source Ownership policy.
 * @param points Ordered route.
 * @param clips Non-overlapping manual clip windows.
 * @param gaze Timed head targets.
 */
public class Actor
@JvmOverloads
constructor(
    public val id: String,
    public val reference: String,
    points: List<Waypoint>,
    public val source: ActorSource = ActorSource.MODEL,
    clips: List<ClipWindow> = emptyList(),
    gaze: List<FocusKey> = emptyList(),
) {
    /** Immutable route. */
    public val points: List<Waypoint> = snapshot(points)
    /** Explicit animations. */
    public val clips: List<ClipWindow> = snapshot(clips)
    /** Head tracking keys. */
    public val gaze: List<FocusKey> = snapshot(gaze)
    private val times = DoubleArray(points.size)
    /** Time at which movement and the last hold finish. */
    public val end: Double

    init {
        require(assetId.matches(id) && id !in reserved && resource.matches(reference))
        require(
            points.size in 1..128 &&
                clips.size <= 128 &&
                clips.zipWithNext().all { (a, b) -> a.start + a.duration <= b.start }
        )
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val length = distance(a.position, points[i].position)
            require(a.cut || length > 1e-8)
            times[i] = times[i - 1] + a.hold + if (a.cut) 0.0 else length / a.speed
        }
        end = times.last() + points.last().hold
    }

    /** Sample a route directly, including zero-time cuts. The incoming point owns the boundary. */
    public fun root(seconds: Double): RootPose {
        require(seconds.isFinite())
        val t = seconds.coerceAtLeast(0.0)
        val i = times.indexOfLast { it <= t }
        val a = points[i]
        val start = times[i] + a.hold
        if (i == points.lastIndex || t < start) return RootPose(a.position, a.yaw, "idle", times[i])
        val b = points[i + 1]
        val f = (t - start) / (times[i + 1] - start)
        return RootPose(
            mix(a.position, b.position, f),
            a.yaw % 360 + Math.IEEEremainder(b.yaw % 360 - a.yaw % 360, 360.0) * f,
            a.custom ?: a.motion.name.lowercase(),
            start,
        )
    }

    /**
     * Resolve supported clips by duration in seconds. A completed one-shot yields to automatic
     * motion.
     */
    @JvmOverloads
    public fun animation(
        seconds: Double,
        lengths: Map<String, Double>,
        speaking: Boolean = false,
    ): ClipPose {
        val root = root(seconds)
        val window = clips.lastOrNull { it.start <= seconds && seconds < it.start + it.duration }
        fun length(id: String) = lengths[id]?.takeIf { it > 0 && it.isFinite() }
        if (window != null)
            length(window.clip)?.let { len ->
                val time = (seconds - window.start) * window.speed
                if (window.loop || time < len)
                    return ClipPose(window.clip, time % len, window.blend)
            }
        val auto = if (speaking && root.automatic == "idle") "talk" else root.automatic
        val clip = if (length(auto) != null) auto else "idle"
        val len = length(clip) ?: return ClipPose(null, 0.0, 0.0)
        return ClipPose(clip, (seconds - root.since).coerceAtLeast(0.0) % len, 0.0)
    }
}

private val reserved = setOf("camera", "player", "fixed", "recorded")

/** Resolves a moving subject or a custom model anchor in local scene space, null if absent. */
public fun interface AnchorLookup {
    /** Resolve at the same instant as camera sampling. */
    public fun find(target: String, anchor: String, seconds: Double): Vec3?
}

/**
 * Immutable bindings shared by an editable draft and its compiled sequence.
 *
 * @param actors Roles in authoring order.
 * @param focus Camera targets in time order.
 */
public class Stage
@JvmOverloads
constructor(actors: List<Actor> = emptyList(), focus: List<FocusKey> = emptyList()) {
    /** All roles. */
    public val actors: List<Actor> = snapshot(actors)
    /** Camera tracking. */
    public val focus: List<FocusKey> = snapshot(focus)
    private val roles = this.actors.associateBy { it.id }
    /** True when old camera-only encoding is sufficient. */
    public val empty: Boolean
        get() = actors.isEmpty() && focus.isEmpty()

    init {
        require(actors.size <= 32)
        val seen = mutableSetOf<String>()
        val world = mutableSetOf<String>()
        actors.forEachIndexed { i, actor ->
            if (!seen.add(actor.id)) failScene(SceneError.DUPLICATE_ID, "$.stage.actors[$i].id")
            if (actor.source == ActorSource.WORLD && !world.add(actor.reference))
                failScene(
                    SceneError.DUPLICATE_ID,
                    "$.stage.actors[$i].reference",
                    "A world actor can only be controlled once",
                )
        }
        fun check(owner: String, keys: List<FocusKey>, field: String) {
            require(keys.size <= 128)
            keys.forEachIndexed { i, key ->
                val previous = keys.getOrNull(i - 1)
                if (
                    previous != null &&
                        (previous.start >= key.start ||
                            previous.start + previous.transition > key.start)
                )
                    failScene(SceneError.INVALID_TIME, "$field[$i].start")
                if (key.target == owner || (key.target !in reserved && key.target !in roles))
                    failScene(
                        SceneError.UNKNOWN_REFERENCE,
                        "$field[$i].target",
                        "Invalid gaze target for $owner",
                    )
            }
        }
        check("camera", focus, "$.stage.focus")
        actors.forEachIndexed { i, actor -> check(actor.id, actor.gaze, "$.stage.actors[$i].gaze") }
    }

    /** Validate against the resolved sequence length before taking control. */
    public fun validate(duration: Double) {
        require(duration.isFinite() && duration >= 0)
        fun check(end: Double, field: String) {
            if (end > duration + 1e-8)
                failScene(SceneError.INVALID_TIME, field, "Actor track exceeds sequence duration")
        }
        fun gaze(keys: List<FocusKey>, field: String) {
            keys.forEachIndexed { i, key -> check(key.start + key.transition, "$field[$i]") }
        }
        gaze(focus, "$.stage.focus")
        actors.forEachIndexed { i, actor ->
            val field = "$.stage.actors[$i]"
            check(actor.end, "$field.points")
            gaze(actor.gaze, "$field.gaze")
            actor.clips.forEachIndexed { j, clip ->
                check(clip.start + clip.duration, "$field.clips[$j]")
            }
        }
    }

    /** Resolve gaze from a recorded pose. Supply camera and player positions through [lookup]. */
    @JvmOverloads
    public fun look(
        owner: String,
        seconds: Double,
        base: Pose,
        lookup: AnchorLookup? = null,
    ): Pose {
        require(seconds.isFinite())
        val keys = if (owner == "camera") focus else roles.getValue(owner).gaze
        val i = keys.indexOfLast { it.start <= seconds }
        if (i < 0) return base
        fun aim(k: FocusKey?): Vec3 {
            if (k == null || k.target == "recorded") return base.lookAt
            val at =
                when (k.target) {
                    "fixed" -> Vec3(0.0, 0.0, 0.0)
                    else ->
                        lookup?.find(k.target, k.anchor, seconds)
                            ?: roles[k.target]?.root(seconds)?.position?.let {
                                val height =
                                    when (k.anchor) {
                                        "head" -> 1.62
                                        "body" -> 0.9
                                        "feet" -> 0.0
                                        else -> return base.lookAt
                                    }
                                Vec3(it.x, it.y + height, it.z)
                            }
                            ?: return base.lookAt
                }
            val result = Vec3(at.x + k.offset.x, at.y + k.offset.y, at.z + k.offset.z)
            return if (distance(base.position, result) > 1e-8) result else base.lookAt
        }
        val key = keys[i]
        val target = aim(key)
        if (seconds >= key.start + key.transition) return Pose(base.position, target)
        // Blend angles instead of world positions so opposite targets never cross the eye.
        fun angles(v: Vec3): Pair<Double, Double> {
            val x = v.x - base.position.x
            val z = v.z - base.position.z
            return atan2(-x, z) to atan2(v.y - base.position.y, hypot(x, z))
        }
        val (a, b) = angles(aim(keys.getOrNull(i - 1)))
        val (c, d) = angles(target)
        val t = (seconds - key.start) / key.transition
        val f = if (key.easing == Easing.CONSTANT) t else t * t * (3 - 2 * t)
        val yaw = a + Math.IEEEremainder(c - a, 2 * PI) * f
        val pitch = b + (d - b) * f
        val p = base.position
        return Pose(
            p,
            Vec3(p.x - sin(yaw) * cos(pitch), p.y + sin(pitch), p.z + cos(yaw) * cos(pitch)),
        )
    }
}

@JvmSynthetic
/** Check that retained roles exist in both casts and use the same model. */
public fun Stage.validateRoles(next: Stage, keep: Set<String>) {
    for (id in keep) {
        val role = requireNotNull(actors.find { it.id == id })
        require(
            next.actors.any {
                it.id == id && it.reference == role.reference && it.source == role.source
            }
        )
    }
}
