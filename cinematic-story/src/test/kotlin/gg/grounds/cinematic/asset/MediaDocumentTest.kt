package gg.grounds.cinematic.asset

import gg.grounds.cinematic.audio.*
import gg.grounds.cinematic.core.Pose
import gg.grounds.cinematic.scene.*
import gg.grounds.cinematic.visual.*
import java.util.Locale
import kotlin.test.*

class MediaDocumentTest {
    private val source = javaClass.getResource("/scenes/market.json")!!.readText()
    private val doc = SceneDocument.fromJson(source)
    private val part = doc.chapters.getValue(doc.id)

    @Test
    fun mediaSurvivesExportAndValidatesSources() {
        val json = doc.toJson()
        assertEquals(json, SceneDocument.fromJson(json).toJson())
        assertEquals(2, part.audio.size)
        assertEquals(.1, part.audio.first().fadeOut)
        for ((key, bad) in
            listOf(
                "\"actor\": \"guard\"" to "\"actor\": \"ghost\"",
                "\"volume\": 0.7" to "\"volume\": 2",
                "\"fadeOut\": 0.1" to "\"fadeOut\": 8",
                "\"intensity\": 0.9" to "\"intensity\": -1",
            )) {
            assertTrue(source.contains(key))
            assertFailsWith<IllegalArgumentException> {
                SceneDocument.fromJson(source.replace(key, bad))
            }
        }
    }

    @Test
    fun capabilitySelectionAndExternalPreview() {
        val layer = part.visuals.layers.single()
        assertEquals("$.visuals[0]", doc.checkVisuals(VisualRegistry(false))?.path)
        for (packed in listOf(true, false)) {
            val registry = VisualRegistry(packed)
            var leases = 0
            layer.choices.forEach { effect ->
                registry.register(effect) {
                    leases++
                    object : VisualLease {
                        override fun render(seconds: Double, intensity: Double, pose: Pose) = pose

                        override fun close() {
                            leases--
                        }
                    }
                }
            }
            assertNull(doc.checkVisuals(registry))
            assertEquals(0, leases)
            part.visuals.open(registry).use {
                assertEquals(layer.choices[if (packed) 0 else 1], it.selected[layer.effect])
            }
            part.visuals.open(registry, true).use { assertEquals(0, leases) }
        }
        val cues =
            CueTrack(
                doc.plan,
                object : CueOutput {
                    override fun caption(text: String) {}

                    override fun sound(key: String) {}

                    override fun effects(names: List<String>) {
                        assertTrue(names.isEmpty())
                    }
                },
                packed = true,
                external = true,
            )
        cues.advance(0.0)
        cues.bridgeFade(10)
        assertFalse(cues.supportsFade)
    }

    @Test
    fun seekReplacesTheActiveVoice() {
        val events = mutableListOf<String>()
        val renderer =
            object : AudioRenderer {
                override val capabilities = AudioCapabilities(true, true, true)

                override fun start(frame: AudioFrame): AudioVoice {
                    events += frame.key
                    assertEquals(part.audio.first().position, frame.position)
                    return object : AudioVoice {
                        override fun close() {
                            events += "stop"
                        }
                    }
                }
            }
        AudioTrack(doc.plan, part.audio, Locale.ENGLISH, { k, _ -> k }, renderer).use {
            it.frame(2.5)
            it.frame(2.6, seek = true)
        }
        assertEquals(listOf("gate", "stop", "gate", "stop"), events)
    }
}
