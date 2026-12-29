package gg.grounds.cinematic.minestom.playback

import gg.grounds.cinematic.actor.Actor
import gg.grounds.cinematic.actor.ActorBinding
import gg.grounds.cinematic.actor.ActorSession
import gg.grounds.cinematic.actor.ActorSource
import gg.grounds.cinematic.actor.ClipPose
import gg.grounds.cinematic.actor.ClipWindow
import gg.grounds.cinematic.actor.FocusKey
import gg.grounds.cinematic.actor.RootPose
import gg.grounds.cinematic.actor.Stage
import gg.grounds.cinematic.actor.Waypoint
import gg.grounds.cinematic.asset.CinematicFiles
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import gg.grounds.cinematic.scene.Cinematic
import java.nio.file.Files
import kotlin.test.*
import net.minestom.server.coordinate.Vec

class ActorTest {
    val zero = Vec3(0.0, 0.0, 0.0)
    val end = Vec3(4.0, 0.0, 0.0)
    val route = listOf(Waypoint(zero, 170.0, 1.0), Waypoint(end, -170.0))
    val actor =
        Actor(
            "guard",
            "watch",
            route,
            clips = listOf(ClipWindow(3.0, 2.0, "wave", true, 2.0)),
            gaze = listOf(FocusKey(3.0, "camera")),
        )
    val stage = Stage(listOf(actor), listOf(FocusKey(0.0, "guard")))
    val draft =
        CameraDraft(
            listOf(
                CameraNode(Point(Vec3(0.0, 2.0, 8.0), zero, 6.0)),
                CameraNode(Point(Vec3(1.0, 2.0, 8.0), zero)),
            ),
            stage = stage,
        )
    val lengths = mapOf("walk" to 1.0, "idle" to 2.0, "wave" to 0.8, "talk" to 2.0)

    @Test
    fun roundTrip() {
        for (source in ActorSource.entries) {
            val role = Actor("guard", "watch", route, source, actor.clips, actor.gaze)
            val d = CameraDraft(draft.nodes, stage = Stage(listOf(role), stage.focus))
            assertEquals(d.toJson(), CameraDraft.fromJson(d.toJson()).toJson())
            val doc = d.cinematic("market").toJson()
            assertEquals(doc, Cinematic.fromJson(doc).toJson())
            assertFailsWith<IllegalArgumentException> {
                Cinematic.fromJson(doc.replace("\"version\": 5", "\"version\": 4"))
            }
            val store = CinematicFiles(Files.createTempDirectory("market"))
            store.export("market", d)
            val plan = store.load("market")
            assertEquals(source, plan.stage.actors.single().source)
            assertEquals(Vec3(2.0, 1.62, 0.0), plan.sample(2.0).lookAt)
        }
    }

    @Test
    fun invalidTracks() {
        assertFailsWith<IllegalArgumentException> { Stage(listOf(actor, actor)) }
        assertFailsWith<IllegalArgumentException> {
            Stage(listOf(actor), listOf(FocusKey(0.0, "other")))
        }
        assertFailsWith<IllegalArgumentException> {
            Stage(
                listOf(actor),
                listOf(FocusKey(0.0, "guard", transition = 2.0), FocusKey(1.0, "guard")),
            )
        }
        assertFailsWith<IllegalArgumentException> { stage.validate(4.99) }
        assertFailsWith<IllegalArgumentException> {
            Actor("guard", "m", route, clips = actor.clips + actor.clips)
        }
        assertFailsWith<IllegalArgumentException> { Waypoint(zero, hold = Double.NaN) }
        assertFailsWith<IllegalArgumentException> { ClipWindow(-1.0, 1.0, "wave") }
    }

    @Test
    fun seekAndCut() {
        assertEquals("idle", actor.root(0.999).automatic)
        assertEquals("walk", actor.root(1.0).automatic)
        assertEquals(end, actor.root(3.0).position)
        assertEquals(180.0, actor.root(2.0).yaw)
        val cut = Actor("a", "m", listOf(Waypoint(zero, hold = 1.0, cut = true), Waypoint(end)))
        assertEquals(zero, cut.root(.99).position)
        assertEquals(end, cut.root(1.0).position)
        assertEquals(.2, actor.animation(3.5, lengths).seconds, 1e-8)
        assertEquals("idle", actor.animation(5.0, lengths).clip)
        assertEquals("talk", actor.animation(5.0, lengths, true).clip)
        assertNull(actor.animation(3.5, emptyMap()).clip)
        assertEquals("idle", actor.animation(2.0, mapOf("idle" to 1.0)).clip)
        val once = Actor("a", "m", route, clips = listOf(ClipWindow(1.0, 2.0, "wave")))
        assertEquals("walk", once.animation(2.0, lengths).clip)
    }

