package gg.grounds.cinematic.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class EffectsTest {
    @Test
    fun timingAndBoundaries() {
        val keys = mutableListOf(EffectKey(1.0, 0.0), EffectKey(5.0, 1.0))
        val timeline =
            EffectTimeline(
                EffectTrack(Effect.FADE, keys),
                EffectTrack(Effect.BLOOM, keys, Easing.CONSTANT),
            )
        keys.clear()
        assertEquals(0.0, timeline.sample(Effect.FADE, 0.0))
        assertEquals(0.15625, timeline.sample(Effect.FADE, 2.0))
        assertEquals(0.25, timeline.sample(Effect.BLOOM, 2.0))
        assertEquals(0.0, timeline.sample(Effect.LETTERBOX, 2.0))
        assertEquals(1.0, timeline.sample(Effect.FADE, 7.0))
        assertEquals(0.0, timeline.sample(Effect.FADE, 1.0))
    }

    @Test
    fun invalidEffectsFailAtConstruction() {
        val key = EffectKey(0.0, 0.5)
        val track = EffectTrack(Effect.VIGNETTE, listOf(key))
        assertThrows<IllegalArgumentException> { EffectTimeline(track, track) }
        assertThrows<IllegalArgumentException> { EffectTrack(Effect.FADE, emptyList()) }
        assertThrows<IllegalArgumentException> { EffectTrack(Effect.FADE, listOf(key, key)) }
        assertThrows<IllegalArgumentException> { EffectKey(-1.0, 0.0) }
        assertThrows<IllegalArgumentException> { EffectKey(1.0, Double.NaN) }
        assertThrows<IllegalArgumentException> { EffectKey(1.0, 1.01) }
    }
}
