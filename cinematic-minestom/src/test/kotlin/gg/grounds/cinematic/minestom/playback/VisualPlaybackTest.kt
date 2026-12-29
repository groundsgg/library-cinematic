package gg.grounds.cinematic.minestom.playback

import gg.grounds.cinematic.core.*
import gg.grounds.cinematic.scene.CameraDraft
import gg.grounds.cinematic.scene.CameraNode
import gg.grounds.cinematic.visual.VisualChannel
import gg.grounds.cinematic.visual.VisualEffect
import gg.grounds.cinematic.visual.VisualLayer
import gg.grounds.cinematic.visual.VisualLease
import gg.grounds.cinematic.visual.VisualPreset
import gg.grounds.cinematic.visual.VisualRegistry
import kotlin.test.*
import net.minestom.server.coordinate.Pos
import net.minestom.server.coordinate.Vec

class VisualPlaybackTest : CameraView {
    private val calls = mutableListOf<String>()

    override fun show(position: Pos) {
        calls += "show"
    }

    override fun prepare(position: Pos) = true

    override fun move(position: Pos) {
        calls += "move"
    }

    override fun close() {
        calls += "restore-camera"
    }

    @Test
    fun failedFrameReleasesProviderBeforeCamera() {
        val key = VisualEffect(VisualChannel.ENVIRONMENT, "test:sky")
        val preset = VisualPreset(VisualLayer(key, listOf(EffectKey(0.0, 1.0))))
        val registry =
            VisualRegistry(false).register(key) {
                object : VisualLease {
                    override fun render(seconds: Double, intensity: Double, pose: Pose): Pose {
                        if (seconds > 0) error("sky")
                        calls += "sky"
                        return pose
                    }

                    override fun close() {
                        calls += "restore-sky"
                    }
                }
            }
        val a = Vec3(0.0, 0.0, 0.0)
        val b = Vec3(10.0, 0.0, 0.0)
        val plan = CameraDraft(listOf(CameraNode(Point(a, b)), CameraNode(Point(b, a)))).compile()
        val p = Playback(plan, Vec.ZERO, this).bindVisuals { preset.open(registry) }
        p.start(0)
        assertFailsWith<IllegalStateException> { p.tick(100000000) }
        p.close()
        assertEquals(Result.FAILED, p.result)
        assertEquals(listOf("show", "sky", "restore-sky", "restore-camera"), calls)
    }
}
