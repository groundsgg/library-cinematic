package gg.grounds.cinematic.minestom.playback

import gg.grounds.cinematic.actor.*
import gg.grounds.cinematic.asset.*
import gg.grounds.cinematic.audio.*
import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.dialogue.*
import gg.grounds.cinematic.scene.Environment
import gg.grounds.cinematic.story.StoryProviders
import gg.grounds.cinematic.template.*
import gg.grounds.cinematic.visual.*
import java.nio.file.Path
import java.util.Locale
import kotlin.test.*
import net.minestom.server.coordinate.Vec
import org.junit.jupiter.api.io.TempDir

class MarketExportTest {
    private val source = javaClass.getResource("/scenes/market.json")!!.readText()
    private val document = SceneDocument.fromJson(SceneDocument.fromJson(source).toJson())
    private val origin = document.template!!.origin
    private val story =
        document.instantiate(
            origin,
            0.0,
            TemplateBindings()
                .actor("host", SceneActor(ActorSource.MODEL, "guard"))
                .text("question", LineText("where", "Which way?"))
                .position("door", origin),
        )
    private val entry = story.chapters.getValue(document.id)

    private inner class Viewer(val choice: String = "gate") : AudioRenderer {
        val camera = PlaybackTest.View()
        var online = true
        var opened = 0
        var released = 0
        var terminal: Triple<Int, Int, Int>? = null
        var weather: Environment? = null
        var guard: RootPose? = null
        var gain = 0.0
        var sound: AudioFrame? = null
        var text: String? = null
        val replies = mutableListOf<ReplyKind>()
        val view: SceneView =
            object : SceneView, BoundCameraView, CameraView by camera {
                override fun attached() = online

                override fun environment(state: Environment) {
                    weather = state
                }
            }
        override val capabilities = AudioCapabilities(true, true, true)

        override fun start(frame: AudioFrame): AudioVoice {
            opened++
            sound = frame
            return object : AudioVoice {
                override fun update(frame: AudioFrame) {
                    sound = frame
                }

                override fun close() {
                    released++
                    sound = null
                }
            }
        }

        val registry =
            VisualRegistry(false).register(VisualEffect(VisualChannel.PARTICLE, "demo:sparks")) {
                opened++
                object : VisualLease {
                    override fun render(seconds: Double, intensity: Double, pose: Pose): Pose {
                        gain = intensity
                        return pose
                    }

                    override fun close() {
                        released++
                    }
                }
            }

        private val port = DialoguePort { prompt ->
            opened++
            text = prompt.text
            if (prompt.choices.isNotEmpty()) {
                assertEquals("Which way?", text)
                check(prompt.answer(choice))
            }
            object : DialoguePanel {
                override fun close() {
                    released++
                    text = null
                }
            }
        }

        fun playback(): Playback {
            assertNull(document.checkVisuals(registry))
            val run = Playback(entry.plan, Vec.ZERO, view)
            val provider = ActorProvider { role ->
                assertEquals("guard", role.reference)
                opened++
                object : ActorBinding {
                    override val clips = mapOf("wave" to 2.0)

                    override fun render(root: RootPose, clip: ClipPose, head: Pose) {
                        guard = root
                    }

                    override fun close() {
                        released++
                    }
                }
            }
            val services =
                StoryProviders(
                    provider,
                    port,
                    { _, _ -> null },
                    { Locale.ROOT },
                    this,
                    { key, _ -> key },
                    registry,
                )
            run.bindScene(story, services) { replies += it.kind }
            run.completion.whenComplete { _, _ ->
                terminal = Triple(opened, released, camera.closes)
            }
            return run
        }

        fun snapshot() = listOf(camera.frames.last(), weather, guard, gain, sound, text)

        fun checkReleased() {
            assertTrue(opened > 0)
            assertEquals(Triple(opened, opened, 1), terminal)
            assertEquals(opened, released)
            assertEquals(1, camera.closes)
        }
    }

