package gg.grounds.cinematic.minestom.media

import gg.grounds.cinematic.core.*
import kotlin.test.*

class TimelineShaderTest {
    @Test
    fun generatesDelayedRampsAndHolds() {
        val keys = listOf(EffectKey(1.0, 1.0), EffectKey(2.0, 1.0), EffectKey(4.0, 0.0))
        val source =
            TimelineShader.generate(
                EffectTimeline(
                    EffectTrack(Effect.FADE, keys),
                    EffectTrack(Effect.LETTERBOX, keys, Easing.CONSTANT),
                )
            )
        assertContains(source, "if (t < 1.0) return 0.0;")
        assertContains(source, "smoothstep(2.0, 4.0, t)")
        assertContains(source, "clamp((t - 2.0) / 2.0, 0.0, 1.0)")
        assertEquals(2, source.lines().count { "mix(" in it })
        assertContains(source, "float cinematic_bloom(float t) {\n    return 0.0;")
    }

    @Test
    fun rejectsAmbiguousClockAndCollapsedKeys() {
        for (end in listOf(600.0, 1.000000001)) {
            val keys = listOf(EffectKey(1.0, 0.0), EffectKey(end, 1.0))
            assertFailsWith<IllegalArgumentException> {
                TimelineShader.generate(EffectTimeline(EffectTrack(Effect.FADE, keys)))
            }
        }
    }
}