    @Test
    fun anchorsAndFallback() {
        val base = Pose(zero, Vec3(0.0, 0.0, 1.0))
        val keys =
            Stage(
                listOf(actor),
                listOf(
                    FocusKey(0.0, "guard", "hand"),
                    FocusKey(2.0, "fixed", offset = Vec3(0.0, 0.0, -1.0), transition = 1.0),
                ),
            )
        assertEquals(base, keys.look("camera", 0.0, base))
        assertEquals(base, keys.look("camera", 0.0, base) { _, _, _ -> zero })
        assertEquals(end, keys.look("camera", 0.0, base) { _, _, _ -> end }.lookAt)
        assertEquals(1.0, kotlin.math.abs(keys.look("camera", 2.5, base).lookAt.x), 1e-8)
    }

    class Fake : ActorBinding {
        override val clips = mapOf("idle" to 1.0)
        var closed = 0
        val frames = mutableListOf<RootPose>()

        override fun render(root: RootPose, clip: ClipPose, head: Pose) {
            frames.add(root)
        }

        override fun close() {
            closed++
        }
    }

    @Test
    fun independentAndGrouped() {
        val plan = draft.compile()
        fun play(fake: Fake) = Playback(plan, Vec.ZERO, PlaybackTest.View()).bindActors({ fake })
        val a = Fake()
        val b = Fake()
        val x = play(a)
        val y = play(b)
        x.tick(0)
        x.tick(2000000000)
        y.tick(2000000000)
        assertNotEquals(a.frames.last(), b.frames.last())
        x.skip()
        x.close()
        assertEquals(1, a.closed)
        assertEquals(0, b.closed)
        y.close()
        val c = Fake()
        val d = Fake()
        val g = PlaybackGroup(listOf(play(c), play(d)))
        g.tick(0)
        g.tick(1200000000)
        g.pause()
        g.tick(3000000000)
        g.resume()
        g.tick(3100000000)
        g.tick(4000000000)
        assertEquals(c.frames, d.frames)
        assertTrue(c.frames.size >= 2)
        g.close()
        assertEquals(1, c.closed)
        assertEquals(1, d.closed)
    }

    @Test
    fun partialFailure() {
        val first = Fake()
        val cast = Stage(listOf(actor, Actor("b", "m", route)))
        assertFailsWith<IllegalStateException> {
            ActorSession(cast, { if (it.id == "b") error("denied") else first })
        }
        assertEquals(1, first.closed)
    }

    @Test
    fun connectionLossAndRenderingFailuresReleaseEveryActor() {
        for (mode in listOf("disconnected", "worldChange", "throw", "end")) {
            val delegate = PlaybackTest.View()
            var online = true
            var world = 1
            val guard =
                object : BoundCameraView, CameraView by delegate {
                    override fun attached() = online && world == 1
                }
            val binding = Fake()
            val playback = Playback(draft.compile(), Vec.ZERO, guard).bindActors({ binding })
            playback.tick(0)
            when (mode) {
                "disconnected" -> {
                    playback.pause()
                    online = false
                }
                "worldChange" -> world = 2
                "throw" -> delegate.fail = true
            }
            if (mode == "throw")
                assertFailsWith<IllegalStateException> { playback.tick(1000000000) }
            else playback.tick(9000000000L)
            assertEquals(1, binding.closed)
            assertEquals(1, delegate.closes)
            assertEquals(
                when (mode) {
                    "throw" -> Result.FAILED
                    "end" -> Result.COMPLETED
                    else -> Result.INTERRUPTED
                },
                playback.result,
            )
        }
    }

    @Test
    fun actorsUseRateAndPauseOnTheSameClock() {
        val view = PlaybackTest.View()
        val binding = Fake()
        val playback = Playback(draft.compile(), Vec.ZERO, view).bindActors({ binding })
        playback.speed = 2.0
        playback.tick(0)
        playback.tick(1000000000)
        assertEquals(actor.root(2.0), binding.frames.last())
        playback.pause()
        playback.tick(3000000000)
        assertEquals(2, binding.frames.size)
        playback.resume()
        playback.tick(4000000000)
        playback.tick(4250000000)
        assertEquals(actor.root(2.5), binding.frames.last())
        playback.close()
    }

    @Test
    fun recordedFallbackAndAngleWrap() {
        val base = Pose(zero, Vec3(.01, 0.0, -1.0))
        val keys = Stage(focus = listOf(FocusKey(0.0, "player", transition = 2.0)))
        val mid = keys.look("camera", 1.0, base) { _, _, _ -> Vec3(-.01, 0.0, -1.0) }
        assertTrue(mid.lookAt.z < -.999)
        assertEquals(base, keys.look("camera", 2.0, base))
    }
}
