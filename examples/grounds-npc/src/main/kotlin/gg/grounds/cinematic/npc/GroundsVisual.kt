package gg.grounds.cinematic.npc

import gg.grounds.cinematic.actor.ClipPose
import gg.grounds.cinematic.actor.RootPose
import gg.grounds.cinematic.core.Vec3
import gg.grounds.npc.core.animation.*
import gg.grounds.npc.core.math.NpcVector3
import gg.grounds.npc.core.model.NpcModel

/** Optional bridge for hosts using the Grounds model sampler. */
public interface GroundsVisual : NpcVisual {
    public val model: NpcModel
    override val clips: Map<String, Double>
        get() = model.animations.mapValues { it.value.lengthSeconds }

    override fun anchor(name: String): Vec3? {
        val point =
            when (name) {
                "head" -> model.headBone?.origin
                "body" -> model.bounds.center
                "feet" -> NpcVector3.ZERO
                else -> model.bones.find { it.id == name }?.origin
            } ?: return null

        return Vec3(point.x, point.y, point.z)
    }

    override fun apply(root: RootPose, clip: ClipPose, headRotation: Vec3) {
        val rotation = NpcVector3(headRotation.x, headRotation.y, headRotation.z)
        apply(root, NpcPoseSampler.sample(model, clip.clip, clip.seconds, rotation))
    }

    public fun apply(root: RootPose, pose: NpcPose)
}
