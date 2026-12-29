package gg.grounds.cinematic.npc

import gg.grounds.cinematic.actor.Actor
import gg.grounds.cinematic.actor.ActorBinding
import gg.grounds.cinematic.actor.ActorProvider
import gg.grounds.cinematic.actor.ActorSource
import gg.grounds.cinematic.actor.ClipPose
import gg.grounds.cinematic.actor.RootPose
import gg.grounds.cinematic.core.*
import gg.grounds.npc.core.animation.*
import gg.grounds.npc.core.math.NpcVector3
import gg.grounds.npc.core.model.NpcModel
import java.util.function.Function
import kotlin.math.*

/**
 * A prepared visual. Keep private copies hidden from other connections, respecting host visibility.
 */
public interface NpcVisual : AutoCloseable {
    /** Numeric model validated by the NPC library. */
    public val model: NpcModel

    /** Publish the model-local part matrices with the sampled root in scene coordinates. */
    public fun apply(root: RootPose, pose: NpcPose)

    /** Remove the private instance or restore the shared model and its prior animation driver. */
    override fun close()
}

/**
 * Experimental, opt-in adapter built with `-PwithNpc`. Its API may change independently of the
 * portable modules. Neither core nor editor requires the NPC library.
 *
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
                private val model
                    get() = visual.model

                override val clips
                    get() = model.animations.mapValues { it.value.lengthSeconds }

                override fun anchor(name: String, root: RootPose): Vec3? {
                    val point =
                        when (name) {
                            "head" -> model.headBone?.origin
                            "body" -> model.bounds.center
                            "feet" -> NpcVector3.ZERO
                            else -> model.bones.find { it.id == name }?.origin
                        } ?: return null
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
                    // NPC's independent private clip clock cannot follow a cinematic seek.
                    // Sampling the pure model also suppresses one-shot animation sounds.
                    val pose =
                        NpcPoseSampler.sample(
                            model,
                            clip.clip,
                            clip.seconds,
                            NpcVector3(pitch, -yaw, 0.0),
                        )
                    visual.apply(root, pose)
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
