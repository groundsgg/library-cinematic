package gg.grounds.cinematic.minestom.playback

import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import gg.grounds.cinematic.scene.Cinematic
import gg.grounds.cinematic.scene.CompiledCinematic
import gg.grounds.cinematic.scene.Cue
import gg.grounds.cinematic.scene.CueEffects
import gg.grounds.cinematic.scene.CueOutput
import gg.grounds.cinematic.scene.CueSound
import gg.grounds.cinematic.scene.CueTrack
import gg.grounds.cinematic.scene.Grade
import gg.grounds.cinematic.scene.PreviewClock
import gg.grounds.cinematic.scene.Shot
import gg.grounds.cinematic.scene.Transition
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

    @Test
    fun layeredEffectsPersistThroughStorageAndSeeking() {
        val focus = Vec3(0.0, 65.0, 5.0)
        val draft =
            CameraDraft(
                listOf(
                    CameraNode(
                        Point(Vec3(0.0, 65.0, 0.0), focus),
                        cue =
                            Cue(
                                grade = Grade.WARM,
                                transition = Transition.BARS_IN,
                                effects = CueEffects(1500, 50, 75, 25),
                            ),
                    ),
                    CameraNode(
                        Point(Vec3(10.0, 65.0, 0.0), focus),
                        cue =
                            Cue(
                                transition = Transition.FADE_OUT,
                                effects = CueEffects(3000, 75, 0, null),
                            ),
                    ),
                )
            )
        val restored = CameraDraft.fromJson(draft.toJson())
        assertEquals(draft.nodes, restored.nodes)
        val plan = Cinematic.fromJson(restored.cinematic("intro").toJson()).compile { draft.path!! }
        val track = CueTrack(plan, this, true)
        track.advance(0.0)
        assertEquals(listOf("warm", "bloom_5", "vignette_15", "bars_in_1500_50"), passes.last())
        track.freeze(0.75)
        assertEquals("letterbox_5", passes.last().last())
        track.advance(2.0)
        assertEquals(listOf("warm", "bloom_5", "letterbox_10", "fade_out_3000_75"), passes.last())
        assertFalse(track.finished(5.0))
        assertTrue(track.finished(5.3))
        track.seek(0.75)
        assertEquals(listOf("warm", "bloom_5", "vignette_15", "letterbox_5"), passes.last())
        track.seek(5.0)
        assertEquals(listOf("warm", "bloom_5", "letterbox_10", "fade_15"), passes.last())
        assertFailsWith<IllegalArgumentException> { CueEffects(123) }
        assertFailsWith<IllegalArgumentException> { CueEffects(bloom = 101) }
        assertFailsWith<IllegalArgumentException> {
            CameraDraft.fromJson(draft.toJson().replace("1500", "1500.5"))
        }
    }

    @Test
    fun slowPlaybackUsesClockedRampsAndNeverRepeatsAudioAfterPause() {
        val plan = plan()
        val run = Playback.withCues(plan, Vec.ZERO, PlaybackTest.View(), CueTrack(plan, this, true))
        run.speed = 0.5
        run.start(0)
        run.tick(650_000_000)
        assertEquals(listOf("warm", "letterbox_10"), passes.last())
        run.pause()
        run.tick(5_000_000_000)
        run.resume()
        run.tick(6_000_000_000)
        run.tick(7_350_000_000)
        assertEquals(2, sounds.size)
        assertTrue(passes.flatten().none { it == "bars_in" || it == "fade_out" })
        run.stop()
    }
}
