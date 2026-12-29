package gg.grounds.cinematic.minestom.playback

import gg.grounds.cinematic.audio.AudioBus
import gg.grounds.cinematic.audio.AudioCapabilities
import gg.grounds.cinematic.audio.AudioClip
import gg.grounds.cinematic.audio.AudioFrame
import gg.grounds.cinematic.audio.AudioRenderer
import gg.grounds.cinematic.audio.AudioTrack
import gg.grounds.cinematic.audio.AudioVoice
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import gg.grounds.cinematic.story.JoinMode
import gg.grounds.cinematic.story.StoryGraph
import gg.grounds.cinematic.story.StoryLink
import gg.grounds.cinematic.story.StoryScene
import java.util.Locale
import kotlin.test.*
import net.minestom.server.coordinate.Pos
import net.minestom.server.coordinate.Vec

class AudioPlaybackTest : CameraView, AudioRenderer {
    var starts = 0
    var stops = 0
    var closed = false
    override val capabilities = AudioCapabilities()

    override fun start(frame: AudioFrame): AudioVoice {
        starts++
        return object : AudioVoice {
            override fun close() {
                stops++
            }
        }
    }

    override fun show(position: Pos) {}

    override fun prepare(position: Pos) = true

    override fun move(position: Pos) {}

    override fun close() {
        closed = true
    }

    @Test
    fun pauseJoinAndSkipStopEveryVoice() {
        val a = Vec3(0.0, 0.0, 0.0)
        val b = Vec3(10.0, 0.0, 0.0)
        val plan = CameraDraft(listOf(CameraNode(Point(a, b)), CameraNode(Point(b, a)))).compile()
        val scene = StoryScene(plan, branches = mapOf("next" to StoryLink("one", JoinMode.TRAVEL)))
        val p =
            Playback(plan, Vec.ZERO, this)
                .bindStory(StoryGraph("one", mapOf("one" to scene)))
                .bindAudio {
                    AudioTrack(
                        it,
                        listOf(AudioClip("sample", AudioBus.EFFECT, 0.0, 2.0)),
                        Locale.ROOT,
                        { id, _ -> id },
                        this,
                    )
                }
        p.start(0)
        p.pause()
        assertEquals(1, stops)
        p.resume()
        p.tick(1)
        assertTrue(p.choose("next"))
        assertEquals(2, stops)
        p.tick(1000000001)
        p.skip()
        assertTrue(closed)
        assertEquals(3, starts)
        assertEquals(3, stops)
    }

    @Test
    fun automaticCarryTransfersOneVoiceUntilTerminalCallback() {
        val a = Vec3(0.0, 0.0, 0.0)
        val b = Vec3(10.0, 0.0, 0.0)
        val plan = CameraDraft(listOf(CameraNode(Point(a, b)), CameraNode(Point(b, a)))).compile()
        val scene = StoryScene(plan, automatic = StoryLink("two", keepAudio = true))
        val p =
            Playback(plan, Vec.ZERO, this)
                .bindStory(StoryGraph("one", mapOf("one" to scene, "two" to StoryScene(plan))))
                .bindAudio {
                    AudioTrack(
                        it,
                        listOf(AudioClip("wind", AudioBus.AMBIENCE, 0.0, plan.duration)),
                        Locale.ROOT,
                        { id, _ -> id },
                        this,
                    )
                }
        var snapshot: Pair<Int, Boolean>? = null
        p.completion.whenComplete { _, _ -> snapshot = stops to closed }
        p.start(0)
        val end = (plan.duration * 1e9).toLong() + 1
        p.tick(end)
        p.tick(end + 1)
        assertEquals("two", p.currentScene)
        assertEquals(1, starts)
        assertEquals(0, stops)
        p.tick(2 * end + 1)
        assertEquals(1 to true, snapshot)
        p.close()
        assertEquals(1, stops)
    }
}
