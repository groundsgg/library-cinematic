package gg.grounds.cinematic.paper

import gg.grounds.cinematic.core.*
import kotlin.test.*

class PaperCameraTest {
    private val first = Pose(Vec3(0.0, 0.0, 0.0), Vec3(1.0, 0.0, 0.0))

    private class View : Lens {
        var visible = false
        var closes = 0
        var moves = 0
        var terrain = true

        override fun ready() = visible

        override fun move(pose: Pose): Boolean {
            moves++
            return terrain
        }

        override fun close() {
            closes++
        }
    }

    @Test
    fun delayedPairingStartsAtZeroAndDoesNotRepeatFirstSample() {
        val view = View()
        val times = mutableListOf<Double>()
        var released = 0
        val run =
            Session(
                first,
                {
                    times += it
                    if (it < 1.0) first else null
                },
                view,
            ) {
                released++
            }
        run.tick(0)
        view.visible = true
        run.tick(500000000)
        run.tick(750000000)
        run.tick(1500000000)
        run.close()
        assertEquals(CameraEnd.COMPLETED, run.result)
        assertEquals(listOf(.25, 1.0), times)
        assertEquals(2, view.moves)
        assertEquals(1, view.closes)
        assertEquals(1, released)
    }

    @Test
    fun disconnectedViewerDoesNotAffectOtherSessions() {
        val left = View()
        val right = View()
        val a = Session(first, { first }, left) {}
        val b = Session(first, { first }, right) {}
        a.end(CameraEnd.DISCONNECTED)
        a.tick(0)
        a.close()
        right.visible = true
        b.tick(0)
        assertEquals(CameraEnd.DISCONNECTED, a.result)
        assertEquals(1, left.closes)
        assertEquals(0, left.moves)
        assertNull(b.result)
        assertEquals(1, right.moves)
        b.close()
        assertEquals(CameraEnd.CANCELLED, b.result)
        assertEquals(1, right.closes)
    }

    @Test
    fun pairingTimeoutLostTrackingAndUnsentTerrainStopTheFlight() {
        for (reason in listOf("timeout", "tracking", "terrain")) {
            val view = View()
            val run = Session(first, { first }, view) {}
            if (reason != "timeout") {
                view.visible = true
                run.tick(0)
                view.visible = reason != "tracking"
                view.terrain = false
            }
            repeat(40) { run.tick(it + 1L) }
            assertEquals(CameraEnd.UNAVAILABLE, run.result)
            assertEquals(1, view.closes)
        }
    }

    @Test
    fun failingFeedStillReleasesBothResources() {
        val view = View()
        view.visible = true
        val run = Session(first, { error("feed") }, view) { error("task") }
        run.tick(0)
        val error = assertFailsWith<IllegalStateException> { run.tick(1) }
        assertEquals("feed", error.message)
        assertEquals("task", error.suppressed.single().message)
        assertEquals(CameraEnd.FAILED, run.result)
        assertEquals(1, view.closes)
    }
}
