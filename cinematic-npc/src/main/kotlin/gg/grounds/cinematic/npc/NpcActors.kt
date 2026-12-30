package gg.grounds.cinematic.npc

import gg.grounds.cinematic.actor.Actor
import gg.grounds.cinematic.actor.ActorBinding
import gg.grounds.cinematic.actor.ActorProvider
import gg.grounds.cinematic.actor.ActorSource
import gg.grounds.cinematic.actor.ClipPose
import gg.grounds.cinematic.actor.RootPose
import gg.grounds.cinematic.core.*
import java.util.function.Function
import kotlin.math.*

/**
 * A prepared visual. Keep private copies hidden from other connections, respecting host visibility.
 */
public interface NpcVisual : AutoCloseable {
    /** Map clip identifiers to durations in seconds. */
    public val clips: Map<String, Double>

    /** Return a model-local pivot in blocks, or null to use a standard anchor. */
    public fun anchor(name: String): Vec3? = null

    /**
     * Sample the exact clip time without advancing a second clock or replaying sounds. Head
     * rotation is model-local pitch, yaw and roll in degrees around X, Y and Z.
     */
    public fun apply(root: RootPose, clip: ClipPose, headRotation: Vec3)

    /** Remove the private instance or restore the shared model and its prior animation driver. */
    override fun close()
}

/**
 * Adapter for a single scene world. Reuse this registry across its simultaneous playbacks.
 * Ownership checks run on the host thread. Each host must enforce its own connection policy.
 */
public class NpcActors {
    private val owned = mutableSetOf<String>()

    /**
     * Create a per-viewer provider. [create] allocates private model or template copies. [control]
     * is opt-in and must check authorization before granting a world lease. Controllers should use
     * a canonical NPC ID for each shared reference.
     */
    @JvmOverloads
    public fun provider(
        create: Function<Actor, NpcVisual>,
        control: Function<Actor, NpcVisual>? = null,
    ): ActorProvider = ActorProvider { actor ->
        val shared = actor.source == ActorSource.WORLD
        if (shared)
            require(control != null && owned.add(actor.reference)) { "World actor unavailable" }
        try {
            val visual = if (shared) requireNotNull(control).apply(actor) else create.apply(actor)
            object : ActorBinding {
                override val clips
                    get() = visual.clips

                override fun anchor(name: String, root: RootPose): Vec3? {
                    val point = visual.anchor(name) ?: return null
                    val p = root.position
                    val theta = Math.toRadians(root.yaw)
                    return Vec3(
                        p.x + point.x * cos(theta) - point.z * sin(theta),
                        p.y + point.y,
                        p.z + point.x * sin(theta) + point.z * cos(theta),
                    )
                }

                override fun render(root: RootPose, clip: ClipPose, head: Pose) {
                    val x = head.lookAt.x - head.position.x
                    val z = head.lookAt.z - head.position.z
                    val yaw = Math.IEEEremainder(Math.toDegrees(atan2(-x, z)) - root.yaw, 360.0)
                    val pitch = Math.toDegrees(atan2(head.position.y - head.lookAt.y, hypot(x, z)))
                    visual.apply(root, clip, Vec3(pitch, -yaw, 0.0))
                }

                private var closed = false

                override fun close() {
                    if (closed) return
                    closed = true
                    try {
                        visual.close()
                    } finally {
                        if (shared) owned.remove(actor.reference)
                    }
                }
            }
        } catch (e: Exception) {
            if (shared) owned.remove(actor.reference)
            throw e
        }
    }
}
