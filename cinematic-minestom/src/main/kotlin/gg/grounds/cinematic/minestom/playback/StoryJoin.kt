package gg.grounds.cinematic.minestom.playback

import gg.grounds.cinematic.story.JoinMode
import gg.grounds.cinematic.story.StoryLink
import net.minestom.server.coordinate.Pos

internal class StoryJoin(val link: StoryLink, val from: Pos, packed: Boolean) {
    val mode = if (link.mode == JoinMode.FADE && !packed) JoinMode.CUT else link.mode
    var elapsed = 0.0
    var destination: Pos? = null

    fun travel(to: Pos, t: Double): Pos {
        val u = t * t * (3 - 2 * t)
        val yawDelta = Math.IEEEremainder((to.yaw() - from.yaw()).toDouble(), 360.0)
        return Pos(
            from.x() + (to.x() - from.x()) * u,
            from.y() + (to.y() - from.y()) * u,
            from.z() + (to.z() - from.z()) * u,
            (from.yaw() + yawDelta * u).toFloat(),
            (from.pitch() + (to.pitch() - from.pitch()) * u).toFloat(),
        )
    }
}