    @Test
    fun verifyDocumentEffectsBeforeAcquiringActorsAndOmitExternalOverlays() {
        val viewer = Viewer()
        var attempts = 0
        fun services(external: Boolean) =
            StoryProviders(
                {
                    attempts++
                    error("denied")
                },
                { error("unexpected prompt") },
                { _, _ -> null },
                { Locale.ROOT },
                viewer,
                { key, _ -> key },
                VisualRegistry(false),
                external = external,
            )
        val run = Playback(document.plan, Vec.ZERO, viewer.view)
        assertFailsWith<IllegalArgumentException> { run.bindScene(document, services(false)) }
        assertEquals(Result.FAILED, run.result)
        assertEquals(0, attempts)
        assertEquals(1, viewer.camera.closes)
        val external = Viewer()
        val preview = Playback(document.plan, Vec.ZERO, external.view)
        assertFailsWith<IllegalStateException> { preview.bindScene(document, services(true)) }
        assertEquals(1, attempts)
        assertEquals(Result.FAILED, preview.result)
        assertEquals(1, external.camera.closes)
    }

    @Test
    fun exportReloadAndRejectInvalidData(@TempDir dir: Path) {
        val store = SceneStore(dir)
        assertNotNull(store.save("market", document.toJson()).document)
        assertNull(
            store
                .save("market", source.replace("\"actor\": \"guard\"", "\"actor\": \"missing\""))
                .document
        )
        assertEquals(document.toJson(), store.load("market").document!!.toJson())
        assertNotNull(document.checkVisuals(VisualRegistry(false)))
    }

    @Test
    fun staggeredViewersMatchDirectSamplesAndChooseIndependently() {
        val a = Viewer()
        val b = Viewer("square")
        val bystander = Viewer()
        val first = a.playback()
        val second = b.playback()
        first.start(0)
        second.start(1_000_000_000)
        for (i in 1..25) first.tick(i * 100_000_000L)
        second.tick(3_500_000_000)
        assertEquals("gate", a.sound?.key)
        assertEquals(1500.0, a.weather?.timeOfDay)
        assertNotNull(a.guard)
        assertEquals(.9, a.gain)
        assertNotNull(a.text)
        assertEquals(a.snapshot(), b.snapshot())
        for (i in 26..55) first.tick(i * 100_000_000L)
        second.tick(6_500_000_000)
        assertEquals("step", a.sound?.key)
        assertEquals(a.snapshot(), b.snapshot())
        for ((run, offset) in listOf(first to 0L, second to 1_000_000_000L)) {
            for (time in
                listOf(8_000_000_000L, 8_000_000_001L, 10_000_000_000L, 20_000_000_000L)) run.tick(
                time + offset
            )
            assertEquals(Result.COMPLETED, run.result)
        }
        assertEquals("gate", first.currentScene)
        assertEquals("square", second.currentScene)
        a.checkReleased()
        b.checkReleased()
        assertTrue(bystander.camera.frames.isEmpty())
        assertEquals(0, bystander.opened)
    }

    @Test
    fun seekingRestoresSpatialAudioAndVisualSamples() {
        val viewer = Viewer()
        val samples = mutableMapOf<Double, Pair<AudioFrame?, Double>>()
        story.visuals.getValue(document.id).open(viewer.registry).use { visual ->
            AudioTrack(entry.plan, entry.audio, Locale.ROOT, { id, _ -> id }, viewer).use { audio ->
                fun sample(t: Double, seek: Boolean): Pair<AudioFrame?, Double> {
                    audio.frame(t, seek = seek)
                    visual.render(t, entry.plan.sample(t))
                    return viewer.sound to viewer.gain
                }
                for (i in 0..60) samples[i / 10.0] = sample(i / 10.0, false)
                for (t in listOf(5.5, 2.5, 1.0, 4.0)) assertEquals(samples[t], sample(t, true))
            }
        }
        assertEquals(viewer.opened, viewer.released)
    }

    @Test
    fun groupReleasesOnlyTheAbortingViewer() {
        val a = Viewer()
        val b = Viewer()
        val c = Viewer()
        val first = a.playback()
        val second = b.playback()
        val third = c.playback()
        PlaybackGroup(listOf(first, second, third)).use { group ->
            group.tick(0)
            group.tick(2_500_000_000)
            assertEquals(a.snapshot(), b.snapshot())
            assertEquals(b.snapshot(), c.snapshot())
            a.online = false
            b.camera.fail = true
            assertFailsWith<IllegalStateException> { group.tick(2_600_000_000) }
            assertEquals(Result.INTERRUPTED, first.result)
            assertEquals(Result.FAILED, second.result)
            assertNull(third.result)
            group.tick(8_000_000_000)
            group.skip()
            assertEquals(Result.SKIPPED, third.result)
            assertEquals(listOf(ReplyKind.SKIPPED), c.replies)
        }
        listOf(a, b, c).forEach { it.checkReleased() }
    }
}
