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
}
