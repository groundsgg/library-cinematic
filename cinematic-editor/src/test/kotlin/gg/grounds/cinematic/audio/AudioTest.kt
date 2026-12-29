package gg.grounds.cinematic.audio

import gg.grounds.cinematic.actor.Actor
import gg.grounds.cinematic.actor.Stage
import gg.grounds.cinematic.actor.Waypoint
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import gg.grounds.cinematic.scene.PreviewClock
import java.util.Locale
import kotlin.test.*

class AudioTest : AudioRenderer {
    @Test
    fun packCatalogFallsBackOnlyToAvailableEvents() {
        val catalog =
            AudioCatalog(
                mapOf("line" to "demo:default"),
                mapOf("line" to mapOf("de-DE" to "demo:missing", "de" to "demo:german")),
                setOf("demo:german", "demo:default"),
            )
        assertEquals("demo:german", catalog.resolve("line", Locale.GERMANY))
        assertEquals("demo:default", catalog.resolve("line", Locale.FRENCH))
        assertNull(catalog.resolve("unknown", Locale.GERMANY))
    }

    private val a = Vec3(0.0, 0.0, 0.0)
    private val b = Vec3(10.0, 0.0, 0.0)
    private val plan =
        CameraDraft(
                listOf(CameraNode(Point(a, b, 6.0)), CameraNode(Point(b, a))),
                stage = Stage(listOf(Actor("guard", "guard", listOf(Waypoint(a), Waypoint(b))))),
            )
            .compile()
    override var capabilities = AudioCapabilities(true, true, true)
    val started = mutableListOf<AudioFrame>()
    val updates = mutableListOf<AudioFrame>()
    var stopped = 0

    override fun start(frame: AudioFrame): AudioVoice {
        started += frame
        return object : AudioVoice {
            override fun update(frame: AudioFrame) {
                updates += frame
            }

            override fun close() {
                stopped++
            }
        }
    }

    private fun track(vararg clips: AudioClip) =
        AudioTrack(
            plan,
            clips.toList(),
            Locale.GERMAN,
            { id, locale -> if (id == "missing") null else "demo:${id}_${locale.language}" },
            this,
            0.4,
        )

    @Test
    fun crossfadeAndDuckOnlyResolvedSpeech() {
        val voice = AudioClip("line", AudioBus.SPEECH, 2.0, 3.0, actor = "guard")
        val audio =
            track(
                AudioClip("first", AudioBus.MUSIC, 0.0, 4.0, fadeOut = 4.0),
                AudioClip("next", AudioBus.AMBIENCE, 0.0, 4.0, fadeIn = 4.0, position = b),
                voice.copy(asset = "missing", start = 0.0),
                voice,
            )
        audio.frame(1.0)
        assertEquals(listOf(.75, .25), started.map { it.volume })
        assertEquals(b, started.last().position)
        audio.frame(2.0)
        assertEquals(listOf(.2, .2), updates.map { it.volume })
        assertEquals("demo:line_de", started.last().key)
        audio.frame(2.5)
        assertNotEquals(started.last().position, updates.last().position)
        audio.frame(3.0)
        assertEquals(.75, updates.last().volume)
        audio.close()
        assertEquals(3, stopped)
    }

    @Test
    fun previewStopsForScrubbingAndRebuildsAfterLoop() {
        val clock = PreviewClock(plan)
        val audio = track(AudioClip("steps", AudioBus.EFFECT, 0.0, 6.0, period = 1.0, offset = .25))
        clock.loop(0.0, 2.0)
        clock.tick(0)
        audio.preview(clock)
        clock.tick(2500000000)
        audio.preview(clock)
        assertEquals(listOf(.25, .75), started.map { it.offset })
        clock.seek(1.25)
        audio.preview(clock)
        assertEquals(2, stopped)
        clock.resume()
        audio.preview(clock)
        assertEquals(.5, started.last().offset)
        audio.frame(5.5)
        assertEquals(4, started.size)
        audio.frame(6.0)
        audio.close()
        assertEquals(4, stopped)
    }

    @Test
    fun stockPlaybackRestartsWithoutRampsOrMovement() {
        capabilities = AudioCapabilities()
        val audio =
            track(AudioClip("a", AudioBus.AMBIENCE, 0.0, 4.0, fadeIn = 2.0, actor = "guard"))
        audio.frame(1.0)
        audio.frame(1.1)
        audio.frame(1.5, seek = true)
        assertTrue(updates.isEmpty())
        assertEquals(listOf(0.0, 0.0), started.map { it.offset })
        assertEquals(1.0, started.last().volume)
        audio.close()
        assertEquals(2, stopped)
    }
}
