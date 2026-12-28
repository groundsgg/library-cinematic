package gg.grounds.cinematic.minestom

import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.editor.*
import kotlin.test.*
import net.minestom.server.coordinate.Vec

class CueTrackTest : CueOutput {
    private val captions = mutableListOf<String>()
    private val sounds = mutableListOf<String>()
    private val passes = mutableListOf<List<String>>()

    override fun caption(text: String) {
        captions.add(text)
    }

    override fun sound(key: String) {
        sounds.add(key)
    }

    override fun effects(names: List<String>) {
        passes.add(names)
    }

    private fun plan(): CompiledCinematic {
        val focus = Vec3(0.0, 65.0, 10.0)
        return CameraDraft(
                listOf(
                    CameraNode(
                        Point(Vec3(0.0, 65.0, 0.0), focus),
                        cue = Cue("Intro", CueSound.WIND, Grade.WARM, Transition.BARS_IN),
                    ),
                    CameraNode(
                        Point(Vec3(5.0, 65.0, 0.0), focus),
                        cue = Cue("Final", CueSound.CLICK, Grade.CLEAR, Transition.FADE_OUT),
                    ),
                )
            )
            .compile()
    }

    @Test
    fun noPackStillPlaysSoundsAndKeepsLastCaption() {
        val view = PlaybackTest.View()
        val plan = plan()
        val playback = Playback.withCues(plan, Vec.ZERO, view, CueTrack(plan, this))
        view.ready = false
        playback.tick(0)
        assertTrue(captions.isEmpty())
        view.ready = true
        playback.tick(100_000_000L)
        playback.tick(1_600_000_000L)
        playback.tick(3_500_000_000L)
        assertNull(playback.result)
        assertEquals(listOf("Intro", "Final"), captions)
        assertEquals(listOf("entity.breeze.wind_burst", "ui.button.click"), sounds)
        assertTrue(passes.isEmpty())
        playback.tick(3_600_000_000L)
        assertEquals(Result.COMPLETED, playback.result)
        assertEquals(1, view.closes)
    }

    @Test
    fun packedRampsSettleAndSkipClosesOnce() {
        val view = PlaybackTest.View()
        val plan = plan()
        val playback = Playback.withCues(plan, Vec.ZERO, view, CueTrack(plan, this, true))
        for (t in listOf(0L, 800L, 1000L, 1800L)) playback.tick(t * 1_000_000)
        assertEquals(
            listOf(
                listOf("warm", "bars_in"),
                listOf("warm", "letterbox_20"),
                listOf("letterbox_20", "fade_out"),
                listOf("letterbox_20", "fade_20"),
            ),
            passes,
        )
        playback.skip()
        playback.tick(4_000_000_000L)
        assertEquals(Result.SKIPPED, playback.result)
        assertEquals(1, view.closes)
    }

    @Test
    fun seekRestoresOnlyActiveStateAndRearmsFutureCues() {
        val track = CueTrack(plan(), this, true)
        track.advance(0.0)
        track.freeze(0.325)
        assertEquals(listOf("warm", "letterbox_10"), passes.last())
        track.seek(1.0)
        assertEquals(listOf("letterbox_20"), passes.last())
        assertEquals("Final", captions.last())
        track.advance(1.325)
        assertEquals(listOf("letterbox_20", "fade_10"), passes.last())
        assertEquals(listOf("entity.breeze.wind_burst"), sounds)
        track.seek(0.0)
        assertEquals(listOf("warm"), passes.last())
        track.advance(0.0)
        track.advance(1.0)
        assertEquals(listOf("Intro", "Final", "Intro", "Final"), captions)
        assertEquals(listOf("entity.breeze.wind_burst", "ui.button.click"), sounds)
    }

    @Test
    fun pausedTimeNeverLeaksAndInvalidPointsDoNotMoveTheCursor() {
        val clock = PreviewClock(plan())
        assertEquals(0.0, clock.tick(90L))
        assertEquals(0.5, clock.tick(500000090L))
        clock.pause()
        assertEquals(0.5, clock.tick(9000000000L))
        clock.previous()
        assertEquals(0.0, clock.seconds)
        clock.next()
        clock.next()
        assertEquals(1, clock.index)
        assertFailsWith<IllegalArgumentException> { clock.jump(2) }
        assertEquals(1.0, clock.seconds)
        clock.previous()
        clock.resume()
        assertEquals(0.0, clock.tick(10000000000L))
        assertEquals(0.25, clock.tick(10250000000L))
    }

    @Test
    fun sharedCutHasOneStopAndIncomingCueWins() {
        val path =
            CameraDraft(
                    listOf(0.0, 5.0).map {
                        CameraNode(Point(Vec3(it, 0.0, 0.0), Vec3(0.0, 1.0, 0.0)))
                    }
                )
                .path!!
        val plan =
            Cinematic(
                    listOf(
                        Shot("a", mapOf(1 to Cue("A"))),
                        Shot("b", mapOf(0 to Cue("B", CueSound.CLICK))),
                    )
                )
                .compile { path }
        val clock = PreviewClock(plan)
        assertEquals(3, clock.count)
        clock.next()
        val track = CueTrack(plan, this)
        track.seek(clock.seconds)
        track.advance(clock.seconds)
        assertEquals(listOf("B"), captions)
        assertTrue(sounds.isEmpty())
        track.seek(0.0)
        assertEquals("", captions.last())
    }
}
