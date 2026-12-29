package gg.grounds.cinematic.npc

import gg.grounds.cinematic.actor.Actor
import gg.grounds.cinematic.actor.ActorSession
import gg.grounds.cinematic.actor.ActorSource
import gg.grounds.cinematic.actor.RootPose
import gg.grounds.cinematic.actor.Stage
import gg.grounds.cinematic.actor.Waypoint
import gg.grounds.cinematic.core.*
import gg.grounds.npc.core.animation.*
import gg.grounds.npc.core.math.NpcVector3
import gg.grounds.npc.core.model.*
import kotlin.test.*

class NpcActorsTest {
    val zero = NpcVector3.ZERO
    val spot = Vec3(0.0, 0.0, 0.0)
    val actor =
        Actor(
            "guard",
            "watch",
            listOf(Waypoint(spot), Waypoint(Vec3(4.0, 0.0, 0.0))),
            ActorSource.WORLD,
        )
    val stage = Stage(listOf(actor))

    class Visual : NpcVisual {
        private val pivot = NpcVector3(0.0, 1.5, 0.0)
        override val model =
            NpcModel(
                "demo:guard",
                NpcBounds(NpcVector3(0.0, 1.0, 0.0), NpcVector3(1.0, 2.0, 1.0)),
                listOf(NpcBone("head", null, pivot, NpcVector3.ZERO)),
                listOf(NpcPart("head", "demo:helmet", pivot, pivot, NpcVector3.ZERO)),
                mapOf("walk" to NpcClip(NpcLoopMode.LOOP, 1.0, emptyMap())),
                emptyMap(),
            )
        var removed = 0
        val frames = mutableListOf<RootPose>()

        override fun apply(root: RootPose, pose: NpcPose) {
            assertEquals(1, pose.parts.size)
            frames.add(root)
        }

        override fun close() {
            removed++
        }
    }

    @Test
    fun exclusiveControlAndRestoration() {
        val registry = NpcActors()
        val visual = Visual()
        val privateOnly = registry.provider({ error("unexpected private model") })
        assertFailsWith<IllegalArgumentException> { ActorSession(stage, privateOnly) }
        val provider = registry.provider({ error("unexpected private model") }, { visual })
        ActorSession(stage, provider).use { s ->
            assertFailsWith<IllegalArgumentException> { ActorSession(stage, provider) }
            s.render(1.0, spot)
            s.render(.5, spot)
            assertEquals(Vec3(1.0, 1.5, 0.0), s.find("guard", "head", .5))
        }
        assertEquals(listOf(2.0, 1.0), visual.frames.map { it.position.x })
        assertEquals(1, visual.removed)
        ActorSession(stage, provider).close()
        assertEquals(2, visual.removed)
    }
}
