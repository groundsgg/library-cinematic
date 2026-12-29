package gg.grounds.cinematic.minestom.playback

import gg.grounds.cinematic.core.*
import kotlin.test.*
import net.minestom.server.coordinate.Pos
import net.minestom.server.coordinate.Vec

class PlaybackTest {
    class View : CameraView {
        var ready = true
        var closes = 0
        var cuts = 0

        override fun cut(position: Pos) {
            cuts++
            move(position)
        }

        var fail = false
        val frames = mutableListOf<Pos>()

        override fun prepare(position: Pos) = ready

        override fun show(position: Pos) {
            frames.add(position)
        }

        override fun move(position: Pos) {
            check(!fail)
            frames.add(position)
        }

        override fun close() {
            closes++
        }
    }

    private val focus = Vec3(0.0, 0.0, 5.0)
    private val flight =
        Flight(
            listOf(Point(Vec3(0.0, 0.0, 0.0), focus), Point(Vec3(5.0, 0.0, 0.0), focus)),
            listOf(Leg()),
        )
    private val view = View()
    private val playback = Playback(flight, Vec(10.0, 80.0, 0.0), view)

    @Test
    fun startWaitsForTerrainThenSkipsLateFrames() {
        view.ready = false
        playback.tick(0)
        view.ready = true
        playback.tick(2_000_000_000L)
        playback.tick(2_500_000_000L)
        playback.tick(4_000_000_000L)
        playback.tick(5_000_000_000L)
        playback.skip()
        assertEquals(listOf(10.0, 12.5, 15.0), view.frames.map { it.x() })
        assertEquals(0f, view.frames.first().yaw(), 0.001f)
        assertEquals(Result.COMPLETED, playback.result)
        assertEquals(1, view.closes)
    }

    @Test
    fun skipWhilePreparing() {
        view.ready = false
        playback.tick(2)
        playback.skip()
        playback.close()
        playback.tick(10)
        assertTrue(view.frames.isEmpty())
        assertEquals(Result.SKIPPED, playback.result)
        assertEquals(1, view.closes)
    }

    @Test
    fun timeout() {
        view.ready = false
        playback.tick(0)
        playback.tick(5_000_000_000L)
        assertEquals(Result.FAILED, playback.result)
        assertEquals(1, view.closes)
    }

    @Test
    fun failedFrameReleasesView() {
        playback.tick(0)
        view.fail = true
        assertFailsWith<IllegalStateException> { playback.tick(1) }
        assertEquals(Result.FAILED, playback.result)
        assertEquals(1, view.closes)
    }

    @Test
    fun disconnectAndReplacementStayIndependent() {
        playback.tick(0)
        playback.close()
        val second = View()
        val next = Playback(flight, Vec.ZERO, second)
        next.tick(0)
        playback.tick(1)
        playback.close()
        assertEquals(Result.INTERRUPTED, playback.result)
        assertEquals(1, view.closes)
        assertEquals(1, view.frames.size)
        assertNull(next.result)
        next.skip()
        assertEquals(1, second.closes)
    }

    @Test
    fun clocksAreIndependentAndRateChangesOnlyAffectFutureTicks() {
        val other = Playback(flight, Vec.ZERO, View())
        playback.start(0)
        playback.start(100)
        other.start(0)
        playback.speed = 0.5
        playback.tick(500_000_000)
        assertEquals(0.25, playback.seconds)
        playback.pause()
        playback.tick(4_000_000_000)
        other.tick(4_000_000_000)
        assertEquals(Result.COMPLETED, other.result)
        assertEquals(2, view.frames.size)
        playback.resume()
        playback.tick(5_000_000_000)
        playback.speed = 2.0
        playback.tick(5_250_000_000)
        assertEquals(0.75, playback.seconds)
        assertEquals(13.75, view.frames.last().x())
        playback.tick(5_375_000_000)
        assertEquals(Result.COMPLETED, playback.completion.toCompletableFuture().join())
    }

    @Test
    fun stopNotifiesOnceAfterCleanupEvenWithFailingListener() {
        val events = mutableListOf<Pair<Result, Int>>()
        playback.completion.thenAccept { error("listener") }
        playback.completion.thenAccept { events.add(it to view.closes) }
        playback.pause()
        playback.start(0)
        playback.stop()
        playback.skip()
        playback.close()
        assertEquals(listOf(Result.INTERRUPTED to 1), events)
        assertFalse(playback.paused)
    }

    @Test
    fun failedCleanupReportsFailureAndPreservesOriginalError() {
        val broken =
            object : CameraView by view {
                override fun close() = error("cleanup")

                override fun move(position: Pos) = error("move")
            }
        val run = Playback(flight, Vec.ZERO, broken)
        run.start(1)
        val exception = assertFailsWith<IllegalStateException> { run.tick(2) }
        assertEquals("move", exception.message)
        assertEquals("cleanup", exception.suppressed.single().message)
        assertEquals(Result.FAILED, run.completion.toCompletableFuture().join())
    }

    @Test
    fun invalidSpeedCannotDamageTheClock() {
        for (rate in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) assertFailsWith<
            IllegalArgumentException
        > {
            playback.speed = rate
        }
        assertEquals(1.0, playback.speed)
    }

    @Test
    fun lostWorldWhilePausedStillReleasesView() {
        var sameWorld = true
        val bound =
            object : BoundCameraView, CameraView by view {
                override fun attached() = sameWorld
            }
        val run = Playback(flight, Vec.ZERO, bound)
        run.start(0)
        run.pause()
        sameWorld = false
        run.tick(100)
        assertEquals(Result.INTERRUPTED, run.result)
        assertEquals(1, view.closes)
        assertEquals(1, view.frames.size)
    }

    @Test
    fun exactFinalTickDoesNotDependOnNumberOfPreviousFrames() {
        playback.start(0)
        for (frame in 1..1000) playback.tick(frame * 1_000_000L)
        assertEquals(1.0, playback.seconds)
        assertEquals(Result.COMPLETED, playback.result)
    }
}
