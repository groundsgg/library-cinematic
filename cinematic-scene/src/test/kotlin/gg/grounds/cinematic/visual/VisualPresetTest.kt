package gg.grounds.cinematic.visual

import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import gg.grounds.cinematic.scene.PreviewClock
import kotlin.test.*

class VisualPresetTest {
    private val camera = VisualEffect(VisualChannel.CAMERA, "test:push")
    private val filter = VisualEffect(VisualChannel.SCREEN, "test:filter")
    private val sky = VisualEffect(VisualChannel.ENVIRONMENT, "test:sky")
    private val sparks = VisualEffect(VisualChannel.PARTICLE, "test:sparks")
    private val shader = VisualEffect(VisualChannel.PACK, "test:shader")
    private val keys = listOf(EffectKey(0.0, 0.0), EffectKey(2.0, 1.0))
    private val a = Vec3(0.0, 0.0, 0.0)
    private val b = Vec3(10.0, 0.0, 0.0)
    private val pose = Pose(a, b)
    private val history = mutableListOf<String>()
    private var state = 0.25

    private fun lease(key: VisualEffect, fail: Boolean = false) =
        object : VisualLease {
            val saved = state

            override fun render(seconds: Double, intensity: Double, pose: Pose): Pose {
                state = intensity
                if (fail) error("render")
                return if (key == camera) pose.copy(position = Vec3(intensity, 0.0, 0.0)) else pose
            }

            override fun close() {
                state = saved
                history += key.id
                if (fail) error("close")
            }
        }

    @Test
    fun previewResolvesFallbacksBeforeAcquisition() {
        val clock =
            PreviewClock(
                CameraDraft(listOf(CameraNode(Point(a, b)), CameraNode(Point(b, a)))).compile()
            )
        val preset =
            VisualPreset(VisualLayer(camera, keys)) +
                VisualPreset(
                    VisualLayer(shader, keys, listOf(filter, sparks)),
                    VisualLayer(sky, keys),
                )
        for (packed in listOf(false, true)) {
            val registry = VisualRegistry(packed)
            for (key in listOf(camera, shader, sparks)) registry.register(key) { lease(key) }
            preset.open(registry).use {
                assertEquals(if (packed) shader else sparks, it.selected[shader])
                assertEquals(listOf(sky), it.skipped)
                clock.seek(1.0)
                assertEquals(.5, it.preview(clock, pose).position.x)
                clock.seek(0.0)
                assertEquals(pose, it.preview(clock, pose))
            }
            assertEquals(.25, state)
        }
    }

    @Test
    fun providerFailureRestoresPriorStateAndPreservesCause() {
        val preset = VisualPreset(VisualLayer(sky, keys), VisualLayer(filter, keys))
        val registry =
            VisualRegistry(false)
                .register(sky) { lease(sky) }
                .register(filter) { lease(filter, true) }
        val session = preset.open(registry)
        val problem = assertFailsWith<IllegalStateException> { session.render(1.0, pose) }
        assertEquals("render", problem.message)
        assertEquals("close", problem.suppressed.single().message)
        session.close()
        assertEquals(listOf(filter.id, sky.id), history)
        assertEquals(.25, state)
        val broken =
            VisualRegistry(false).register(sky) { lease(sky) }.register(filter) { error("acquire") }
        assertFailsWith<IllegalStateException> { preset.open(broken) }
        assertEquals(3, history.size)
    }

    @Test
    fun invalidPresetsCannotAcquireOutputs() {
        assertFailsWith<IllegalArgumentException> { VisualLayer(camera, keys.reversed()) }
        assertFailsWith<IllegalArgumentException> { VisualEffect(VisualChannel.PACK, "bad id") }
        val registry = VisualRegistry(false).register(sparks) { error("unexpected") }
        val preset =
            VisualPreset(VisualLayer(sparks, keys), VisualLayer(shader, keys, listOf(sparks)))
        assertFailsWith<IllegalArgumentException> { preset.open(registry) }
    }
}
