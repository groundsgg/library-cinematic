package gg.grounds.cinematic.npc

import gg.grounds.cinematic.actor.Actor
import gg.grounds.cinematic.actor.ActorSession
import gg.grounds.cinematic.actor.ActorSource
import gg.grounds.cinematic.actor.RootPose
import gg.grounds.cinematic.actor.Stage
import gg.grounds.cinematic.actor.Waypoint
import gg.grounds.cinematic.core.*
import kotlin.test.*

class NpcActorsTest {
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
        override val clips = mapOf("walk" to 1.0)

        override fun anchor(name: String) = if (name == "head") Vec3(0.0, 1.5, 0.0) else null

        var removed = 0
        val frames = mutableListOf<RootPose>()

        override fun apply(
            root: RootPose,
            clip: gg.grounds.cinematic.actor.ClipPose,
            headRotation: Vec3,
        ) {
            assertTrue(clip.seconds.isFinite())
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

    @Test
    fun privateCopiesKeepIndependentClocksAndLeaveTheSharedVisualAlone() {
        val registry = NpcActors()
        val role = Actor("guard", "watch", actor.points, ActorSource.TEMPLATE)
        val privateStage = Stage(listOf(role))
        val shared = Visual()
        val first = Visual()
        val second = Visual()
        fun viewer(copy: Visual) =
            ActorSession(privateStage, registry.provider({ copy }, { shared }))

        ActorSession(stage, registry.provider({ error("expected shared actor") }, { shared }))
            .use { world ->
                world.render(.25, spot)
                viewer(second).use { later ->
                    viewer(first).use { earlier ->
                        earlier.render(.5, spot)
                        later.render(1.5, spot)
                        earlier.render(.125, spot)
                    }
                    assertEquals(1, first.removed)
                    assertEquals(0, second.removed)
                    later.render(2.0, spot)
                }
                assertEquals(listOf(1.0, .25), first.frames.map { it.position.x })
                assertEquals(listOf(3.0, 4.0), second.frames.map { it.position.x })
                assertEquals(1, second.removed)
                assertEquals(listOf(.5), shared.frames.map { it.position.x })
                assertEquals(0, shared.removed)
            }
        assertEquals(1, shared.removed)
    }

    @Test
    fun failedStartReleasesBothAcquiredAndRejectedWorldLeases() {
        val registry = NpcActors()
        val other = Actor("guide", "welcome", actor.points, ActorSource.WORLD)
        val pair = Stage(listOf(actor, other))
        val acquired = Visual()
        val failing =
            registry.provider(
                { error("unexpected private model") },
                {
                    if (it.reference == other.reference) error("host denied control")
                    acquired
                },
            )
        assertFailsWith<IllegalStateException> { ActorSession(pair, failing) }
        assertEquals(1, acquired.removed)
        val retry = registry.provider({ error("unexpected private model") }, { Visual() })
        ActorSession(pair, retry).use { it.render(.5, spot) }
    }
}
