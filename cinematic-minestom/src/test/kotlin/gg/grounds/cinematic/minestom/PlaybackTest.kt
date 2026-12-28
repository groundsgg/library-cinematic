package gg.grounds.cinematic.minestom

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
}
