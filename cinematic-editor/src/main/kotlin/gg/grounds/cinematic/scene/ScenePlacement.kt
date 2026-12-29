package gg.grounds.cinematic.scene

import gg.grounds.cinematic.actor.FocusKey
import gg.grounds.cinematic.core.Pose
import gg.grounds.cinematic.core.Vec3
import kotlin.math.*

internal class ScenePlacement(
    private val origin: Vec3,
    private val destination: Vec3,
    angle: Double,
) {
    val yaw = angle % 360
    private val c = cos(Math.toRadians(yaw))
    private val s = sin(Math.toRadians(yaw))

    init {
        require(yaw.isFinite())
    }

    private fun rotate(v: Vec3) = Vec3(c * v.x - s * v.z, v.y, s * v.x + c * v.z)

    fun point(v: Vec3): Vec3 {
        val d = rotate(Vec3(v.x - origin.x, v.y - origin.y, v.z - origin.z))
        return Vec3(destination.x + d.x, destination.y + d.y, destination.z + d.z)
    }

    fun focus(key: FocusKey) =
        key.copy(offset = if (key.target == "fixed") point(key.offset) else rotate(key.offset))

    fun then(next: ScenePlacement) = ScenePlacement(origin, next.point(destination), yaw + next.yaw)

    fun pose(raw: Pose) = Pose(point(raw.position), point(raw.lookAt))
}
